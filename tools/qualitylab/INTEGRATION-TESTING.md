# StackFactory 1.9.6 — integração e aceite

## Versão e configuração

VersionName 1.9.6; versionCode 16. O maior código utilizado precisa ser menor que 16. Verifique a biblioteca de artefatos de todas as trilhas antes do upload; se houver código maior ou igual a 16, aumente-o.
AGP, SDK, R8, minificação e redução de recursos preservados.

- AdMob release: unidades reais existentes, somente após informação de idade adulta e UMP permitindo anúncios. Configuração G, não personalizada e sem Publisher First Party ID; AD_ID no manifesto de release, sem permissão no debug; AdServices e coleta de AD_ID pelo Analytics continuam desativados. Não é garantia de fill, eCPM ou aprovação.
- Analytics: consentimento v3 explícito, separado de publicidade e backup; começa negado. Adults opt-in podem enviar eventos GA4 e Crashlytics release. Debug Firebase explícito usa DebugView, sem Crashlytics e sem anúncios comerciais. Não envie novo evento duplicado ao Firestore por UID; manter exclusão das filas legadas.
- Público pretendido: adolescentes e adultos. Data de nascimento neutra e sem preenchimento automático; salvo somente o grupo etário local, fora do backup. Sem anúncios comerciais ou Analytics/Crashlytics opcional para menores de 18 ou idade desconhecida; jogo preservado. Não é certificação de conformidade para contas, classificação ou dados necessários aos serviços.
- Compra real: permanece pendente do backend de verificação e teste de licença. Laboratório Debug disponível.

## Homologação offline e local

Na pasta principal, configure Java e Android SDK, emulador dedicado offline, sem conta pessoal:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\tools\qualitylab\HOMOLOGAR-COMPLIANCE.ps1 -DeviceTests -DedicatedOfflineEmulator -Serial emulator-5554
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

Confirme na tela de login e no topo do menu a versão 1.9.6, build 16, DEBUG. O script valida a versão do pacote instalado e compara o SHA-256 com o APK gerado quando o emulador permite ler o arquivo. Não apaga dados nem desinstala o jogo. Durante a partida, valide MENU/cancelar (retoma), pausa/voltar/cancelar (permanece pausado), botão Voltar do Android e confirmação (registra a pontuação e encerra uma única vez).


## Cadastro ou login rejeitado pelo Firebase

No projeto `stackfactory-67027`, confirme Authentication > Sign-in method > Email/Password habilitado (não apenas Email link), cadastro de novos usuários permitido e política de senha compatível. Google precisa permanecer habilitado. Verifique restrições da chave de API, rede do emulador e configuração do aplicativo se o código indicar problemas de autorização. Não desative App Check, políticas de senha ou proteções antiabuso como solução genérica.

