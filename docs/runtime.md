# EasyExe v0.2.3 — diagnóstico do runtime

> Este documento registra a base da v0.2.3. A [v0.2.4](wine.md) acrescenta um terceiro APK opcional, o diagnóstico fixo do carregador Wine e adaptações da libc no Box64.

## Escopo

O APK principal executa um [ELF Linux ARM64 próprio](../app/src/main/native/probe.S). O módulo opcional **EasyExe Box64** acrescenta a tradução do [teste x86-64 estático](../experiments/box64/probe-x86_64.S) e do [teste Unix dinâmico](unix.md). Os dois diagnósticos originais usam apenas `write` e `exit`. O novo teste também requer resolução de símbolos e abertura de biblioteca. Assim é possível testar a criação de processos e a tradução de instruções sem instalar uma distribuição Linux.

O EasyExe não aceita outros ELF nem passa arquivos importados ao Box64. **EXECUTAR** em `.exe` ou `.msi` mantém a simulação de `MockRunner` da v0.1. Perfis, atalhos e importações continuam independentes dos diagnósticos. As pastas de cada item ainda não são prefixos inicializados pelo Wine.

## Empacotamento e integridade

Os dois APKs têm alvo 35. O app requer API 26 ou superior. O módulo `dev.easyexe.box64` requer API 29 ou superior e pode ser instalado e removido separadamente. Ambos usam [`useLegacyPackaging`](https://developer.android.com/guide/topics/manifest/application-element#extractNativeLibs) para que o Android extraia os arquivos de `lib/arm64-v8a/` no [`nativeLibraryDir`](https://developer.android.com/reference/android/content/pm/ApplicationInfo#nativeLibraryDir) do respectivo pacote. Os nomes `lib*.so` seguem a [convenção do Android](https://developer.android.com/ndk/guides/abis). São programas com ponto de entrada próprio, sem carga via JNI.

| Arquivo instalado | Função |
| --- | --- |
| `libeasyexe_probe.so` | Executável ARM64 independente de posição (PIE), gerado pelo [Gradle do app](../app/build.gradle.kts) sem libc nem carregador dinâmico. |
| `libeasyexe_box64.so` | PIE ARM64 compilado para Android com o NDK r28c. O carregador é `/system/bin/linker64`. As dependências diretas são `libc.so`, `libdl.so` e `libm.so`. |
| `libeasyexe_x64.so` | Convidado x86-64 estático, sem libc. O Android instala o arquivo junto do tradutor. O Box64 recebe seu caminho como único argumento e carrega o ELF. |
| `libeasyexe_unix.so` | PIE x86-64 com dependência de `libc.so.6`. Recebe o caminho absoluto da biblioteca verificada. |
| `libeasyexe_shared.so` | Biblioteca x86-64 com a função `easyexe_emit`, carregada em tempo de execução. |

O [script do módulo](../box64/build-box64.sh) confere o SHA-256 do arquivo-fonte de [Box64 v0.4.4](https://github.com/ptitSeb/box64/tree/2f130fab1d6e1a4ee8a71dc60cfdfcc839ad192a), aplica o patch de diagnóstico e compila com `ANDROID=ON`, `TERMUX=OFF`, `NOLOADADDR=ON`, `ARM_DYNAREC=ON` e `BOX32=OFF`. A compilação verifica as dependências diretas e grava a versão e os quatro hashes em `assets/box64.properties`.

Os testes exigem ABI primária `arm64-v8a` e processo de 64 bits. [AndroidRuntime](../app/src/main/java/dev/easyexe/service/runtime/AndroidRuntime.kt) verifica se o módulo está habilitado, se a [assinatura corresponde à do app](https://developer.android.com/reference/android/content/pm/PackageManager#checkSignatures(java.lang.String,%20java.lang.String)) e se `linker64` está disponível. Só então lê os metadados do APK. Use os dois APKs da mesma compilação. A [chave de depuração](https://developer.android.com/studio/publish/app-signing) pode mudar entre compilações e impedir a atualização.

[NativeCatalog](../app/src/main/java/dev/easyexe/service/runtime/Components.kt) e [Box64Package](../app/src/main/java/dev/easyexe/service/runtime/Box64.kt) verificam versão, permissão de execução, cabeçalho ELF, arquitetura e SHA-256 antes de iniciar. A assinatura identifica a origem dos metadados. Os hashes conferem a correspondência dos arquivos instalados com esses metadados.

## Processo e resultado

[RuntimeManager](../app/src/main/java/dev/easyexe/service/runtime/RuntimeManager.kt) serializa preparação, execução e limpeza. O Dynarec recompila blocos x86-64 para ARM64 durante a execução. Só fica disponível após aprovação do interpretador na mesma sessão, para a mesma versão e os mesmos hashes. Preparar novamente o módulo ou limpar os dados invalida essa aprovação.

| Teste | stdout exato | stderr exigido | Saída |
| --- | --- | --- | --- |
| ARM64 | `easyexe-probe/1 arm64-v8a\n` | Exatamente `easyexe-probe: stderr ok\n` | 42 |
| Interpretador, `BOX64_DYNAREC=0` | `easyexe-x86_64/1\n` | Linha `EasyExe: interpreter` | 37 |
| Dynarec, `BOX64_DYNAREC=1` | `easyexe-x86_64/1\n` | Linha `EasyExe: dispatch arm64` | 37 |
| Unix, `BOX64_DYNAREC=0` | `easyexe-unix/1\n` | Linha `EasyExe: interpreter` | 38 |

O [patch local](../box64/easyexe-dispatch.patch) registra a entrada no interpretador ou o despacho de um bloco para `native_prolog`. Pedir Dynarec ou criar um bloco não comprova o despacho. Todos os testes Box64 rejeitam marcador ausente, modos misturados, retorno ao interpretador (`EasyExe: fallback`) ou stderr truncado. Outras linhas de aviso são permitidas. Todos os testes exigem conclusão dentro do prazo. Uma falha ao criar o processo fica sem código de saída.

[ProcessRunner](../app/src/main/java/dev/easyexe/service/runtime/ProcessRunner.kt) usa `ProcessBuilder` sem shell, com argumentos fixos, ambiente mínimo e `HOME` e `TMPDIR` no cache privado. O app desativa [arquivos de configuração e DynaCache](https://github.com/ptitSeb/box64/blob/v0.4.4/docs/box64.pod). Fecha stdin e drena stdout e stderr em paralelo. Retém até 4 KiB por canal e registra até 16 linhas de cada um, agrupadas por canal. A ordem entre canais pode diferir da ordem original.

Após cinco segundos, cancelamento ou descarte do ViewModel, o executor solicita o término do filho direto e força o encerramento se necessário. Os testes não precisam de execução contínua em segundo plano. Wine exigirá gerenciamento de múltiplos processos, inclusive `wineserver`.

## Restrições do Android

- **Arquivos.** Desde o [Android 10 para apps com alvo 29 ou superior](https://developer.android.com/about/versions/10/behavior-changes-10#execute-permission), o app não pode chamar `execve` diretamente em arquivos da própria pasta gravável. O EasyExe inicia apenas os programas ARM64 que o instalador extraiu. Não usa root, `chmod` em downloads ou alterações de SELinux.
- **Memória.** O teste ARM64 independente dispensa JIT. **Mesmo o interpretador do Box64 pode solicitar memória anônima com leitura, escrita e execução simultâneas (RWX).** Observamos essas solicitações nos dois modos sob QEMU. Há exemplos no [código das pontes](https://github.com/ptitSeb/box64/blob/v0.4.4/src/tools/bridge.c#L56-L62) e no [alocador do Dynarec](https://github.com/ptitSeb/box64/blob/v0.4.4/src/custommem.c#L1789-L1817). A [política do AOSP 10](https://android.googlesource.com/platform/system/sepolicy/+/refs/tags/android-10.0.0_r39/public/app.te) prevê `execmem` para aplicativos. O filho herda o UID do EasyExe e permanece sujeito à [sandbox e aos filtros seccomp](https://source.android.com/docs/security/app-sandbox). O [SELinux](https://source.android.com/docs/security/features/selinux) da ROM também pode restringir a execução.
- **Páginas.** Os segmentos `LOAD` dos ELF têm alinhamento de 16 KiB. Ainda é preciso testar os mapeamentos do tradutor em um sistema com [páginas de 16 KiB](https://developer.android.com/guide/practices/page-sizes).

## Pesquisa e próximos passos

| Referência | Consequência para o EasyExe |
| --- | --- |
| [Bionic](https://android.googlesource.com/platform/bionic/+/refs/tags/android-14.0.0_r22/README.md) e [laboratório Debian](../experiments/box64/README.md) | O Box64 Debian ARM64 depende de `/lib/ld-linux-aarch64.so.1` e da glibc. O módulo usa as bibliotecas Android. Um convidado dinâmico exigiria verificar também o carregador, os símbolos e as bibliotecas esperados pelo programa x86-64. |
| [Termux](https://github.com/termux/termux-packages/wiki/Termux-execution-environment) e [compilação do Box64](https://github.com/ptitSeb/box64/blob/v0.4.4/docs/COMPILE.md) | Pacotes Termux têm prefixo, caminhos e dependências próprios. O projeto Box64 classifica a variante nativa Termux como experimental. O módulo usa a configuração Android do NDK e dispensa instalação do Termux. |
| [PRoot](https://github.com/termux/proot) e [PRoot-Distro](https://github.com/termux/proot-distro) | A tradução de caminhos com `ptrace` permite usar uma distribuição sem root real, com custo de E/S. O kernel e suas restrições permanecem os do aparelho. Isso não isola código não confiável. |
| [FEX](https://github.com/FEX-Emu/FEX) | A configuração Linux documentada requer um sistema de arquivos x86-64. Integrá-lo ao Android e armazenar esse conteúdo exigiria trabalho adicional. |
| [Wine](https://github.com/wine-mirror/wine) e [WoW64 no Wine 11](https://list.winehq.org/hyperkitty/list/wine-announce%40list.winehq.org/thread/MXULWEMXQ5C24UEJ2STHPIUHNOZ7AZPQ/) | Wine fornece o carregador PE e APIs Windows. O [novo WoW64](https://list.winehq.org/hyperkitty/list/wine-announce%40list.winehq.org/message/TB7WYKWZF4DWNQLWN3XZM2NLEAF6MKST/) permite programas de 32 bits com bibliotecas Unix de 64 bits. A tradução de CPU continua separada. O primeiro alvo Windows planejado é o 7-Zip x64. |
| [Winlator](https://github.com/brunodev85/winlator) e [notas de versão](https://github.com/brunodev85/winlator/releases) | Combina Wine, tradução de CPU, contêineres e opções gráficas. Para o EasyExe, a próxima etapa gráfica é apresentar a janela do programa no Android sem exibir um desktop. O [Turnip](https://docs.mesa3d.org/drivers/freedreno.html) atende GPUs Adreno. A Mali-G76 do Redmi exige validação com o driver disponível. |

[Hardware](../app/src/main/java/dev/easyexe/service/runtime/Hardware.kt) consulta o modelo, a versão do Android, o SoC ou a plataforma, a memória e o renderizador OpenGL ES. A identificação da GPU usa uma superfície EGL temporária e pode ficar indisponível. Os testes dos ELF independem da GPU.

## Armazenamento e entrega modular

[RuntimeStorage](../app/src/main/java/dev/easyexe/service/runtime/RuntimeStorage.kt) guarda dados compartilhados em `noBackupFilesDir/runtime-components` e temporários em `cacheDir/runtime`. Preparar o Box64 grava somente uma impressão SHA-256 da versão e dos hashes. O app reutiliza dados idênticos, verifica o espaço antes da leitura, grava por blocos e confere comprimento e hash antes da troca atômica. Atualizar exige espaço para a nova cópia. A reserva de 8 MiB para instalação de dados e diagnóstico é uma escolha do projeto.

A limpeza confirmada remove apenas essas duas pastas. Para liberar o espaço do tradutor, desinstale **EasyExe Box64** pelo Android. Desinstalar o app principal apaga seus [dados privados](https://developer.android.com/training/data-storage/app-specific), inclusive a biblioteca, os prefixos por UUID e o Workspace.

O plano para o **DevEasy** é compartilhar componentes imutáveis entre projetos e perfis, com dados graváveis separados por projeto. A seleção por ABI e dependências deve informar os tamanhos de download e instalação e validar um catálogo assinado antes de obter os dados ausentes. A API de armazenamento aceita apenas dados não executáveis. O código nativo segue em pacotes assinados, conforme as [orientações do Android](https://developer.android.com/privacy-and-security/risks/dynamic-code-loading). O app ainda não faz downloads.

## Dependências e licenças

| Escopo | Versões e licenças |
| --- | --- |
| Aplicativo | Código próprio [MIT](../LICENSE). Kotlin 2.1.20 e coroutines 1.10.2, AndroidX Core 1.16.0, Activity 1.10.1, Lifecycle 2.8.7, Compose BOM 2025.04.01 (UI 1.8.0, Material 3 1.3.2), Apache-2.0. Fonte [DejaVu Sans Mono](../licenses/DejaVu-font.txt), licença Bitstream Vera com alterações DejaVu. |
| Módulo opcional | [Box64 0.4.4](https://github.com/ptitSeb/box64/releases/tag/v0.4.4), MIT com avisos específicos por arquivo. O APK inclui [BOX64-NOTICES.txt](../box64/src/main/assets/BOX64-NOTICES.txt) com os textos e a indicação da alteração local. |
| Ferramentas | JDK Temurin 17, GPL-2.0 com Classpath Exception. Gradle 8.11.1 e Android Gradle Plugin 8.9.2, Apache-2.0. SDK 35 e Build Tools 35.0.0 sob os [termos do SDK](https://developer.android.com/studio#downloads). [NDK](https://developer.android.com/ndk/guides/other_build_systems) r28c 28.2.13676358, avisos em NOTICE e NOTICE.toolchain, incluindo LLVM com exceção LLVM. |
| Testes | JUnit 4.13.2 (EPL-1.0), Robolectric 4.14.1 (MIT), AndroidX Test Runner 1.6.2 e ext-junit 1.2.1 (Apache-2.0), org.json 20250107 (domínio público segundo o POM). [QEMU em modo usuário](https://www.qemu.org/docs/master/user/main.html) 10.0.13 local, GPL-2.0 com arquivos sob licenças próprias. |
| Laboratório Debian | Box64 0.4.3, pacote Debian 0.4.3-3+dfsg-1, MIT e arquivos Expat/Zlib. glibc 2.41-11cross1, LGPL-2.1+ com exceções por arquivo. Esses pacotes ficam fora dos APKs. |
| Somente pesquisa | [Wine](https://github.com/wine-mirror/wine/blob/master/LICENSE) LGPL-2.1+, [FEX](https://github.com/FEX-Emu/FEX/blob/main/LICENSE) MIT, [Winlator](https://github.com/brunodev85/winlator) LGPL-2.1, [Termux app](https://github.com/termux/termux-app/blob/master/LICENSE.md) GPL-3.0-only com exceções, [PRoot](https://github.com/termux/termux-packages/blob/master/packages/proot/build.sh) GPL-2.0, [PRoot-Distro](https://github.com/termux/proot-distro/blob/master/LICENSE) GPL-3.0. Cada pacote, prefixo, sistema de arquivos ou driver exige revisão antes de eventual redistribuição. |

## Critérios de validação

Com os ELF extraídos do APK, QEMU 10.0.13 em modo usuário com Bionic do AOSP Android 14 executou os dois modos com os modelos de CPU Cortex-A53, A55 e A76. Nos seis casos houve stdout exato, marcador esperado e saída 37. O carregador avisou que faltava `/linkerconfig/ld.config.txt` no ambiente de laboratório. A [Bionic do AOSP](https://android.googlesource.com/platform/bionic/+/master/libc/NOTICE) é usada no host sob licenças por arquivo, incluindo BSD. Na compilação local, usamos CMake 3.31.6 (BSD-3-Clause) e Ninja 1.11.1 (Apache-2.0). O [teste de integração opcional](../app/src/test/java/dev/easyexe/Box64Test.kt) usa os arquivos extraídos do APK do módulo.

QEMU encaminha as chamadas ao kernel Linux do computador. O ensaio não mede desempenho no telefone nem valida o instalador, as permissões entre pacotes ou a ROM. Os testes em aparelho de [ARM64](../app/src/androidTest/java/dev/easyexe/NativeProbeTest.kt) e [Box64](../app/src/androidTest/java/dev/easyexe/Box64DeviceTest.kt) estão descritos no [README](../README.md). O diagnóstico enviado do Redmi Note 8 Pro com Android 10 confirma os três testes da v0.2.2. O [novo teste Unix da v0.2.3](unix.md) ainda precisa de validação física.
