[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)][string]$Serial,
    [switch]$AdMobTest,
    [switch]$Smoke,
    [switch]$AdsOnly
)

$ErrorActionPreference = 'Stop'
if ($AdsOnly -and ($Smoke -or -not $AdMobTest)) {
    throw 'Use -AdMobTest -AdsOnly, sem -Smoke.'
}
$root = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
if ($Serial -notmatch '^emulator-\d+$') {
    throw 'Use somente um AVD descartavel (ex.: emulator-5554), nunca um celular.'
}
$adb = $null
foreach ($sdk in @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT, (Join-Path $env:LOCALAPPDATA 'Android\Sdk'))) {
    if ($sdk) {
        $candidate = Join-Path $sdk 'platform-tools\adb.exe'
        if (Test-Path $candidate) { $adb = $candidate; break }
    }
}
if (-not $adb) { $adb = (Get-Command adb -ErrorAction Stop).Source }

function Invoke-Checked([string]$Exe, [string[]]$Arguments) {
    & $Exe @Arguments
    if ($LASTEXITCODE -ne 0) { throw "Comando falhou (exit $LASTEXITCODE): $Exe" }
}
if ((& $adb -s $Serial get-state).Trim() -ne 'device' -or
    (& $adb -s $Serial shell getprop ro.kernel.qemu).Trim() -ne '1') {
    throw "AVD $Serial nao esta pronto."
}

if ($AdsOnly) {
    Write-Host 'AdMob isolado: somente AVD descartavel sem conta Firebase. A carteira local pode conter a evidencia anterior; nenhum dado sera apagado.'
} else {
    Write-Host 'Use AVD limpo, sem conta Firebase ou carteira existente. Nenhum dado sera apagado.'
}
if ($AdMobTest) {
    Write-Host 'Modo integrado: SDK real e IDs oficiais demo; IDs de producao validados sem requisicao.'
    Write-Host 'Mantenha internet ativa. Feche somente o criativo de teste depois do premio, se necessario.'
} else {
    Write-Host 'Modo offline: desligue Wi-Fi, dados e outras redes do AVD antes de executar.'
}

