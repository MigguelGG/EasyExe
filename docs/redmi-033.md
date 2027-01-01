# Notepad2 no Redmi • 0.3.3

## O que medir

No Redmi Note 8 Pro (Android 10), a 0.3.2 registrou seis conexões aceitas, dois PutImage e nenhum erro X11. O cliente terminou em 12.380 ms com saída 159 e o servidor com 0, sem timeout. O relatório não continha siginfo. A soma 128 + 31 é compatível com SIGSYS, mas um processo também pode sair explicitamente com 159.

O rastreamento de nomes de chamadas ARM64 no laboratório identificou shmget, shmat, shmdt e shmctl no processo do Notepad2 ao iniciar a renderização. No [Wine 10.0](https://gitlab.winehq.org/wine/wine/-/blob/wine-10.0/dlls/winex11.drv/bitblt.c), create_shm_image pede um segmento privado **antes** de XShmAttach. Na falta do segmento o Wine pode usar XCreateImage e XPutImage. A [política de apps do AOSP 10](https://android.googlesource.com/platform/bionic/+/android-10.0.0_r1/libc/) combina SYSCALLS.TXT, SECCOMP_WHITELIST_APP e COMMON, descontando BLACKLIST_APP e COMMON, para arm64 e lp64. A política não inclui esse grupo SysV. A chamada inicial shmget (194 em ARM64) é a principal hipótese. O kernel do aparelho e o código de saída anterior ainda não fornecem confirmação direta.

## Mudanças

- O adaptador do Box64 para Wine 10 com DISPLAY informa ENOSYS para shmget privado. O servidor interno não implementa MIT-SHM. Nenhum filtro Android é alterado. O caminho de statx na API 29 também informa ENOSYS para permitir o uso das alternativas de libc.
- Se o kernel entregar SIGSYS, o handler nativo registra PID, TID e código. Em SYS_SECCOMP, inclui arquitetura e número da chamada antes de encerrar com o sinal. O parser distingue cliente principal e filhos pelo primeiro marcador do processo. Uma saída sem marcador continua inconclusiva. Os relatórios não contêm argumentos, texto ou caminhos.
- O módulo gráfico usa wine.inf verificado do Debian 10.0~repack-6, preservando a data de distribuição correspondente ao registro inicial. O Notepad2 usa /n e /f0 para abrir uma instância sem depender de INI. O registro continua pré-preparado. Wineboot completo a frio e todos os serviços Windows seguem pendentes.
- O X11 registra separadamente o mapeamento de WM_CLASS notepad2.exe e a recepção de pixels nessa janela. Um contador positivo não garante exibição no Android. Redimensionar uma janela solicita nova pintura. Saída 0 sem alteração do documento não aprova o teste.

## Teste físico

Baixe o artefato EasyExe-Integrado do workflow de mesmo nome (EasyExe integrado), extraia e instale somente EasyExe-Integrado.apk. O pacote dev.easyexe.lab possui dados separados das edições anteriores. Reserve pelo menos 400 MiB. Em CONFIG → NOTEPAD2 X64 → ABRIR, aguarde a janela. Toque na área de texto, abra TECLADO, digite em ASCII, use retrocesso e CTRL+S. Feche em File → Exit antes de dez minutos. Reabra pelo mesmo botão e confira o texto. Exporte o relatório antes de reiniciar o app. Se falhar, inclua também o último trecho de LOGS. Não use documentos pessoais.

O [workflow integrado](../.github/workflows/integrado.yml) compila Box64 e Wine Lab, extrai apenas graphics.zip da distribuição anterior fixada por SHA-256 e confere o catálogo antes da montagem. A etapa Gradle de integração recebe -PofflineRuntime com o caminho de staging. Consulte [licenças e dados do módulo](notepad2-android.md). As ferramentas de laboratório ficam fora do APK.
