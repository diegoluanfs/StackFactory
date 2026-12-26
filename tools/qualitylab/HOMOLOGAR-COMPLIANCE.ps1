[CmdletBinding()]
param(
    [switch]$DeviceTests,
    [switch]$SelectedDeviceTestsOnly,
    [int]$HighestUsedVersionCode = -1,
    [switch]$DedicatedOfflineEmulator,
    [ValidatePattern('^emulator-[0-9]+$')][string]$Serial = 'emulator-5554'
)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$previousSerial = $env:ANDROID_SERIAL
$reportDir = $null
$steps = New-Object System.Collections.ArrayList
$exitCode = 1
$head = ''
$branch = ''
$failure = $null
$buildHashesHash = $null
$firebaseConfigHash = $null

function Run-Step {
    param([string]$Name, [string]$Executable, [string[]]$Arguments)
    $log = Join-Path $reportDir ($Name + '.log')
    Write-Host "=== $Name ===" -ForegroundColor Cyan
    $previousPreference = $ErrorActionPreference
    $code = 1
    $started = [DateTime]::UtcNow
    try {
        $ErrorActionPreference = 'Continue'
        & $Executable @Arguments 2>&1 | Tee-Object -FilePath $log | Out-Host
        $code = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $previousPreference
        [void]$steps.Add([ordered]@{
            name = $Name; exit_code = $code
            seconds = [Math]::Round(([DateTime]::UtcNow - $started).TotalSeconds, 2)
            log = [IO.Path]::GetFileName($log)
        })
    }
    if ($code -ne 0) { throw "Step failed: $Name (exit $code)" }
}

function Get-AdbValue {
    param([string[]]$Arguments)
    $output = @(& adb @Arguments)
    if ($LASTEXITCODE -ne 0) { throw 'ADB command failed.' }
    return ($output -join " ").Trim()
}

function Assert-OfflineEmulator {
    if (-not $DedicatedOfflineEmulator) { throw 'Use a disposable emulator without personal accounts. Explicit -DedicatedOfflineEmulator is required.' }
    $devices = @(& adb devices)
    if ($LASTEXITCODE -ne 0) { throw 'adb devices failed.' }
    $listed = @($devices | Where-Object { $_.Trim() -and $_.Trim() -ne 'List of devices attached' })
    if ($listed.Count -ne 1 -or $listed[0] -notmatch ('^' + [regex]::Escape($Serial) + '\s+device\s*$')) {
        throw "ADB: $Serial is not the only ready device. Check adb devices -l; reconnect only the disposable emulator."
    }
    if ((Get-AdbValue @('-s',$Serial,'shell','getprop','ro.kernel.qemu')) -ne '1') { throw 'Physical devices are not allowed for this runner.' }
    if ((Get-AdbValue @('-s',$Serial,'shell','getprop','sys.boot_completed')) -ne '1') { throw 'Wait for emulator boot and unlock.' }
    if ((Get-AdbValue @('-s',$Serial,'shell','settings','get','global','airplane_mode_on')) -ne '1') {
        throw 'Enable airplane mode manually in the dedicated emulator.'
    }
    if ((Get-AdbValue @('-s',$Serial,'shell','settings','get','global','wifi_on')) -ne '0') {
        throw 'Turn Wi-Fi off manually in the dedicated emulator.'
    }
}

