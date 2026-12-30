# Fase 2.3 · Ambiente Unix para Wine

> Histórico da v0.2.3. Para os ensaios com o Wine do Debian, veja [Wine Lab](wine.md).

O teste mede se o Box64 0.4.4 compilado com a Bionic consegue resolver dependências de um ELF Linux x86-64 e carregar uma biblioteca x86-64 em tempo de execução. Essa operação é necessária para o carregador Unix do Wine. O resultado cobre os símbolos usados pelo teste. A compatibilidade do Wine completo continua em aberto.

## O que é executado

O [módulo opcional](../box64/build-box64.sh) compila dois arquivos próprios adicionais. O [ELF dinâmico](../experiments/box64/probe-unix.S) é um PIE com ponto de entrada próprio, sem o código de inicialização da glibc. Ele declara `PT_INTERP=/lib64/ld-linux-x86-64.so.2` e `DT_NEEDED=libc.so.6`. A [biblioteca](../experiments/box64/libunix.c) também depende de `libc.so.6`. O link usa a ABI da glibc do computador Linux. Nenhum carregador ou biblioteca do computador é distribuído.

O Android inicia o Box64 ARM64 com `/system/bin/linker64`, `libc.so`, `libdl.so` e `libm.so`. O [carregador ELF do Box64](https://github.com/ptitSeb/box64/blob/v0.4.4/src/elfs/elfloader.c) processa o convidado e a [camada de adaptação](https://github.com/ptitSeb/box64/blob/v0.4.4/src/wrapped/wrappedlibc.c) atende as chamadas da libc com bibliotecas nativas. O teste sob Bionic não instala nem executa o ld-linux da glibc.

1. A aba CONFIG libera **TESTAR UNIX** após a aprovação do teste estático interpretado na sessão. O módulo e seus quatro ELF passam por verificação de assinatura do pacote, arquitetura, formato e SHA-256.
2. O gerenciador passa somente caminhos absolutos do módulo ao processo. O convidado abre a biblioteca com `dlopen(RTLD_NOW)`, consulta `easyexe_emit` com `dlsym` e calcula o comprimento usando `strlen`.
3. O código da biblioteca confere o comprimento e chama `write`. O teste exige a linha completa `easyexe-unix/1`, o marcador do interpretador em stderr, saída 38 e nenhum timeout. O código 1 indica comprimento inválido, 2 indica erro de escrita, 3 indica caminho ausente ou falha de abertura e 4 indica símbolo ausente. Falhas anteriores ao lançamento ficam sem exit code.

## Dependências e limites

A referência fixa para análise foi o Wine 10.0 (LGPL-2.1+). O [carregador](https://github.com/wine-mirror/wine/blob/wine-10.0/loader/main.c) localiza `ntdll.so` e procura `__wine_main`. O [lado Unix da ntdll](https://github.com/wine-mirror/wine/blob/wine-10.0/dlls/ntdll/unix/loader.c) localiza módulos e inicia o [wineserver](https://github.com/wine-mirror/wine/blob/wine-10.0/server/Makefile.in). O [configure](https://github.com/wine-mirror/wine/blob/wine-10.0/configure.ac) verifica pthreads, carregamento dinâmico e relógios. Conforme a versão da libc, as funções podem vir da própria libc ou de libpthread, libdl e librt.

Ainda é necessário escolher uma distribuição do Wine e inventariar seus `DT_NEEDED`, versões de símbolos, bibliotecas Unix e módulos PE. Será preciso validar TLS, sinais, threads, mapeamentos, processos filhos, sockets Unix, sincronização e a inicialização de um prefixo. Fontes e o backend de janelas escolhido podem exigir FreeType, X11 ou outras dependências. Um ELF com entrada própria não exercita a inicialização completa da libc.

| Alternativa | Decisão para esta fase |
| --- | --- |
| Box64 Android com Bionic | Reutilizar o processo atual para validar o conjunto mínimo de símbolos. Sem rootfs ou download adicional no aparelho. |
| glibc dedicada | O [Winlator](https://github.com/brunodev85/winlator) cita patches do [Termux Pacman](https://github.com/termux-pacman/glibc-packages). Avaliar um processo separado com carregador e bibliotecas coerentes caso a Bionic não atenda às dependências reais. Uma glibc de host ARM64 e uma libc convidada x86-64 têm ABIs distintas. |
| [PRoot-Distro](https://github.com/termux/proot-distro) | Permite um ambiente Linux sem root. O custo de rastrear chamadas e manter uma distribuição é desnecessário neste teste. Continuam valendo as políticas do kernel e do SELinux. |

O app mantém API 26. O complemento mantém API 29. A comparação das importações fortes do Box64 com os stubs do NDK encontrou oito símbolos ausentes nas APIs 26 e 27, incluindo `posix_spawn`, `glob` e funções de atributos pthread. A comparação estática não homologa uma versão do Android. O código do teste é MIT. Box64, ferramentas, avisos e limites de memória executável constam na [documentação do runtime](runtime.md). A glibc do host é LGPL-2.1+ com exceções por arquivo. Nenhum código-fonte de Wine, Winlator ou PRoot entrou no APK.

## Compartilhamento entre prefixos

O pacote Android assinado fornece uma única cópia instalada do tradutor e da biblioteca de teste para todos os diagnósticos. O aplicativo grava apenas a impressão dos hashes e usa seu cache privado. O processo recebe o caminho da biblioteca diretamente, sem pesquisar em pastas graváveis de projetos.

Para Wine, identificar cada conjunto imutável por ABI, versão e hash. Compartilhar carregadores, bibliotecas e módulos somente entre prefixos compatíveis. Guardar em cada prefixo o identificador do conjunto e os dados graváveis do usuário, incluindo registro, drive C e perfil. Manter temporários e sockets isolados por sessão. Uma atualização deve preservar o conjunto antigo enquanto houver referências ou processos ativos. O Android pode remover um APK externamente, então o gerenciador deve sempre revalidar as dependências ao iniciar.

O DevEasy poderá reutilizar catálogo, verificação, armazenamento, limites de processo e componentes ARM64 compatíveis. O Workspace fica separado dos prefixos. Não há instalação de Wine ou ambiente Linux do DevEasy nesta versão.

## Evidência local da v0.2.3

Após limpar ambos os módulos, compilamos os APKs Debug principal (9.824.312 bytes), complementar (5.807.504 bytes) e de instrumentação. O novo PIE ocupa 2.568 bytes e a biblioteca 2.600 bytes extraídos. A verificação dos APKs confirmou assinatura comum, extração e separação dos componentes. Os 22 testes JVM passaram sem omissões. O Lint do módulo passou sem avisos. No app foram três avisos sem erros, um de orientação fixa e dois sobre a estimativa conservadora de espaço livre.

| Ambiente dos ELF extraídos | Biblioteca presente | Caminho inexistente |
| --- | --- | --- |
| Linux x86-64 com glibc do host | `easyexe-unix/1`, saída 38 | stdout vazio, saída 3 |
| Box64 Android em QEMU user-mode ARM64 com Bionic AOSP 14 | `easyexe-unix/1`, interpretador, saída 38, 181 ms | stdout vazio, saída 3, 175 ms |

Nenhuma execução excedeu o prazo. Os tempos pertencem ao laboratório. O linker do AOSP avisou sobre a ausência de `/linkerconfig/ld.config.txt` no ambiente reduzido. O teste de corrupção também verificou a recusa de cada um dos quatro ELF modificados. A versão local exige `dlopen` e `dlsym` com versão GLIBC_2.34 e `strlen` e `write` com GLIBC_2.2.5.

A reprodução usa os comandos do [README](../README.md#compilar-e-verificar). Para o controle em Linux, extraia os dois arquivos novos do módulo, marque o PIE como executável no computador e invoque `./libeasyexe_unix.so "$PWD/libeasyexe_shared.so"`. Repita com o caminho de uma biblioteca ausente.

O ADB não encontrou aparelho conectado. O relatório físico anterior confirma somente os testes da v0.2.2 no Redmi Note 8 Pro. Para validar a nova etapa no telefone, instale os dois APKs da mesma compilação, prepare o módulo em CONFIG, execute TESTAR x86-64 e TESTAR UNIX e exporte o relatório. O Windows permanece simulado.
