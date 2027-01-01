# EasyExe 0.3.5 • Diagnóstico da sessão do Notepad2

## O que sabemos

No Redmi Note 8 Pro com Android 10, o teclado cinza aparecia, a imagem ficava congelada e só o editor fechava. O relatório da 0.3.4 continha o inventário do dispositivo, sem uma sessão gráfica. Ele não permite identificar o processo que saiu nem provar um deadlock ou sinal fatal.

Na bancada, a 0.3.4 conseguiu editar e salvar. O servidor Wine 10 registrou mensagens de mouse, tecla e caractere na thread inicial do editor. O Box64 também registrou SIGSEGV tratado durante uma execução que terminou normalmente. Por isso, um sinal observado isoladamente não comprova uma queda.

## Correções e limites

- O X11 selecionava a última janela mapeada mesmo quando ela não recebia teclas. Agora respeita o foco elegível, verifica as assinaturas de eventos no toque e solta a captura ao ocultar ou destruir a janela. O fechamento usa a janela de entrada e conserva a confirmação de alterações pelo Wine.
- A fila de toque e teclado pertence à sessão. Alternar entre LOGS e TELA ou remover a vista Android não encerra mais essa fila. O cliente gráfico só copia a imagem de novo após mudanças no X11 ou troca da vista. A falha de escrita em um destinatário não derruba a conexão que solicitou o evento.
- A leitura do stderr processa blocos e filtra o protocolo do servidor antes do processamento geral. O diagnóstico associa o PID da conexão X11 local à thread inicial informada pelo Wine. Os prazos e as proteções do prefixo continuam como na [0.3.4](redmi-034.md).
- A cada 1,5 s, uma tarefa de E/S independente da tela e do bloqueio de desenho grava até 20 amostras por substituição atômica. São até 16 KiB por sessão, com uma anterior e uma atual. Uma interrupção pode perder a última fração ou mais se o armazenamento estiver bloqueado. A exportação relê o disco. LIMPAR apaga os dois registros.

## Como testar no Redmi

1. Use o APK **EasyExe-Integrado** da 0.3.5. Preserve os dados antes de qualquer reinstalação. Não desinstale se houver documentos importantes sem cópia.
2. Em **CONFIG → NOTEPAD2 X64 → ABRIR**, toque na primeira linha. Abra **TECLAS**, toque em Ctrl e depois em A, digite `teste`, apague e recoloque a última letra. Alterne **LOGS → TELA**, reabra **TECLAS** e digite mais uma letra.
3. Use **CTRL+S** e **FECHAR**. Aguarde a volta aos logs. Abra novamente sem reiniciar o EasyExe e confira o texto. Altere, salve e feche outra vez.
4. Em caso de congelamento, toque e pressione uma tecla, espere três segundos e use **ENCERRAR** se necessário. Isso pode perder edições não salvas. Em **CONFIG → EXPORTAR RELATÓRIO**, exporte o arquivo antes de novos testes. Se o EasyExe fechar, abra-o e exporte. Evite LIMPAR.

## Como localizar uma interrupção

Compare amostras consecutivas. Os contadores são cumulativos e medem etapas diferentes.

- **Android** conta toques, combinações e pedidos de fechamento. **X11** conta cliques e teclas pressionadas, inclusive modificadores. **fila** e **escritos** incluem solturas e podem ter múltiplos destinatários. **semDestino** indica falta de entrega. **req**, **op** e **imagens** ajudam a separar atividade de protocolo e pintura.
- **WM(key/char/click)** conta respostas do Wine a get_message na thread inicial do PID do editor. Pode haver consultas repetidas. Uma resposta não prova processamento pela janela ou salvamento. Ausência da correlação de PID deixa o campo indisponível. Não se registram texto, códigos das teclas, argumentos das mensagens ou títulos nas amostras.
- **exit** é a saída de um filho direto, wineserver ou Explorer. **exitSolicitado**, **exitThread** e **processoEncerrado** distinguem o pedido de término do editor, a saída da thread inicial e a confirmação de término pelo Wine. O Android não fornece ao EasyExe o status Unix de um neto via Process. **sinal possível** é uma hipótese pelo código de saída. **sinalObservado** registra um marcador do Box64 com TID, inclusive em sinais tratados. Um último registro sem encerramento não determina a causa.

## Resultados da bancada em 1º de janeiro de 2027

- Teste controlado com o mesmo fluxo de pedidos X11 nas duas versões. Uma janela de 160 × 100 pixels com foco recebeu um clique e Ctrl+S, totalizando seis eventos de pressionamento e soltura. Sem sobreposição, as duas versões entregaram 6/6. Depois de mapear uma janela auxiliar sem assinaturas de entrada por cima, a 0.3.4 entregou 0/6 e a 0.3.5 entregou 6/6. O caso de regressão está em [SoftX11Test](../app/src/test/java/dev/easyexe/SoftX11Test.kt). Não sabemos se essa sobreposição existia no Redmi.
- A leitura da captura do Wine 10 da bancada da 0.3.4 pelo analisador da 0.3.5 identificou os PIDs distintos e contou 17 respostas de tecla, 13 de caractere e uma de clique para a thread do Notepad2. O pedido de saída e a saída da thread tinham código 0, seguidos pelo encerramento do processo. Neste ensaio o PID foi correlacionado no host. A identificação pelas credenciais do socket Android ainda precisa do telefone.
- Compilação limpa local da revisão [c1b613e](https://github.com/MigguelGG/EasyExe/commit/c1b613e154bdcaf74b8adff3b09c02ab30cc34f2). APK integrado local de 61.242.625 bytes, com assinatura, alinhamento e conteúdo verificados. O Gradle registrou 53 testes aprovados e reservou o caso gráfico opcional para execução separada. O Lint dos três módulos registrou zero erros e cinco avisos no app sobre orientação, espaço disponível, construtor da vista e criação do bitmap.
- O teste gráfico separado passou em duas aberturas com o mesmo prefixo. O host usou QEMU ARM64, Bionic, Box64 em modo interpretado, Wine 10 e o servidor SoftX11 da 0.3.5 na JVM com uma ponte de laboratório. O Notepad2 portátil x64 real recebeu clique, Ctrl+A, digitação, retrocesso e Ctrl+S. O teste verificou o conteúdo exato de 11 bytes, fechou pelo protocolo WM_DELETE_WINDOW, reabriu, enviou End, Shift+1 e Ctrl+S e conferiu 12 bytes após o segundo fechamento e a limpeza dos dados opcionais. O servidor registrou 46 eventos enfileirados e 46 escritos, nenhum sem destino e nenhum erro de transporte.
- [Primeira gravação](notepad2-035-save.png) • [Texto reaberto](notepad2-035-before.png) • [Segunda gravação](notepad2-035-reopen.png). As três imagens vêm do framebuffer de laboratório. A entrada foi injetada no servidor em Java. O teste separado do teclado cinza usou Compose e Robolectric. Não há teste ponta a ponta do toque no Android físico nesta revisão.
- O [GitHub Actions integrado](https://github.com/MigguelGG/EasyExe/actions/runs/53181651680) concluiu a compilação, os testes, o Lint e a verificação do APK da revisão c1b613e com sucesso. O artefato EasyExe-Integrado é temporário.
