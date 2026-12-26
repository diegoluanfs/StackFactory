[CmdletBinding()]
param([ValidatePattern('^emulator-[0-9]+$')][string]$Serial = 'emulator-5554', [switch]$ConfigOnly)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$package = 'com.diegoluan.stackfactory'
$configFile = Join-Path $root 'app\google-services.json'
$debugConfig = Join-Path $root 'app\src\debug\google-services.json'
if (Test-Path -LiteralPath $debugConfig) {
    Write-Warning 'Debug-specific Firebase config exists; inspecting it instead of the root config.'
    $configFile = $debugConfig
}
$certs = $null
if (Test-Path -LiteralPath $configFile) {
    $config = Get-Content -LiteralPath $configFile -Raw | ConvertFrom-Json
    $clients = @($config.client | Where-Object { $_.client_info.android_client_info.package_name -eq $package })
    $project = [string]$config.project_info.project_id
    if ($project -match '^[a-z0-9-]{1,80}$') { Write-Host "Firebase project: $project" }
    Write-Host ("Matching Android clients: " + $clients.Count)
    Write-Host ("Expected Firebase project: " + ($project -eq "stackfactory-67027"))
    if ($clients.Count -eq 1) {
        $webClients = @($clients[0].oauth_client | Where-Object { $_.client_type -eq 3 -and $_.client_id })
        $certs = @($clients[0].oauth_client | Where-Object { $_.client_type -eq 1 -and $_.android_info.package_name -eq $package } | ForEach-Object { ([string]$_.android_info.certificate_hash -replace "[^0-9a-fA-F]", "").ToLowerInvariant() })
        Write-Host ("Web OAuth clients: " + $webClients.Count)
        Write-Host ("Android OAuth certificates in JSON: " + $certs.Count)
    }
} else { Write-Warning 'app/google-services.json is missing.' }

# The APK signer is local public certificate data, not a private key.
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } elseif ($env:ANDROID_SDK_ROOT) { $env:ANDROID_SDK_ROOT } else { Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
$apk = Join-Path $root 'app\build\outputs\apk\debug\app-debug.apk'
$signer = Get-ChildItem (Join-Path $sdk 'build-tools') -Directory -ErrorAction SilentlyContinue |
    Sort-Object Name -Descending | ForEach-Object { Join-Path $_.FullName 'apksigner.bat' } |
    Where-Object { Test-Path -LiteralPath $_ } | Select-Object -First 1
if ($signer -and (Test-Path -LiteralPath $apk)) {
    # Windows PowerShell 5 treats even JVM warnings on stderr as errors under Stop.
    # Keep native exit status separate from stderr and preserve independent diagnostics.
    $previousPreference = $ErrorActionPreference
    $signerExit = -1
    try {
        $ErrorActionPreference = 'Continue'
        $certificate = @(& $signer verify --print-certs $apk 2>&1)
        $signerExit = $LASTEXITCODE
    } catch { Write-Warning 'Could not launch APK signer. Continuing independent diagnostics.' }
    finally { $ErrorActionPreference = $previousPreference }
    if ($signerExit -eq 0) {
        Write-Host 'Local APK signature verified.'
        $sha = [regex]::Match(($certificate -join [Environment]::NewLine), '(?mi)^\s*[^\r\n]*?certificate\s+SHA[- ]?1(?:\s+digest)?\s*:\s*([a-f0-9:]{40,59})\s*$')
        if ($sha.Success) {
            $sha1 = ($sha.Groups[1].Value -replace ':', '').ToLowerInvariant()
            Write-Host "Debug APK certificate SHA-1: $sha1"
            if ($null -ne $certs) { Write-Host ("SHA-1 present in JSON Android OAuth clients: " + ($certs -contains $sha1)) }
        }
        if (-not $sha.Success) { Write-Warning 'SHA-1 not found in signer output. Use gradlew :app:signingReport --console=plain and compare the Debug SHA-1 in Firebase.' }
        $sha256 = [regex]::Match(($certificate -join [Environment]::NewLine), '(?mi)^\s*[^\r\n]*?certificate\s+SHA[- ]?256(?:\s+digest)?\s*:\s*([a-f0-9:]{64,95})\s*$')
        if ($sha256.Success) { Write-Host ("Debug APK certificate SHA-256: " + $sha256.Groups[1].Value) }
    } else { Write-Warning 'Local APK signature could not be verified.' }
} else { Write-Warning 'Build the debug APK first to compare its signing certificate with Firebase.' }
Write-Host 'Local configuration checks do not establish live provider or API-key policy status.'
Write-Host 'For Google sign-in, a missing SHA-1 in JSON is a signal to review Firebase project settings and download the updated config; it does not by itself prove a login failure.'
if ($ConfigOnly) { return }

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
    $match = [regex]::Match([string]$line, '\bauth_success operation=(LOGIN|REGISTER|GOOGLE)\b|\bauth_request_(?:started|accepted) operation=RESET\b')
    if ($match.Success) { Write-Host $match.Value; $found++ }
}
if ($found -eq 0) {
    Write-Warning 'No sanitized diagnostics found. Install the updated Debug APK and reproduce the problem.'
} else {
    Write-Host 'Share only the diagnostic lines above; never send credentials or full logs.'
}
