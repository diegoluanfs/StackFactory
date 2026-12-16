[CmdletBinding()]
param(
    [string]$ProjectRoot = (Split-Path -Parent (Split-Path -Parent $PSScriptRoot)),
    [string]$Serial,
    [switch]$HomologacaoLonga,
    [switch]$SomenteJVM,
    [ValidateSet(60,90,120,180)][int]$CompareSeconds = 90
)
$ErrorActionPreference = 'Stop'
# JVM tests must be runnable without a working emulator. ADB is checked by Python later.
if (!$Serial) { $Serial = 'emulator-5554' }
$arguments = @('-3.12', (Join-Path $PSScriptRoot 'finalizar.py'), '--project', $ProjectRoot, '--serial', $Serial, '--compare-seconds', "$CompareSeconds")
if ($SomenteJVM) { $arguments += '--jvm-only' }
if ($HomologacaoLonga) { $arguments += '--extended' }
& py @arguments
exit $LASTEXITCODE