Push-Location $root
try {
    if ($SelectedDeviceTestsOnly -and -not $DeviceTests) { throw '-SelectedDeviceTestsOnly requires -DeviceTests.' }
    if (-not (Test-Path '.\gradlew.bat')) { throw 'StackFactory Gradle wrapper not found.' }
    if ($HighestUsedVersionCode -ge 16) { throw 'Play Console already used code 16 or higher. Increment versionCode before generating the AAB.' }
    if ($HighestUsedVersionCode -lt 0) { Write-Warning 'Confirm highest used Play versionCode is below 16 before upload.' }
    if (-not (Test-Path '.\app\google-services.json')) {
        throw 'app/google-services.json is required locally to validate Analytics. Do not commit credentials/configuration.'
    }
    $firebaseConfigHash = (Get-FileHash '.\app\google-services.json' -Algorithm SHA256).Hash
    $firebase = Get-Content '.\app\google-services.json' -Raw | ConvertFrom-Json
    $firebaseClient = @($firebase.client | Where-Object {
        $_.client_info.android_client_info.package_name -eq 'com.diegoluan.stackfactory' -and
        $_.client_info.mobilesdk_app_id
    })
    if ($firebase.project_info.project_id -ne 'stackfactory-67027' -or $firebaseClient.Count -ne 1) {
        throw 'Firebase project or Android app ID does not match StackFactory.'
    }
    $oauthWeb = @($firebaseClient[0].oauth_client | Where-Object { $_.client_type -eq 3 -and $_.client_id })
    if ($oauthWeb.Count -lt 1) { throw 'Firebase Web OAuth client missing; Google sign-in cannot work.' }
    $head = (& git rev-parse HEAD).Trim()
    if ($LASTEXITCODE -ne 0 -or $head -notmatch '^[0-9a-f]{40}$') { throw 'Cannot determine Git commit.' }
    $branch = (& git branch --show-current).Trim()
    if ($LASTEXITCODE -ne 0 -or $branch -ne 'release/1.9.6-advertising-id') { throw 'Switch to release/1.9.6-advertising-id first.' }
    $dirty = @(& git status --porcelain)
    if ($LASTEXITCODE -ne 0 -or $dirty.Count -gt 0) { throw 'Working tree must be clean. Commit or review local changes; this script never resets files.' }

    $folder = 'compliance-' + [DateTime]::UtcNow.ToString('yyyyMMdd-HHmmss') + '-' + $head.Substring(0,7) + '-' + [Guid]::NewGuid().ToString('N').Substring(0,6)
    $reportDir = Join-Path $root (Join-Path '.qualitylab' $folder)
    New-Item -ItemType Directory -Path $reportDir -ErrorAction Stop | Out-Null
    if ($DeviceTests) {
        Get-Command adb -ErrorAction Stop | Out-Null
        Assert-OfflineEmulator
        $env:ANDROID_SERIAL = $Serial
    }
    $wrapper = Join-Path $root 'gradlew.bat'
    if (-not $SelectedDeviceTestsOnly) {
        Run-Step '01-source-diff' 'git' @('diff','--check','68c91e5...HEAD')
        Run-Step '02-static-policy' 'py' @('-3.12',(Join-Path $PSScriptRoot 'compliance_audit.py'),'--root',$root)
        Run-Step '03-policy-audit-tests' 'py' @('-3.12','-m','unittest','discover','-s',$PSScriptRoot,'-p','test_compliance_audit.py','-v')
        Run-Step '03b-signed-artifact-validator-tests' 'py' @('-3.12','-m','unittest','discover','-s',$PSScriptRoot,'-p','test_verify_release_aab.py','-v')
        Run-Step '04-debug-unit' $wrapper @(':app:testDebugUnitTest','--rerun-tasks','--console=plain')
        Run-Step '05-release-unit' $wrapper @(':app:testReleaseUnitTest','--rerun-tasks','--console=plain')
        Run-Step '06-lint' $wrapper @(':app:lintDebug',':app:lintRelease','--console=plain')
        Run-Step '07-build' $wrapper @(':app:assembleRelease',':app:assembleDebugAndroidTest','--console=plain')
        $manifestPaths = @(
            'app\build\intermediates\packaged_manifests\release',
            'app\build\intermediates\merged_manifests\release',
            'app\build\intermediates\merged_manifest\release'
        )
        $merged = $null
        foreach ($path in $manifestPaths) {
            if (Test-Path $path) {
                $merged = Get-ChildItem $path -Filter AndroidManifest.xml -File -Recurse |
                    Sort-Object LastWriteTimeUtc -Descending | Select-Object -First 1
                if ($merged) { break }
            }
        }
        if (-not $merged) { throw 'Merged release manifest not found after assembleRelease.' }
        $debugManifestPaths = @(
            'app\build\intermediates\packaged_manifests\debug',
            'app\build\intermediates\merged_manifests\debug',
            'app\build\intermediates\merged_manifest\debug'
        )
        $mergedDebug = $null
        foreach ($path in $debugManifestPaths) {
            if (Test-Path $path) {
                $mergedDebug = Get-ChildItem $path -Filter AndroidManifest.xml -File -Recurse |
                    Sort-Object LastWriteTimeUtc -Descending | Select-Object -First 1
                if ($mergedDebug) { break }
            }
        }
        if (-not $mergedDebug) { throw 'Merged debug manifest not found after assembleDebugAndroidTest.' }
        Run-Step '07b-merged-release-policy' 'py' @('-3.12',(Join-Path $PSScriptRoot 'compliance_audit.py'),'--root',$root,'--merged-release-manifest',$merged.FullName,'--merged-debug-manifest',$mergedDebug.FullName)
        Run-Step '08-dependencies' $wrapper @(':app:dependencies','--configuration','releaseRuntimeClasspath','--console=plain')

        # Store only hashes of local build reports, not signing materials or credentials.
        $artifacts = @()
        foreach ($dir in @('app\build\outputs\apk','app\build\outputs\mapping\release','app\build\test-results','app\build\reports\lint-results-release.xml')) {
            if (Test-Path $dir) {
                $artifacts += @(Get-ChildItem $dir -File -Recurse | Where-Object {
                    $_.Extension -in @('.apk','.xml') -or $_.Name -eq 'mapping.txt'
                } | ForEach-Object {
                    [ordered]@{ path = $_.FullName.Substring($root.Length+1); sha256 = (Get-FileHash $_.FullName -Algorithm SHA256).Hash }
                })
            }
        }
        $artifacts | ConvertTo-Json -Depth 5 | Set-Content (Join-Path $reportDir 'build-hashes.json') -Encoding UTF8
        $buildHashesHash = (Get-FileHash (Join-Path $reportDir 'build-hashes.json') -Algorithm SHA256).Hash
    }

    if ($DeviceTests) {
        Assert-OfflineEmulator
        $prefix = 'com.diegoluan.stackfactory.'
        Run-Step '09-device-preflight' $wrapper @(':app:connectedDebugAndroidTest','--rerun-tasks','--console=plain',('-Pandroid.testInstrumentationRunnerArguments.class=' + $prefix + 'ComplianceDevicePreflightTest'))
        Assert-OfflineEmulator
        $classes = @('auth.AccountUiTest','account.PrivacyCenterTest','lumis.CoreResilienceAndroidTest','lumis.WalletUiTest','StabilityLaunchTest','avatar.AvatarCollectionsEconomyTest','avatar.AvatarEconomyTest','avatar.AvatarStudioUiTest','game.DedicatedSurfaceTest','game.DedicatedRasterTest','game.GameTechniqueUiTest','game.GameExitUiTest','AppVersionUiTest') | ForEach-Object { $prefix + $_ }
        Run-Step '10-device-regression' $wrapper @(':app:connectedDebugAndroidTest','--rerun-tasks','--console=plain',('-Pandroid.testInstrumentationRunnerArguments.class=' + ($classes -join ',')))
    }
    $finalHead = (& git rev-parse HEAD).Trim()
    if ($LASTEXITCODE -ne 0 -or $finalHead -ne $head) { throw 'Git HEAD changed during validation.' }
    $dirty = @(& git status --porcelain)
    if ($LASTEXITCODE -ne 0 -or $dirty.Count -gt 0) { throw 'Working tree changed during validation.' }
    if ((Get-FileHash '.\app\google-services.json' -Algorithm SHA256).Hash -ne $firebaseConfigHash) {
        throw 'Firebase configuration changed during validation.'
    }
    $exitCode = 0
} catch {
    $failure = $_.Exception.Message
    Write-Host $failure -ForegroundColor Red
} finally {
    if ($reportDir) {
        $summary = [ordered]@{
            schema = 1
            commit = $head
            branch = $branch
            completed_utc = [DateTime]::UtcNow.ToString('o')
            automated_checks = if ($exitCode -ne 0) { 'FAILED' } elseif ($SelectedDeviceTestsOnly) { 'SELECTED_DEVICE_PASSED' } elseif ($DeviceTests) { 'LOCAL_AND_SELECTED_DEVICE_PASSED' } else { 'LOCAL_ONLY_PASSED' }
            device_tests_requested = [bool]$DeviceTests
            selected_device_only = [bool]$SelectedDeviceTestsOnly
            build_hashes_sha256 = $buildHashesHash
            firebase_config_sha256 = $firebaseConfigHash
            release_status = if ($exitCode -ne 0) { 'LOCAL_VALIDATION_FAILED' } elseif ($SelectedDeviceTestsOnly) { 'DEVICE_ONLY_NOT_RELEASE_VALIDATION' } else { 'CANDIDATE_REQUIRES_LIVE_AUTH_ADMOB_ANALYTICS_AND_PLAY_VERIFICATION' }
            failure = $failure
            steps = @($steps.ToArray())
        }
        $summary | ConvertTo-Json -Depth 6 | Set-Content (Join-Path $reportDir 'summary.json') -Encoding UTF8
        Write-Host "Report: $(Join-Path $reportDir 'summary.json')"
        Write-Host 'No AAB generated or uploaded. Confirm live Firebase Auth, AdMob/DebugView, signing and Play Console before production.' -ForegroundColor Yellow
    }
    $env:ANDROID_SERIAL = $previousSerial
    Pop-Location
}
exit $exitCode
