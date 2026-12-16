[CmdletBinding()]
param([string]$Serial='emulator-5554',[switch]$HomologacaoLonga,[switch]$SomenteJVM)
& (Join-Path $PSScriptRoot 'FINALIZAR.ps1') -Serial $Serial -HomologacaoLonga:$HomologacaoLonga -SomenteJVM:$SomenteJVM
exit $LASTEXITCODE
