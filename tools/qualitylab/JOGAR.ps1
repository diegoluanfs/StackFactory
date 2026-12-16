[CmdletBinding()]
param(
    [string]$ProjectRoot = (Split-Path -Parent (Split-Path -Parent $PSScriptRoot)),
    [string]$Serial = 'emulator-5554',
    [switch]$Medir,
    [switch]$Comparar,
    [ValidateSet(60,90,120,180)][int]$Seconds = 90
)
$ErrorActionPreference = 'Stop'
if ($Medir -and $Comparar) { throw 'Use -Medir ou -Comparar, nao ambos.' }
if ($Medir -or $Comparar) {
    $arguments = @('-3.12', (Join-Path $PSScriptRoot 'finalizar.py'), '--project', $ProjectRoot, '--serial', $Serial, '--compare-seconds', "$Seconds")
} else {
    $arguments = @('-3.12', (Join-Path $PSScriptRoot 'play.py'), '--project', $ProjectRoot, '--serial', $Serial)
}
& py @arguments
exit $LASTEXITCODE
