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
