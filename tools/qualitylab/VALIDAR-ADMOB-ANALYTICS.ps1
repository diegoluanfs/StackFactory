[CmdletBinding()]
param(
    [ValidatePattern('^emulator-[0-9]+$')][string]$Serial = 'emulator-5554',
    [Parameter(Mandatory=$true)][switch]$DedicatedTestEmulator
)
$ErrorActionPreference = 'Stop'
if (-not $DedicatedTestEmulator) { throw 'Use somente um AVD descartavel e sem contas pessoais.' }
$root = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
Push-Location $root
$debugPropertySet = $false
try {
    Get-Command adb -ErrorAction Stop | Out-Null
    $online = @(& adb devices | Where-Object { $_ -match '^\S+\s+device\s*$' })
    if ($online.Count -ne 1 -or $online[0] -notmatch ('^' + [regex]::Escape($Serial) + '\s+device\s*$')) {
        throw "Conecte somente o emulador $Serial."
    }
    if ((& adb -s $Serial shell getprop ro.kernel.qemu).Trim() -ne '1') { throw 'Emulador necessario.' }
    if ((& adb -s $Serial shell settings get global airplane_mode_on).Trim() -eq '1') {
        throw 'Desative modo aviao e confirme acesso a internet manualmente.'
    }
    if (-not (Test-Path 'app\google-services.json')) { throw 'google-services.json do StackFactory necessario.' }
    $firebase = Get-Content 'app\google-services.json' -Raw | ConvertFrom-Json
    $matches = @($firebase.client | Where-Object {
        $_.client_info.android_client_info.package_name -eq 'com.diegoluan.stackfactory' -and $_.client_info.mobilesdk_app_id
    })
    if (-not $firebase.project_info.project_id -or $matches.Count -ne 1) { throw 'Firebase Android app/package incorreto.' }
    & .\gradlew.bat :app:testDebugUnitTest :app:assembleDebug --console=plain
    if ($LASTEXITCODE -ne 0) { throw 'Falha de build/teste Debug.' }
    & adb -s $Serial install -r 'app\build\outputs\apk\debug\app-debug.apk'
    if ($LASTEXITCODE -ne 0) { throw 'Instalacao falhou; nao sera feita desinstalacao automatica.' }
    & adb -s $Serial shell am force-stop com.diegoluan.stackfactory
    if ($LASTEXITCODE -ne 0) { throw 'Falha ao finalizar sessao anterior.' }
    & adb -s $Serial shell setprop debug.firebase.analytics.app com.diegoluan.stackfactory
    if ($LASTEXITCODE -ne 0) { throw 'Falha ao habilitar DebugView.' }
    $debugPropertySet = $true
    & adb -s $Serial shell logcat -c
    if ($LASTEXITCODE -ne 0) { throw 'Falha ao limpar logs do AVD dedicado.' }
    & adb -s $Serial shell am start -n com.diegoluan.stackfactory/.MainActivity --ez sf_test_ads true --ez sf_test_firebase true --ez sf_test_telemetry false
    if ($LASTEXITCODE -ne 0) { throw 'Falha ao iniciar modo de integracao.' }
    Write-Host ''
    Write-Host '1. Informe uma data de nascimento adulta de TESTE na tela neutra; nao use dados pessoais.'
    Write-Host '2. Entre com uma conta Firebase de teste autorizada (e-mail/senha ou Google); aceite Estatisticas no dialogo inicial ou em Minha conta.'
    Write-Host '3. Confirme sf_session_open no Firebase Console > Analytics > DebugView.'
    Write-Host '4. Jogue e encerre 3 partidas; verifique banner, intersticial e rewarded quando disponiveis.'
    Write-Host '5. Confirme sf_game_started, sf_game_finished e sf_ad_status no DebugView.'
    Write-Host '6. Desative Estatisticas e confirme que novas partidas nao enviam eventos; mantenha os anuncios DEMO.'
    Write-Host 'Nao clique em anuncios comerciais. Este APK utiliza somente unidades oficiais de demonstracao.'
    [void](Read-Host 'Pressione ENTER depois de concluir o teste')
    $stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
    $folder = Join-Path $root ".qualitylab\integration-$stamp"
    New-Item -ItemType Directory -Path $folder | Out-Null
    $log = @(& adb -s $Serial logcat -d -s 'StackFactoryAds:V' 'StackTelemetry:V')
    if ($LASTEXITCODE -ne 0) { throw 'Falha ao obter evidencias.' }
    $log | Set-Content (Join-Path $folder 'integration.log') -Encoding UTF8
    $summary = [ordered]@{
        commit = (& git rev-parse HEAD).Trim()
        demo_banner_loaded = [bool]($log -match 'banner \| loaded')
        demo_interstitial_loaded = [bool]($log -match 'interstitial \| loaded')
        demo_rewarded_loaded = [bool]($log -match 'rewarded \| loaded')
        analytics_enable_requested = [bool]($log -match 'analytics_collection_enabled=true')
        game_started_logged = [bool]($log -match 'analytics_event=sf_game_started')
        game_finished_logged = [bool]($log -match 'analytics_event=sf_game_finished')
        analytics_disable_requested = [bool]($log -match 'analytics_collection_enabled=false')
        cloud_debugview_delivery = 'VERIFY_IN_FIREBASE_CONSOLE_MANUALLY'
        real_ad_fill = 'VERIFY_IN_ADMOB_CONSOLE_AND_AUTHORIZED_TEST_TRACK'
    }
    $summary | ConvertTo-Json | Tee-Object (Join-Path $folder 'summary.json') | Write-Host
    Write-Host "Evidencias: $folder"
    if (-not ($summary.demo_banner_loaded -and $summary.demo_interstitial_loaded -and $summary.demo_rewarded_loaded -and
        $summary.analytics_enable_requested -and $summary.game_started_logged -and $summary.game_finished_logged)) {
        Write-Warning 'Teste incompleto. Verifique rede, opt-in, SDK e logs. Nao equivale a aprovacao comercial.'
    }
} finally {
    if ($debugPropertySet) {
        & adb -s $Serial shell am force-stop com.diegoluan.stackfactory
        & adb -s $Serial shell setprop debug.firebase.analytics.app .none.
    }
    Pop-Location
}
