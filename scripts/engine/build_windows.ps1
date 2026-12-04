# Build dist\saudiplate-engine.exe on Windows x64.
# Local only: no Docker and no CI.
param(
    [switch]$InstallDeps,
    [switch]$Smoke,
    [switch]$Nuitka,
    [switch]$NoClean
)

$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)

$arguments = @(
    (Join-Path $Root "scripts\engine\build_local.py"),
    "--target", "windows-x64"
)
if ($InstallDeps) { $arguments += "--install-deps" }
if ($Smoke) { $arguments += "--smoke" }
if ($Nuitka) { $arguments += "--nuitka" }
if ($NoClean) { $arguments += "--no-clean" }

$Python = Get-Command python -ErrorAction SilentlyContinue
if (-not $Python) {
    throw "python was not found on PATH"
}

& $Python.Source @arguments
exit $LASTEXITCODE
