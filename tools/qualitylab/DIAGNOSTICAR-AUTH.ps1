[CmdletBinding()]
param([ValidatePattern('^emulator-[0-9]+$')][string]$Serial = 'emulator-5554')
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$package = 'com.diegoluan.stackfactory'
$adbCommand = Get-Command adb -CommandType Application -ErrorAction SilentlyContinue
if ($adbCommand) {
    $adbExe = $adbCommand.Source
} else {
    $sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } elseif ($env:ANDROID_SDK_ROOT) { $env:ANDROID_SDK_ROOT } else { Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
    $adbExe = Join-Path $sdk 'platform-tools\adb.exe'
}
if (-not (Test-Path $adbExe)) { throw 'ADB not found. Configure platform-tools.' }
$state = (& $adbExe -s $Serial get-state)
if ($LASTEXITCODE -ne 0 -or ($state -join '').Trim() -ne 'device') { throw "Emulator unavailable: $Serial" }

$configFile = Join-Path $root 'app\google-services.json'
if (Test-Path -LiteralPath $configFile) {
    $config = Get-Content -LiteralPath $configFile -Raw | ConvertFrom-Json
    $clients = @($config.client | Where-Object { $_.client_info.android_client_info.package_name -eq $package })
    $project = [string]$config.project_info.project_id
    if ($project -match '^[a-z0-9-]{1,80}$') { Write-Host "Firebase project: $project" }
    Write-Host ("Matching Android clients: " + $clients.Count)
} else { Write-Warning 'app/google-services.json is missing.' }

$installed = (& $adbExe -s $Serial shell dumpsys package $package) -join [Environment]::NewLine
if ($LASTEXITCODE -ne 0) { throw 'Cannot query installed package.' }
foreach ($pattern in @('(?m)^\s*versionName=(\S+)', '(?m)^\s*versionCode=(\d+)')) {
    $match = [regex]::Match($installed, $pattern)
    if ($match.Success) { Write-Host $match.Value.Trim() }
}
$airplane = (& $adbExe -s $Serial shell settings get global airplane_mode_on) -join ''
Write-Host "Airplane mode: $($airplane.Trim()) (1=on)"
# Never output the raw logcat, messages or credentials. Match only exact diagnostic markers.
$log = @(& $adbExe -s $Serial logcat -d -s 'StackAuth:I' '*:S')
if ($LASTEXITCODE -ne 0) { throw 'ADB logcat failed.' }
$found = 0
foreach ($line in $log) {
    $match = [regex]::Match([string]$line, '\bauth_failure operation=(LOGIN|REGISTER|RESET|GOOGLE|EMAIL) code=(ERROR_[A-Z0-9_]{1,80})\b')
    if ($match.Success) { Write-Host $match.Value; $found++; continue }
    $match = [regex]::Match([string]$line, '\bauth_success operation=(LOGIN|REGISTER)\b|\bauth_request_accepted operation=RESET\b')
    if ($match.Success) { Write-Host $match.Value; $found++ }
}
if ($found -eq 0) {
    Write-Warning 'No sanitized diagnostics found. Install the updated Debug APK and reproduce the problem.'
} else {
    Write-Host 'Share only the diagnostic lines above; never send credentials or full logs.'
}
