<#
.SYNOPSIS
    Runs Tier 3 real Android Instrumented E2E tests on Pixel_6_Pro AVD or a connected physical device.
.DESCRIPTION
    Supports headless or windowed emulator startup, automatic boot wait & keyguard unlock,
    MANAGE_EXTERNAL_STORAGE / POST_NOTIFICATIONS grants, optional multi-size wm override matrix
    with guaranteed finally{} reset, HTML report copying, and logcat capture on failure.
#>
[CmdletBinding()]
param(
    [string]$AvdName = "Pixel_6_Pro",
    [switch]$Headless = $true,
    [switch]$ShowWindow,
    [switch]$UseConnectedDevice,
    [switch]$IncludeSizeOverrides,
    [switch]$StopEmulatorAfter
)

$ErrorActionPreference = "Stop"
$AppPackage = "hrshd1eux.arca.filemanager.debug"
$RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$ReportDir = Join-Path $RepoRoot "build\arca-test-reports"
New-Item -ItemType Directory -Force -Path $ReportDir | Out-Null

function Resolve-SdkTool {
    param([string]$ToolName, [string[]]$SubPaths)
    $cmd = Get-Command $ToolName -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }

    $roots = @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT, (Join-Path $env:LOCALAPPDATA "Android\Sdk")) |
        Where-Object { -not [string]::IsNullOrWhiteSpace($_) }

    foreach ($root in $roots) {
        foreach ($sub in $SubPaths) {
            $candidate = Join-Path $root $sub
            if (Test-Path $candidate) { return $candidate }
        }
    }
    return $null
}

$Adb = Resolve-SdkTool -ToolName "adb" -SubPaths @("platform-tools\adb.exe", "platform-tools\adb")
$Emulator = Resolve-SdkTool -ToolName "emulator" -SubPaths @("emulator\emulator.exe", "emulator\emulator")

if (-not $Adb) {
    Write-Error "adb not found. Install Android SDK Platform-Tools or set ANDROID_HOME."
    exit 1
}

function Invoke-Adb {
    param([string[]]$AdbArgs)
    $prevPref = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    try {
        & $Adb @AdbArgs 2>&1 | ForEach-Object { "$_" }
    } finally {
        $ErrorActionPreference = $prevPref
    }
}

function Get-OnlineDevices {
    $lines = Invoke-Adb -AdbArgs @("devices")
    $serials = @()
    foreach ($line in $lines) {
        if ($line -match '^(\S+)\s+(device|offline)$') {
            $serials += $Matches[1]
        }
    }
    return $serials
}

function Reset-DisplayOverrides {
    param([string]$Serial)
    Write-Host "==> Resetting display overrides & font_scale on $Serial" -ForegroundColor DarkGray
    Invoke-Adb -AdbArgs @("-s", $Serial, "shell", "wm", "size", "reset") | Out-Null
    Invoke-Adb -AdbArgs @("-s", $Serial, "shell", "wm", "density", "reset") | Out-Null
    Invoke-Adb -AdbArgs @("-s", $Serial, "shell", "settings", "put", "system", "font_scale", "1.0") | Out-Null
}

function Wait-ForBoot {
    param([string]$Serial, [int]$TimeoutSeconds = 180)
    Write-Host "==> Waiting for $Serial to finish booting (timeout ${TimeoutSeconds}s)..." -ForegroundColor Cyan
    Invoke-Adb -AdbArgs @("-s", $Serial, "wait-for-device") | Out-Null
    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    while ((Get-Date) -lt $deadline) {
        $boot = ((Invoke-Adb -AdbArgs @("-s", $Serial, "shell", "getprop", "sys.boot_completed")) | Out-String).Trim()
        $anim = ((Invoke-Adb -AdbArgs @("-s", $Serial, "shell", "getprop", "init.svc.bootanim")) | Out-String).Trim()
        if ($boot -eq "1" -and ($anim -eq "stopped" -or $anim -eq "")) {
            $pmCheck = ((Invoke-Adb -AdbArgs @("-s", $Serial, "shell", "pm", "path", "android")) | Out-String).Trim()
            if ($pmCheck -match "package:") {
                Start-Sleep -Seconds 2
                return
            }
        }
        Start-Sleep -Seconds 2
    }
    throw "Timed out waiting for device $Serial to complete boot."
}

function Grant-AppPermissions {
    param([string]$Serial)
    Write-Host "==> Granting runtime/special permissions to $AppPackage" -ForegroundColor Cyan
    Invoke-Adb -AdbArgs @("-s", $Serial, "shell", "appops", "set", $AppPackage, "MANAGE_EXTERNAL_STORAGE", "allow") | Out-Null
    Invoke-Adb -AdbArgs @("-s", $Serial, "shell", "pm", "grant", $AppPackage, "android.permission.POST_NOTIFICATIONS") | Out-Null
}

