# Notepad2 no EasyExe 0.3.2

## Teste físico com um APK

Use **EasyExe-0.3.2-debug.apk** (edição integrada) em Android 10+ com sistema ARM64. Deixe cerca de 400 MiB livres antes de instalar. O Android pede confirmação da instalação. Uma assinatura Debug diferente impede atualizar por cima. Desinstalar apaga os dados privados, inclusive textos e prefixos.

1. Instale só esse APK. O teste funciona localmente, sem conta, chave manual, scripts, complementos, root, QEMU ou servidor externo. É possível testar em modo avião.
2. Abra **CONFIG → NOTEPAD2 X64 → ABRIR**. Aguarde a verificação e a primeira extração. O editor é cadastrado em **INSTALADOS** durante a preparação. Se o botão estiver bloqueado, anote a mensagem exibida acima dele. **EXECUTAR** na biblioteca continua sendo simulação.
3. Quando vir o editor com o arquivo aberto, toque no texto, use **TECLADO**, digite letras simples sem acentos, corrija com retrocesso e toque em **CTRL+S**. Feche com **File → Exit** antes do limite de dez minutos. **ENCERRAR** interrompe a sessão e pode perder alterações.
4. Repita a abertura por CONFIG. Verifique o texto salvo, feche e reabra o EasyExe e confira de novo. O arquivo privado fica em `prefixes/<id>/editor32/drive_c/editor.txt`. Excluir o item também apaga o texto. Não use documentos pessoais durante o teste.
5. No Redmi Note 8 Pro e no Galaxy S20 FE, registre modelo, Android, tempo até a primeira imagem, resultado do toque, digitação, salvamento e reabertura. Se a tela ficar vazia, use **LOGS** e depois **ENCERRAR**. Em CONFIG use **EXPORTAR RELATÓRIO** antes de limpar os logs.

## Como interpretar o diagnóstico

- Sem conexão no socket, conferir preparação, carregamento do Wine, servidor e winex11.
- Conexão sem aceite indica que a negociação X11 não terminou. O número de aceites inclui outros processos do Wine.
- Uma janela mapeada pode pertencer a um processo auxiliar. Imagens contam pedidos PutImage, inclusive para superfícies fora da tela. Erros indicam o número de respostas de erro e o último opcode. Nenhum contador prova que o editor apareceu.
- Compare os códigos de saída do editor e do wineserver com a alteração de editor.txt. O relatório registra se o conteúdo mudou, sem incluir o texto ou o segredo da sessão. Saída zero sozinha não confirma edição.

## Arquitetura e limites

O APK integrado fornece as bibliotecas nativas via PackageManager. O EasyExe verifica Box64 e Wine e testa o interpretador antes de abrir o editor. A extração gráfica só ocorre ao solicitar o editor. Cada arquivo é conferido por nome, tamanho e SHA-256 contra o catálogo do APK. A publicação local do pacote usa troca atômica. O editor é identificado pelo hash para evitar duplicatas. A limpeza de dados opcionais remove a extração compartilhada e o cache. Os arquivos compactados ficam no APK e o documento permanece no prefixo.

O app gera o número do display e um segredo aleatório de 16 bytes por sessão. AndroidX11 usa um socket Unix abstrato, valida o UID e atende o protocolo X11 sem abrir uma porta TCP. O arquivo Xauthority é temporário. O servidor SoftX11 implementa um subconjunto 2D TrueColor de 1024 × 720 em software. A tela Android encaminha toque, teclado ASCII e Ctrl+S. Sem dependência de Adreno, de desktop completo ou de aceleração gráfica. Faltam suporte geral às extensões X11, composição de texto, área de transferência e gerenciamento completo de janelas. O prefixo usa um registro inicial preparado no Linux. O wineboot a frio no Android continua pendente. Prefixos não isolam código malicioso do restante dos dados do app.

## Compilação integrada e licenças

A configuração abaixo é exclusiva de quem monta o APK. O workflow padrão continua produzindo a edição modular. Em Linux, use os [pré-requisitos do projeto](../README.md) e um pacote correspondente ao catálogo versionado. O pacote de um APK integrado também pode ser extraído de `assets/graphics.zip`.

