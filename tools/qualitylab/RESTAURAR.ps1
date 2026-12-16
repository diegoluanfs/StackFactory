[CmdletBinding()]
param([string]$ProjectRoot = (Split-Path -Parent (Split-Path -Parent $PSScriptRoot)),[Parameter(Mandatory=$true)][string]$Backup)
$ErrorActionPreference='Stop'
& py -3.12 (Join-Path $PSScriptRoot 'restore_account.py') --project $ProjectRoot --backup $Backup
exit $LASTEXITCODE
