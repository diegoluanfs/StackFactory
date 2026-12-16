# StackFactory 1.9.0 — Lumis Resilience 97

Incremento estrito sobre **AccountWallet97 já aplicado** (359 caminhos), com backup e verificação de 364 caminhos após a aplicação. Não é um repositório completo. O motor híbrido, a versão comercial e o build Gradle não foram alterados. O AAB deve ser gerado pelo Android Studio; não há deploy, compra real ou assinatura automática. Não execute os scripts históricos CONSOLIDAR/JOGAR/VALIDAR deste kit; use apenas FINALIZAR.ps1.

## Executar (PowerShell 5.1)

```powershell
$project = "$env:USERPROFILE\Desktop\projetos\StackFactory"
Expand-Archive -LiteralPath "$env:USERPROFILE\Downloads\StackFactory-LumisResilience97.zip" -DestinationPath "$env:USERPROFILE\Downloads" -Force
$kit = "$env:USERPROFILE\Downloads\StackFactory-LumisResilience97"
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "$kit\FINALIZAR.ps1" -ProjectRoot $project -Serial emulator-5554
```

O script aplica o patch, detecta Java, executa 15 testes JVM de resiliência e valida o XML do Gradle antes de acessar o ADB. Se o emulador estiver funcional, continua com Debug/Release/Lint, testes instrumentados, Auth Emulator (Firebase CLI instalado, projeto demo isolado), ABBA e relatório. O teste é exclusivo para um emulador dedicado offline sem contas reais. Não é necessário jogar nem pressionar Enter. `-HomologacaoLonga` acrescenta resistência; `-SomenteJVM` executa somente a validação do núcleo, sem precisar do emulador. Mesmo quando ADB falha, o relatório inclui o XML da suíte JVM quando aprovada.

Se o ADB estiver congelado, o executor tenta `adb -s emulator-5554 reconnect` uma vez, sem reiniciar o servidor ADB global nem apagar dados. Caso o Package Manager continue sem responder, faça Cold Boot Now pelo Device Manager do Android Studio, sem Wipe Data, e execute novamente. O relatório recente mostra que `pm list packages` e até `getprop`, `df` e `logcat` não responderam; não houve regressão Android executada. O modo JVM não substitui o Android.

Relatório: `Downloads/StackFactory-LumisResilience97-*.zip`. Não compartilhe tokens, keystore, AAB ou credenciais. Para restaurar somente este incremento use `RESTAURAR.ps1 -ProjectRoot $project -Backup <resilienceBackup do summary.json>`. O rollback preserva bancos de dados; não os mescla. Não aplique sobre versões desconhecidas nem desabilite o manifesto.

## O que funciona nesta entrega

- Novo `ProfileResilience.kt` independente de Android, reutilizável por outros clientes Kotlin (não instalado automaticamente no CozyPaws). Valida esquema e revisão; descarta resposta de conta anterior, evita concorrência na sessão, controla falhas e timeout, permite retomada.
- `ResilientProfile.kt`: cache atômico, separado por UID e fora de Android Auto Backup, sem credenciais ou tokens; exibe conexão, consulta offline do último perfil confirmado, nome, avatar ID e inventário somente leitura. Não autoriza gastos, equipar itens globais ou compras. Ao sair/trocar conta, a composição inteira da tela de jogo é recriada e o cache de outra conta não aparece.
- `LumisClient.join()` usa a região e o contrato já existentes (`us-central1`, `lumisJoin`, app=stackfactory), timeout do SDK de 10s e prazo de espera do cliente de 15s. O cancelamento da espera não garante cancelamento do processamento remoto. Tentativas para indisponibilidade com backoff de 10,20,40,80,160,300s (+ jitter de até 1s); erros de autorização ou contrato ficam bloqueados até ação explícita/nova sessão. Sincronização automática em foreground apenas para UID não anônimo. Debug não chama o Core de produção. Release inicializa o provedor Play Integrity existente; confirme configurações do Firebase/App Check antes de liberar. Um usuário autenticado pode jogar mesmo sem comunicação com o Core. A recuperação periódica não é garantia de disponibilidade do servidor.
- Carteiras específicas do StackFactory separadas em SQLite por hash do UID (inclusive usuário anônimo Firebase); o modo offline sem UID conserva o DB histórico. **A carteira histórica não tinha propriedade por UID.** Não há migração automática: contas autenticadas começam com carteira local própria se ainda não tiverem uma. O saldo e inventário legados permanecem no banco offline; não os copie nem os transfira automaticamente. A migração futura precisa verificar propriedade e política do servidor. A consulta de saldo enviada pelo backup de progresso passa a usar a mesma carteira por UID e continua marcada como não verificada. Recordes/missões/check-in legados ainda são específicos do dispositivo; não são completamente segmentados por UID neste incremento. A economia local não autoriza nenhum crédito global.
- Conta universal compartilhada: o servidor deve ser o mesmo projeto Firebase para os dois apps, deve validar App Check e autenticação, e `lumisJoin` deve ser idempotente quanto à associação de membros. A documentação do Core 0.6.0 confirma associação por chamada autenticada, não pela instalação; o backend implantado e suas regras não foram verificados. A integração usa a configuração Firebase já existente; nenhuma chave ou JSON de produção foi alterado. Não habilita vendas globais nem replica moeda entre títulos.

## Pendências deliberadas antes da produção

O código do backend atual não está incluído no snapshot StackFactory. Não foram criados endpoints monetários fictícios. Outbox de mutações globais, idempotência e reconciliação financeira, equipar avatar global, migração da carteira legada e verificação real cruzada StackFactory/CozyPaws ficam bloqueados até homologação do Core e seus contratos. Não é uma implementação de carteira global. O login real/OAuth, chamadas reais Firebase/App Check, armazenamento Android, integração UI e versão assinada ainda exigem teste. Testar em staging antes de publicar. A sincronização em debug foi desativada para não conectar o AutoLab a dados reais. Os 15 testes JVM usam fakes determinísticos, não uma instalação real do Firebase. Os testes Android adicionais são 3, somados aos 18 locais e 3 Firebase Auth Emulator anteriores.

## Evidências desta entrega

- 15 cenários Kotlin/JVM compilados e executados pelo harness (mesmos cenários do teste JUnit).
- 147 testes Python aprovados (137 anteriores + 10 novos), incluindo simulação de ADB, manifesto e validação do XML.
- Integridade: veja TESTES-RESILIENCE-INTEGRIDADE.txt. A aplicação/reaplicação/rollback foi validada sobre os arquivos disponíveis; o instalador exige o manifesto completo no Windows.
- Android SDK e emulador não disponíveis neste ambiente. Nenhuma compilação Android desta alteração nem comunicação de produção foi executada. Não considerar a versão 1.9.0 aprovada para publicação com base nestes testes isolados.
