# EasyExe 0.2.9 · Carregamento do Wine x64

## O que mudou

O diagnóstico do Redmi Note 8 Pro com Android 10 na 0.2.8 confirmou socket, registro, afinidade, init_first_thread e init_process_done. O servidor saiu com 0 e o cliente com 1 em ambos os modos. O relatório trouxe c0000135, wineboot incompleto e sinal 11 em 0x7fffc34340. Ele não preservou qual chamada retornou c0000135. Não é possível atribuir esse status a uma DLL específica do celular. O teste não usa o arquivo importado.

O [adaptador do Box64 0.4.4-6](../box64/easyexe-dispatch.patch) trata os pedidos de mprotect para leitura e execução do cliente Wine Debian 10.0~repack-6 com WINELOADERNOEXEC. O código x64 do PE é lido como dados pelo Box64. A página no ARM64 fica só para leitura e a tabela de permissões x64 mantém leitura e execução após a chamada bem-sucedida. O retorno de erro do kernel continua sendo propagado. Não se concede execução nativa a esses dados, não se altera o cache nativo do Dynarec e não se desativa o SELinux.

O relatório indica RX x64/R ARM, registro anterior, módulos reconhecidos, erros de proteção e o status de run_wineboot quando disponível. O parser filtra os rastros de módulo e exporta apenas nomes predefinidos. O primeiro sinal é comparado à base mapeada da ntdll para a revisão verificada por SHA-256. O critério do console continua exigindo servidor 0, registro, saída literal, código 47 e modo confirmado sem fallback.

## Evidência de laboratório

- Na ntdll.dll do Wine Lab, objdump localiza LdrInitializeThunk em 0x170014340 com ImageBase 0x170000000. No QEMU ARM64 com Bionic AOSP 14 e espaço de 39 bits (-R 512G), o Wine mapeou a imagem em 0x7fffc20000. Somar 0x14340 produz exatamente o RIP do Redmi. É a entrada do carregador, antes da importação normal de kernel32.dll. O programa de teste importa kernel32.dll, que requer kernelbase.dll e ntdll.dll. As três estão no Wine Lab.
- Controle negativo em build descartável da revisão 5, fora dos APKs. Forçar EACCES em my_mprotect para RX do Wine na faixa alta a partir de 0x7ffe000000 fez falhar a proteção de .text da ntdll. Nos dois modos houve sinal 11 em 0x7fffc34340, TRAPNO 14, ERR 21, prot 3, recursão de exceções e saída 1. Só o Dynarec emitiu fallback missing, sem bloco traduzido disponível. O experimento não reproduziu o c0000135 do aparelho e não prova qual política se aplica nele.
- Na revisão 6, o rastreamento do binário extraído do APK mostrou mprotect em 0x7fffc21000 com tamanho 458752 e PROT_READ retornando 0. A execução de C:\\ping.exe imprimiu easyexe-windows-x64/1 e saiu com 47. [Teste de integração](../app/src/test/java/dev/easyexe/Box64Test.kt) cobre 39 bits, entrega de SIGCHLD em outro ensaio, persistência de registro e arquivo após limpar os dados opcionais, isolamento entre modos e remoção.

## Por que o boot ainda está incompleto

O Wine Lab 10.0-3 não inclui wineboot.exe. Para investigar, foram usados arquivos Debian adicionais somente no host, fora do prefixo do usuário. A importação estática de wineboot.exe precisa de advapi32, kernel32, kernelbase, ntdll, ucrtbase e ws2_32. A cadeia acrescenta msvcrt e sechost. A inicialização de msvcrt falhou com c0000142 até fornecer a tabela c_20127.nls da página de código ASCII. Na sequência o carregamento tardio de shell32.dll para SHGetFolderPathW falhou com c0000135 em ambos os modos. Ao ampliar o conjunto faltaram também imm32 e ole32, incluindo CoTaskMemFree. Com wine.inf apareceu uma dependência de newdev.dll. São ensaios distintos da falha física.

Com as DLLs e executáveis x64 do pacote Debian disponíveis por links, dados NLS e wine.inf, chamar wineboot.exe --init diretamente retornou 0 nos dois modos. O log registrou erro 731 em services.exe, um sinal 11 de endereço zero e fallback no Dynarec. O rastreamento com QEMU -strace mostrou execve do Box64 ARM64 retornando ENOEXEC (8) para os filhos wineboot.exe, services.exe e rundll32.exe. O host x86-64 invoca QEMU explicitamente e não reexecuta ELF ARM64 automaticamente. O código 0 isolado não comprova a instalação de wine.inf nem a conclusão dos serviços. Não foram distribuídas essas bibliotecas adicionais. Falta validar os filhos em ARM64, o sinal de endereço zero e o encerramento da árvore antes de habilitar esse fluxo no Android.

## Teste no Redmi

1. Atualize EasyExe e Box64 0.4.4-6 com a mesma assinatura. Mantenha Wine Lab 10.0-3 compatível e os dados do prefixo.
2. Em CONFIG, prepare o Box64, teste x86-64 e Dynarec e execute TESTAR PREFIXO e PREFIXO DYNAREC.
3. Confira em LOGS a saída easyexe-windows-x64/1, console 47, servidor 0 e ausência de timeout e fallback. O teste de console pode passar com wineboot incompleto.
4. Feche e reabra, revalide os dois modos e repita os testes. Exporte o relatório e confira registro anterior=true. Esse indicador prova apenas que os arquivos de registro já existiam. A reutilização precisa também da segunda execução bem-sucedida.

A 0.2.9 não foi validada em aparelho físico. A execução de arquivos importados permanece simulada. Para reproduzir a suíte local, siga a [compilação com laboratório Bionic](../README.md). Veja também a [análise da 0.2.8](wineserver.md).

## Validação local

JDK 17, SDK 35, NDK r28c e Gradle 8.11.1 offline. Recompilação limpa do app e do Box64, com reutilização do Wine Lab sem mudanças. Passaram 38 testes, sem falhas ou omissões, incluindo console x64 nos dois modos sem fallback, servidor 0 e segunda abertura do prefixo do interpretador. Lint com zero erros e três avisos anteriores de orientação e armazenamento. Assinatura comum, alinhamento e conteúdo dos APKs conferidos. Tamanhos em bytes de 9.877.452 para o app, 5.812.876 para o Box64 e 7.545.575 para o Wine Lab. O ensaio com as DLLs adicionais foi separado da suíte.
