# EasyExe 0.1

Utilitário Android em paisagem para organizar arquivos Windows e configurar perfis por item. Esta fase simula a execução. O botão **EXECUTAR** acrescenta eventos com código de saída simulado e salva o estado do item. Nenhum processo Windows é iniciado.

## Baixar o APK pelo GitHub Actions

1. Entre no GitHub com uma conta que tenha acesso ao repositório e abra [Actions → EasyExe Debug](https://github.com/miguelamorimsilva380-boop/EasyExe/actions/workflows/easyexe.yml).
2. Escolha uma execução concluída com sucesso na branch `main`. Confira o commit para identificar a versão.
3. Em **Artifacts**, clique em **EasyExe**. Extraia o ZIP e abra `app-debug.apk` no Android 8.0 ou superior.

Cada atualização da `main` inicia uma compilação. Para gerar um novo APK manualmente, abra o mesmo workflow, clique em **Run workflow**, selecione `main` e confirme. Essa opção requer acesso de escrita. O APK de depuração só é publicado após a compilação, os testes unitários e o Lint passarem.

## Compilar

Use JDK 17 e Android SDK 35 com Build Tools 35.0.0. Abra a raiz no Android Studio ou indique o SDK por `ANDROID_HOME` ou pela propriedade `sdk.dir` de `local.properties`. O Gradle Wrapper acompanha o projeto.

```sh
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest :app:lintDebug
```

No Windows, use `gradlew.bat`. A primeira compilação baixa dependências. Os testes de interface usam a imagem Android 15 do Robolectric. O APK de depuração é gerado em `app/build/outputs/apk/debug/app-debug.apk`. Requer Android 8.0 (API 26) ou superior.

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
- `service/MockRunner` emite eventos. O histórico contém até 500 eventos em memória, e o último estado de cada item persiste no índice.
- `util` concentra a leitura de metadados pelo SAF e a integração com `ShortcutManagerCompat`.

## Verificação em aparelho

Importe um arquivo de cada extensão. Reabra o app após encerrá-lo, confirme os perfis, fixe os dois atalhos e verifique a seleção ao abrir cada um com o app fechado e já aberto. Remova um dos itens e confira o outro e os arquivos de origem. Esse teste cobre o comportamento específico do provedor de documentos e do launcher do aparelho.