```sh
./gradlew -PwineLab=true :box64:assembleDebug :wine:assembleDebug
stage="$(mktemp -d)/integrado"
python3 experiments/wine/offline-apk.py EasyExe-Graphics-0.3.2.zip "$stage"
./gradlew -PofflineRuntime="$stage" :app:assembleDebug
```

Para criar outro catálogo, use [graphics-pack.py](../experiments/wine/graphics-pack.py) com a árvore Wine Debian amd64 extraída, um prefixo descartável limpo, os caminhos de saída ZIP e catálogo e a distribuição portátil original. Revise o registro e os hashes antes de distribuir. Dependências de construção como Python não vão para o telefone.

Box64 0.4.4 (MIT e avisos de terceiros), Wine Debian 10.0~repack-6 (LGPL-2.1+), libunwind e liblzma mantêm os avisos no APK. Distribuir as fontes correspondentes do Wine junto à compilação. O módulo inclui DLLs Wine, NLS, Xlib/XCB, Fontconfig, FreeType, DejaVu Sans e bibliotecas auxiliares. Versões e textos de licença em `graphics.zip/NOTICES.txt`. O [Notepad2 4.2.25 x64](https://www.flos-freeware.ch/notepad2.html) acompanha o ZIP original com licença do autor. SHA-256 do ZIP original do editor: `37a62f7e891335a1e671f444cefe761fcd814a2fa1a3141fe2501d8433d8920b`. O [catálogo](../app/src/main/assets/graphics.sha256) fixa os componentes desta edição.

## Evidências desta versão

O pacote gráfico ocupa 37.880.007 bytes dentro do APK e 118.275.447 bytes extraído. Os 158 itens correspondem ao catálogo SHA-256. A biblioteca extraída é compartilhada, e os prefixos do console e do editor são separados.

O relato do Redmi Android 10 com a configuração externa anterior registrou cursor sobre fundo preto. Esse aparelho ainda não executou o APK integrado desta entrega.

No laboratório Linux, o ensaio anterior com Xvfb, JVM, QEMU ARM64, Bionic do AOSP, Box64 e Wine confirmou abertura, edição, salvamento de 11 bytes e encerramento do editor e do servidor com código 0. O registro foi preparado no Linux. A falha de PlugPlay e os sinais de inicialização do Wine continuam relevantes para um boot completo. A experiência com o servidor próprio é registrada separadamente abaixo.

O primeiro ensaio que desenhou a barra de menus no servidor próprio terminou com BadRequest em X_WarpPointer (opcode 41). O Wine saiu com 1. O servidor passou a alterar as coordenadas do ponteiro virtual, com teste de regressão por QueryPointer. O laboratório usa um adaptador de transporte para o socket abstrato e entrada injetada no servidor Java. Esse ensaio não controla a Activity, o teclado Android, o SELinux nem o toque físico.

A compilação limpa local do APK integrado executou 46 testes com sucesso e pulou o cenário gráfico reservado ao display isolado. Após a correção do ponteiro, a recompilação, os dois testes do servidor e o Lint passaram. O Lint do app registrou zero erros e cinco avisos sobre orientação, armazenamento e View do editor. O Android SDK confirmou assinatura Debug v2 e alinhamento. Os arquivos de Box64 e Wine coincidem com os módulos de origem. O APK final tem 61.307.886 bytes, SHA-256 `6c80cd749bf6d4b04dc201e1e263913c908c0740e3c27013f748c18b733d395b`. A verificação local é independente do GitHub Actions.

Na primeira repetição com o servidor corrigido e a máquina sob carga, duas conexões foram aceitas, sem imagens. Editor e servidor saíram com 0 mas o arquivo continuou com o texto original. O teste de edição falhou. O log inclui PlugPlay e SIGSEGV em kernelbase + 0x36361. Esses sinais também apareceram em ensaios que abriram janela, portanto a causa dessa saída ainda não foi isolada.

No ensaio isolado com os componentes do APK final e o servidor interno em JVM, houve duas conexões aceitas, zero imagens e nenhuma alteração em editor.txt. O teste de edição falhou apesar das saídas 0 do editor e do wineserver. Não há confirmação de janela funcional no Android.
