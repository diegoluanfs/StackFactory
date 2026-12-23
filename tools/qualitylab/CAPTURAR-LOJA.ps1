[CmdletBinding()]
param(
    [ValidatePattern('^emulator-[0-9]+$')][string]$Serial = 'emulator-5554'
)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$package = 'com.diegoluan.stackfactory'
$adbCommand = Get-Command adb -ErrorAction SilentlyContinue
$adbExe = if ($adbCommand) { $adbCommand.Source } else {
    $sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } elseif ($env:ANDROID_SDK_ROOT) { $env:ANDROID_SDK_ROOT } else { Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
    Join-Path $sdk 'platform-tools\adb.exe'
}
if (-not (Test-Path $adbExe -PathType Leaf)) { throw 'ADB not found. Configure Android SDK platform-tools.' }
function Invoke-AdbText {
    param([string[]]$Arguments)
    $result = (& $adbExe -s $Serial @Arguments) -join "`n"
    if ($LASTEXITCODE -ne 0) { throw "ADB failed: $($Arguments -join ' ')" }
    return $result
}
function Save-Png {
    param([string]$Destination)
    # PowerShell 5.1 text redirection corrupts binary data. Copy the native stream.
    $info = New-Object System.Diagnostics.ProcessStartInfo
    $info.FileName = $adbExe
    $info.Arguments = "-s $Serial exec-out screencap -p"
    $info.UseShellExecute = $false
    $info.RedirectStandardOutput = $true
    $process = New-Object System.Diagnostics.Process
    $process.StartInfo = $info
    $partial = "$Destination.partial"
    try {
        if (-not $process.Start()) { throw 'Could not start screencap.' }
        $stream = [IO.File]::Open($partial, [IO.FileMode]::CreateNew)
        try { $process.StandardOutput.BaseStream.CopyTo($stream) } finally { $stream.Dispose() }
        $process.WaitForExit()
        if ($process.ExitCode -ne 0) { throw "screencap failed ($($process.ExitCode))." }
        $image = [System.Drawing.Image]::FromFile($partial)
        try {
            if ($image.RawFormat.Guid -ne [System.Drawing.Imaging.ImageFormat]::Png.Guid) { throw 'Not a PNG image.' }
            if ($image.Width -lt 320 -or $image.Height -le $image.Width -or $image.Height -gt 3840 -or $image.Height -gt 2.5 * $image.Width) {
                throw "Unsupported portrait capture size: $($image.Width)x$($image.Height)."
            }
            $width = $image.Width
            $height = $image.Height
        } finally { $image.Dispose() }
        Move-Item -LiteralPath $partial -Destination $Destination
        return @{ width = $width; height = $height; portrait9x16 = (16 * $width -eq 9 * $height); sha256 = (Get-FileHash -LiteralPath $Destination -Algorithm SHA256).Hash.ToLowerInvariant() }
    } finally {
        if (Test-Path -LiteralPath $partial) { Remove-Item -LiteralPath $partial }
        $process.Dispose()
    }
}

