# EasyExe 0.2.5 · Servidor e prefixo Wine

## O que o APK faz

O módulo opcional Wine Lab 10.0-2 inclui o wineserver64 (697.640 bytes) e os dados de localização l_intl.nls e locale.nls (733.156 bytes juntos). Vêm da mesma distribuição Debian 10.0~repack-6 do [carregador](wine.md), sob LGPL-2.1+. Os fontes correspondentes acompanham o artefato. Os arquivos de localização passam por verificação de tamanho e SHA-256 e são instalados uma vez, sob demanda. Os ELF permanecem nos APKs assinados. O app não requer root ou QEMU no telefone.

O Box64 0.4.4-4 adapta tabelas de caracteres da glibc e os identificadores de página de memória e charset usados pela Bionic. O patch trata também o caminho relativo dos dados do Wine e a propriedade da memória de TMPDIR. O código Debian em `fixes/temporary-directory.patch` libera o valor retornado por secure_getenv. Para essa versão do Wine, o adaptador passa uma cópia. O processo mantém as proteções de memória.

O teste inicia o servidor em primeiro plano e aguarda a criação do socket Unix antes de executar o carregador com `wineboot.exe --init`. Usa a segunda entrada do Wine com WINELOADERNOEXEC para evitar uma reexecução incompatível neste ensaio. Cada filho direto tem prazo, cancelamento e captura limitada de stdout e stderr. O app deixa de aguardar indefinidamente canais herdados por outros processos. O controle de árvores arbitrárias de processos continua pendente.

O registro, drive C e mapeamentos ficam em `noBackupFilesDir/wine10/p`, fora das pastas dos itens importados. Os temporários do servidor são recriados por tentativa. A limpeza de cache preserva o prefixo. A remoção explícita do prefixo não percorre os destinos dos links de dosdevices. Esta versão aceita somente comandos fixos do diagnóstico. O prefixo experimental não é usado para arquivos importados.

## Evidências de laboratório

- Em Linux x86-64 nativo com Wine Debian completo, [host-prefix.sh](../experiments/wine/host-prefix.sh) criou o prefixo, escreveu uma chave com reg.exe, esperou o servidor encerrar e leu o valor persistido. O cmd.exe imprimiu `easyexe-windows-x64/1 AMD64` e retornou 47. Houve avisos de serviços e drivers. O controle usou Xvfb, zlib1.dll amd64 de libz-mingw-w64 1.3.1+dfsg-2, o link local wineserver para wineserver64 e o caminho de localização Debian share/wine/wine/nls apontando para share/wine/nls.
- Em Linux com QEMU ARM64, Bionic AOSP 14 e Box64 interpretado, o servidor recebeu requisições do cliente por socket e terminou com 0. Surgiram system.reg, user.reg, userdef.reg, drive_c e dosdevices. O cliente terminou com 53, status c0000135, ao tentar carregar start.exe. A presença do registro confirma um prefixo parcial. O wineboot completo segue bloqueado.
- Em um ensaio separado na mesma emulação, o [executável PE x64 próprio](../experiments/wine/ping.c) chamou GetStdHandle, WriteFile e ExitProcess via [kernel32](../experiments/wine/kernel32.def). Escreveu `easyexe-windows-x64/1` e retornou 47. O servidor saiu com 0. O ensaio usou ntdll.dll, kernel32.dll, kernelbase.dll e apisetschema.dll da distribuição completa, com links no system32 de um prefixo mínimo, ntdll.so no diretório Unix e um mapeamento privado C:. Persistiu o aviso de falha do wineboot. O PE e essas DLLs ficaram no laboratório.
- O ensaio de prefixo relevante para o APK está em [Box64Test.kt](../app/src/test/java/dev/easyexe/Box64Test.kt). O teste confere os resultados separados e exige que a falha conhecida do cliente seja reconhecida. O script antigo wine/prefix-lab.sh documenta a tentativa anterior de reexecução e não reproduz o novo par de processos.

## Redmi Note 8 Pro e Galaxy A22

Não houve execução física desta versão. Confirme Android 10 ou superior e ABI arm64-v8a na variante real. Instale os três APKs Debug da mesma execução. Em CONFIG, verifique o espaço, teste ARM64, prepare o Box64 e teste x86-64, Unix e Wine. Teste o servidor e depois o prefixo. Confira os códigos em LOGS e exporte o relatório antes da limpeza. Feche e reabra o app, repita o teste do interpretador e do prefixo e verifique a remoção isolada. Registre falhas de assinatura, acesso ao módulo, socket, timeout ou encerramento.

Faltam validar o ciclo integral do wineboot e a persistência em aparelhos físicos, integrar o PE de console com as dependências necessárias e validar a apresentação gráfica. Instalação, janela, compactação e extração com 7-Zip Windows x64 continuam pendentes.

A compilação Debug local limpa gerou o app (9.858.400 bytes), o Box64 (5.812.712 bytes) e o Wine Lab (1.022.402 bytes). A verificação conferiu assinatura comum, alinhamento e conteúdo. Os 28 testes passaram sem omissões. O Lint registrou zero erros e três avisos no app, relativos a orientação fixa e espaço livre. Os módulos não tiveram avisos. A suíte validou explicitamente o diagnóstico do prefixo incompleto, incluindo os códigos 0 e 53.
