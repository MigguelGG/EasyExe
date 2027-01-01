# EasyExe 0.3.6 • Encerramento do Notepad2 no X11

## Evidência do Redmi Note 8 Pro

No Android 10 (API 29), a 0.3.5 aceitou cinco conexões X11, recebeu 81 imagens e registrou um erro no pedido 45. O Android contou um toque sem janela de destino. Nenhuma tecla foi enviada nessa sessão. O último SIGSEGV observado entre 24 sinais tinha o TID da thread inicial do editor. O servidor Wine registrou sua saída com 1 e o fim do processo. Explorer e wineserver saíram com 0, sem timeout. Não houve confirmação de gravação.

O relatório antigo não continha o nome da fonte, a resposta da Xlib nem o endereço da falha. As amostras não resolvem a ordem exata entre o erro X11 e o toque. Um toque pode chegar quando a imagem ainda aparece na tela, mas a janela que recebia eventos já desapareceu.

## Experimento controlado

O [driver do Wine 10](https://gitlab.winehq.org/wine/wine/-/blob/wine-10.0/dlls/winex11.drv/mouse.c) tenta carregar um tema de cursor. Se não encontra o desenho, chama XCreateFontCursor. O [tratador de erros do driver](https://gitlab.winehq.org/wine/wine/-/blob/wine-10.0/dlls/winex11.drv/x11drv_main.c) repassa BadRequest em OpenFont ao tratador anterior. A versão antiga do SoftX11 respondia BadRequest a todo pedido 45.

| Ensaio no host | Resultado observado |
| --- | --- |
| 0.3.5 com os temas do Linux disponíveis | [Dois ciclos anteriores](redmi-035.md) completados. Esse cenário não exercitou o erro do Redmi. |
| Mesmo APK 0.3.5 com XCURSOR_PATH apontando para diretório vazio | O Notepad2 pediu OpenFont com o nome cursor, FID 4194581, depois CreateGlyphCursor com o mesmo FID e glifo 152. A Xlib registrou BadRequest, X_OpenFont, serial 990. A janela desapareceu e a verificação do texto falhou. |
| Mesmo APK, mesmo diretório vazio, somente o servidor corrigido na JVM | Uma abertura da fonte, dois cursores, 36 eventos escritos, zero erros X11. Clique, edição, gravação de 11 bytes e fechamento normal passaram. |
| Cliente Linux mínimo da libX11, sem Wine nem Box64 | XLoadFont seguido por XSync encerrou o cliente antigo com código 1. Com a correção, XQueryFont, XCreateFontCursor, liberação e sincronização terminaram com 0. |

Para repetir a comparação, use o caso opcional notepadWithOptionalGraphicsUnderQemu com o APK de referência c1b613e, o mesmo prefixo inicialmente limpo em cada ensaio e o mesmo servidor Java no host. No laboratório, passe ao QEMU de cada processo o parâmetro `-E XCURSOR_PATH=/caminho/vazio`. Observe os pedidos 45 e 94 e a saída de erro da Xlib. Troque a implementação do servidor junto com a fonte e mantenha os demais componentes. A 0.3.6 já define a busca de cursores numa pasta privada vazia para eliminar a dependência dos temas do computador. Não há configuração a fazer no telefone.

### O que significa a saída 1

A saída 1 do cliente Xlib independente é compatível com o erro do Redmi. O código do [wineserver](https://gitlab.winehq.org/wine/wine/-/blob/wine-10.0/server/thread.c) registra em *killed* o campo de saída da **thread**. Ele pode diferir do status Unix do processo. No ensaio com erro, a thread do Notepad2 saiu com 0 sem pedido registrado de término normal. No ensaio corrigido, o Wine recebeu terminate_process com 0 antes de encerrar a thread. O [servidor](https://gitlab.winehq.org/wine/wine/-/blob/wine-10.0/server/request.c) também pode atribuir 1 por falha de protocolo ou ausência de descritor de resposta. Não há evidência dessas duas condições no Redmi. A causa da falha de fonte foi reproduzida, mas a origem exata daquele código 1 depende de nova captura física.

### Sinais e endereço

Os dois ensaios com o mesmo APK e sem temas registraram **24 SIGSEGV e 24 retomadas** por execução. Na bancada, o endereço de instrução x64 0x27f546361 foi associado pelo Box64 a wine-kernelbase+0x36361. Na kernelbase.dll empacotada, o RVA 0x36361 corresponde a KERNELBASE_lstrcpynW+0xa1. Com a base preferencial 0x174000000, objdump mostra em 0x174036361 uma leitura de 16 bits pelo RCX. O valor observado de RCX e o endereço de falta eram zero. O [Wine usa __EXCEPT_PAGE_FAULT nessa função](https://gitlab.winehq.org/wine/wine/-/blob/wine-10.0/dlls/kernelbase/string.c). As retomadas e o ensaio com gravação mostram que essas exceções não impediram a edição. Não alteramos os tratadores nem suprimimos sinais. Ainda falta comparar o PC do Redmi.

## Diferenças entre ambientes

| Camada | Laboratório | Redmi |
| --- | --- | --- |
| Execução | Linux, QEMU 10.0.13 em modo usuário ARM64, Bionic AOSP 14 | Android 10, ARM64 nativo, Bionic do fabricante e políticas do aparelho |
| Tradução e Wine | Box64 0.4.4 interpretado e Wine Lab 10.0~repack-6 do APK | Mesmas versões no relatório. Dynarec não foi testado nessa sessão. |
| Memória | Espaço virtual do QEMU e limites do host, sem simular pressão do Android | 5.498 MiB de RAM total, 1.675 MiB de armazenamento livre. Sem medição de RAM livre no instante da falha ou comprovação de falta de memória. |
| Transporte | Socket Unix abstrato com ponte local para a JVM. Sem MIT-SHM. | LocalServerSocket abstrato, credenciais do par e cookie privado, sem ponte externa. Fallback SHM registrado e nenhum erro de transporte no relatório. |
| Fonte e vídeo | Temas externos isolados no ensaio controlado. Quadro em memória no host. | Sem pressupor temas Linux. DejaVu Sans para o texto do Wine e fonte cursor separada no APK. Quadro via Android, Mali-G76. Não há validação de driver pela JVM. |

## Alterações e teste físico

O [servidor](../app/src/main/java/dev/easyexe/service/runtime/SoftX11.java) oferece a fonte X11 cursor, com 154 glifos do [BDF do X.Org](../licenses/X11-cursor.txt), 25.448 bytes antes da compressão. O texto do Wine continua no módulo gráfico. O suporte é limitado à fonte de cursor, sem renderizador geral de texto X11. Conforme o [protocolo X11](https://www.x.org/releases/current/doc/xproto/x11protocol.html), OpenFont e CloseFont não geram resposta de sucesso. Há validação de comprimento, nome, colisões de XID, glifos e máscara, consultas de métricas e liberação por conexão. A seleção do toque e o movimento inicial agora ocorrem sob o mesmo bloqueio, sem trocar de janela entre os eventos. O servidor libera a captura ao desmontar a janela e distingue o último XID observado do XID ainda ativo.

A exportação mantém os dois registros locais limitados a 16 KiB por sessão. O histórico salva até 20 amostras a cada 1,5 s e reserva espaço para o último contexto de falha por canal. O processo pode ser interrompido antes da próxima gravação. O diagnóstico inclui sinais, TID, PID quando a associação é conhecida, PC, registradores numéricos, até três quadros por arquitetura antes do cabeçalho do sinal quando disponíveis e indício de retomada. As linhas não identificadas de stderr e o conteúdo bruto da pilha ficam fora da exportação. Registradores podem conter valores sensíveis. Use texto de teste e revise o relatório antes de compartilhá-lo.

1. Instale o APK integrado de teste. Se o Android recusar a atualização por assinatura, não desinstale com dados importantes no armazenamento privado.
2. Abra **CONFIG → NOTEPAD2 X64 → ABRIR**, aguarde dez segundos depois de ver a janela e toque dentro da área branca.
3. Em **TECLAS**, use Ctrl e depois A. Digite `teste`, apague e recoloque a última letra, salve com **CTRL+S** e toque em **FECHAR**.
4. Reabra pelo mesmo botão sem reiniciar o EasyExe. Confira o texto, acrescente um caractere, salve e feche. Em caso de falha, exporte o relatório por **CONFIG** antes de uma nova tentativa. Não limpe os logs.
5. Confira a contagem de fontes e cursores, o erro e a sequência X11, os XIDs, as mensagens WM e o campo de alteração do documento. Uma gravação em laboratório não confirma estabilidade no aparelho.

## Validação da revisão a31238c

- [Código validado](https://github.com/MigguelGG/EasyExe/commit/a31238c325668daecf1a76eb0ec017b58ea6f6df). Compilação limpa local com JDK 17, SDK 35, integração dos módulos locais e APK Debug dev.easyexe.lab de 61.257.327 bytes. Assinatura, alinhamento e conteúdo conferidos. A fonte ocupa 5.422 bytes comprimidos no APK local. A verificação do integrado agora compara o SHA-256 do BDF.
- Gradle executou 57 testes com sucesso, sem falhas. Um teste gráfico opcional ficou reservado à execução separada. O Lint registrou zero erros e cinco avisos no app, nenhum nos módulos Wine e Box64. A primeira rodada revelou um erro no deslocamento de leitura do teste de listagem. A correção usa o início efetivo da fatia de bytes e manteve a resposta do servidor.
- [Testes de fonte](../app/src/test/java/dev/easyexe/CursorFontTest.kt), [foco e entrada](../app/src/test/java/dev/easyexe/SoftX11Test.kt) e [diagnóstico após reinício](../app/src/test/java/dev/easyexe/SessionTest.kt). Um cliente libX11 do host encontrou somente cursor com XListFontsWithInfo e obteve a fonte por XLoadQueryFont com cu?sor.
- A releitura do trecho final do stderr original da bancada encontrou o erro Xlib 45, sequência 990, TID do editor, endereço nulo, registradores e quadro x64 wine-kernelbase+36361. O [Box64 utilizado](https://github.com/ptitSeb/box64/blob/2f130fab1d6e1a4ee8a71dc60cfdfcc839ad192a/src/libtools/signals.c) escreve os quadros antes do cabeçalho do sinal. O analisador preserva o bloco imediatamente anterior em cada canal.
- O ensaio gráfico opcional passou separadamente (um teste, duas aberturas). A JVM executou o SoftX11 da revisão e leu o BDF do APK. Com os executáveis do APK em ARM64 emulado, o Notepad2 x64 abriu a fonte nas duas sessões, com glifo 152. O servidor registrou 46 eventos enfileirados e escritos, nenhum sem destino, zero erros X11 e zero falhas de transporte. O teste enviou entrada diretamente ao servidor, sem validar a tela tátil física. O teclado cinza foi testado separadamente via Robolectric.
- A primeira gravação resultou em `easyexe 032` (11 bytes). O mesmo prefixo reabriu o documento e o segundo ciclo acrescentou `!` (12 bytes). O teste conferiu o conteúdo após o fechamento e após a limpeza opcional. O texto é uma constante do teste. As capturas novas tiveram SHA-256 idêntico ao das imagens de bancada já armazenadas para [gravação](notepad2-035-save.png), [reabertura](notepad2-035-before.png) e [segunda edição](notepad2-035-reopen.png). Os arquivos não foram duplicados.
- [GitHub Actions integrado](https://github.com/MigguelGG/EasyExe/actions/runs/53216135191) aprovado para a31238c. O [artefato de teste](https://github.com/MigguelGG/EasyExe/actions/runs/53216135191/artifacts/18432142525) é temporário. A execução no Redmi permanece pendente.
