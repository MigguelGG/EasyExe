# EasyExe v0.2.1

Aplicativo Android em paisagem para organizar executáveis Windows. A v0.2.1 introduz um diagnóstico nativo de Linux ARM64. **EXECUTAR** em arquivos `.exe` ou `.msi` continua gerando eventos de simulação. Wine e tradutores não acompanham o APK.

## Testar no Redmi Note 8 Pro

1. Abra **CONFIG**, role até **DIAGNÓSTICO LINUX ARM64** e confira a ABI, o estado do ELF e o espaço disponível. Você pode testar com a biblioteca vazia.
2. Toque em **TESTAR ARM64**. O app inicia o executável incluído no APK, sem rede, root ou acesso à GPU. Durante a execução, **ENCERRAR** cancela o teste.
3. Em **VER LOGS**, confira o evento de stdout `easyexe-probe/1 arm64-v8a`, o de stderr `easyexe-probe: stderr ok` e `exit=42`. Essa mensagem de stderr é intencional. A aprovação exige os três resultados do processo. Se o teste falhar, guarde os eventos da sessão antes de fechar o app.
4. Em uma ABI incompatível, o comando fica desabilitado. Se houver componentes opcionais ou cache, a opção de limpeza em **CONFIG** preserva a biblioteca, os prefixos e o Workspace.

Veja [arquitetura, pesquisa, dependências e limitações](docs/runtime.md) e o [experimento separado com Box64 em Linux](experiments/box64/README.md).

## Baixar o APK pelo GitHub Actions

1. Entre no GitHub com uma conta que tenha acesso ao repositório e abra [Actions → EasyExe Debug](https://github.com/miguelamorimsilva380-boop/EasyExe/actions/workflows/easyexe.yml).
2. Escolha uma execução concluída com sucesso na branch `main`. Confira o commit para identificar a versão.
3. Em **Artifacts**, clique em **EasyExe**. Extraia o ZIP e abra `app-debug.apk` no Android 8.0 ou superior.

Cada atualização da `main` inicia uma compilação. Para gerar um novo APK manualmente, abra o mesmo workflow, clique em **Run workflow**, selecione `main` e confirme. Essa opção requer acesso de escrita. O APK de depuração só é publicado após a compilação, os testes unitários e o Lint passarem.

## Compilar

Use JDK 17 e Android SDK 35 com Build Tools 35.0.0 e NDK lado a lado 28.2.13676358 (r28c). Abra a raiz no Android Studio ou indique o SDK por `ANDROID_HOME` ou pela propriedade `sdk.dir` de `local.properties`. O Gradle Wrapper acompanha o projeto.

```sh
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest :app:lintDebug
```

No Windows, use `gradlew.bat`. A primeira compilação baixa dependências. Os testes de interface usam a imagem Android 15 do Robolectric. O APK de depuração é gerado em `app/build/outputs/apk/debug/app-debug.apk`. Requer Android 8.0 (API 26) ou superior.

O workflow usa QEMU no runner Linux e testa o ELF diretamente do APK. Para reproduzir em Linux com `qemu-user` instalado, execute na raiz do projeto

```sh
./gradlew -PprobeQemu="$(command -v qemu-aarch64)" :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:assembleDebugAndroidTest
```

Sem o parâmetro `-PprobeQemu`, o teste de integração emulado é ignorado. O APK de instrumentação é separado do APK de uso normal. Para testar a instalação e as permissões reais em um Android ARM64 conectado via ADB, use `./gradlew :app:connectedDebugAndroidTest`. O workflow apenas compila esse teste instrumentado.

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
