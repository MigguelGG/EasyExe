# EasyExe 0.3.6

O EasyExe organiza programas Windows no Android em modo paisagem. A versão de teste oferece **console x64 experimental** e mantém a simulação separada. O alvo gráfico oficial é o [Notepad2 portátil x64](https://www.flos-freeware.ch/notepad2.html). A edição e o salvamento foram validados no Linux nativo e em ARM64 emulado com Box64, Bionic, Xvfb e registro preparado no Linux. Na 0.3.3 houve relato de janela visível no Redmi Note 8 Pro, seguida de travamento. Na 0.3.4 o teclado apareceu, mas o editor congelou e fechou no Redmi. Na 0.3.5 o relatório indicou erro X11 em OpenFont. A 0.3.6 inclui a fonte de cursor e aguarda validação física. A Alpha pública continua pendente.

## O que funciona

| Recurso | Estado |
| --- | --- |
| Biblioteca e perfis | Importação via seletor Android, cópia privada por item, persistência em JSON, atalhos da Home e exclusão com confirmação. |
| EXECUTAR | Registra a simulação em LOGS. Os perfis SAFE, OPTIMIZED e DEVEASY são metadados nesta versão. |
| DevEasy | Cria o Workspace privado e mostra um catálogo estático. Sem downloads ou ambiente Linux de desenvolvimento. |
| Diagnósticos | ELF ARM64, Box64 x86-64 estático com interpretador ou Dynarec e ELF dinâmico com biblioteca compartilhada. |
| Wine Lab | Wine 10.0 e prefixo mínimo de console. O console interno passou no Redmi na 0.2.9. O wineboot completo segue pendente no Android. |
| CONSOLE X64 | Executa EXEs de console após confirmação do usuário. Teste de pai e filho aprovado em ARM64 emulado. Validação física desta versão pendente. |
| NOTEPAD2 X64 | Em CONFIG, o APK integrado prepara automaticamente Box64, Wine, o editor e o servidor 2D interno. [Roteiro de teste e limitações](docs/redmi-036.md). Teclado integrado experimental. |
| Atualizações | Consulta manual de Releases estáveis do GitHub. Sem atualização em segundo plano. |

Veja [o guia da janela X11 e os resultados da 0.3.1](docs/x11.md), [os testes da versão 0.3.0](docs/notepad2.md), [o histórico do Wine](docs/wine.md), [arquitetura do runtime](docs/runtime.md) e [teste Unix](docs/unix.md).

## Teste do Notepad2 no APK integrado 0.3.6

Em [Actions → EasyExe integrado](https://github.com/MigguelGG/EasyExe/actions/workflows/integrado.yml), baixe o artefato **EasyExe-Integrado** de uma execução aprovada. Extraia e instale apenas **EasyExe-Integrado.apk** em Android 10 ou superior com sistema ARM64. Reserve cerca de 400 MiB antes de instalar. Abra **CONFIG → NOTEPAD2 X64 → ABRIR**. Não precisa de conta, chave, rede, Termux, Python, ZIP externo ou APK complementar. O primeiro uso extrai os gráficos sob demanda e cadastra o editor em **INSTALADOS**. O botão **EXECUTAR** comum continua simulado. Para reabrir o texto, use de novo a ação de CONFIG.

O teste é limitado a dez minutos. Use **TECLAS** para o teclado integrado e **Fn** para as teclas especiais. Salve com **CTRL+S** e use **FECHAR**. Reserve **ENCERRAR** para travamentos. As duas últimas sessões ficam salvas localmente com até 20 amostras cada. O diagnóstico pode conter endereços e registradores numéricos de falhas. Revise-o antes de compartilhar. Se o app fechar, exporte o relatório em CONFIG antes de iniciar outro teste. Excluir o item apaga o documento. Se não aparecer a janela, verifique **LOGS**, encerre e exporte o diagnóstico. O APK integrado de teste usa o pacote dev.easyexe.lab. O fluxo padrão abaixo continua gerando a edição modular.

## Requisitos e instalação da edição modular

- O app principal requer Android 8 (API 26) ou superior. O diagnóstico ARM64 exige sistema e processo ARM64 de 64 bits.
- Os módulos opcionais requerem Android 10 (API 29) ou superior em ARM64. Para testar o prefixo com o console externo, atualize o EasyExe e o **Box64 0.4.4-7**. Para gráficos use o Wine Lab 10.0-4 da mesma compilação. Não há requisito de root, QEMU no aparelho ou GPU específica.
- Reserve cerca de 40 MiB para o Box64, extração e diagnóstico, além do app, do Wine Lab opcional e do espaço para cada arquivo importado. O sistema pode exigir mais espaço. O app reserva 8 MiB livres. O primeiro teste de prefixo precisa de mais 18 MiB para os dados compartilhados e uma cópia temporária de ntdll.so.

**Versões públicas.** Quando disponíveis, use somente as [Releases oficiais](https://github.com/MigguelGG/EasyExe/releases). Baixe `EasyExe.apk` e, se desejar, `EasyExe-Box64.apk` e `EasyExe-Wine-Lab.apk` da mesma versão. Confira os arquivos em `SHA256SUMS`. Abra os APKs no Android, revise a origem e confirme a instalação de cada um. Os complementos aparecem nas configurações de aplicativos, sem ícone no launcher. O arquivo de fontes do Wine é para consulta e redistribuição. Ele não precisa ir para o telefone.

**APKs de teste.** Com acesso ao repositório, abra [Actions → EasyExe Debug](https://github.com/MigguelGG/EasyExe/actions/workflows/easyexe.yml) e escolha uma execução bem-sucedida da `main`. Em **Artifacts**, baixe **EasyExe** e os opcionais **EasyExe-Box64** e **EasyExe-Wine-Lab** da mesma execução. Extraia `app-debug.apk`, `box64-debug.apk` e `wine-debug.apk`. O último artefato também contém o código-fonte correspondente do Wine. Não instale artefatos internos sem assinatura.

**Antes de atualizar**, confira a assinatura. O Android exige a mesma identidade de assinatura para atualizar cada pacote. O EasyExe exige que os módulos tenham a assinatura do app. A chave Debug do Actions pode mudar a cada execução. A troca entre Debug e Release também pode exigir reinstalação. **Desinstalar o app principal apaga a biblioteca, os prefixos e o Workspace privados.** Preserve os originais e os dados importantes antes de decidir reinstalar. Não há migração automática.

Em **CONFIG → VERIFICAR ATUALIZAÇÕES**, o app consulta a API pública do GitHub por HTTPS, sem token, e compara a última tag estável `vX.Y.Z` com a versão instalada. Não envia arquivos ou diagnósticos. O GitHub recebe a conexão de rede. Uma versão mais nova habilita **ABRIR RELEASE** no navegador. O usuário escolhe o download e o Android confirma a instalação. Repositório privado ou sem lançamentos públicos pode retornar 404. Falhas de rede e limites de acesso aparecem na tela.

## Uso e diagnósticos individuais (opcionais)

1. Em **INSTALAR**, escolha um .exe ou .msi não vazio. O app valida a extensão e copia o arquivo para `filesDir/prefixes/<UUID>`. O índice fica em `filesDir/library.json`. A pasta por item ainda não contém um Windows inicializado.
2. Em **INSTALADOS**, selecione um item, ajuste perfil e arquitetura e confirme o atalho no launcher, se suportado. Ele abre o item pelo identificador. **DELETAR** remove a cópia e desativa o atalho. O original permanece intacto.
3. Em **CONFIG**, use **VERIFICAR** para conferir ABI, espaço e componentes. **TESTAR ARM64** deve retornar 42, com uma mensagem intencional em stderr.
4. Na edição modular instale o módulo Box64. Toque em **PREPARAR BOX64** e **TESTAR x86-64**. O teste interpretado exige `easyexe-x86_64/1` e saída 37. Após aprovação na sessão, **TESTAR UNIX** exige `easyexe-unix/1` e saída 38. **TESTAR DYNAREC** valida separadamente a execução de código recompilado, com saída 37.
5. Depois de atualizar o Box64, prepare o módulo novamente. Com o Wine Lab instalado e o interpretador aprovado, use **TESTAR WINE**. Procure em **LOGS** a versão exata, o marcador do interpretador, saída 0 e ausência de timeout. Depois toque em **TESTAR SERVIDOR** e **TESTAR PREFIXO**. Para comparar, execute **TESTAR DYNAREC** e **PREFIXO DYNAREC** na mesma sessão. Cada modo usa um prefixo isolado e ambos compartilham as DLLs verificadas. A versão do servidor deve aparecer em stderr. O teste seguinte acompanha o servidor e o cliente separadamente. Para o prefixo mínimo, confira servidor 0, registro presente, saída `easyexe-windows-x64/1`, código 47 e ausência de timeout. Repita depois de fechar o app e revalidar o interpretador. O diagnóstico de console é independente do wineboot completo. Use **REMOVER PREFIXO DE TESTE** para excluir os dois prefixos experimentais. Nenhum teste requer importar um .exe.
6. No Redmi Note 8 Pro, Galaxy A22 e Galaxy S21 FE, siga o [roteiro de validação física](docs/wine-loader.md#teste-no-redmi). Confira no relatório a instalação do tratador de sinais, a consulta de afinidade e as respostas do servidor.
7. **ENCERRAR** cancela o processo de diagnóstico. **EXPORTAR RELATÓRIO** grava até 4 KiB com hardware, versões, tempo, timeout, etapas de comunicação e, quando disponíveis, sinal e quadros técnicos da pilha, sem caminhos, identificadores pessoais ou texto bruto dos processos. LOGS guarda até 500 eventos em memória. **LIMPAR** apaga o histórico e as medições da sessão.
8. Na edição modular, **GERENCIAR WINE** e **GERENCIAR MÓDULO** abrem a página do Android para remover o respectivo APK. **LIMPAR DADOS OPCIONAIS** remove preparação e cache, preservando os APKs, os itens e o Workspace.

### Primeiro EXE externo

O artefato **EasyExe-child-x64** do Actions contém um teste próprio de 2.560 bytes. O [código-fonte](experiments/wine/child.c) chama CreateProcessW e verifica o código real do filho. Depois de validar o interpretador em CONFIG, importe esse arquivo e use **CONSOLE X64 → EXECUTAR NO WINE**. Confira em LOGS `easyexe-child-x64/1 exit=83`, console 0 e servidor 0. Feche, reabra e repita. Veja o [roteiro e os bloqueios](docs/notepad2.md).

**Use apenas executáveis confiáveis.** O programa pode acessar os dados e a rede do EasyExe. Prefixos separados não são uma sandbox. O console aceita PE32+ AMD64 de subsistema console, sem argumentos, entrada interativa ou suporte a instaladores. O conjunto mínimo de DLLs limita a compatibilidade. O console recusa EXEs gráficos e mantém a simulação de MSI. Não houve publicação de Alpha.

## Compilar e verificar

Use o Gradle Wrapper, JDK 17, SDK Android 35, Build Tools 35.0.0 e NDK r28c (28.2.13676358). Configure `ANDROID_HOME` ou `sdk.dir` em `local.properties`. Para compilar apenas o app e rodar os testes locais sem laboratório, use `./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug`. No Windows use `gradlew.bat`. Os ensaios opcionais são ignorados sem seus parâmetros.

Para todos os módulos, use Linux x86-64 Debian/Ubuntu com glibc 2.34+ em `/lib/x86_64-linux-gnu/libc.so.6`, Bash, Python 3, CMake, Ninja, curl, patch, tar, xz, dpkg-deb, sha256sum, unzip, qemu-user e e2fsprogs. O laboratório usa a Bionic do AOSP Android 14. O Gradle baixa o fonte fixado do Box64. A opção `-PwineLab=true` habilita o módulo experimental e seus arquivos Debian. Os scripts verificam SHA-256. Para reutilizar downloads, defina `BOX64_ARCHIVE` e `WINE_DEBS` com caminhos absolutos conforme [a receita](wine/prepare.sh).

```bash
export PATH="/usr/sbin:$PATH"
lab="$(mktemp -d)"
bash experiments/box64/prepare-bionic.sh "$lab/bionic"
./gradlew clean --max-workers=2 -PwineLab=true \
  -PprobeQemu="$(command -v qemu-aarch64)" -Pbox64Sysroot="$lab/bionic" \
  :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:assembleDebugAndroidTest \
  :box64:assembleDebug :box64:lintDebug :wine:assembleDebug :wine:lintDebug
bash experiments/box64/verify-apks.sh app/build/outputs/apk/debug/app-debug.apk \
  box64/build/outputs/apk/debug/box64-debug.apk wine/build/outputs/apk/debug/wine-debug.apk
```

O [workflow](.github/workflows/easyexe.yml) roda após push na `main`, manualmente ou em tags `v*`. Apenas um push de tag pode gerar **rascunho** de Release. A assinatura persistente e a revisão manual estão descritas no [guia de lançamento](docs/releases.md).

Em aparelho de desenvolvimento sem dados importantes, `./gradlew :app:connectedDebugAndroidTest` roda a instrumentação ARM64. Com `:box64:installDebug` da mesma compilação, acrescente um argumento por vez, como `-Pandroid.testInstrumentationRunnerArguments.unix=true`, `box64=true` ou `box64Dynarec=true` com o mesmo prefixo. A instrumentação pode remover o app ao final. Teste o Wine manualmente.

## Contribuição

Abra uma issue com a versão, modelo, Android, ABI, etapas, resultado esperado e observado. Revise o relatório antes de anexá-lo. Evite dados pessoais e binários de terceiros. Envie uma alteração por pull request com testes reproduzíveis e indique o ambiente usado. Preserve a separação entre Compose/MVVM, repositório local e serviços do runtime. Mudanças em componentes externos devem documentar versão, origem, integridade, licença e custo de armazenamento.

## Licenças

O código próprio usa [MIT](LICENSE). A [fonte cursor do X.Org](licenses/X11-cursor.txt) declara os glifos livres de restrições. A fonte [DejaVu Sans Mono](licenses/DejaVu-font.txt) e as dependências mantêm suas licenças. Kotlin, AndroidX e Compose usam Apache-2.0. O módulo Box64 0.4.4 inclui [avisos MIT e de terceiros](box64/src/main/assets/BOX64-NOTICES.txt). Wine 10.0 usa LGPL-2.1 ou posterior, libunwind usa Expat e liblzma usa 0BSD. Distribua os fontes correspondentes junto do Wine Lab. Consulte [dependências e avisos](docs/wine.md). O APK integrado contém a distribuição portátil original do Notepad2 4.2.25 x64 e a licença do autor. Veja [componentes e avisos](docs/notepad2-android.md).
