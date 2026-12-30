# EasyExe v0.2.3 · Fase 2.3

O EasyExe organiza executáveis Windows no Android em modo paisagem. O APK principal inclui o diagnóstico ARM64. O módulo experimental Box64 traduz dois testes Linux x86-64 do pacote assinado, um estático e outro dinâmico. **A execução de .exe e .msi continua simulada.** O 7-Zip para Windows ainda depende da futura integração do Wine.

## Baixar e instalar

1. Entre no GitHub com acesso ao repositório. Em [Actions → EasyExe Debug](https://github.com/MigguelGG/EasyExe/actions/workflows/easyexe.yml), escolha uma execução bem-sucedida da branch `main`.
2. Em **Artifacts**, baixe **EasyExe** e extraia `app-debug.apk`. Para testar x86-64, baixe também **EasyExe-Box64** e extraia `box64-debug.apk` **da mesma execução**.
3. Instale o app principal (Android 8 ou superior) e, se desejar, o módulo (Android 10 ou superior, ARM64). O módulo aparece nos aplicativos das configurações do Android, sem ícone adicional no launcher. Execute os testes pelo EasyExe.

A chave de depuração pode mudar entre execuções do GitHub Actions. Uma assinatura diferente pode impedir a atualização ou o reconhecimento do módulo. Preserve os seus arquivos antes de considerar uma reinstalação. Desinstalar o **EasyExe principal** apaga a biblioteca, os prefixos e o Workspace privados.

## Testar no aparelho

1. Abra **CONFIG** e toque em **VERIFICAR**. Confira a ABI, o espaço livre e a situação dos componentes. Nenhuma importação é necessária. O aplicativo não exige root, QEMU, distribuição Linux ou driver gráfico específico.
2. **TESTAR ARM64** deve produzir `easyexe-probe/1 arm64-v8a` em stdout, `easyexe-probe: stderr ok` em stderr e `exit=42`. A segunda mensagem é intencional.
3. Em **BOX64 / LINUX x86-64**, toque em **PREPARAR BOX64**. A preparação verifica o módulo e registra seus hashes, sem copiar os binários.
4. Toque em **TESTAR x86-64**. Procure em **LOGS** a linha `easyexe-x86_64/1`, o marcador `EasyExe: interpreter`, `exit=37` e `timeout=false`. O teste começa com o Dynarec desativado.
5. Após a aprovação do interpretador, toque em **TESTAR UNIX**. O teste dinâmico usa o interpretador e abre uma biblioteca x86-64 do módulo. Confira `easyexe-unix/1`, `exit=38` e `timeout=false`. Uma versão anterior do módulo pode oferecer só os testes estáticos. Consulte o [relatório da Fase 2.3](docs/unix.md).
6. Se o interpretador passar nesta sessão, **TESTAR DYNAREC** inicia um processo separado. Exige a mesma saída e o marcador `EasyExe: dispatch arm64`. Retorno ao interpretador, execução ambígua ou prazo excedido reprovam o teste. **ENCERRAR** cancela o processo.
7. **EXPORTAR RELATÓRIO** grava até 4 KiB no documento escolhido. Inclui versão, modelo, Android, ABI, plataforma ou SoC, renderizador OpenGL ES, RAM, espaço livre e o último estado de cada teste com tempo, timeout e código de saída quando disponíveis. Omite identificadores, caminhos, arquivos, eventos da biblioteca e texto bruto dos processos. **LIMPAR** em LOGS apaga os resultados da sessão.

O instalador Android verifica o armazenamento dos APKs. Na compilação Debug local, o APK principal ocupou 9,37 MiB e o módulo 5,54 MiB. Os quatro arquivos nativos do módulo somam cerca de 21,46 MiB após a extração. Reserve cerca de 40 MiB para o módulo e o teste, além do app principal. A preparação grava menos de 200 bytes de conteúdo e exige margem livre de 8 MiB. **LIMPAR DADOS OPCIONAIS** remove preparação e cache. **GERENCIAR MÓDULO** abre os detalhes do Android para desinstalar somente EasyExe Box64.

**Teste Unix pendente em aparelho.** A v0.2.2 passou nos testes ARM64 e x86-64 estáticos do Redmi Note 8 Pro. No Redmi Note 8 Pro com Android 10, no S21 FE e no tablet Samsung, confira a variante real no relatório. Repita o teste do interpretador e execute o novo teste Unix. Registre qualquer falha do instalador, carregador ou mapeamento de memória. Confirme que o diagnóstico ARM64 continua disponível após remover o módulo. Consulte [arquitetura, restrições e licenças](docs/runtime.md).

## Compilar e verificar

Use o Gradle Wrapper com JDK 17, Android SDK 35, Build Tools 35.0.0 e NDK r28c (28.2.13676358). Configure `ANDROID_HOME` ou `sdk.dir` em `local.properties`. Para compilar somente o aplicativo, use `./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug`. No Windows use `gradlew.bat`. Os testes de interface usam Robolectric com API 35.

Para compilar o módulo use Linux x86-64 com glibc 2.34 ou superior em `/lib/x86_64-linux-gnu/libc.so.6`, Bash, Python 3, CMake, Ninja, curl, patch, tar e sha256sum. A tarefa `:box64:assembleDebug` obtém o fonte por commit e confere seu hash. Para usar uma cópia local, defina `BOX64_ARCHIVE` com o caminho absoluto do mesmo tar.gz. O laboratório precisa ainda de qemu-user, e2fsprogs e unzip.

```bash
export PATH="/usr/sbin:$PATH"
lab="$(mktemp -d)"
bash experiments/box64/prepare-bionic.sh "$lab/bionic"
./gradlew clean --max-workers=2 -PprobeQemu="$(command -v qemu-aarch64)" \
  -Pbox64Sysroot="$lab/bionic" :app:assembleDebug :app:testDebugUnitTest \
  :app:lintDebug :app:assembleDebugAndroidTest :box64:assembleDebug :box64:lintDebug
bash experiments/box64/verify-apks.sh
```

Cada push na `main` ou **Run workflow** inicia a compilação. O [workflow](.github/workflows/easyexe.yml) verifica as assinaturas e o conteúdo antes de publicar. A suíte extrai os ELF dos APKs e usa QEMU em modo usuário no Linux com [Bionic do AOSP](experiments/box64/README.md). Sem os parâmetros de laboratório, os ensaios opcionais são ignorados. O APK de instrumentação é compilado no CI.

Em um Android ARM64 conectado via ADB, o teste padrão é `./gradlew :app:connectedDebugAndroidTest`. Para incluir o módulo e o teste opcional de Dynarec em um aparelho de desenvolvimento, use o mesmo par de APKs locais.

```bash
./gradlew :box64:installDebug
./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.box64=true
./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.box64Dynarec=true
./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.unix=true
```

Use um aparelho ou perfil de teste sem dados importantes. A instrumentação do Gradle pode remover o aplicativo ao terminar.

## Fluxo

1. Em **CONFIG**, defina SAFE ou OPTIMIZED para as próximas importações.
2. Em **INSTALAR**, escolha um arquivo pelo seletor de documentos do Android. O app confere a extensão e rejeita arquivos vazios. O conteúdo do binário e a arquitetura não são analisados.
3. Em **INSTALADOS**, selecione um item. **CONFIG/PERFIL** ajusta o perfil e a arquitetura (Auto, x86 ou x64). **EXECUTAR** registra a simulação. Toque no log inferior para abrir **LOGS**.
4. Toque em **ATALHO NA HOME** e confirme no launcher, se solicitado. O atalho abre o EasyExe no item indicado por `target_id`. A fixação exige um launcher compatível. **DELETAR** pede confirmação, exclui a cópia e o prefixo e desativa o atalho.
5. **DEVEASY** mostra a pasta de trabalho e um catálogo estático. As etiquetas de download são informativas.

## Estrutura e armazenamento

- `MainActivity` recebe intents e o resultado de `OpenDocument`. Em `ui`, o `MainViewModel` expõe o estado via StateFlow e coordena as cinco abas Compose Material 3.
- `data/TargetRepository` salva o índice e o perfil padrão em `filesDir/library.json` por substituição atômica. A cópia fica em `filesDir/prefixes/<UUID>/target.exe` ou `target.msi`. O nome original é metadado. Arquivos homônimos têm prefixos independentes.
- O app precisa de espaço livre para uma cópia de cada importação. A origem do documento permanece intacta. Desinstalar o app apaga os dados privados, inclusive `filesDir/Workspace`.
- `service/MockRunner` emite eventos. O diagnóstico em `service/runtime` registra as saídas reais do ELF e o resultado da validação. O histórico contém até 500 eventos em memória, e o último estado de cada item persiste no índice.
- `util` concentra a leitura de metadados pelo SAF e a integração com `ShortcutManagerCompat`.

## Verificação em aparelho

Importe um arquivo de cada extensão. Reabra o app após encerrá-lo, confirme os perfis, fixe os dois atalhos e verifique a seleção ao abrir cada um com o app fechado e já aberto. Remova um dos itens e confira o outro e os arquivos de origem. Esse teste cobre o comportamento específico do provedor de documentos e do launcher do aparelho.
