# EasyExe 0.3.0 · Console externo e Notepad2

Versão de teste. O alvo gráfico oficial é o [Notepad2 portátil x64 4.2.25](https://www.flos-freeware.ch/notepad2.html). Ainda não é uma Alpha pública. Não houve execução da 0.3.0 em Android físico nesta rodada.

## Resultados e limites

| Ambiente | Evidência |
| --- | --- |
| Redmi Note 8 Pro, Android 10, **0.2.9** | O relatório do usuário confirmou prefixos com registro anterior, servidor 0 e console interno 47 em ambos os modos. O wineboot retornou c0000135. Os testes de versão e Unix não foram executados nesse relatório. |
| APK Debug 0.3.0, laboratório Linux com QEMU ARM64, Bionic AOSP 14, Box64 0.4.4-6 e Wine Lab 10.0-3 | O fluxo de importação do repositório executou um PE externo, iniciou um segundo processo Windows e validou a saída 83 do filho por GetExitCodeProcess. Pai e servidor saíram com 0. A segunda execução reutilizou o registro. Ao excluir o item, a biblioteca compartilhada continuou presente. |
| Laboratório ARM64 com Wine Debian ampliado | O módulo Notepad2.exe foi carregado. O wineboot terminou com 1, houve falhas em win32u e o servidor excedeu o prazo de encerramento. A saída 0 do editor não demonstra uma janela funcional. |
| Controle Linux **x86-64 nativo**, Wine 10.0 e Xvfb | Wineboot, consulta de registro e console concluídos. Notepad2 abriu editor.txt em janela direta. Ctrl+A substituiu o texto, Backspace corrigiu o último dígito e Ctrl+S gravou os 11 bytes esperados, easyexe 030. Resultado repetido em prefixo novo. Sem Box64 ou Android neste controle. |

## Inicialização e processos

O pacote mínimo não contém wineboot.exe. Ao permitir a reexecução do Box64 com o Wine Lab mínimo, o log registrou explicitamente a falha ao abrir C:\windows\system32\wineboot.exe com c0000135. O console independente ainda funciona. Essa combinação reproduz o diagnóstico da 0.2.9. O APK não distribui um boot ampliado que falhou no laboratório.

No host x86-64 o adaptador de teste passa um caminho privado em argv[0] com a opção -0 do QEMU. Quando o Box64 executa novamente o carregador, o adaptador reabre o mesmo ELF ARM64. Isso resolveu o ENOEXEC dos filhos no laboratório. Android usa o Box64 ARM64 diretamente. Nenhum script ou QEMU segue no APK.

O ensaio ampliado usa wine.inf, NLS (incluindo c_20127.nls), módulos Unix, executáveis, DLLs e arquivos .drv do Debian. Foram observados wineboot.exe, services.exe e rundll32.exe. Incluir winspool.drv resolveu o erro de importação de COMDLG32.dll pelo Notepad2. A inicialização ainda registrou falhas de fila e criação de janela. Houve sinais 11 em win32u.so+1fd60 com acesso a 0xc e RIP nulo em outros eventos. As bibliotecas de fontes e X11 do host também registraram símbolos glibc não resolvidos na Bionic. Não se atribui uma causa única a esses erros. O próximo passo é validar a cadeia de fontes e o driver de janela do Wine antes de portar o display ao Android. Não se deve desativar o Explorer interno como substituto para o suporte a janelas.

## Android e segurança

O botão CONSOLE X64 exige confirmação a cada vez. O app verifica o caminho privado, MZ, PE32+, AMD64, seções, flags e subsistema. O cliente recebe somente C:\target.exe como argumento, sem shell. O prefixo fica em filesDir/prefixes/UUID/wine64. O temporário do socket usa caminho curto e a execução é serializada. As DLLs são compartilhadas e a exclusão não segue links. EXECUTAR continua uma simulação. Atalhos apenas selecionam o item.

O filtro PE não verifica a procedência do código. O Wine herda o acesso a arquivos e à rede do EasyExe. Não existe isolamento de segurança por prefixo. Use apenas programas confiáveis em aparelho de teste. O console é experimental, sem stdin interativo, argumentos livres ou instalação de dependências externas. Os limites são 10 s no cliente e 20 s no servidor. ENCERRAR cancela os processos diretos. O término de todos os descendentes destacados não foi comprovado em Android. Não liberar a Alpha antes de validar esse ciclo, segurança, boot e janela física.

## Como repetir

1. Siga a [compilação com laboratório Bionic](../README.md). O teste [Box64Test](../app/src/test/java/dev/easyexe/Box64Test.kt) usa o [PE externo compilado do código C](../experiments/wine/child.c). O executável é um artefato separado, sem cópia no APK.
2. No Redmi, instale os três APKs com a mesma assinatura ou mantenha os módulos compatíveis da 0.2.9. Em CONFIG, prepare Box64 e valide x86-64. Em INSTALAR importe EasyExe-child-x64.exe, selecione CONSOLE X64 e confirme. Confira em LOGS a linha easyexe-child-x64/1 exit=83, console 0 e servidor 0. Reabra o app, revalide o interpretador e repita. Confira registro anterior=true e a saída novamente. Os dados brutos do programa ficam em LOGS e não entram no relatório exportado.
3. Para os controles do editor, use Debian amd64, Wine 10.0~repack-6 extraído conforme [documentação do Wine](wine.md), zlib1.dll x64 em x86_64-windows, os módulos do APK compilados, Xvfb, libXtst, xauth, xwininfo e Python 3. O diretório raiz deve conter usr/lib/wine e usr/share/wine. Use uma cópia descartável do pacote para os ensaios e pelo menos 1 GiB disponível para o controle nativo.

```bash
# Extraia o ZIP portátil oficial antes de executar. O editor não é redistribuído.
bash experiments/wine/notepad2-x11.sh "$DEBIAN_ROOT" "$NOTEPAD2_EXE"
python3 experiments/wine/notepad2-arm64.py "$(command -v qemu-aarch64)" "$BIONIC" "$DEBIAN_ROOT" "$NOTEPAD2_EXE"
```

O [controle de janela](../experiments/wine/notepad2-x11.sh) reserva o display local :182 com cookie privado, sem TCP nem desktop Windows, e não deve ser usado com esse display ocupado. SCREENSHOT opcional usa ImageMagick. O [ensaio ARM64](../experiments/wine/notepad2-arm64.py) preserva logs no diretório temporário indicado e termina sem aprovação gráfica. Revise os logs antes de compartilhá-los.

O ZIP oficial tem SHA-256 37a62f7e891335a1e671f444cefe761fcd814a2fa1a3141fe2501d8433d8920b. Os dois roteiros exigem Notepad2.exe com SHA-256 c6086336a827a9852ee5cf6f46ffb7b1fccf82f194132a0c8a217d1240654f9f. Consulte License.txt no ZIP para as condições de Florian Balmer e dos componentes do editor. O controle usou Xvfb 21.1.16 da Debian. Nenhuma nova dependência gráfica foi embarcada.

## Build local

JDK 17, SDK 35, NDK 28.2.13676358 e Gradle 8.11.1 offline. Build Debug do app a partir de diretório limpo, seguido de recompilação incremental. Box64 e Wine Lab mantidos. Passaram 40 testes, sem omissões, incluindo importação, confirmação e cancelamento da execução, console emulado e persistência. Lint com zero erros e três avisos anteriores de orientação e armazenamento. Assinatura, alinhamento e conteúdo dos APKs conferidos. App com 9.985.749 bytes, Box64 com 5.812.876 e Wine Lab com 7.545.575. Nenhum teste instrumentado em hardware foi executado.
