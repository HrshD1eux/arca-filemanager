<#
.SYNOPSIS
    Audits test coverage across all Screen routes, ViewModels, Dialogs, and Bottom Sheets.
    Fails (exit 1) if any Screen route or ViewModel has zero references in app/src/test or app/src/androidTest.
#>
[CmdletBinding()]
param()

$ErrorActionPreference = "Stop"
$RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$MainJava = Join-Path $RepoRoot "app/src/main/java"
$ReportDir = Join-Path $RepoRoot "build/arca-test-reports"
New-Item -ItemType Directory -Force -Path $ReportDir | Out-Null

# Read all test source contents once for fast exact symbol matching
$testRoots = @(
    (Join-Path $RepoRoot "app/src/test"),
    (Join-Path $RepoRoot "app/src/androidTest")
) | Where-Object { Test-Path $_ }

$testCorpusBuilder = New-Object System.Text.StringBuilder
foreach ($root in $testRoots) {
    Get-ChildItem -Path $root -Recurse -Filter "*.kt" -File | ForEach-Object {
        [void]$testCorpusBuilder.AppendLine((Get-Content -Path $_.FullName -Raw))
    }
}
$testCorpus = $testCorpusBuilder.ToString()

function Test-Referenced {
    param([string]$Symbol)
    return [System.Text.RegularExpressions.Regex]::IsMatch($testCorpus, "\b$([Regex]::Escape($Symbol))\b")
}

# 1. Screen routes from Screen.kt
$screenFile = Join-Path $MainJava "com/Hrshd1eux/filemanager/core/navigation/Screen.kt"
$routes = @()
if (Test-Path $screenFile) {
    $screenContent = Get-Content -Path $screenFile -Raw
    $matches = [Regex]::Matches($screenContent, 'data\s+(?:object|class)\s+([A-Za-z0-9_]+)\s*(?:\([\s\S]*?\))?\s*:\s*Screen')
    foreach ($m in $matches) {
        $name = $m.Groups[1].Value
        $covered = (Test-Referenced -Symbol "Screen.$name") -or (Test-Referenced -Symbol $name)
        $routes += [PSCustomObject]@{ Kind = "Route"; Name = "Screen.$name"; Covered = $covered; File = "Screen.kt" }
    }
}

# 2. ViewModels, Dialogs, and Sheets
$viewModels = @()
$dialogs = @()
$sheets = @()

Get-ChildItem -Path $MainJava -Recurse -Filter "*.kt" -File | ForEach-Object {
    $base = $_.BaseName
    $rel = $_.FullName.Substring($RepoRoot.Length + 1)
    if ($base -like "*ViewModel") {
        $viewModels += [PSCustomObject]@{ Kind = "ViewModel"; Name = $base; Covered = (Test-Referenced -Symbol $base); File = $rel }
    } elseif ($base -like "*Dialog") {
        $dialogs += [PSCustomObject]@{ Kind = "Dialog"; Name = $base; Covered = (Test-Referenced -Symbol $base); File = $rel }
    } elseif ($base -like "*Sheet") {
        $sheets += [PSCustomObject]@{ Kind = "Sheet"; Name = $base; Covered = (Test-Referenced -Symbol $base); File = $rel }
    }
}

$uncoveredRoutes = @($routes | Where-Object { -not $_.Covered })
$uncoveredVms = @($viewModels | Where-Object { -not $_.Covered })
$uncoveredDialogs = @($dialogs | Where-Object { -not $_.Covered })
$uncoveredSheets = @($sheets | Where-Object { -not $_.Covered })

Write-Host "================ TEST COVERAGE AUDIT ================" -ForegroundColor Cyan
Write-Host ("Screen Routes : {0}/{1} referenced" -f ($routes.Count - $uncoveredRoutes.Count), $routes.Count) -ForegroundColor $(if ($uncoveredRoutes.Count -gt 0) { "Red" } else { "Green" })
Write-Host ("ViewModels    : {0}/{1} referenced" -f ($viewModels.Count - $uncoveredVms.Count), $viewModels.Count) -ForegroundColor $(if ($uncoveredVms.Count -gt 0) { "Red" } else { "Green" })
Write-Host ("Dialogs       : {0}/{1} referenced" -f ($dialogs.Count - $uncoveredDialogs.Count), $dialogs.Count) -ForegroundColor $(if ($uncoveredDialogs.Count -gt 0) { "Yellow" } else { "Green" })
Write-Host ("Sheets        : {0}/{1} referenced" -f ($sheets.Count - $uncoveredSheets.Count), $sheets.Count) -ForegroundColor $(if ($uncoveredSheets.Count -gt 0) { "Yellow" } else { "Green" })
Write-Host "=====================================================" -ForegroundColor Cyan

if ($uncoveredRoutes.Count -gt 0) {
    Write-Host "`n[FAIL] Uncovered Screen routes:" -ForegroundColor Red
    $uncoveredRoutes | ForEach-Object { Write-Host "  - $($_.Name)" -ForegroundColor Red }
}
if ($uncoveredVms.Count -gt 0) {
    Write-Host "`n[FAIL] Uncovered ViewModels:" -ForegroundColor Red
    $uncoveredVms | ForEach-Object { Write-Host "  - $($_.Name) ($($_.File))" -ForegroundColor Red }
}
if ($uncoveredDialogs.Count -gt 0) {
    Write-Host "`n[WARN] Uncovered Dialogs:" -ForegroundColor Yellow
    $uncoveredDialogs | ForEach-Object { Write-Host "  - $($_.Name) ($($_.File))" -ForegroundColor Yellow }
}
if ($uncoveredSheets.Count -gt 0) {
    Write-Host "`n[WARN] Uncovered Sheets:" -ForegroundColor Yellow
    $uncoveredSheets | ForEach-Object { Write-Host "  - $($_.Name) ($($_.File))" -ForegroundColor Yellow }
}

$auditObj = [PSCustomObject]@{
    timestamp        = (Get-Date).ToUniversalTime().ToString("o")
    routesTotal      = $routes.Count
    routesUncovered  = $uncoveredRoutes
    viewModelsTotal  = $viewModels.Count
    viewModelsUncovered = $uncoveredVms
    dialogsTotal     = $dialogs.Count
    dialogsUncovered = $uncoveredDialogs
    sheetsTotal      = $sheets.Count
    sheetsUncovered  = $uncoveredSheets
    passed           = ($uncoveredRoutes.Count -eq 0 -and $uncoveredVms.Count -eq 0)
}
$auditObj | ConvertTo-Json -Depth 5 | Set-Content -Path (Join-Path $ReportDir "coverage-audit.json") -Encoding UTF8

if (-not $auditObj.passed) {
    Write-Error "Coverage audit FAILED: $($uncoveredRoutes.Count) route(s) and $($uncoveredVms.Count) ViewModel(s) have zero test references."
    exit 1
}
exit 0
