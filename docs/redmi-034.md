# EasyExe 0.3.4 • Sessões e entrada do Notepad2

## Evidência física disponível

O usuário viu a janela completa do Notepad2 x64 no Redmi Note 8 Pro com Android 10 na 0.3.3. O toque e o teclado não responderam e a tentativa seguinte ficou em espera. O relatório posterior não continha a sessão. Ainda não há confirmação do motivo do travamento no telefone nem validação física da 0.3.4.

## O que mudou

O Wine pode iniciar uma segunda instância de Explorer e delegar a abertura do documento. No ensaio de reabertura, o lançador saiu com 0 enquanto Notepad2.exe ainda inicializava. A 0.3.3 cancelava o servidor após 15 segundos. A [nova lógica](../app/src/main/java/dev/easyexe/service/runtime/WinePrefix.kt) aguarda o wineserver em primeiro plano com `-p0`, que acompanha os clientes Wine. A saída registrada é do Explorer. O limite do lançador é dez minutos e o do servidor é dez minutos e meio. O prazo curto continua para saídas anormais do lançador.

**FECHAR** envia WM_DELETE_WINDOW ao editor, com Alt+F4 como alternativa. Se o documento foi modificado, responda à janela de confirmação. **ENCERRAR** pede confirmação para cancelar. Antes de interromper o servidor em execução, o EasyExe tenta solicitar o encerramento pelo Wine com `-k` usando o prefixo e o diretório temporário da sessão. O [armazenamento](../app/src/main/java/dev/easyexe/service/runtime/RuntimeStorage.kt) verifica o bloqueio do primeiro byte de lock conforme [Wine 10, server/request.c](https://gitlab.winehq.org/wine/wine/-/blob/wine-10.0/server/request.c). Se persistir um bloqueio, o app interrompe a tentativa antes de apagar o socket. A limpeza da sessão não apaga o prefixo ou editor.txt.

As respostas ao socket Android passam por uma [fila limitada por conexão](../app/src/main/java/dev/easyexe/service/runtime/X11Output.java) de até 256 pacotes e 1 MiB. A escrita acontece fora do bloqueio do desenho e da entrada. O toque seleciona a janela na posição indicada e mantém o destino durante o arrasto. Os modificadores ficam selecionados até a tecla seguinte. O servidor envia os eventos de pressionar e soltar em ordem inversa na liberação.

A última sessão gráfica recebe um registro privado de até 4 KiB, gravado por substituição atômica no início, em mudanças de etapa, aproximadamente a cada dez segundos e no término. O registro contém contagens de toques, teclas, imagens e erros, sem o conteúdo das teclas, texto ou títulos de janela. Uma interrupção abrupta pode perder os segundos finais. Depois de reiniciar, exporte **antes de outra abertura**. Uma nova sessão substitui a anterior. Limpar os logs também remove o registro local. Uma verificação atual pode ser anexada separadamente no mesmo arquivo.

## Teste no Redmi

1. Instale o APK integrado ARM64 de teste e reserve 400 MiB. Se o Android recusar a atualização por assinatura, preserve a instalação anterior enquanto houver dados importantes. Desinstalar apaga o armazenamento privado.
2. Abra **CONFIG → NOTEPAD2 X64 → ABRIR**. Toque na primeira linha. Em **TECLAS**, toque Ctrl e depois A, digite `teste`, use retrocesso e complete a palavra novamente. Toque **CTRL+S** e **FECHAR**. Aguarde o retorno aos logs.
3. Abra novamente pelo mesmo botão sem reiniciar o EasyExe. Confirme o texto e use **Fn → End** e **Shift → 1** para acrescentar `!`. Salve, feche e confira numa terceira abertura. Use **ABC** para voltar às letras. **ANDROID** mantém o teclado do sistema disponível.
4. Se a janela parar, tente LOGS e exporte em CONFIG assim que possível. Se o app fechar, abra-o e exporte antes de outra sessão. Não use documentos pessoais.

O teclado experimental usa o mapa americano e inclui Esc, Tab, Ctrl, Shift, Alt, Win, F1–F12, setas, Home, End, PgUp, PgDn, Ins, Del, PrtSc e atalhos. Gerar uma tecla não garante que o aplicativo a trate. Não há ponte com a área de transferência do Android nem captura de tela do aparelho por PrtSc. Layouts acentuados e combinações especiais precisam de testes físicos.

## Resultado de laboratório da revisão 0785fa2

A [compilação integrada no GitHub](https://github.com/MigguelGG/EasyExe/actions/runs/53178609321) passou e gerou o [artefato de teste](https://github.com/MigguelGG/EasyExe/actions/runs/53178609321/artifacts/18417832165). O APK local da mesma revisão mediu 61.231.037 bytes. Assinatura, alinhamento em 16 KiB e comparação dos módulos passaram. Lint do app com cinco avisos e nenhum erro. Lint de Box64 e Wine sem ocorrências.

A regressão local executou 50 testes com sucesso. O [teste gráfico opcional](../app/src/test/java/dev/easyexe/Box64Test.kt) rodou à parte com EASYEXE_TEST_REOPEN=edit, Box64 interpretador e Wine 10 sobre ARM64 emulado por QEMU 10.0.13 com Bionic no Linux. Um controlador de bancada usou SoftX11 e X11Output em JVM, uma ponte local para o socket e eventos enviados diretamente ao servidor. O APK não requer essa infraestrutura auxiliar no Android.

1. Clique, Ctrl+A, digitação de `easyexe 032x`, retrocesso e Ctrl+S resultaram em [11 bytes gravados](notepad2-034-save.png). O texto é uma sequência de teste preexistente.
2. Após WM_DELETE_WINDOW, a segunda abertura usou o mesmo prefixo. End, Shift+1 e Ctrl+S resultaram em [12 bytes gravados](notepad2-034-reopen.png), exatamente `easyexe 032!`. O teste conferiu o conteúdo antes e depois da remoção dos componentes opcionais.
3. Explorer e wineserver retornaram zero em ambos os ciclos. Foram 360 imagens e zero erros X11 no contador do servidor da bancada. O código de saída do editor filho não foi medido individualmente.

A bancada não exercitou o AndroidView, as teclas Compose, o IME Android, a reconexão via LocalServerSocket do Android ou uma interrupção forçada do aplicativo no telefone. Permanecem pendentes a validação física do ciclo completo e o comportamento dos atalhos especiais em cada aplicação.