function Prepare-DeviceState {
    param([string]$Serial)
    Invoke-Adb -AdbArgs @("-s", $Serial, "shell", "input", "keyevent", "82") | Out-Null
    Invoke-Adb -AdbArgs @("-s", $Serial, "shell", "wm", "dismiss-keyguard") | Out-Null
    Invoke-Adb -AdbArgs @("-s", $Serial, "shell", "settings", "put", "global", "window_animation_scale", "0") | Out-Null
    Invoke-Adb -AdbArgs @("-s", $Serial, "shell", "settings", "put", "global", "transition_animation_scale", "0") | Out-Null
    Invoke-Adb -AdbArgs @("-s", $Serial, "shell", "settings", "put", "global", "animator_duration_scale", "0") | Out-Null
}

$startedEmulatorProcess = $null
$targetSerial = $null
$overallExit = 0
$passResults = @()
$stopwatch = [System.Diagnostics.Stopwatch]::StartNew()

try {
    $online = Get-OnlineDevices
    if ($UseConnectedDevice -and $online.Count -gt 0) {
        $targetSerial = $online[0]
        Write-Host "==> Using connected device: $targetSerial" -ForegroundColor Green
    } elseif ($online.Count -gt 0) {
        # Prefer an already-running emulator matching AvdName if present, otherwise first online device
        $targetSerial = $online[0]
        foreach ($s in $online) {
            if ($s -like "emulator-*") {
                $avdProp = ((Invoke-Adb -AdbArgs @("-s", $s, "emu", "avd", "name")) | Select-Object -First 1 | Out-String).Trim()
                if ($avdProp -eq $AvdName) {
                    $targetSerial = $s
                    break
                }
            }
        }
        Write-Host "==> Reusing already online device: $targetSerial" -ForegroundColor Green
    } else {
        if (-not $Emulator) {
            Write-Error "No connected device found and emulator binary could not be located."
            exit 1
        }
        $avdList = (& $Emulator -list-avds 2>$null) -split "`r?`n" | Where-Object { $_.Trim() -ne "" }
        if ($avdList -notcontains $AvdName) {
            Write-Error "AVD '$AvdName' not found. Available AVDs: $($avdList -join ', ')"
            exit 1
        }

        $emuArgs = @("-avd", $AvdName, "-no-snapshot", "-no-boot-anim", "-gpu", "auto")
        if (-not $ShowWindow -and $Headless) {
            $emuArgs += @("-no-window", "-no-audio")
            Write-Host "==> Launching AVD '$AvdName' (headless)..." -ForegroundColor Cyan
        } else {
            Write-Host "==> Launching AVD '$AvdName' (windowed)..." -ForegroundColor Cyan
        }

        $beforeSerials = Get-OnlineDevices
        $startedEmulatorProcess = Start-Process -FilePath $Emulator -ArgumentList $emuArgs -PassThru

        $deadline = (Get-Date).AddSeconds(60)
        while ((Get-Date) -lt $deadline) {
            Start-Sleep -Seconds 2
            $nowSerials = Get-OnlineDevices
            $newSerial = $nowSerials | Where-Object { $_ -notin $beforeSerials } | Select-Object -First 1
            if ($newSerial) {
                $targetSerial = $newSerial
                break
            }
            if ($startedEmulatorProcess.HasExited) {
                $qemuRunning = Get-Process -Name "*qemu*" -ErrorAction SilentlyContinue
                if (-not $qemuRunning) {
                    throw "Emulator process exited prematurely with code $($startedEmulatorProcess.ExitCode)."
                }
            }
        }
        if (-not $targetSerial) {
            throw "Timed out waiting for launched emulator '$AvdName' to appear in 'adb devices'."
        }
    }

    Wait-ForBoot -Serial $targetSerial
    Prepare-DeviceState -Serial $targetSerial

    $Gradlew = Join-Path $RepoRoot "gradlew.bat"
    $env:ANDROID_SERIAL = $targetSerial

    # Install debug APK first so appops/pm grant apply cleanly before test run
    Write-Host "==> Installing debug APK on $targetSerial..." -ForegroundColor Cyan
    Push-Location $RepoRoot
    try {
        & $Gradlew installDebug --no-daemon
        if ($LASTEXITCODE -ne 0) {
            throw "installDebug failed with exit code $LASTEXITCODE"
        }
    } finally {
        Pop-Location
    }
    Grant-AppPermissions -Serial $targetSerial

    # Clear logcat buffer before running instrumented suite
    Invoke-Adb -AdbArgs @("-s", $targetSerial, "logcat", "-c") | Out-Null

    $profiles = @(
        [PSCustomObject]@{ Name = "native"; Size = $null; Density = $null; FontScale = "1.0" }
    )
    if ($IncludeSizeOverrides) {
        $profiles += @(
            [PSCustomObject]@{ Name = "small_720x1280"; Size = "720x1280"; Density = "320"; FontScale = "1.0" },
            [PSCustomObject]@{ Name = "xsmall_640x1136"; Size = "640x1136"; Density = "320"; FontScale = "1.0" },
            [PSCustomObject]@{ Name = "fontscale_1_5"; Size = $null; Density = $null; FontScale = "1.5" }
        )
    }

    foreach ($p in $profiles) {
        Write-Host ""
        Write-Host "==> Running connectedDebugAndroidTest profile: $($p.Name)" -ForegroundColor Cyan
        $passWatch = [System.Diagnostics.Stopwatch]::StartNew()
        try {
            Reset-DisplayOverrides -Serial $targetSerial
            Invoke-Adb -AdbArgs @("-s", $targetSerial, "shell", "am", "force-stop", $AppPackage) | Out-Null
            Invoke-Adb -AdbArgs @("-s", $targetSerial, "shell", "am", "force-stop", "androidx.test.orchestrator") | Out-Null
            Invoke-Adb -AdbArgs @("-s", $targetSerial, "shell", "am", "force-stop", "androidx.test.services") | Out-Null
            if ($p.Size) { Invoke-Adb -AdbArgs @("-s", $targetSerial, "shell", "wm", "size", $p.Size) | Out-Null }
            if ($p.Density) { Invoke-Adb -AdbArgs @("-s", $targetSerial, "shell", "wm", "density", $p.Density) | Out-Null }
            Invoke-Adb -AdbArgs @("-s", $targetSerial, "shell", "settings", "put", "system", "font_scale", $p.FontScale) | Out-Null
            Start-Sleep -Seconds 1

            Push-Location $RepoRoot
            try {
                & $Gradlew connectedDebugAndroidTest --no-daemon
                $exitCode = $LASTEXITCODE
            } finally {
                Pop-Location
            }
            $passWatch.Stop()

            # Preserve per-profile HTML report
            $connectedHtml = Join-Path $RepoRoot "app\build\reports\androidTests\connected"
            if (Test-Path $connectedHtml) {
                $dst = Join-Path $ReportDir "connected-html-$($p.Name)"
                if (Test-Path $dst) { Remove-Item -Recurse -Force $dst }
                Copy-Item -Recurse -Force $connectedHtml $dst
            }

            if ($exitCode -ne 0) {
                $overallExit = 1
                $logcatPath = Join-Path $ReportDir "logcat-$($p.Name)-failure.txt"
                Invoke-Adb -AdbArgs @("-s", $targetSerial, "logcat", "-d", "-v", "time") | Out-File -FilePath $logcatPath -Encoding UTF8
                Write-Host "Profile '$($p.Name)' FAILED (exit=$exitCode). Logcat saved to $logcatPath" -ForegroundColor Red
            } else {
                Write-Host "Profile '$($p.Name)' PASSED in $([Math]::Round($passWatch.Elapsed.TotalSeconds, 1))s" -ForegroundColor Green
            }

            $passResults += [PSCustomObject]@{
                profile     = $p.Name
                size        = $p.Size
                density     = $p.Density
                fontScale   = $p.FontScale
                exitCode    = $exitCode
                durationSec = [Math]::Round($passWatch.Elapsed.TotalSeconds, 2)
            }
        } finally {
            if ($IncludeSizeOverrides) {
                Reset-DisplayOverrides -Serial $targetSerial
            }
        }
    }
} catch {
    $overallExit = 1
    Write-Host "ERROR: $($_.Exception.Message)" -ForegroundColor Red
    if ($targetSerial) {
        $errLogcat = Join-Path $ReportDir "logcat-error.txt"
        Invoke-Adb -AdbArgs @("-s", $targetSerial, "logcat", "-d", "-v", "time") | Out-File -FilePath $errLogcat -Encoding UTF8
    }
} finally {
    $stopwatch.Stop()
    if ($targetSerial -and $IncludeSizeOverrides) {
        Reset-DisplayOverrides -Serial $targetSerial
    }
    if ($startedEmulatorProcess -and $StopEmulatorAfter) {
        Write-Host "==> Stopping emulator $targetSerial started by this script..." -ForegroundColor Cyan
        if ($targetSerial) {
            Invoke-Adb -AdbArgs @("-s", $targetSerial, "emu", "kill") | Out-Null
        }
        Start-Sleep -Seconds 2
        if (-not $startedEmulatorProcess.HasExited) {
            Stop-Process -Id $startedEmulatorProcess.Id -Force -ErrorAction SilentlyContinue
        }
    }

    $summary = [PSCustomObject]@{
        timestamp   = (Get-Date).ToUniversalTime().ToString("o")
        device      = $targetSerial
        avd         = $AvdName
        exitCode    = $overallExit
        durationSec = [Math]::Round($stopwatch.Elapsed.TotalSeconds, 2)
        profiles    = $passResults
    }
    $summary | ConvertTo-Json -Depth 5 | Set-Content -Path (Join-Path $ReportDir "e2e-summary.json") -Encoding UTF8
}

exit $overallExit