Instale a build 16, reproduza a falha sem compartilhar credenciais e execute:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\tools\qualitylab\DIAGNOSTICAR-AUTH.ps1 -Serial emulator-5554
```

O script imprime exclusivamente os códigos e operações sanitizados do StackAuth e a identificação do pacote/configuração local. Não imprime e-mail, senha, token ou chave. Use conta de teste autorizada e confirme cadastro, login, recuperação, estado de erro/retry e eventual vínculo de UID legado. A auditoria local e o emulador de Auth não certificam a disponibilidade do provedor em produção.

### Firebase Authentication: evidence to collect
The live Console showed Email/Password enabled after the provider change; verify actual end-to-end device behavior. Use an authorized test email, an eight-character or longer password matching the server policy, and an online debug emulator. Create account, confirm its presence in Authentication > Users, sign out, sign in with the same email, and request password reset. Do not share credentials. Google sign-in is independent: check the actual debug signing certificate against Firebase project settings and the Android OAuth clients. `DIAGNOSTICAR-AUTH.ps1` reports codes without raw logs.

## Homologação consolidada (automação 1.9.6)

Na raiz, Windows, com Java, Android SDK/ADB, Python 3.12, Node.js e Firebase CLI
já instalados, um AVD descartável, desbloqueado, sem usuário Firebase ativo
no início e sem dados pessoais. O AVD pode ficar fechado durante o build;
quando solicitado, abra-o com rede ligada se usar `--live`.

```powershell
py -3.12 .\tools\qualitylab\release_gate.py --serial emulator-5554 --dedicated-emulator --live --wait-for-emulator 600
```

O sinalizador confirma que o AVD é dedicado: a automação altera temporariamente
modo avião/Wi-Fi e restaura o estado original em `finally`. Não desinstala,
limpa dados, apaga contas ou altera a rede do computador. Se houver conta ativa
no AVD, encerre a sessão na interface ou utilize outro AVD descartável; não use
um aparelho pessoal. Não feche a janela durante a restauração; se houver falha,
confira manualmente as configurações do emulador.

Etapas:
- Testes do orquestrador; validação técnica das duas descrições e artes, ícone,
  integridade PNG, dimensões, formato e comprimentos.
- Homologação local Debug/Release, lint, auditoria de manifesto mesclado e dependências (sem AVD).
- Conexão do AVD descartável, regressões instrumentadas selecionadas offline e
  reinstalação explícita dos APKs de debug e instrumentação após a limpeza
  do Gradle, conferência do pacote, versão, variante, runner e SHA-256 de ambos.
  Não há desinstalação, limpeza de dados ou downgrade nesta reinstalação.
- Laboratório Firebase Auth isolado `demo-stackfactory-account`, seis cenários
  incluindo cadastro e retorno por e-mail, duplicidade, OAuth *simulado*,
  conversão e colisão. Nenhuma conta cloud criada por esta etapa.
- Pausa/retomada por gesto e por semântica, regressão automatizada por 120s;
  `--extended` acrescenta 600s e 1800s (cerca de 40 min).
- Quatro screenshots reais do laboratório debug (login, menu, gameplay, pausa).
  São capturas de revisão, **não** materiais de publicação. Não contêm conteúdo
  gerado ou layout fictício. Revisão visual do público e capturas de habilidades,
  resultados, guia, avatares e recompensas da versão release continuam pendentes.
- Com `--live`, o teste abre a interface normal em modo de anúncios de
  demonstração. Informe idade adulta sintética, faça login com conta Firebase
  autorizada exclusivamente para testes e escolha explicitamente as estatísticas.
  O teste espera até 240s por essa condição. Em seguida inicia e encerra uma
  partida pela interface e aguarda callbacks. Não clica em nenhum anúncio, não
  grava credenciais, não faz compras nem cria contas cloud automaticamente.
  O resultado registra callbacks demo dos três formatos, ativação local e pedidos
  de eventos de jogo. A entrega no DebugView, OAuth/recuperação reais, eventual
  fill comercial, e política de público no Console permanecem verificações externas.

Sem `--live` executa somente a fase offline. Para repetir exclusivamente
a etapa online em caso de falta de rede/conta, há o runner interativo
`VALIDAR-ADMOB-ANALYTICS.ps1` original. Para conferir o maior código real já
usado na Play, informe `--highest-used-version-code N` somente após verificá-lo.
Nenhuma versão é gerada para publicação nem enviada pelo orquestrador.

O relatório consolidado fica em `.qualitylab/release-gate-*/summary.json`
com logs e capturas em subpastas. Um teste que falha, callback ausente ou
evidência incompleta não é convertido em aprovação; `production_status` permanece
`NOT_APPROVED`. O script não valida a estética das telas ou as páginas padrão e
Bronze ao vivo. O próximo passo depois da automação é a revisão dos screenshots
reais e das evidências dos consoles antes de gerar o AAB pelo Android Studio.

### Acompanhamento visual do Release Gate

A execução mostra barras de **etapas aprovadas** e, nas partidas temporizadas,
progresso confirmado pelo dispositivo, tempo decorrido e tempo de jogo
restante estimado. Em terminal interativo a linha é atualizada a cada
segundo; se a saída for redirecionada, mantém atualizações periódicas
legíveis. A fase Android mostra o subteste do script de compliance;
o Auth Emulator exibe quantos dos cenários foram executados.

O cronômetro da partida começa pelo marcador `TIMED_BEGIN`, não pelo início
do ADB. Se os sinais param, o painel informa a espera, sem declarar aprovação.
O tempo total de execução depende de Gradle, rede, emulador e intervenções:
42 minutos de jogo em modo estendido são apenas a duração programada das
partidas, não um prazo total. Os logs completos e o `summary.json` continuam
sendo a evidência; a interface não substitui os verificadores de JUnit,
duração, callbacks ou compliance.

O build local não depende da conexão ADB. Após a aprovação local, a etapa
`Conexao e preparacao do AVD` informa quando abrir o emulador descartável e
mostra o limite de espera restante (300s por padrão; 30–900s configuráveis).
Abra o AVD pelo Android Studio, desbloqueie e execute `adb devices -l`.
Mantenha somente o AVD dedicado com estado `device`; o serial pode mudar
entre sessões. O script espera o boot e confirma a identidade do AVD.
Se a conexão cair durante testes, a falha original é preservada e a
restauração da rede é tentada por até 45s de espera pelo mesmo AVD,
sem reiniciar ou desconectar aparelhos automaticamente. Se não restaurar,
confirme modo avião/Wi-Fi manualmente; a fase online não será iniciada.

#### Teste rápido da instalação dos APKs existentes

Se o Gradle removeu os APKs depois de `connectedDebugAndroidTest`, é possível
validar somente a reinstalação e a integridade, sem recompilar ou abrir o app:

```powershell
py -3.12 .\tools\qualitylab\release_gate.py --serial emulator-5554 --dedicated-emulator --apk-smoke
```

Use somente o AVD descartável. O comando desliga temporariamente a rede, instala
os APKs debug existentes, confere versão, hashes e runner e restaura a rede.
O resultado `APK_SMOKE_ONLY_PASSED` não equivale à aprovação da release e não
substitui os testes do commit atual. Não combine com `--live` ou `--extended`.

#### Diagnóstico isolado de estabilidade (ANR)

Se a regressão longa falhar, investigue primeiro o ANR; não converta uma
execução interrompida em aprovação. O orquestrador grava o hash de cada
log de pausa/partida que efetivamente passou. Em falha, tenta coletar o
último ANR, eventos `am_anr` e registros `data_app_anr` do StackFactory
sem reiniciar ou alterar o AVD, antes da restauração da rede.

**Sonda pré-ANR (APK de instrumentação, nunca release):** cada partida recebe
um identificador de execução e um heartbeat da fila principal. Se a UI não
responde por 2s, uma thread independente salva as pilhas Java da main, do
teste e dos workers do jogo em dois arquivos privados e limitados (primeira
amostra da espera mais recente e última amostra repetida). Nenhuma ação de
recuperação ou alteração do motor é aplicada. A coleta do host verifica o
AVD, o identificador, a presença da main, o fim do arquivo e registra SHA-256.
Os arquivos não equivalem por si só a um ANR oficial; são evidência do
bloqueio observado. Se o processo/AVD inteiro parar, a captura pode falhar.

**Correção do bloqueio de renderização (24/12/2026):** as duas pilhas da
execução `81f7d05086694991` registraram a main aguardando
`SurfaceView.performSurfaceTransaction` durante a remoção do tabuleiro,
enquanto `StackFactory-Board` estava preso em `Surface.nativeLockCanvas`.
A arquitetura agora usa uma View comum e o Canvas fornecido pelo Android.
O worker rasteriza bitmaps em resolução limitada, publica somente o quadro
mais recente e nunca acessa uma Surface ou o Canvas da View. A main desenha
o quadro e confirma a geração no RenderExchange. Desmontar/fallback cancela
a geração sem esperar pelo worker; imagens já publicadas não são recicladas
ou alteradas debaixo do HWUI.

Em modo isolado, antes da partida, o gate executa teste de desmontagem com
worker propositalmente bloqueado, 12 desmontagens/remontagens, teste físico
de movimento/pausa/toque e dois testes de raster (pixels e propriedade de
bitmaps). A homologação completa inclui as classes de renderização. Se o
teste emitir um diagnóstico de tela inválida ou ficar 90s sem sinal
`SF_AUTO`, termina a espera, coleta os arquivos e para somente o app do
AVD dedicado verificado antes de restaurar a rede. Uma amostra de bloqueio
de 10s ou mais também impede aprovação mesmo se o teste se recuperar.

O orçamento de pixels e a simulação continuam dedicados, mas o compositor
agora usa a janela normal. Resultados antigos de FPS por camada SurfaceView
e comparações com referência95 não são diretamente comparáveis; valide
pixels, estabilidade e métricas de quadro da janela na nova arquitetura
antes de afirmar ganhos de desempenho.

Antes de qualquer duração, o gate comprova a sonda em um teste controlado
curto (sem partida, sem entrada e sem prolongar deliberadamente até um ANR).
Ele recupera a pilha real da main aguardando um latch. APK de testes antigo
ou captura indisponível interrompe o gate antes da partida longa. Compile
os dois APKs no mesmo checkout após atualizar o código:

```powershell
.\gradlew.bat :app:assembleDebug :app:assembleDebugAndroidTest --console=plain
```

Para repetir **somente** uma partida em AVD descartável com os APKs debug
existentes, sem build adicional, Firebase ou anúncios:

```powershell
py -3.12 .\tools\qualitylab\release_gate.py --serial emulator-5554 --dedicated-emulator --soak-only 1800
```

Antes da partida cronometrada, um teste curto também verifica a saída real
da partida ativa, pausada, finalizada por perda de vidas e logo após reiniciar. O retorno usa o botão MENU do HUD (ou a ação
da pausa, habilidade ou fim de jogo), confirma o diálogo quando aplicável
e exige o menu principal visível. Não alterna a pausa para tentar sair.
A duração atingida é separada da saída confirmada; ambas são obrigatórias
para aprovação. O progresso exibe a fase de retorno e o relatório de falha
registra o motivo exato do diagnóstico e a duração efetivamente informada,
sem confundir o último heartbeat com o tempo final da partida.

Para diagnosticar **somente** a navegação de saída (sem repetir sonda,
testes do renderizador ou partidas com duração fixa), compile os dois
APKs após atualizar o código e execute:

```powershell
py -3.12 .\tools\qualitylab\release_gate.py --serial emulator-5554 --dedicated-emulator --exit-smoke
```

O `AlertDialog` usa uma janela Compose própria, por isso o título,
cancelamento e confirmação exportam os IDs de acessibilidade nessa janela.
O teste exige os três IDs antes de confirmar a saída, sem toque cego nem
fallback de coordenadas. A tela de fim de jogo também exporta IDs distintos
para título, reinício e retorno ao menu. Após o último toque, a automação
aguarda 1,5 s, exige duas observações consistentes do controle acionável
separadas por pelo menos 350 ms e só então toca uma vez. Se a saída falhar,
não tenta sair por outro caminho para mascarar a falha. O terceiro cenário
atinge o fim de jogo com toques físicos no tabuleiro (até 90 s por cenário),
usando apenas uma observação de geometria do renderizador de debug para
mirar erros e jogadas fora do centro. Pontuação, vidas e escudo continuam
sendo alterados exclusivamente pelas regras normais do jogo. Cada toque
é acompanhado por mudanças reais de pontuação, vidas ou escudo; três
toques consecutivos sem confirmação reprovam o cenário. Quando surge a
habilidade gratuita, o teste identifica um cartão acionável pelo título
e pelos limites de seu controle, confirma o fechamento da escolha e só
então retoma a partida. A mesma identificação é usada no soak. O console
mostra seleção de habilidade, vidas, pontos e toques. O relatório exige
perda de vidas observada, vidas finais iguais a zero e os controles reais
da tela de fim de jogo. O quarto repete o fim de jogo, toca no
botão de reinício e chama imediatamente a rotina de saída, reproduzindo a
transição que pode ocorrer no término da partida cronometrada. A evidência `EXIT_SMOKE_ONLY_PASSED` aprova somente
essa navegação nos quatro cenários; não substitui o soak nem o gate
completo. O AVD continua isolado e a rede original é restaurada.

Valores aceitos: 120, 600 ou 1800 segundos. Os APKs e o runner são
reinstalados e verificados, o AVD fica isolado durante o teste e o
estado da rede é restaurado. O resultado `SOAK_DIAGNOSTIC_ONLY_PASSED`
não certifica o commit ou a release e não reaproveita automaticamente
resultados anteriores. Preserve os logs do teste original para investigar
falhas; se código ou APK mudar, a release requer nova homologação.

#### Reaproveitar a homologação local após uma falha do AVD

A etapa local imprime `Evidencia local aprovada:` com o caminho de um
`.qualitylab/compliance-*/summary.json`. Guarde esse caminho. Se a execução
posterior falhar, você pode repetir a partir da evidência local, sem repetir
os dez subtestes locais:

```powershell
py -3.12 .\tools\qualitylab\release_gate.py --serial emulator-5554 --dedicated-emulator --live --extended --wait-for-emulator 600 --reuse-local-report "CAMINHO_DO_SUMMARY_LOCAL"
```

Substitua o marcador pelo caminho exato exibido no terminal, não pelo
resumo consolidado release-gate. O relatório deve ser `LOCAL_ONLY_PASSED`,
da mesma branch e commit, com os dez subtestes aprovados, o mesmo
`google-services.json` e hashes dos APKs release, mapping, unitários e lint.
Qualquer divergência exige nova homologação local. Os testes instrumentados,
a jogabilidade e a integração continuam obrigatórios; reutilizar esse
relatório não aprova a publicação.


### Cobertura de pausas em partidas cronometradas

A automação aguarda 1,5 s após a última ação física e verifica duas leituras
consistentes do tabuleiro, pontuação e botão de pausa separadas por pelo menos
350 ms, antes de pausar. Um fim de jogo ou escolha de habilidade **confirmados
antes do reconhecimento da pausa** podem interromper a tentativa. Eles são
registrados, não contam como ciclos aprovados e exigem nova tentativa.
Desaparecimento inexplicado da tela, falha depois do reconhecimento da pausa,
limites de 12 s e quatro interrupções consecutivas continuam reprovando.

O limite acumulado é proporcional aos ciclos de pausa/retomada concluídos:
máximo de 3 interrupções ou metade dos ciclos concluídos (arredondado para
baixo), o que for maior. O mínimo de ciclos concluídos é 2, 4 e 14 para
120, 600 e 1800 segundos, respectivamente. O verificador Python reconstrói a
sequência de eventos, rejeita interrupções consecutivas excessivas e aplica a
mesma regra de cobertura; nunca aprova duração incompleta ou ignora falha
da instrumentação.

O smoke de navegação e cada partida cronometrada executam primeiro o teste
determinístico da política, com quatro interrupções separadas aceitas, quatro
consecutivas rejeitadas e cobertura longa insuficiente rejeitada.
A automação também imprime checkpoints persistentes (a cada minuto de
jogabilidade observada) e os resultados de pausa no console.

### Recuperação de senha e exclusão protegida
- O Auth Lab da release inclui `passwordResetChangesPasswordAndPreservesUid`: cria conta sintética em projeto demo, solicita redefinição, valida o código local, altera a senha, comprova rejeição da anterior e autenticação da nova no mesmo UID. Não envia e-mails reais.
- No dispositivo online, confirme o envio para um endereço de teste e a entrega efetiva (inclusive spam), abra o link gerenciado pelo Firebase e entre com a nova senha. O aceite do SDK não comprova entrega do e-mail. Confira Authentication > Templates > Password reset e os provedores habilitados se a entrega falhar.
- A exclusão autenticada fica somente em Minha conta > Privacidade e dados. Digitar EXCLUIR habilita o envio; Cancelar e logout não enviam solicitação. Antes do login o formulário público continua acessível. Testes UI usam callbacks simulados e nunca enviam pedidos reais.


## 1.9.6 — Advertising ID com proteção por idade e consentimento (aceite pendente)

- A versão 1.9.5 / código 15 permanece intacta, inclusive seu AAB e mapping. Esta branch tem código 16; confirme que 16 ainda não foi utilizado em qualquer trilha ou rascunho.
- A permissão AD_ID é declarada no manifesto principal e removida explicitamente pelo overlay debug. O gate verifica os dois manifestos mesclados, e a instrumentação confere a lista de permissões do APK debug instalado. O verificador de AAB exige a permissão no release.
- O identificador é disponibilizado ao SDK somente através do caminho de anúncios release elegível: adulto, UMP atualizado/confirmado e canRequestAds. Não ler, registrar, armazenar ou enviar o identificador manualmente. A autorização no manifesto é global ao processo, não uma autorização por sessão; a ausência de transmissão por SDKs antes da idade/consentimento precisa de evidência no release real.
- Manter personalização desabilitada (PPT), classificação G, Publisher First Party ID desabilitado, demais permissões AdServices removidas, Firebase Analytics sem coleta de AD_ID, compras desabilitadas. A disponibilização de AAID não garante fill nem receita. Não confundir canRequestAds com consentimento para anúncios personalizados; UMP e o SDK determinam a modalidade de anúncio disponível.
- Em dispositivo descartável ou devidamente autorizado como dispositivo de teste no AdMob, instalar o release assinado obtido pela faixa interna. Confirmar a indicação **Test Ad** antes de qualquer teste de anúncios; não clicar nos criativos nem automatizar impressões faturáveis. Não utilizar contas pessoais para os testes de idade/consentimento.
- Antes de qualquer anúncio, validar: instalação nova sem idade, idade desconhecida, criança e adolescente; nenhum carregamento de anúncio de produção ou transmissão de AAID. Validar adulto sem consentimento atualizado, formulário indisponível e erro de rede; não liberar anúncios quando falhar o gate. A recusa de um consentimento não implica que anúncios limitados sejam proibidos se UMP permitir; não forçar personalização.
- Validar adulto elegível, banners/intersticial/rewarded demo, mudança de idade após anúncios, alteração ou revogação das opções de privacidade, reinício e retorno do segundo plano. Pedidos pendentes devem ser invalidados após a mudança; não exibir ou solicitar novos anúncios quando a sessão não for elegível. O dispositivo pode excluir/redefinir o identificador; não contornar esse controle.
- Verificar fontes de dados e comportamento dos SDKs (inclusive providers de inicialização) em dispositivo real; ausência de anúncios visíveis ou testes estáticos não prova ausência de transmissão de identificadores. Não coletar/exportar IDs reais nas evidências.
- Revisar finalidades do Advertising ID, Segurança dos dados e política de privacidade no console para refletir os usos efetivos dos SDKs e os artefatos ativos. Manter público real 13+ e proteções dos menores. Não marcar ausência de coleta só por desabilitar personalização. Não enviar para produção antes desse aceite.
- Referências: https://developers.google.com/admob/android/privacy/ad-serving-modes ; https://developers.google.com/admob/android/privacy/play-data-disclosure ; https://developers.google.com/admob/android/targeting ; https://support.google.com/googleplay/android-developer/answer/11043825
