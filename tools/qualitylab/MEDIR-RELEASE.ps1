[CmdletBinding()]
param([Parameter(Mandatory=$true)][string]$Serial,
      [ValidateSet(120,600,1800)][int]$Seconds = 120,
      [switch]$DispositivoDeTeste)
$ErrorActionPreference = 'Stop'
if (!$DispositivoDeTeste) { throw 'Use somente celular fisico dedicado a testes; confirme -DispositivoDeTeste.' }
& py -3.12 (Join-Path $PSScriptRoot 'release_measure.py') --serial $Serial --seconds $Seconds --dedicated-test-device
exit $LASTEXITCODE
