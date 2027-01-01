# Notepad2 no Redmi • 0.3.3

## O que medir

No Redmi Note 8 Pro (Android 10), a 0.3.2 registrou seis conexões aceitas, dois PutImage e nenhum erro X11. O cliente terminou em 12.380 ms com saída 159 e o servidor com 0, sem timeout. O relatório não continha siginfo. A soma 128 + 31 é compatível com SIGSYS, mas um processo também pode sair explicitamente com 159.

O rastreamento de nomes de chamadas ARM64 no laboratório identificou shmget, shmat, shmdt e shmctl no processo do Notepad2 ao iniciar a renderização. No [Wine 10.0](https://gitlab.winehq.org/wine/wine/-/blob/wine-10.0/dlls/winex11.drv/bitblt.c), create_shm_image pede um segmento privado **antes** de XShmAttach. Na falta do segmento o Wine pode usar XCreateImage e XPutImage. A [política de apps do AOSP 10](https://android.googlesource.com/platform/bionic/+/android-10.0.0_r1/libc/) combina SYSCALLS.TXT, SECCOMP_WHITELIST_APP e COMMON, descontando BLACKLIST_APP e COMMON, para arm64 e lp64. A política não inclui esse grupo SysV. A chamada inicial shmget (194 em ARM64) é a principal hipótese. O kernel do aparelho e o código de saída anterior ainda não fornecem confirmação direta.

## Mudanças

- O adaptador do Box64 para Wine 10 com DISPLAY informa ENOSYS para shmget privado. O servidor interno não implementa MIT-SHM. Nenhum filtro Android é alterado. O caminho de statx na API 29 também informa ENOSYS para permitir o uso das alternativas de libc.
- Se o sinal chegar ao monitor de SIGSYS do Box64, o handler nativo registra PID, TID e código. Em SYS_SECCOMP, inclui arquitetura e número da chamada antes de encerrar com o sinal. O parser distingue cliente principal e filhos pelo primeiro marcador do processo. Uma saída sem marcador continua inconclusiva. Os relatórios não contêm argumentos, texto ou caminhos.
- O módulo gráfico usa wine.inf verificado do Debian 10.0~repack-6, preservando a data de distribuição correspondente ao registro inicial. O Notepad2 usa /n e /f0 para abrir uma instância sem depender de INI. O registro continua pré-preparado. Wineboot completo a frio e todos os serviços Windows seguem pendentes.
- O X11 registra separadamente o mapeamento de WM_CLASS notepad2.exe e a recepção de pixels nessa janela. Um contador positivo não garante exibição no Android. Redimensionar uma janela solicita nova pintura. Saída 0 sem alteração do documento não aprova o teste.

## O que mudou na abertura da janela

No lançamento direto, o laboratório reproduziu duas conexões, zero imagens e saída 0 sem edição. O Wine registrou `nodrv_CreateWindow`. A mensagem de que o Explorer não iniciou é o erro padrão de [driver.c](https://gitlab.winehq.org/wine/wine/-/blob/wine-10.0/dlls/win32u/driver.c). O processo já tinha carregado winex11.drv. [winstation.c](https://gitlab.winehq.org/wine/wine/-/blob/wine-10.0/dlls/win32u/winstation.c) espera no máximo 10 s pelo Explorer no lançamento implícito.

O [ajuste de inicialização](https://github.com/MigguelGG/EasyExe/commit/a0d83b7b7458e5328834b4ed708d01cb2f4b62e2) usa `explorer.exe /desktop C:\Notepad2.exe /n /f0 C:\editor.txt` somente no ensaio gráfico. Sem nome e resolução de desktop virtual, o [Explorer do Wine](https://gitlab.winehq.org/wine/wine/-/blob/wine-10.0/programs/explorer/desktop.c) prepara o driver antes de criar o processo do editor. O objetivo é exibir somente a janela do editor. O código de saída coletado é do **Explorer**. O Notepad2 é um filho, sem código de saída individual confirmado.

## Validação da 0.3.3

- Compilação local limpa do app, assinatura, alinhamento de 16 KiB e comparação dos componentes embarcados passaram. APK local de 61.202.533 bytes, pacote dev.easyexe.lab, código 14. Lint do app com cinco avisos e zero erros. Lint dos dois módulos sem ocorrências.
- Regressão local com 47 testes aprovados, zero falhas e um teste gráfico separado. Inclui ARM64, interpretador, Dynarec, ELF dinâmico, Wine de console, processo filho, retenção de prefixo e X11 autenticado. A emulação usa QEMU 10.0.13 e Bionic no computador.
- O ensaio gráfico usa o SoftX11 do projeto em uma JVM, uma ponte local de laboratório para o socket Unix e eventos de ponteiro e teclado enviados ao servidor. O texto de teste `easyexe 032` tem 11 bytes e vem da asserção já existente. A tela Android, o teclado virtual e o toque físico não participaram do ensaio. A inspeção externa da árvore X11 durante o fechamento pode adicionar erros de consulta de propriedade ao contador.
- No ensaio preliminar, o editor salvou os 11 bytes. Na segunda abertura, o processo do Explorer terminou antes do servidor. O prazo de 15 segundos de encerramento expirou antes de aparecer outra janela. O tempo de inicialização do Wine em emulação não prevê a duração no Redmi.

- No APK recompilado a partir de a0d83b7, o adaptador registrou `X11 shmget unavailable`. O X11 recebeu a classe do editor e os pixels da janela de 680 × 654. A captura após clique, seleção do conteúdo, digitação e Ctrl+S mostra 11 bytes. O teste comparou o arquivo com o conteúdo esperado. Explorer e wineserver retornaram 0 no primeiro fechamento. Houve zero erros na edição e duas ocorrências de GetProperty ao inspecionar a árvore pelo xwininfo externo.

[Captura real da janela no servidor interno do laboratório](notepad2-033-lab.png)

**Reabertura não aprovada.** A repetição no código final manteve o arquivo de 11 bytes no prefixo, mas reproduziu a saída 0 do Explorer seguida pelo prazo de 15 s do servidor. O ensaio gráfico de dois ciclos falhou. Próximo passo para a reabertura é separar o tempo de vida do filho do tempo de vida do lançador e conferir os serviços que permaneceram no prefixo.

O [Actions integrado a0d83b7](https://github.com/MigguelGG/EasyExe/actions/runs/53130316251) concluiu com sucesso e [publicou o artefato de teste](https://github.com/MigguelGG/EasyExe/actions/runs/53130316251/artifacts/18397864197). O fluxo Debug modular é independente. Três testes Wine falharam no CI anterior com QEMU 8.2.2. A revisão passou a usar o mesmo QEMU 10.0.13 do laboratório. O novo resultado modular ainda não estava confirmado durante a entrega.

## Teste físico

Baixe o artefato EasyExe-Integrado do workflow de mesmo nome (EasyExe integrado), extraia e instale somente EasyExe-Integrado.apk. O pacote dev.easyexe.lab possui dados separados das edições anteriores. Reserve pelo menos 400 MiB. Em CONFIG → NOTEPAD2 X64 → ABRIR, aguarde a janela. Toque na área de texto, abra TECLADO, digite em ASCII, use retrocesso e CTRL+S. Feche em File → Exit antes de dez minutos. Reabra pelo mesmo botão e confira o texto. Exporte o relatório antes de reiniciar o app. Se falhar, inclua também o último trecho de LOGS. Não use documentos pessoais.

O [workflow integrado](../.github/workflows/integrado.yml) compila Box64 e Wine Lab, extrai apenas graphics.zip da distribuição anterior fixada por SHA-256 e confere o catálogo antes da montagem. A etapa Gradle de integração recebe -PofflineRuntime com o caminho de staging. Consulte [licenças e dados do módulo](notepad2-android.md). As ferramentas de laboratório ficam fora do APK.
