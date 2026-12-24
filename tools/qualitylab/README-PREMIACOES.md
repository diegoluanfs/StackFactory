# Homologação das premiações 40/75/100

Este laboratório instrumentado é **opt-in**, usa a MainActivity por um host debug não exportado e opt-in, o tabuleiro e
a física normais, sem inserir pontos, alterar tempo, chamar a concessão da
carteira diretamente ou simular um callback de anúncio. A observação da
geometria do bloco é somente leitura, habilitada no debug exclusivamente
durante este teste; o release usa um stub desativado. O agente escolhe o instante
do clique semântico no tabuleiro com base na posição realmente submetida pelo
renderer. Não é um benchmark de toque físico nem garante vitória em todo AVD:
se a execução não alcançar a meta, o teste falha, em vez de fabricar sucesso.

## Preparar

* Android Studio, SDK 37 e Gradle Wrapper do projeto.
* Um Android Virtual Device descartável, limpo, sem contas, sem carteira,
  sem override de renderer; AVD Google APIs/Play com resolução normal.
* Não execute contra um telefone pessoal, uma conta autenticada ou em paralelo
  com outro teste. Use um AVD novo ou faça wipe pelo Device Manager sabendo
  que isso apaga somente os dados desse AVD.
* A instalação concede permissões Android de teste. O host usa o laboratório
  debug existente sem autenticar conta remota, exclusivamente no AVD; a
  regra de autenticação/consentimento do aplicativo publicado não muda.
* Para repetir o cenário inteiro, use outro AVD limpo; o teste não apaga
  histórico nem redefine a carteira.

Em PowerShell, na pasta existente do StackFactory:

    adb devices
    powershell -NoProfile -ExecutionPolicy Bypass -File .\tools\qualitylab\TESTAR-PREMIACOES.ps1 -Serial emulator-5554

No modo acima desligue todas as redes do AVD. Esse é o cenário de regressão
da economia local; não solicita anúncios online.

## Diagnóstico rápido da abertura do jogo

    powershell -NoProfile -ExecutionPolicy Bypass -File .\tools\qualitylab\TESTAR-PREMIACOES.ps1 -Serial emulator-5554 -AdMobTest -Smoke

Com internet ativa, esse cenário verifica o mesmo host debug e o modo demo,
mas termina no score zero, sem colocar blocos ou creditar Lumis. Também pode
ser executado sem `-AdMobTest` com todas as redes desligadas. Exige os marcadores
`PLAY_CLICKED`, `BOARD_COMPOSED`, `BOARD_READY score=0` e `SMOKE_PASS`.
Se aprovado, execute o cenário integral no mesmo AVD, desde que não haja
progresso ou carteira existente. Aprovação do smoke não comprova os marcos
nem o callback de anúncio.

As esperas de interface sincronizam com o relógio de testes do Compose, em
vez de congelar a recomposição com sleeps; o renderer dedicado continua
submetendo frames em tempo real. Esperas de eventos externos do SDK usam
tempo real. Uma falha de sincronização registra a etapa, a última observação
e a Activity em primeiro plano, quando disponível.

### Estabilidade dos toques

O jogador instrumentado tenta primeiro uma janela de 0,60 passo lógico +
0,75 px; se o renderer omitir essas posições, amplia a janela em etapas
após 2, 4,5, 7,5 e 12 segundos, com limite de 10% da largura do menor bloco
e exigência de sobreposição observada de pelo menos 90%. O limite de espera é
24 segundos por encaixe. O relógio do jogo, os frames submetidos, a física
de colisão, a escolha de cartas e as condições de premiação são mantidos.
O clique ainda passa pela semântica normal; se uma geração de superfície
obsoleta rejeitar o toque, o laboratório espera outro frame no mesmo
epoch. Somente uma mudança de epoch durante a ação contabiliza um toque;
uma mudança externa (por exemplo, fallback de renderer) é diagnosticada
separadamente.
`ALIGNMENT_RELAXED` registra quando uma margem maior foi necessária;
`TAP_TIMEOUT` registra amostras, posições distintas, distância mínima
do alvo e intervalo de movimento. A margem é apenas uma estratégia do
jogador de teste, não uma flexibilização das regras de homologação.

O PowerShell executa primeiro os testes de regressão da estratégia
(`MilestoneTapPolicyTest`, debug-only) e exige a aprovação deles antes
de instalar os APKs ou iniciar a partida.

## Integração AdMob

A versão 1.9.5 tem uma política explícita que impede IDs de produção em
debug e desativa anúncios até a configuração segura correspondente.
Este teste preserva essa restrição: verifica os três IDs de produção
configurados sem fazer requisições a eles, e testa o SDK real usando
os IDs oficiais de demonstração. O AVD também é explicitamente
configurado e verificado como dispositivo de teste.

