<#
.SYNOPSIS
    Installs ARCA's tracked Git hooks (.githooks/) by configuring core.hooksPath.
#>
[CmdletBinding()]
param()

$ErrorActionPreference = "Stop"
$RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$HookFile = Join-Path $RepoRoot ".githooks\pre-push"

if (-not (Test-Path $HookFile)) {
    Write-Error "Pre-push hook not found at $HookFile"
    exit 1
}

Push-Location $RepoRoot
try {
    git config core.hooksPath .githooks
    if ($LASTEXITCODE -ne 0) {
        throw "Failed to set git config core.hooksPath .githooks"
    }

    # Ensure POSIX execute bit is recorded in git index (for Linux/macOS/Git Bash)
    git ls-files --error-unmatch .githooks/pre-push 2>$null | Out-Null
    if ($LASTEXITCODE -eq 0) {
        git update-index --chmod=+x .githooks/pre-push 2>$null | Out-Null
    }

    # Also chmod +x via sh/bash if available on PATH
    $bash = Get-Command bash -ErrorAction SilentlyContinue
    if ($bash) {
        & $bash.Source -c "chmod +x .githooks/pre-push" 2>$null | Out-Null
    }

    $configured = (git config --get core.hooksPath).Trim()
    Write-Host "==> Git hooks installed! core.hooksPath = $configured" -ForegroundColor Green
    Write-Host "    Active hook: $HookFile" -ForegroundColor Gray
    Write-Host "    Tip: To temporarily bypass the emulator step during an offline push, run:" -ForegroundColor DarkGray
    Write-Host "         ARCA_SKIP_EMULATOR=1 git push" -ForegroundColor DarkGray
} finally {
    Pop-Location
}
