# StackFactory – integração Debug

Não é uma liberação comercial. A mesma lógica de jogo e os fluxos de anúncio são utilizados com unidades de demonstração; o APK release não aceita os extras. A homologação offline existente mantém seu comportamento padrão.

## Executar

No diretório principal do projeto, com JAVA_HOME, GRADLE_OPTS e platform-tools já configurados. Use apenas um AVD dedicado e descartável, sem conta de jogador, credenciais ou dados pessoais. O app usa o mesmo package do release; não instale por cima da versão pessoal.

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\tools\qualitylab\EXECUTAR-INTEGRACOES.ps1 -Serial emulator-5554 -DedicatedTestEmulator
```

Para testar anúncios demo, habilite internet no emulador (o script não altera a rede):

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\tools\qualitylab\EXECUTAR-INTEGRACOES.ps1 -Serial emulator-5554 -DedicatedTestEmulator -DemoAds
```

O modo é definido no primeiro MainActivity do processo; force-stop antes de mudar. Não persiste a seleção. Anúncios demo usam o App ID e unidades oficiais do Google; o SDK ainda faz conexões de rede. O teste não representa validação do UMP, público-alvo, receita ou privacidade da versão comercial. Nenhuma impressão demo entra no log de receita.

## Matriz de verificação manual

- Banner no menu: carregamento, impressão, troca de telas e descarte.
- Intersticial: após três partidas finalizadas, respeitando os intervalos já existentes; sempre continuar se indisponível.
- Rewarded: recovery/habilidades onde oferecidas pelo jogo; conceder a recompensa apenas após callback de conclusão.
- Offline: o jogo continua normalmente quando os anúncios não carregam.
- Telemetria local: jogar, mudar pontuação, atingir marcos, concluir partida, sair. O log **StackTelemetryTest** contém tipo e valor numérico do evento; não envia ao Analytics, Crashlytics ou ao worker de upload. Não habilita a preferência real e não altera a fila de eventos reais no fluxo de jogo.
- Compras: abra Laboratório de compras (sem dinheiro). Teste sucesso, duplicidade, pendência, cancelamento, troca de conta, restauração e conflito. A simulação usa PurchasePolicy com uma lista de direitos em memória, sem cosméticos reais, sem BillingClient, sem Firebase e sem cobrança. Reinicie a simulação para limpar os resultados.

```powershell
adb -s emulator-5554 logcat -d -s StackFactoryAds StackTelemetryTest
adb -s emulator-5554 shell am force-stop com.diegoluan.stackfactory
adb -s emulator-5554 shell am start -n com.diegoluan.stackfactory/.MainActivity
```

## Teste real de Google Play Billing e serviços

A loja real também está conectada ao menu de conta (catálogo fresco, operação buy/restore e atualização do perfil após resposta do Lumis Core), mas não inicia cobranças sem aprovação comercial. O laboratório não certifica o checkout Play, a validação remota, o reconhecimento ou o compartilhamento real de cosméticos. Para o teste real de ponta a ponta, configure um testador de licença no Play Console, conta Firebase de teste, catálogo permanente e backend Lumis Core de teste com validação/acknowledgement idempotentes. O projeto atual não contém esse backend. Não habilite cobrança antes de confirmar essas dependências. Consulte COMMERCE-ACCEPTANCE.md.

- AdMob: https://developers.google.com/admob/android/test-ads
- Play Billing: https://developer.android.com/google/play/billing/test/setup
- Política de famílias: https://support.google.com/googleplay/android-developer/answer/9893335

A execução comercial permanece subordinada à declaração verdadeira de público-alvo (13–15, 16–17 e 18+ pretendidos), aos dados/consentimento e à homologação externa. Não há bypass para revisores.
