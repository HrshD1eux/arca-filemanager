<#
.SYNOPSIS
    Runs all ARCA test gates sequentially: coverage audit -> unit/UI tests -> Pixel_6_Pro E2E.
    Generates a unified markdown summary at build/arca-test-reports/SUMMARY.md.
#>
[CmdletBinding()]
param(
    [switch]$IncludeSizeOverrides,
    [switch]$UseConnectedDevice,
    [switch]$ShowWindow,
    [switch]$StopEmulatorAfter = $true,
    [switch]$SkipEmulator
)

$ErrorActionPreference = "Continue"
$RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$ReportDir = Join-Path $RepoRoot "build\arca-test-reports"
New-Item -ItemType Directory -Force -Path $ReportDir | Out-Null

# Stage 1: Coverage Audit
Write-Host "`n[1/3] Running test coverage audit..." -ForegroundColor Cyan
& (Join-Path $PSScriptRoot "audit_test_coverage.ps1")
$auditExit = $LASTEXITCODE

# Stage 2: Tier 1 + Tier 2 Unit/Robolectric Tests
Write-Host "`n[2/3] Running unit & Robolectric Compose UI tests..." -ForegroundColor Cyan
& (Join-Path $PSScriptRoot "run_unit_tests.ps1")
$unitExit = $LASTEXITCODE

# Stage 3: Tier 3 Instrumented E2E Tests
$e2eExit = 0
$e2eSkipped = $false
if ($SkipEmulator) {
    $e2eSkipped = $true
    Write-Warning "[3/3] SKIPPING Pixel_6_Pro E2E suite because -SkipEmulator was explicitly passed!"
} else {
    Write-Host "`n[3/3] Running Pixel_6_Pro instrumented E2E suite..." -ForegroundColor Cyan
    $e2eParams = @{}
    if ($IncludeSizeOverrides) { $e2eParams.IncludeSizeOverrides = $true }
    if ($UseConnectedDevice) { $e2eParams.UseConnectedDevice = $true }
    if ($ShowWindow) { $e2eParams.ShowWindow = $true } else { $e2eParams.Headless = $true }
    if ($StopEmulatorAfter) { $e2eParams.StopEmulatorAfter = $true }
    & (Join-Path $PSScriptRoot "run_pixel6pro_e2e.ps1") @e2eParams
    $e2eExit = $LASTEXITCODE
}

# Build unified SUMMARY.md
$auditJson = Join-Path $ReportDir "coverage-audit.json"
$unitJson  = Join-Path $ReportDir "unit-summary.json"
$e2eJson   = Join-Path $ReportDir "e2e-summary.json"

$audit = if (Test-Path $auditJson) { Get-Content $auditJson -Raw | ConvertFrom-Json } else { $null }
$unit  = if (Test-Path $unitJson)  { Get-Content $unitJson -Raw  | ConvertFrom-Json } else { $null }
$e2e   = if (Test-Path $e2eJson)   { Get-Content $e2eJson -Raw   | ConvertFrom-Json } else { $null }

$overallStatus = if ($auditExit -eq 0 -and $unitExit -eq 0 -and $e2eExit -eq 0 -and -not $e2eSkipped) {
    "PASS"
} elseif ($auditExit -eq 0 -and $unitExit -eq 0 -and $e2eSkipped) {
    "PARTIAL (E2E SKIPPED)"
} else {
    "FAIL"
}

$md = New-Object System.Text.StringBuilder
[void]$md.AppendLine("# ARCA File Manager - Unified Test Summary")
[void]$md.AppendLine("")
[void]$md.AppendLine("- **Timestamp (UTC)**: $((Get-Date).ToUniversalTime().ToString('yyyy-MM-dd HH:mm:ss'))")
[void]$md.AppendLine("- **Overall Verdict**: **$overallStatus**")
[void]$md.AppendLine("")
[void]$md.AppendLine("| Stage | Status | Details |")
[void]$md.AppendLine("| :--- | :--- | :--- |")

