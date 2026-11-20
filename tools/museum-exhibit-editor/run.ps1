# Run from: tools/museum-exhibit-editor   (standard library only; nothing to install, no setup.ps1)
# Opens the editor in its own window. Add --no-browser to start only the server (agents and tests).
$ErrorActionPreference = "Stop"
Set-Location $PSScriptRoot
$env:PYTHONPATH = Join-Path $PSScriptRoot "src"
python -m exhibit_editor.main @args
