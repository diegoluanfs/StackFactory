[CmdletBinding()]
param(
    [string]$ProjectRoot = (Split-Path -Parent (Split-Path -Parent $PSScriptRoot)),
    [string]$Serial = 'emulator-5554',
    [switch]$DedicatedOfflineEmulator,
    [switch]$Apply,
    [switch]$Preview,
    [switch]$RegressionOnly,
    [ValidateSet(120,300,600)][int]$Seconds = 120,
    [int]$Seed = 42,
    [string]$Restore
)
$ErrorActionPreference = 'Stop'
$arguments = @('-3.12', (Join-Path $PSScriptRoot 'benchmark.py'), '--project', $ProjectRoot, '--serial', $Serial, '--seed', "$Seed", '--seconds', "$Seconds")
if($DedicatedOfflineEmulator) { $arguments += '--dedicated-offline-emulator' }
if($Apply) { $arguments += '--apply' }
if($Preview) { $arguments += '--preview' }
$arguments += '--regression-only'
if($Restore) { $arguments += @('--restore', $Restore) }
& py @arguments
exit $LASTEXITCODE
