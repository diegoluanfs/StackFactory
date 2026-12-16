# StackFactory — QualityLab único

Execute a partir da raiz do projeto, no PowerShell:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\tools\qualitylab\FINALIZAR.ps1 -Serial emulator-5554
```

Acrescente `-SomenteJVM` para testar resiliência sem o Android, ou `-HomologacaoLonga` para os testes prolongados. Use emulador dedicado, offline e sem conta real autenticada. Os testes mantêm os critérios anteriores e não geram AAB. Gere e assine o AAB somente no Android Studio.

`tools/qualitylab/` contém os executores, manifestos e fixtures históricas necessárias aos testes de integridade (`payload/` e `account-baseline/`); não são outros projetos nem fontes compiladas pelo Gradle. `app/`, `gradle/` e os arquivos da raiz continuam sendo a fonte de verdade. Não execute os instaladores históricos do arquivo morto.

Resultados novos: `.qualitylab/reports/`; backups: `.qualitylab/backups/`; temporários próprios: `.qualitylab/tmp/`; entregas/relatórios anteriores: `.qualitylab/archive/`. Esses dados locais são ignorados pelo Git; não compartilhe logs, AABs, mapeamentos ou backups sem revisão. O Android Studio, Gradle, SDK, JDK, Firebase CLI e caches de terceiros continuam nos seus locais normais do sistema. Não mover configurações, SDKs ou credenciais globais.

Para validar novamente a organização sem mover arquivos, execute `py -3.12 .\tools\qualitylab\organizar.py --project .`. Para mover entregas conhecidas remanescentes, acrescente `--move` (feche executores antigos antes). Nenhuma alteração de código Android é feita pelo organizador. Se o manifesto não corresponder, consulte o relatório antes de qualquer correção. Uma divergência pode representar alterações legítimas, não corrupção. Nenhum arquivo desconhecido é removido.

Os README e diffs anteriores são documentação histórica; os comandos de execução atuais estão neste arquivo. `CONSOLIDAR.ps1` encaminha a FINALIZAR; o antigo gerador CLI de AAB foi desativado.