Add-Type -AssemblyName System.Drawing
if ((Invoke-AdbText @('get-state')).Trim() -ne 'device') { throw "Emulator unavailable: $Serial" }
if ((Invoke-AdbText @('shell','getprop','ro.kernel.qemu')).Trim() -ne '1') { throw 'Use a dedicated emulator, not a personal device.' }
$source = Get-Content (Join-Path $root 'app\build.gradle.kts') -Raw
$expectedName = [regex]::Match($source,'(?m)^\s*versionName\s*=\s*"([^"]+)"').Groups[1].Value
$expectedCode = [regex]::Match($source,'(?m)^\s*versionCode\s*=\s*(\d+)').Groups[1].Value
if (-not $expectedName -or -not $expectedCode) { throw 'Cannot read source version.' }
$installed = Invoke-AdbText @('shell','dumpsys','package',$package)
$name = [regex]::Match($installed,'(?m)^\s*versionName=(\S+)').Groups[1].Value
$code = [regex]::Match($installed,'(?m)^\s*versionCode=(\d+)').Groups[1].Value
if ($name -ne $expectedName -or $code -ne $expectedCode) { throw "Expected $expectedName ($expectedCode); found $name ($code)." }
$isDebug = $installed -match '(?mi)(?:pkgFlags|flags)=\[[^\]]*\bDEBUGGABLE\b'
if ($isDebug) { Write-Warning 'Debug captures are internal review evidence, not store-ready release assets.' }
$commit = (& git -C $root rev-parse HEAD)
if ($LASTEXITCODE -ne 0) { throw 'Cannot determine Git revision.' }
$dirty = (& git -C $root status --porcelain)
if ($LASTEXITCODE -ne 0 -or $dirty) { throw 'Use a clean working tree.' }
$confirmation = Read-Host 'Use ONLY a test account and make sure no personal data or notification appears. Type CAPTURE to continue'
if ($confirmation -cne 'CAPTURE') { throw 'Capture cancelled.' }
$output = Join-Path $root ('.qualitylab\store-' + (Get-Date -Format 'yyyyMMdd-HHmmss') + '-' + $commit.Substring(0,7))
New-Item -ItemType Directory -Path $output | Out-Null
$shots = @(
    @{ file='01-login.png'; screen='Login without credentials'; reviewOnly=$true },
    @{ file='02-menu.png'; screen='Main menu with account details closed'; reviewOnly=$false },
    @{ file='03-gameplay.png'; screen='Active gameplay (no pause, ads or system dialog)'; reviewOnly=$false },
    @{ file='04-skills.png'; screen='Actual skill selection'; reviewOnly=$false },
    @{ file='05-results.png'; screen='Actual result screen'; reviewOnly=$false },
    @{ file='06-technique.png'; screen='Stacking technique guide'; reviewOnly=$false },
    @{ file='07-avatar.png'; screen='Avatar catalog / operator studio'; reviewOnly=$true },
    @{ file='08-rewards.png'; screen='Daily mission / reward surface'; reviewOnly=$true }
)
$records = @()
foreach ($shot in $shots) {
    $answer = Read-Host "Navigate to $($shot.screen). Type OK to capture, or SKIP"
    if ($answer -ceq 'SKIP') { continue }
    if ($answer -cne 'OK') { throw 'Capture stopped. No upload performed.' }
    $foreground = Invoke-AdbText @('shell','dumpsys','activity','activities')
    $resumed = @($foreground -split "`n" | Where-Object { $_ -match '(topResumedActivity|mResumedActivity|ResumedActivity)' })
    if (-not ($resumed -match [regex]::Escape("$package/"))) {
        throw 'StackFactory is not the resumed activity. No screenshot taken.'
    }
    $destination = Join-Path $output $shot.file
    $entry = Save-Png $destination
    $entry.file = $shot.file
    $entry.screen = $shot.screen
    $entry.reviewOnly = [bool]($shot.reviewOnly -or $isDebug -or -not $entry.portrait9x16)
    if (-not $entry.portrait9x16) { Write-Warning "Use a 9:16 emulator for store assets; this capture is for review." }
    $records += $entry
    # Save each step so partially completed capture is still traceable.
    [ordered]@{
        package = $package; versionName = $name; versionCode = [int]$code
        debuggable = [bool]$isDebug; sourceCommit = $commit; serial = $Serial
        capturedAtUtc = [DateTime]::UtcNow.ToString('o'); visualReviewRequired = $true
        screenshots = $records
    } | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath (Join-Path $output 'manifest.json') -Encoding UTF8
    Write-Host "Saved $($shot.file) ($($entry.width)x$($entry.height))"
}
Write-Host "Captures: $output"
Write-Host 'Review every actual screenshot before uploading. No listing changed and no AAB generated.'