Para validar posteriormente os próprios blocos com criativos de teste,
use um build aprovado e um dispositivo cadastrado no AdMob conforme
https://developers.google.com/admob/android/test-ads?hl=pt-br .
Não gere impressões faturáveis pela automação, nem desabilite os
bloqueios de consentimento/audiência ou aprovação da release.

Ative a internet no AVD descartável e rode:

    powershell -NoProfile -ExecutionPolicy Bypass -File .\tools\qualitylab\TESTAR-PREMIACOES.ps1 -Serial emulator-5554 -AdMobTest

O fluxo online executa os mesmos marcos e, ao final, perde vidas por
encaixes errados reais, aguarda o carregamento do rewarded, aciona REVIVER
COM ANÚNCIO e verifica o callback real do SDK, a volta ao jogo com 1 vida,
a pontuação preservada e a carteira inalterada. O laboratório **não clica**
em criativos de anúncio, nem automatiza consentimento. Se o criativo de
teste não fechar automaticamente, feche-o manualmente quando o prêmio
for concedido. Não interaja com anúncio que não esteja seguramente em modo
teste. Ausência de fill, callback, consentimento, ou fechamento dentro
dos limites é falha de homologação, não aprovação.

### Diagnóstico independente do rewarded (sem repetir 40/75/100)

    powershell -NoProfile -ExecutionPolicy Bypass -File .\tools\qualitylab\TESTAR-PREMIACOES.ps1 -Serial emulator-5554 -AdMobTest -AdsOnly

Este modo aceita a carteira local já existente **somente no AVD descartável
sem conta Firebase**. Não limpa dados, não repete as metas e primeiro espera
o gerenciador real da Activity confirmar o carregamento do criativo oficial
de demonstração. Depois começa uma partida curta, perde vidas pela física
normal e exige exatamente um callback de exibição, impressão de teste,
recompensa e fechamento; confirma volta ao tabuleiro com uma vida e
o mesmo saldo/extrato. A partida curta deve terminar abaixo de 40 pontos.
Se o criativo de teste indicar que o prêmio foi concluído e não fechar
automaticamente, feche-o manualmente sem clicar no conteúdo do anúncio.

A saída `AD_STATE` distingue inicialização do SDK, confirmação da
configuração de privacidade do publisher, solicitação, tentativa de carga
e código da última falha. Erros de inicialização exibem a etapa e o tipo
da falha sem aguardar o timeout completo. A ordem requerida pelo Google é:
configuração/consentimento, inicialização do SDK, desativação persistida do
ID próprio do publisher e só então solicitações de anúncio. Ver
https://developers.google.com/admob/android/reference/com/google/android/gms/ads/MobileAds?hl=pt-br . `AD_DIAGNOSTIC` e `AD_LOG` são enviados
em falhas. A aprovação usa o estado/contadores somente-leitura do gerenciador
real, não apenas a presença de uma linha no Logcat. Não há alteração nas
políticas de consentimento, IDs ativos, regras do jogo ou créditos.
`ADS_ONLY_PASS` é evidência independente de anúncio demo, não de produção.
O teste completo continua a exigir todos os marcos e `REVIVE_OK` em modo
online; `ECONOMY_PASS` marca o término dos checkpoints econômicos.

## Regras verificadas

| Pontos | Selo | Crédito incremental | Saldo acumulado |
|---:|---|---:|---:|
| 39 | Nenhum | 0,00 LM | 0,00 LM |
| 40 | Bronze | 0,10 LM | 0,10 LM |
| 74 | Bronze | 0,00 LM | 0,10 LM |
| 75 | Prata | 0,10 LM | 0,20 LM |
| 99 | Prata | 0,00 LM | 0,20 LM |
| 100 | Ouro | 0,10 LM | 0,30 LM |

Na versão atual, Lumis são locais; o melhor selo diário concede
somente a diferença. Bronze, prata e ouro **não** são somados como
0,10 + 0,20 + 0,30 LM; o teto diário por medalha é 0,30 LM. O vídeo
premiado é independente das metas, por isso o teste online verifica
a recuperação da partida, não um crédito artificial de Lumis por anúncio.

O teste valida cada fronteira via HUD, registro diário e o SQLite real;
valida o extrato na UI; recria a Activity e repete nova partida até 100
no mesmo dia. Espera os mesmos três eventos diários e 0,30 LM.
Relatório: .qualitylab/milestones-*/instrumentation.txt.
O script só aprova se JUnit e todos os checkpoints esperados estiverem
presentes (inclusive REVIVE_OK em modo online). Não atravessar a meia-noite.

Limitações: não valida o bônus por sete dias, o envio de dados a uma
carteira global, fill/receita em produção ou interação com o anúncio.
É um teste de debug instrumentado, não do AAB assinado, e precisa ser
executado num AVD com o SDK instalado.

