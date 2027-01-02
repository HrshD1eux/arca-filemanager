<#
.SYNOPSIS
    Runs Tier 1 (JVM Unit) and Tier 2 (Robolectric / Compose UI) tests and prints a parsed XML summary.
#>
[CmdletBinding()]
param(
    [switch]$NoDaemon = $true,
    [string]$GradleTask = "testDebugUnitTest",
    [string]$ExtraArgs = ""
)

$ErrorActionPreference = "Stop"
$RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$ReportDir = Join-Path $RepoRoot "build\arca-test-reports"
New-Item -ItemType Directory -Force -Path $ReportDir | Out-Null

$Gradlew = Join-Path $RepoRoot "gradlew.bat"
if (-not (Test-Path $Gradlew)) {
    Write-Error "gradlew.bat not found at $Gradlew"
    exit 1
}

$gradleArgs = @($GradleTask)
if ($NoDaemon) { $gradleArgs += "--no-daemon" }
if (-not [string]::IsNullOrWhiteSpace($ExtraArgs)) {
    $gradleArgs += ($ExtraArgs -split '\s+')
}

$xmlDir = Join-Path $RepoRoot "app\build\test-results\$GradleTask"
# Clear stale XML results so a crashed Gradle daemon can never be misreported as green!
if (Test-Path $xmlDir) {
    Remove-Item -Path $xmlDir -Recurse -Force -ErrorAction SilentlyContinue
}

Write-Host "==> Running unit tests: gradlew.bat $($gradleArgs -join ' ')" -ForegroundColor Cyan
$stopwatch = [System.Diagnostics.Stopwatch]::StartNew()

Push-Location $RepoRoot
try {
    & $Gradlew @gradleArgs
    $gradleExitCode = $LASTEXITCODE
} finally {
    Pop-Location
}
$stopwatch.Stop()

$totalTests = 0
$totalFailures = 0
$totalErrors = 0
$totalSkipped = 0
$totalTimeSec = 0.0
$failingTests = @()
$suiteCount = 0

if (Test-Path $xmlDir) {
    $xmlFiles = Get-ChildItem -Path $xmlDir -Filter "TEST-*.xml" -File
    $suiteCount = $xmlFiles.Count
    foreach ($file in $xmlFiles) {
        [xml]$doc = Get-Content -Path $file.FullName -Raw
        $suite = $doc.testsuite
        if ($null -eq $suite) { continue }
        $totalTests += [int]$suite.tests
        $totalFailures += [int]$suite.failures
        $totalErrors += [int]$suite.errors
        $totalSkipped += [int]$suite.skipped
        if ($suite.time) {
            $parsedTime = 0.0
            if ([double]::TryParse($suite.time, [System.Globalization.NumberStyles]::Float, [System.Globalization.CultureInfo]::InvariantCulture, [ref]$parsedTime)) {
                $totalTimeSec += $parsedTime
            }
        }
        foreach ($tc in $suite.testcase) {
            $failureNode = $tc.failure
            $errorNode = $tc.error
            if ($null -ne $failureNode -or $null -ne $errorNode) {
                $node = if ($null -ne $failureNode) { $failureNode } else { $errorNode }
                $msg = if ($node.message) { [string]$node.message } else { [string]$node.'#text' }
                $firstLine = ($msg -split "`r?`n")[0]
                $failingTests += [PSCustomObject]@{
                    ClassName = [string]$tc.classname
                    Name      = [string]$tc.name
                    Message   = $firstLine
                }
            }
        }
    }
} else {
    Write-Warning "No XML test result directory found at $xmlDir"
}

$failedTotal = $totalFailures + $totalErrors
$passedTotal = [Math]::Max(0, $totalTests - $failedTotal - $totalSkipped)

Write-Host ""
Write-Host "================ UNIT TEST SUMMARY ================" -ForegroundColor Cyan
Write-Host ("Suites   : {0}" -f $suiteCount)
Write-Host ("Total    : {0}" -f $totalTests)
Write-Host ("Passed   : {0}" -f $passedTotal) -ForegroundColor Green
Write-Host ("Failed   : {0} (failures={1}, errors={2})" -f $failedTotal, $totalFailures, $totalErrors) -ForegroundColor $(if ($failedTotal -gt 0) { "Red" } else { "Green" })
Write-Host ("Skipped  : {0}" -f $totalSkipped) -ForegroundColor $(if ($totalSkipped -gt 0) { "Yellow" } else { "Gray" })
Write-Host ("Duration : {0:N2}s (suite sum: {1:N2}s)" -f $stopwatch.Elapsed.TotalSeconds, $totalTimeSec)
Write-Host "===================================================" -ForegroundColor Cyan

if ($failingTests.Count -gt 0) {
    Write-Host "`nFailing tests:" -ForegroundColor Red
    foreach ($ft in $failingTests) {
        Write-Host ("  - {0}.{1}: {2}" -f $ft.ClassName, $ft.Name, $ft.Message) -ForegroundColor Red
    }
}

$htmlReportSrc = Join-Path $RepoRoot "app\build\reports\tests\$GradleTask"
$htmlReportDst = Join-Path $ReportDir "unit-html"
if (Test-Path $htmlReportSrc) {
    if (Test-Path $htmlReportDst) { Remove-Item -Recurse -Force $htmlReportDst }
    Copy-Item -Recurse -Force $htmlReportSrc $htmlReportDst
}

$summary = [PSCustomObject]@{
    timestamp    = (Get-Date).ToUniversalTime().ToString("o")
    task         = $GradleTask
    exitCode     = $gradleExitCode
    suites       = $suiteCount
    total        = $totalTests
    passed       = $passedTotal
    failed       = $failedTotal
    skipped      = $totalSkipped
    durationSec  = [Math]::Round($stopwatch.Elapsed.TotalSeconds, 2)
    failingTests = $failingTests
}
$summary | ConvertTo-Json -Depth 5 | Set-Content -Path (Join-Path $ReportDir "unit-summary.json") -Encoding UTF8

if ($gradleExitCode -ne 0 -or $failedTotal -gt 0) {
    exit 1
}
exit 0
