# StackFactory 1.9.4 — integração e aceite

## Versão e configuração

VersionName 1.9.4; versionCode 14, supondo que 13 seja o maior código já utilizado no Play Console. Verifique a biblioteca de artefatos de todas as trilhas antes do upload; se houver código maior ou igual a 14, aumente-o.
AGP, SDK, R8, minificação e redução de recursos preservados.

- AdMob release: unidades reais existentes, somente após informação de idade adulta e UMP permitindo anúncios. Configuração G, não personalizada e sem Publisher First Party ID; sem AD_ID ou permissões AdServices. Não é garantia de fill ou aprovação.
- Analytics: consentimento v3 explícito, separado de publicidade e backup; começa negado. Adults opt-in podem enviar eventos GA4 e Crashlytics release. Debug Firebase explícito usa DebugView, sem Crashlytics e sem anúncios comerciais. Não envie novo evento duplicado ao Firestore por UID; manter exclusão das filas legadas.
- Público pretendido: adolescentes e adultos. Data de nascimento neutra e sem preenchimento automático; salvo somente o grupo etário local, fora do backup. Sem anúncios comerciais ou Analytics/Crashlytics opcional para menores de 18 ou idade desconhecida; jogo preservado. Não é certificação de conformidade para contas, classificação ou dados necessários aos serviços.
- Compra real: permanece pendente do backend de verificação e teste de licença. Laboratório Debug disponível.

## Homologação offline e local

Na pasta principal, configure Java e Android SDK, emulador dedicado offline, sem conta pessoal:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\tools\qualitylab\HOMOLOGAR-COMPLIANCE.ps1 -DeviceTests -DedicatedOfflineEmulator -Serial emulator-5554 -HighestUsedVersionCode 13
```

Informe o maior código de versão REAL do Play Console, não um valor presumido. O script confere Firebase local, versões, audit, testes unitários Debug e Release, lint, APK, manifesto mesclado, dependências, preflight e regressões selecionadas. Não gera ou envia AAB.

## Integração real do Firebase e anúncios oficiais de teste

Com AVD dedicado, sem contas/dados reais, habilite internet. Use:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\tools\qualitylab\VALIDAR-ADMOB-ANALYTICS.ps1 -Serial emulator-5554 -DedicatedTestEmulator
```

No aplicativo use data de teste, entre com uma conta Firebase de teste autorizada, aceite estatísticas na primeira tela (ou nas preferências) e jogue. DebugView deve mostrar `sf_session_open`, `sf_session_close`, `sf_game_started`, `sf_score_checkpoint`, `sf_medal_reached`, `sf_game_finished`, `sf_game_abandoned`, `sf_game_revived`, `sf_skill_selected`, `sf_lumis_earned`, `sf_ad_status` conforme os eventos realmente ocorrerem. `game_interrupted` é legado de retomada. `sf_ad_status` informa formato, ação e test_event; não duplica ad_impression/receita automática. Use DebugView para confirmar entrega, não só log local. Desative estatísticas: novos eventos próprios devem parar. O log local de coleta é uma solicitação ao SDK, não confirmação de transporte. A execução não usa unidade comercial; em outros testes use EXECUTAR-INTEGRACOES.ps1.

## Console e artefato

1. Firebase Console: confirme projeto e Android app com package correto, Google Analytics habilitado, DebugView recebendo eventos, Crashlytics configurado e integração AdMob–Firebase se desejar receita automática no GA4. Revisar retenção e Data Safety efetivas.
2. AdMob: confirme que App ID e três unidades pertencem ao StackFactory, app autorizado, status de veiculação, UMP/Privacy & messaging publicado para regiões aplicáveis, sem mediação não revisada, app-ads.txt se exigido. Não clique nos próprios anúncios comerciais. Demo não prova monetização.
3. Play Console: mantenha público verdadeiro 13–15, 16–17 e 18+ se continuar sendo o público real. A idade local e os controles técnicos não substituem a revisão da apresentação e políticas de famílias. Atualize screenshots, descrição, ícone, classificação e segurança de dados de forma coerente com o comportamento. Não declare ausência de anúncios ou coleta se o comportamento real inclui esses recursos.
4. Confira a chave e gere AAB assinado pelo Android Studio somente com testes locais satisfatórios; mapping precisa ser do mesmo build. Uma trilha de teste aprovada com dispositivo de teste AdMob pode validar as unidades comerciais configuradas, sem clicar em anúncios reais. Só publicar produção após aceite externo.

Referências: https://developers.google.com/admob/android/test-ads ; https://developers.google.com/admob/android/privacy ; https://firebase.google.com/docs/analytics/debugview ; https://support.google.com/googleplay/android-developer/answer/9867159


A edição de produção e o launcher de debug exigem uma conta autenticada. Apenas os benchmarks instrumentados do motor usam `GameplayLabActivity`, presente exclusivamente no manifesto debug, não exportada, em emulador isolado offline e sem conta Firebase. O teste de Auth emulador valida cadastro por e-mail e conversão de perfil anônimo legado; não cria contas reais. Para validação online, habilite Email/Password e Google no Firebase Authentication e confirme SHA-1/SHA-256 e OAuth para as assinaturas usadas.


## Instalação Debug verificável no emulador

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\tools\qualitylab\INSTALAR-DEBUG.ps1 -Serial emulator-5554
```

Confirme na tela de login e no topo do menu a versão 1.9.4, build 14, DEBUG. O script valida a versão do pacote instalado e compara o SHA-256 com o APK gerado quando o emulador permite ler o arquivo. Não apaga dados nem desinstala o jogo. Durante a partida, valide MENU/cancelar (retoma), pausa/voltar/cancelar (permanece pausado), botão Voltar do Android e confirmação (registra a pontuação e encerra uma única vez).


## Cadastro ou login rejeitado pelo Firebase

No projeto `stackfactory-67027`, confirme Authentication > Sign-in method > Email/Password habilitado (não apenas Email link), cadastro de novos usuários permitido e política de senha compatível. Google precisa permanecer habilitado. Verifique restrições da chave de API, rede do emulador e configuração do aplicativo se o código indicar problemas de autorização. Não desative App Check, políticas de senha ou proteções antiabuso como solução genérica.

Instale a build 14, reproduza a falha sem compartilhar credenciais e execute:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\tools\qualitylab\DIAGNOSTICAR-AUTH.ps1 -Serial emulator-5554
```

O script imprime exclusivamente os códigos e operações sanitizados do StackAuth e a identificação do pacote/configuração local. Não imprime e-mail, senha, token ou chave. Use conta de teste autorizada e confirme cadastro, login, recuperação, estado de erro/retry e eventual vínculo de UID legado. A auditoria local e o emulador de Auth não certificam a disponibilidade do provedor em produção.

### Firebase Authentication: evidence to collect
The live Console showed Email/Password enabled after the provider change; verify actual end-to-end device behavior. Use an authorized test email, an eight-character or longer password matching the server policy, and an online debug emulator. Create account, confirm its presence in Authentication > Users, sign out, sign in with the same email, and request password reset. Do not share credentials. Google sign-in is independent: check the actual debug signing certificate against Firebase project settings and the Android OAuth clients. `DIAGNOSTICAR-AUTH.ps1` reports codes without raw logs.