Push-Location $root
try {
    Write-Host 'Regressao da estrategia de toques (frames omitidos, precisao e limites).'
    Invoke-Checked (Join-Path $root 'gradlew.bat') @(':app:testDebugUnitTest', '--tests', 'com.diegoluan.stackfactory.game.MilestoneTapPolicyTest')
    Invoke-Checked (Join-Path $root 'gradlew.bat') @(':app:assembleDebug', ':app:assembleDebugAndroidTest')
    $apk = Join-Path $root 'app\build\outputs\apk\debug\app-debug.apk'
    $testApk = Join-Path $root 'app\build\outputs\apk\androidTest\debug\app-debug-androidTest.apk'
    if (-not (Test-Path $apk) -or -not (Test-Path $testApk)) { throw 'APKs de teste nao encontrados.' }
    Invoke-Checked $adb @('-s', $Serial, 'install', '-r', '-g', $apk)
    Invoke-Checked $adb @('-s', $Serial, 'install', '-r', '-g', $testApk)

    $reports = Join-Path $root ('.qualitylab\milestones-' + (Get-Date -Format 'yyyyMMdd-HHmmss'))
    New-Item -ItemType Directory -Path $reports -Force | Out-Null
    $log = Join-Path $reports 'instrumentation.txt'
    $ads = $AdMobTest.IsPresent.ToString().ToLowerInvariant()
    $method = if ($Smoke) { 'opensBoard' } elseif ($AdsOnly) { 'rewardedAdOnly' } else { 'playFortySeventyFiveAndOneHundred' }
    $testClass = 'com.diegoluan.stackfactory.MilestoneRewardE2eTest#' + $method
    if ($Smoke) { Write-Host 'Smoke: abre o tabuleiro e verifica saldo zero, sem jogar.' }
    if ($AdsOnly) { Write-Host 'AdMob: valida o carregamento antes de jogar; depois perde vidas normalmente e verifica o revive sem alterar o saldo.' }
    $runnerArgs = @(
        '-s', $Serial, 'shell', 'am', 'instrument', '-w', '-r',
        '-e', 'class', $testClass,
        '-e', 'milestoneLab', 'true',
        '-e', 'adMobTestMode', $ads,
        'com.diegoluan.stackfactory.test/androidx.test.runner.AndroidJUnitRunner'
    )
    & $adb @runnerArgs 2>&1 | Tee-Object -FilePath $log
    $adbExit = $LASTEXITCODE
    $raw = Get-Content -Raw $log
    $required = @('SF_MILESTONE PLAY_CLICKED', 'SF_MILESTONE BOARD_COMPOSED', 'SF_MILESTONE BOARD_READY score=0')
    if ($Smoke) {
        $required += @('CHECK replay=false score=0 tier=NONE balanceUnits=0 ledgerEntries=0',
            'SF_MILESTONE SMOKE_PASS score=0 balanceUnits=0 ledgerEntries=0')
    } elseif ($AdsOnly) {
        $required += @('AD_ONLY_START', 'AD_REWARDED_LOADED sdkInitialized=true publisherIdDisabled=true', 'AD_GAME_OVER',
            'TEST_AD_SHOWN', 'TEST_AD_EARNED', 'REVIVE_OK', 'demoImpressions=1 earnedCallbacks=1 walletUnchanged=true', 'ADS_ONLY_PASS')
    } else {
        $required += @(
            'CHECK replay=false score=39 tier=NONE balanceUnits=0 ledgerEntries=0',
            'CHECK replay=false score=40 tier=BRONZE balanceUnits=10 ledgerEntries=1',
            'CHECK replay=false score=74 tier=BRONZE balanceUnits=10 ledgerEntries=1',
            'CHECK replay=false score=75 tier=SILVER balanceUnits=20 ledgerEntries=2',
            'CHECK replay=false score=99 tier=SILVER balanceUnits=20 ledgerEntries=2',
            'CHECK replay=false score=100 tier=GOLD balanceUnits=30 ledgerEntries=3',
            'CHECK replay=true score=40 tier=GOLD balanceUnits=30 ledgerEntries=3',
            'CHECK replay=true score=75 tier=GOLD balanceUnits=30 ledgerEntries=3',
            'CHECK replay=true score=100 tier=GOLD balanceUnits=30 ledgerEntries=3',
            'SF_MILESTONE ECONOMY_PASS',
            'SF_MILESTONE PASS'
        )
        if ($AdMobTest) {
            $required += @('AD_REWARDED_LOADED sdkInitialized=true publisherIdDisabled=true', 'TEST_AD_SHOWN', 'TEST_AD_EARNED',
                'REVIVE_OK', 'demoImpressions=1 earnedCallbacks=1 walletUnchanged=true')
        }
    }
    $missing = @($required | Where-Object { -not $raw.Contains($_) })
    if ($adbExit -ne 0 -or $raw -notmatch 'OK \(1 test\)' -or
        $raw -match 'FAILURES!!!|INSTRUMENTATION_FAILED|Process crashed' -or $missing.Count -gt 0) {
        throw "Homologacao FALHOU ou incompleta. Eventos ausentes: $($missing -join '; '). Evidencia: $log"
    }
    if ($Smoke) {
        Write-Host "SMOKE APROVADO (somente abertura; rode o teste completo a seguir). Evidencia: $log" -ForegroundColor Green
    } elseif ($AdsOnly) {
        Write-Host "ADMOB ISOLADO APROVADO (demo; sem receita de producao). Evidencia: $log" -ForegroundColor Green
    } else {
        Write-Host "HOMOLOGACAO APROVADA. Evidencia: $log" -ForegroundColor Green
    }
} finally { Pop-Location }

