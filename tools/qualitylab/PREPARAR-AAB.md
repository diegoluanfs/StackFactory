# StackFactory 1.9.6 / build 16 — geração manual do AAB

Este procedimento mantém o código na branch release/1.9.6-advertising-id. Não cria chaves, não assina automaticamente, não faz upload, e não publica em nenhuma trilha. Não pressupõe que a conta Play Console esteja ativa. Confirme a conta correta e o maior código usado em todas as trilhas/rascunhos. Se 16 já tiver sido usado, ajuste versionName/versionCode em um patch revisado antes de gerar outro AAB.

## 1. Preparar no PowerShell

Na pasta principal do projeto, atualize a branch com git fetch e git merge --ff-only. O diretório precisa estar limpo. No Android Studio, selecione o JDK Gradle compatível com o wrapper do projeto, faça Sync Project with Gradle Files e confirme SDK 37 instalado. Use o JDK que já funciona nesse PC; preserve a chave de upload existente.

Em PowerShell, configure JAVA_HOME e ANDROID_HOME se necessário. Se existir um org.gradle.java.home antigo em gradle.properties da máquina, configure o JDK atual no IDE/ambiente sem commitar caminhos absolutos da máquina.

Execute o runner sem DeviceTests para build local:

    powershell -NoProfile -ExecutionPolicy Bypass -File .\tools\qualitylab\HOMOLOGAR-COMPLIANCE.ps1

Após confirmar o maior código realmente usado no Play Console, pode repetir com -HighestUsedVersionCode N. Não informe um número presumido. O runner não cria AAB e não certifica serviços reais. Em caso de erro, verifique o summary.json e o log da etapa que falhou. Para os testes instrumentados, use exclusivamente o emulador dedicado offline conforme INTEGRATION-TESTING.md. Não use o emulador offline para testar Firebase real.

Valide online, em emulador/device de teste, cadastro de conta, saída, login email/senha, recuperação e Google. Verifique a conta em Firebase Authentication, Analytics DebugView com consentimento e anúncios oficiais de teste. As compras pagas continuam desativadas na configuração atual, por falta de aceite específico de comércio.

## 2. Android Studio: gerar bundle assinado

- Build > Generate Signed App Bundle or APK (rótulo pode variar).
- Android App Bundle > Next; módulo app.
- Use a chave de upload já registrada para o StackFactory; não gere uma nova chave nem exponha senhas.
- Selecione release, não debug; mantenha R8 minify e shrinkResources habilitados.
- Escolha como destino uma pasta dentro do projeto, por exemplo app/release/1.9.6, dentro do mesmo projeto. Preserve o AAB 1.9.5 já enviado e seu mapping. Confirme a notificação do Android Studio e o caminho exato gerado. Um arquivo antigo com o mesmo nome não comprova o novo build.

## 3. Validar o arquivo gerado

Obtenha o bundletool-all JAR oficial: https://github.com/google/bundletool/releases . Mantenha o JAR em uma pasta local ignorada (por exemplo .qualitylab/tools). No Play Console, na área de integridade do app, copie o SHA-256 do certificado da **chave de upload**, não o da chave de assinatura de distribuição. É uma impressão digital pública, não a chave privada.

    $aab = Read-Host "Caminho completo do novo AAB"
    $bundletool = Read-Host "Caminho do bundletool-all JAR oficial"
    $upload = Read-Host "SHA-256 do certificado de upload do StackFactory"
    $highest = [int](Read-Host "Maior versionCode realmente usado no Play Console")
    py -3.12 .\tools\qualitylab\verify_release_aab.py --aab "$aab" --bundletool "$bundletool" --upload-sha256 "$upload" --highest-used-code $highest

O resultado verifica ZIP, mapping R8 embutido, assinatura JAR, certificado de upload, bundletool validate, manifesto, pacote, versão, SDKs e política estática do release. Salva o mapping original do AAB e summary.json dentro de .qualitylab. Para comparar também o mapping.txt local, adicione --mapping "app\build\outputs\mapping\release\mapping.txt". Não misture mapping de outros builds.

O relatório não comprova a proveniência do código, a entrega real dos SDKs, desempenho em aparelhos, revisão ou aceitação do Play. Faça o build diretamente do commit revisado; só avance após as etapas aplicáveis de RELEASE_CHECKLIST.md. Se a conta ou o maior código não puderem ser confirmados, é possível gerar um candidato local, mas não tratá-lo como pronto para upload.

Referências: https://developer.android.com/studio/publish/app-signing ; https://developer.android.com/tools/bundletool ; https://support.google.com/googleplay/android-developer/answer/9859350
