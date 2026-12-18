param(
    [Parameter(Mandatory=$true)][string]$Serial,
    [Parameter(Mandatory=$true)][switch]$DedicatedTestEmulator,
    [switch]$DemoAds
)
$ErrorActionPreference = 'Stop'
if (-not $DedicatedTestEmulator -or $Serial -notmatch '^emulator-\d+$') {
    throw 'Use somente um emulador dedicado, sem conta ou dados pessoais.'
}
$root = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
Push-Location $root
try {
    if (-not (Get-Command adb -ErrorAction SilentlyContinue)) {
        throw 'ADB ausente do PATH. Configure o Android SDK platform-tools.'
    }
    $state = (& adb -s $Serial get-state)
    if ($LASTEXITCODE -ne 0 -or $state -ne 'device') { throw "Emulador indisponivel: $Serial" }
    if ((& adb -s $Serial shell getprop sys.boot_completed).Trim() -ne '1') {
        throw 'Aguarde o boot completo do emulador.'
    }
    $avd = (& adb -s $Serial shell getprop ro.kernel.qemu).Trim()
    if ($avd -ne '1') { throw 'Dispositivo nao identificado como emulador.' }
    Write-Host 'Use um AVD descartavel, sem conta pessoal nem dados de jogadores. Utilize apenas uma conta Firebase dedicada de teste para autenticar no jogo.'
    if ($DemoAds) {
        Write-Host 'AdMob DEMO: requer internet. Nenhum anuncio comercial sera solicitado pelo jogo.'
    } else {
        Write-Host 'Modo local: anuncios desativados; telemetria de teste e compras simuladas.'
    }
    & .\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
    if ($LASTEXITCODE -ne 0) { throw 'Falha de build/testes Debug.' }
    $apk = Join-Path $root 'app\build\outputs\apk\debug\app-debug.apk'
    if (-not (Test-Path $apk)) { throw "APK nao encontrado: $apk" }
    & adb -s $Serial install -r $apk
    if ($LASTEXITCODE -ne 0) { throw 'Falha de instalacao. Nenhum app sera desinstalado automaticamente.' }
    & adb -s $Serial shell am force-stop com.diegoluan.stackfactory
    if ($LASTEXITCODE -ne 0) { throw 'Falha ao parar a sessao anterior.' }
    $adsFlag = if ($DemoAds) { 'true' } else { 'false' }
    & adb -s $Serial shell am start -n com.diegoluan.stackfactory/.MainActivity --ez sf_test_ads $adsFlag --ez sf_test_telemetry true
    if ($LASTEXITCODE -ne 0) { throw 'Falha ao abrir o app.' }
    Write-Host 'Entre com uma conta de teste antes de jogar. O launcher nao oferece acesso offline sem autenticacao.'
    Write-Host 'Abra o Laboratorio de compras no menu principal ou via adb:'
    Write-Host "adb -s $Serial shell am start -n com.diegoluan.stackfactory/com.diegoluan.stackfactory.integration.PurchaseLabActivity"
    Write-Host "adb -s $Serial logcat -d -s StackFactoryAds StackTelemetryTest"
    Write-Host 'Para voltar ao modo normal (login obrigatorio), force-stop e abra sem os extras.'
} finally { Pop-Location }
