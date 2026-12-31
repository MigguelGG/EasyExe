# EasyExe 0.2.8 · Sinais no primeiro pedido ao wineserver

## Evidência do Redmi e reprodução da falha

Na 0.2.7, o Redmi Note 8 Pro (Android 10, API 29) registrou o socket e o início do servidor. A última operação foi `init_first_thread`, sem resposta de sucesso. Nos dois modos o servidor saiu com 139, com sinal 11, RIP e endereço de falha iguais a `0x110016007`. O cliente foi interrompido pelo gerenciador. O relatório do aparelho não informa qual sinal antecedeu a queda.

O código Wine Debian 10.0~repack-6 em `server/thread.c` recebe os descritores de resposta e espera, instala os IDs Unix e, para o primeiro processo sem pai, chama `get_thread_affinity`. A função pede a máscara real do TID com sched_getaffinity. No ELF distribuído, a chamada em 0x59ebe passa 128 bytes, compatíveis com cpu_set_t em ambas as ABIs. O [Box64 usado pelo projeto](https://github.com/ptitSeb/box64/blob/2f130fab1d6e1a4ee8a71dc60cfdfcc839ad192a/src/wrapped/wrappedlibc.c) tentava inspecionar o outro processo via ptrace antes da consulta de afinidade. Um attach bem-sucedido pode gerar SIGCHLD quando o processo rastreado para. É uma explicação plausível para o momento da falha no Redmi. A origem do sinal no aparelho não foi observada diretamente.

A causa reproduzida é uma incompatibilidade da estrutura sigaction. [Box64 em Android](https://github.com/ptitSeb/box64/blob/2f130fab1d6e1a4ee8a71dc60cfdfcc839ad192a/src/include/signals.h) esperava o layout da Bionic também ao receber uma estrutura glibc do wineserver. A comparação compilada com glibc x86-64 e NDK 28.2.13676358 para ARM64 API 29 deu os seguintes deslocamentos em bytes.

| Estrutura | Tamanho | Tratador | Máscara | Flags | Restaurador |
| --- | ---: | ---: | ---: | ---: | ---: |
| glibc x86-64 | 152 | 0 | 8 | 136 | 144 |
| Bionic ARM64 | 32 | 8 | 16 | 0 | 24 |

Em `server/signal.c`, init_signals monta a máscara dos sinais 1, 2, 3, 14, 15, 17, 29 e 33. Com o bit de índice `sinal - 1` para cada um, a máscara vale precisamente `0x110016007`. O ensaio com sigaddset da Bionic confirmou o valor. O código antigo lia os primeiros oito bytes dessa máscara como ponteiro para o tratador. Ao entregar SIGCHLD ao servidor anterior já em escuta, o Box64 tentou executar a máscara. O log indicou uma página sem permissão de execução (0xecec, TRAPNO=14, ERR=21). O tratamento subsequente de SIGSEGV também usava a estrutura incorreta.

No ensaio controlado, o servidor da revisão 4 morreu com SIGSEGV nos dois modos. O interpretador não registrou fallback. O Dynarec registrou 1.988 passagens para o interpretador. A sequência começou na entrega de SIGCHLD e repetiu o mesmo RIP inválido. Sem um bloco de código utilizável, o [despachante](https://github.com/ptitSeb/box64/blob/2f130fab1d6e1a4ee8a71dc60cfdfcc839ad192a/src/dynarec/dynarec.c) pode executar um passo no interpretador. A revisão 4 não distinguia cada ramo de fallback. Não há evidência de falha da GPU ou de necessidade de liberar execução nessa página.

## Correção

O [adaptador da revisão 5](../box64/easyexe-dispatch.patch) converte a estrutura glibc na fronteira de sigaction e __sigaction para o Wine Debian selecionado. Preserva o tratador, flags, restaurador e os 64 bits de sinais do Linux, converte a resposta quando solicitada e mantém o caminho interno de rt_sigaction separado. Não ignora SIGCHLD ou SIGSEGV. Sem deslocamento ou limite virtual de CPUs, as operações de afinidade passam diretamente para a Bionic. Não se fixa uma máscara nem se converte uma recusa do kernel em sucesso.

O gerenciador exige a revisão com o adaptador para os testes de prefixo. O cliente aguarda o socket, a mensagem de escuta e o registro do tratador de SIGCHLD. O relatório identifica o adaptador, sinal observado, afinidade e motivo de fallback quando emitido, sem exportar o conteúdo de siginfo de SIGCHLD. O critério do Dynarec continua rejeitando fallback. Os testes anteriores de ELF e de versão continuam disponíveis com os módulos compatíveis.

## Validação em laboratório

Usamos Linux, QEMU ARM64, Bionic AOSP 14 e os componentes dos APKs. O [controle das estruturas](../experiments/wine/signal-abi.c) foi compilado para glibc x64 e para Android ARM64 API 29. A biblioteca de ligação da API 29 exporta sigaction, sched_getaffinity e sched_setaffinity. Este teste não reproduz todas as condições do Android 10 físico.

Repetindo a entrega de SIGCHLD com a revisão 5 já em escuta, nos dois modos houve leitura da afinidade, resposta 0 para init_first_thread e init_process_done, console Windows x64 com stdout `easyexe-windows-x64/1` e saída 47, e servidor com saída 0. Nenhum dos servidores registrou fallback ou SIGSEGV. O [teste automatizado](../app/src/test/java/dev/easyexe/Box64Test.kt) compara a execução normal e a entrega de SIGCHLD ao próprio processo QEMU via /bin/kill, somente no host. O wineboot completo permanece pendente. O executável de console é o teste fixo do projeto, sem alteração no tratamento simulado de importações.

Compilação Debug local aprovada com 36 testes, sem omissões. Lint sem erros, com três avisos anteriores sobre orientação e armazenamento. Assinatura comum, alinhamento e conteúdo verificados. EasyExe com 9.874.920 bytes, Box64 com 5.810.076 bytes e Wine Lab inalterado com 7.545.575 bytes.

## Teste nos três aparelhos

Nenhum dos três aparelhos foi conectado para validar a 0.2.8. O procedimento é o mesmo nos três, com atenção às diferenças de sistema e ABI.

| Aparelho | O que conferir |
| --- | --- |
| Redmi Note 8 Pro | Compare com o relatório da 0.2.7 no Android 10. Verifique se a primeira resposta chega e se o RIP antigo desapareceu. |
| Galaxy A22 | Confira a variante e o suporte do Android a processos ARM64. Um SoC de 64 bits pode rodar um sistema de 32 bits. Nesse caso, registre a incompatibilidade de ABI. |
| Galaxy S21 FE | Registre modelo, versão do Android, plataforma e GPU detectados. Compare os dois modos sem presumir a variante do SoC. |

1. Instale EasyExe 0.2.8 e Box64 0.4.4-5 da mesma assinatura. O Wine Lab 10.0-3 pode ser mantido se a assinatura coincidir. Não desinstale o app principal em caso de conflito de assinatura. Seus dados privados seriam apagados.
2. Abra CONFIG e use VERIFICAR e PREPARAR BOX64. Teste x86-64 e depois DYNAREC. Se o Dynarec falhar, continue com o prefixo interpretado.
3. Execute TESTAR PREFIXO e depois PREFIXO DYNAREC quando disponível. Exporte o TXT antes de reiniciar, limpar ou refazer o teste x86-64. Guarde um arquivo por aparelho e sessão.
4. Confira `sigaction=true`, `afinidade=ok`, `init_first_thread=true`, `init_process_done=true`, registro presente, servidor 0, console 47 e ausência de timeout. O campo `SIGCHLD` indica entrega observada. Pode ser falso numa execução normal, pois o caminho de afinidade não precisa mais de ptrace. Não envie sinais manualmente ao aparelho.
5. Feche e reabra o app sem remover o prefixo. Revalide x86-64 e Dynarec e repita os dois testes de prefixo. Em caso de nova falha, preserve o TXT, o último pedido e o motivo do fallback. Se o telefone permitir, guarde o trecho da queda em `adb logcat -b crash -d`, removendo dados pessoais.

---

# EasyExe 0.2.7 · Inicialização e diagnóstico do prefixo

## Falha em aparelho físico

Na 0.2.6, o Redmi Note 8 Pro com Android 10 registrou saída 139 do wineserver em 110 ms e, em outra tentativa, 98 ms. Houve socket, sem registro confirmado. O cliente foi interrompido pelo app (143). Nenhum processo atingiu o prazo. O stderr terminava em `E [truncado]`. O código 139 é compatível com SIGSEGV, mas os dados da 0.2.6 não identificam uma instrução nem comprovam qual sinal encerrou o processo.

## O que mudou

- O Wine 10.0 Debian em `server/request.c` cria o caminho do socket com bind antes de chmod, listen e registro do descritor. A 0.2.6 podia iniciar o cliente nesse intervalo. Agora o teste espera também a mensagem de início emitida em `server/main.c` após open_master_socket. Isso corrige a corrida de inicialização. A relação com a queda no Redmi está em aberto.
- O teste usa `wineserver -f -p0 -d1` e lê as respostas de init_first_thread e init_process_done. O primeiro sucesso comprova comunicação. O segundo registra que o cliente anunciou a inicialização. Nenhum deles isoladamente comprova execução do PE. O teste mantém o requisito de saída 47, texto exato, registro, modo comprovado e saída 0 do servidor.
- O app compacta marcadores de modo idênticos e conta as repetições. A detecção de fallback percorre todo o fluxo. A captura preserva os primeiros e últimos 4 KiB do stderr filtrado, com memória limitada. LOGS mostra até oito linhas de cada extremidade. A exportação de até 4 KiB só inclui indicadores técnicos, sem argumentos do protocolo, caminhos ou fluxo bruto.
- Apenas no teste de prefixo, `BOX64_SHOWSEGV=1` e `BOX64_SHOWBT=1` solicitam o sinal e a pilha. A exportação distingue sinal observado de inferência pelo código. Um sinal observado pode ter sido tratado. Até quatro quadros disponíveis são resumidos por processo. A implementação Android de ShowNativeBT em [Box64 0.4.4](https://github.com/ptitSeb/box64/blob/2f130fab1d6e1a4ee8a71dc60cfdfcc839ad192a/src/os/backtrace.c) é vazia. O [tratador](https://github.com/ptitSeb/box64/blob/2f130fab1d6e1a4ee8a71dc60cfdfcc839ad192a/src/libtools/signals.c) pode emitir a pilha x64 emulada. A pilha ARM64 pode exigir o relatório de queda do Android.
- O interpretador mantém o prefixo `wine10/p`. O teste opcional do Dynarec só é liberado após a prova de despacho na sessão. Usa `wine10/d`, com registro separado, sob o mesmo mutex e com as mesmas bibliotecas. Os APKs auxiliares permanecem os da 0.2.6.

## Compatibilidade e reprodução

A comparação com os símbolos do NDK 28.2.13676358 para ARM64 API 29 encontrou os 341 símbolos globais obrigatórios importados pelo executável Box64 nas interfaces libc, libdl e libm. Dos 139 símbolos globais importados pelo wineserver x64, dez não têm equivalente direto de mesmo nome nessas interfaces. O [patch local](../box64/easyexe-dispatch.patch) e os wrappers de libc e entrada do Box64 tratam errno, ctype, assert, getdelim, secure_getenv, conversões C23 e __libc_start_main. A comparação de nomes não comprova equivalência de ABI. O laboratório usa Bionic AOSP 14, sem o kernel, as políticas SELinux e a libc do Redmi.

## Evidência da 0.2.7 em QEMU ARM64

O [teste de integração](../app/src/test/java/dev/easyexe/Box64Test.kt) usou os arquivos reais dos APKs de teste. As três execuções confirmaram o modo, o socket, as duas respostas do servidor, o registro e `easyexe-windows-x64/1`. Nenhuma atingiu o timeout. O Wine continuou registrando erro ao tentar iniciar o wineboot completo.

| Ensaio | Wineserver | Console x64 |
| --- | --- | --- |
| Criação no interpretador | 0 em 774 ms | 47 em 613 ms |
| Reabertura no interpretador | 0 em 870 ms | 47 em 663 ms |
| Criação isolada no Dynarec | 0 em 2.454 ms | 47 em 2.014 ms |

Os tempos incluem emulação e compilação dinâmica a frio. Não permitem prever desempenho no aparelho. A reabertura conferiu a persistência de arquivo, marca de registro e identificador do servidor depois da limpeza dos componentes. A execução com Dynarec confirmou o isolamento.

Em um controle descartável sem sortdefault.nls, o cliente saiu com 139 e o servidor com 0. Processar os 1.188.692 bytes de stderr com o código da 0.2.7 recuperou SIGSEGV, código 2 e o quadro x64 `wine-kernelbase+7f909`, sem o caminho privado. É um teste da captura de falhas do cliente. A queda do servidor no Redmi não foi reproduzida.

Gradle local com JDK 17, SDK 35, 33 testes aprovados, sem omissões. Lint com zero erros e três avisos já existentes no app (orientação e armazenamento). Assinatura comum, alinhamento e conteúdo dos APKs verificados. EasyExe Debug com 9.962.112 bytes e mesmo certificado Debug local da 0.2.6. Os módulos Box64 e Wine Lab têm o mesmo SHA-256 das cópias locais da 0.2.6. O certificado de outra compilação do Actions pode ser diferente.

## Como confirmar no Redmi

1. Atualize somente o EasyExe se os certificados forem compatíveis. Não desinstale o app para contornar erro de assinatura, pois isso apaga os dados privados.
2. Em CONFIG, prepare o Box64 se necessário. Execute TESTAR x86-64, TESTAR DYNAREC, TESTAR PREFIXO e PREFIXO DYNAREC, nessa ordem, sem limpar ou reiniciar entre eles. A preparação dos módulos e o teste x86-64 podem invalidar resultados anteriores.
3. Use EXPORTAR RELATÓRIO e guarde o TXT antes de repetir. Se um modo passar, repita seu teste após fechar e reabrir o app e revalidar o modo. Não remova o prefixo entre as tentativas.
4. Se o servidor sair com 139 e a pilha estiver ausente, em um computador com ADB autorizado use `adb logcat -b crash -d` logo após a queda. Compartilhe apenas o trecho do processo correspondente, removendo dados pessoais. Em alguns aparelhos o Android restringe a leitura.

---

# EasyExe 0.2.6 · Prefixo mínimo de console

## Diagnóstico do Redmi Note 8 Pro

O relatório da 0.2.5 no Android 10 registra `servidor=139 timeout=false` e `exit=143 · 5101 ms · timeout=true` para o cliente. Os 5.101 ms medem o cliente. A versão anterior só o iniciava após observar o caminho do socket. Isso indica que o servidor avançou até essa etapa, sem provar que completou a comunicação. O código 139 é compatível com SIGSEGV. Faltam o stderr do servidor e a pilha nativa para determinar o motivo. O relatório não comprova recusa de permissão, bloqueio do SELinux nem falta de memória.

## Alterações

- O teste monitora o servidor em primeiro plano, com limite de 20 s. Só inicia o cliente após observar o arquivo especial do socket na árvore privada de TMPDIR e limita o cliente a 10 s. Uma saída anormal do servidor interrompe o cliente sem contabilizar um segundo timeout. Os demais testes mantêm os prazos anteriores. O relatório exporta os tempos, o estado do socket, registro e interrupção, sem caminhos ou stdout/stderr.
- Ambos os processos compartilham WINEPREFIX, HOME, TMPDIR, WINESERVER, WINELOADER e WINEDLLPATH. O cliente recebe WINELOADERNOEXEC=1. Mono e Gecko ficam desabilitados. O registro pertence ao Wine. Só os temporários do servidor são recriados. C: aponta para o drive privado do laboratório, sem unidade Z: criada pelo app.
- Na 0.2.5 faltavam os módulos PE para o console e o carregador do ensaio falhou com c0000135. O Wine Lab 10.0-3 inclui ntdll.dll, kernelbase.dll, kernel32.dll e apisetschema.dll do mesmo Wine Debian, além de [ping.exe compilado do código do projeto](../experiments/wine/ping.c). Os dados compartilhados, incluindo NLS, ocupam 18.228.451 bytes com SHA-256 verificado. A sessão usa uma cópia temporária somente leitura de ntdll.so (581.088 bytes). Com um link para a pasta nativa do APK, a resolução do caminho canônico pode levar o Wine a procurar ntdll.dll.so no diretório errado.
- No controle com o Box64 do APK e o mesmo prefixo em QEMU, apenas l_intl.nls e locale.nls resultaram em queda do cliente com sinal 11, saída 139. Adicionar c_1252.nls e c_437.nls não resolveu. Com as duas tabelas iniciais e normnfc.nls a queda persistiu. Com as duas iniciais e sortdefault.nls o console saiu com 47. O servidor saiu com 0 em todas essas variantes. A receita inclui a tabela de ordenação verificada (3.378.124 bytes). Este caso não explica por si só a saída 139 do **servidor** no aparelho.
- O diagnóstico chama diretamente o programa de console fixo no prefixo mínimo. O teste exige os três registros do Wine, confirmação de interpretação, servidor com saída 0 e a resposta exata do programa com saída 47. O diagnóstico anterior chamava explicitamente wineboot.exe --init, ausente no pacote. A criação mínima não equivale a concluir o wineboot nem habilita a execução de arquivos importados.

## Validação local

Em Linux com QEMU ARM64, Bionic do AOSP 14 e Box64 interpretado dos APKs Debug, [o teste de integração](../app/src/test/java/dev/easyexe/Box64Test.kt) criou o prefixo, limpou os dados opcionais, preparou novamente o Box64 e reabriu o mesmo prefixo com processos novos. O identificador do servidor, a marca de tempo de uma chave de system.reg e um arquivo no drive C persistiram. Houve verificação da remoção isolada.

| Sessão | Servidor | Console x64 | Saída | Timeout |
| --- | --- | --- | --- | --- |
| Criação | 0 em 762 ms | 47 em 551 ms | `easyexe-windows-x64/1` | Não |
| Reabertura | 0 em 630 ms | 47 em 472 ms | `easyexe-windows-x64/1` | Não |

Nas duas execuções o Wine registrou `run_wineboot failed to start wineboot 1`. O console mínimo rodou apesar dessa limitação. O laboratório também registrou avisos do linker e de fuso horário. Os 29 testes locais passaram sem omissões. Lint sem erros, três avisos no app. A verificação de assinatura comum, alinhamento e conteúdo aprovou o EasyExe (9.941.895 bytes), Box64 (5.812.712 bytes) e Wine Lab (7.545.575 bytes).

## Validação física pendente

No Redmi, use APKs com a mesma assinatura. A revisão 4 do Box64 pode ser mantida se a assinatura coincidir. Em CONFIG, valide o interpretador e execute TESTAR PREFIXO. Feche o app, reabra, valide novamente o interpretador e repita o teste sem remover o prefixo. Exporte o diagnóstico. Se o servidor voltar a sair com 139, guarde as linhas de wineserver em LOGS e, com depuração USB autorizada, capture logo após a falha o trecho do processo em `adb logcat -b crash -d`. Revise e remova dados pessoais antes de compartilhar. Nenhum aparelho físico foi conectado para o teste da 0.2.6.

---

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