$auditStatus = if ($auditExit -eq 0) { "PASS" } else { "FAIL" }
$auditDetail = if ($audit) {
    "Routes uncovered: $($audit.routesUncovered.Count)/$($audit.routesTotal), ViewModels uncovered: $($audit.viewModelsUncovered.Count)/$($audit.viewModelsTotal), Dialogs warned: $($audit.dialogsUncovered.Count)/$($audit.dialogsTotal), Sheets warned: $($audit.sheetsUncovered.Count)/$($audit.sheetsTotal)"
} else { "No audit JSON found" }
[void]$md.AppendLine("| 1. Coverage Audit | **$auditStatus** | $auditDetail |")

$unitStatus = if ($unitExit -eq 0) { "PASS" } else { "FAIL" }
$unitDetail = if ($unit) {
    "Suites: $($unit.suites) • Total: $($unit.total) • Passed: $($unit.passed) • Failed: $($unit.failed) • Skipped: $($unit.skipped) • $($unit.durationSec)s"
} else { "No unit summary JSON found" }
[void]$md.AppendLine("| 2. Unit + Robolectric UI | **$unitStatus** | $unitDetail |")

$e2eStatus = if ($e2eSkipped) { "SKIPPED" } elseif ($e2eExit -eq 0) { "PASS" } else { "FAIL" }
$e2eDetail = if ($e2eSkipped) {
    "Explicitly skipped via -SkipEmulator"
} elseif ($e2e) {
    "Device: $($e2e.device) ($($e2e.avd)) • Profiles: $($e2e.profiles.Count) • $($e2e.durationSec)s"
} else { "No E2E summary JSON found" }
[void]$md.AppendLine("| 3. Pixel_6_Pro E2E | **$e2eStatus** | $e2eDetail |")

if ($unit -and $unit.failingTests -and $unit.failingTests.Count -gt 0) {
    [void]$md.AppendLine("")
    [void]$md.AppendLine("## Failing Unit Tests")
    foreach ($ft in $unit.failingTests) {
        [void]$md.AppendLine("- ``$($ft.ClassName).$($ft.Name)``: $($ft.Message)")
    }
}

if ($audit -and ($audit.routesUncovered.Count -gt 0 -or $audit.viewModelsUncovered.Count -gt 0)) {
    [void]$md.AppendLine("")
    [void]$md.AppendLine("## Blocking Uncovered Routes / ViewModels")
    foreach ($r in $audit.routesUncovered) { [void]$md.AppendLine("- Route: ``$($r.Name)``") }
    foreach ($v in $audit.viewModelsUncovered) { [void]$md.AppendLine("- ViewModel: ``$($v.Name)`` (``$($v.File)``)") }
}

if ($e2e -and $e2e.profiles -and $e2e.profiles.Count -gt 0) {
    [void]$md.AppendLine("")
    [void]$md.AppendLine("## E2E Profile Breakdown")
    [void]$md.AppendLine("| Profile | Size | Density | Font Scale | Exit | Duration |")
    [void]$md.AppendLine("| :--- | :--- | :--- | :--- | :--- | :--- |")
    foreach ($p in $e2e.profiles) {
        $sz = if ($p.size) { $p.size } else { "native" }
        $dn = if ($p.density) { $p.density } else { "native" }
        [void]$md.AppendLine("| $($p.profile) | $sz | $dn | $($p.fontScale) | $($p.exitCode) | $($p.durationSec)s |")
    }
}

$summaryPath = Join-Path $ReportDir "SUMMARY.md"
$md.ToString() | Set-Content -Path $summaryPath -Encoding UTF8
Write-Host "`n==> Unified summary written to $summaryPath" -ForegroundColor Cyan

if ($auditExit -ne 0 -or $unitExit -ne 0 -or $e2eExit -ne 0) {
    exit 1
}
exit 0
