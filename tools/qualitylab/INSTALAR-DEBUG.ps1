[CmdletBinding()]
param(
    [ValidatePattern('^emulator-[0-9]+$')][string]$Serial = 'emulator-5554'
)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$package = 'com.diegoluan.stackfactory'
$adbCommand = Get-Command adb -ErrorAction SilentlyContinue
if ($adbCommand) {
    $adbExe = $adbCommand.Source
} else {
    $sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } elseif ($env:ANDROID_SDK_ROOT) { $env:ANDROID_SDK_ROOT } else { Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
    $adbExe = Join-Path $sdk 'platform-tools\adb.exe'
}
if (-not (Test-Path $adbExe)) { throw 'ADB not found. Configure Android SDK platform-tools.' }

Push-Location $root
try {
    $state = (& $adbExe -s $Serial get-state)
    if ($LASTEXITCODE -ne 0 -or ($state -join '').Trim() -ne 'device') { throw "Emulator unavailable: $Serial" }
    $emulator = (& $adbExe -s $Serial shell getprop ro.kernel.qemu)
    if ($LASTEXITCODE -ne 0 -or ($emulator -join '').Trim() -ne '1') { throw 'This runner only supports an emulator.' }

    $gradleFile = Get-Content '.\app\build.gradle.kts' -Raw
    $versionMatch = [regex]::Match($gradleFile, '(?m)^\s*versionName\s*=\s*"([^"]+)"')
    $codeMatch = [regex]::Match($gradleFile, '(?m)^\s*versionCode\s*=\s*(\d+)')
    if (-not $versionMatch.Success -or -not $codeMatch.Success) { throw 'Cannot determine expected version from app/build.gradle.kts.' }
    $expectedName = $versionMatch.Groups[1].Value
    $expectedCode = $codeMatch.Groups[1].Value
    $commit = (& git rev-parse --short HEAD)
    if ($LASTEXITCODE -ne 0) { throw 'Cannot determine local Git revision.' }
    Write-Host "Building v$expectedName build $expectedCode DEBUG (Git $commit)"
    & .\gradlew.bat :app:assembleDebug --rerun-tasks --console=plain
    if ($LASTEXITCODE -ne 0) { throw 'Gradle failed. No APK was installed.' }
    $apk = Join-Path $root 'app\build\outputs\apk\debug\app-debug.apk'
    if (-not (Test-Path $apk -PathType Leaf)) { throw "APK not found: $apk" }
    $localHash = (Get-FileHash -LiteralPath $apk -Algorithm SHA256).Hash.ToLowerInvariant()
    Write-Host "APK SHA256: $localHash"

    & $adbExe -s $Serial install -r $apk
    if ($LASTEXITCODE -ne 0) { throw 'APK installation failed. No uninstall or data clearing was performed. Check the signing key or version downgrade.' }

    $installed = (& $adbExe -s $Serial shell dumpsys package $package) -join [Environment]::NewLine
    if ($LASTEXITCODE -ne 0) { throw 'Cannot query the installed package.' }
    $installedName = [regex]::Match($installed, '(?m)^\s*versionName=(\S+)')
    $installedCode = [regex]::Match($installed, '(?m)^\s*versionCode=(\d+)')
    if (-not $installedName.Success -or -not $installedCode.Success -or
        $installedName.Groups[1].Value -ne $expectedName -or $installedCode.Groups[1].Value -ne $expectedCode) {
        throw "Installed APK version mismatch: expected v$expectedName build $expectedCode."
    }
    if ($installed -notmatch '(?mi)(?:pkgFlags|flags)=\[[^\]]*\bDEBUGGABLE\b') { throw 'Installed package is not marked debuggable.' }

    # Compare the actual APK bytes when Android permits the shell to read base.apk.
    $paths = @(& $adbExe -s $Serial shell pm path $package)
    if ($LASTEXITCODE -ne 0) { throw 'Cannot determine the installed APK path.' }
    $bases = @($paths | Where-Object { $_.Trim() -match '^package:.+/base\.apk$' })
    if ($bases.Count -eq 1) {
        $remotePath = $bases[0].Trim().Substring(8)
        $remoteHashOutput = @(& $adbExe -s $Serial shell sha256sum $remotePath)
        $remoteExit = $LASTEXITCODE
        $hashMatch = [regex]::Match(($remoteHashOutput -join ' '), '^[0-9a-fA-F]{64}\b')
        if ($remoteExit -eq 0 -and $hashMatch.Success) {
            if ($hashMatch.Value.ToLowerInvariant() -ne $localHash) {
                throw 'Installed APK SHA256 differs from the newly built APK.'
            }
            Write-Host 'PASS installed APK SHA256 matches the local build.' -ForegroundColor Green
        } else {
            Write-Warning 'Android did not expose the installed APK hash; package version was verified.'
        }
    } else {
        Write-Warning 'Installed base APK path could not be uniquely identified; package version was verified.'
    }

    & $adbExe -s $Serial shell am force-stop $package
    if ($LASTEXITCODE -ne 0) { throw 'Could not stop the previous process.' }
    & $adbExe -s $Serial shell am start -W -n "$package/.MainActivity"
    if ($LASTEXITCODE -ne 0) { throw 'Could not launch the installed app.' }
    Write-Host "PASS installed v$expectedName build $expectedCode DEBUG on $Serial." -ForegroundColor Green
    Write-Host 'Verify the same version label in the login and main menu. Existing account and game data were preserved.'
} finally {
    Pop-Location
}
