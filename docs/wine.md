# Wine Lab · EasyExe 0.2.4

**Resultado limitado ao carregador.** O Wine x86-64 respondeu à consulta de versão através do Box64 compilado para Android, em laboratório Linux com QEMU ARM64 e Bionic. Não foi possível inicializar o prefixo. Abertura de executáveis Windows, integração gráfica e 7-Zip continuam pendentes.

## Caminho escolhido

O [teste Unix anterior](unix.md) usava um ELF com ponto de entrada próprio. O Wine do Debian usa a inicialização da glibc e carrega a parte Unix da ntdll. Com o Box64 anterior, o carregador falhou ao resolver `__libc_start_main` e o processo abortou com 134. O [patch aplicado ao Box64 0.4.4](../box64/easyexe-dispatch.patch) mantém a entrada Android e inclui a implementação glibc já existente no próprio projeto para convidados x64. Na Bionic, associa `__errno_location` a `__errno`, `__getdelim` a `getdelim` e converte a ordem dos argumentos de `__assert_fail` para `__assert2`.

A revisão 3 do módulo Box64 anuncia essa capacidade em seu manifesto assinado. O app conserva os testes anteriores para módulos antigos. O Android inicia somente o executável ARM64 do Box64 instalado pelo PackageManager. Não há código nativo baixado pelo app, instalação de glibc, rootfs, PRoot ou dependência do QEMU no Android.

O [Wine Lab](../wine/build.gradle.kts) é um APK opcional sem Activity. O [gerenciador](../app/src/main/java/dev/easyexe/service/runtime/RuntimeManager.kt) exige ABI compatível, assinatura comum, módulo preparado e interpretador aprovado na sessão. O [adaptador](../app/src/main/java/dev/easyexe/service/runtime/Wine.kt) confere quatro ELF contra hashes fixados no app. Cria links simbólicos privados para os nomes Unix dos arquivos instalados, com HOME, TMPDIR e WINEPREFIX exclusivos da sessão. Os links são descartados ao final sem seguir os destinos. O carregador usa o interpretador e as bibliotecas x64 específicas do módulo. A chamada fixa é `wine64 --version`. O resultado exige stdout exato, marcador do interpretador, saída 0 e nenhum timeout. O limite no aparelho é 5 s, com até 4 KiB por canal.

As bibliotecas instaladas são compartilhadas e não são copiadas para os itens. A biblioteca de usuário mantém uma pasta por UUID, fora do cache experimental. Não há registro ou drive C válido nesses diretórios. Para um prefixo futuro, versionar o conjunto compartilhado de módulos imutáveis e manter registro, drive C, sockets e dados de usuário separados por prefixo. A remoção de um módulo deve bloquear apenas as funções dependentes.

## Inventário

A [receita com SHA-256](../wine/prepare.sh) obtém arquivos Debian amd64 sem instalar pacotes no host. A seleção mínima facilita reproduzir o teste sem ocupar o armazenamento do aparelho com um ambiente Windows incompleto.

| Componente | Versão e licença | Bytes extraídos no dispositivo |
| --- | --- | ---: |
| [Wine](https://github.com/wine-mirror/wine/tree/wine-10.0) loader | Debian 10.0~repack-6, LGPL-2.1+ | 14.792 |
| Wine ntdll.so | mesma distribuição e licença | 581.088 |
| [libunwind8](https://deb.debian.org/debian/pool/main/libu/libunwind/) | 1.8.1-0.1, Expat | 72.088 |
| [liblzma5](https://deb.debian.org/debian/pool/main/x/xz-utils/) | 5.8.1-1+deb13u2, 0BSD | 198.832 |
| Box64 e testes do módulo | 0.4.4-3, MIT e [avisos](../box64/src/main/assets/BOX64-NOTICES.txt) | 22.493.976 |

O Wine Lab acrescenta 866.800 bytes de ELF após a extração. O APK traz os avisos Debian e a LGPL-2.1. Para redistribuir o módulo, forneça também os arquivos de `wine/build/source`, com o [fonte Debian](https://deb.debian.org/debian/pool/main/w/wine/) original, patches, regras de compilação, arquivo .dsc e receita de empacotamento. O laboratório baixa cerca de 107 MiB de pacotes binários e 33 MiB de fontes no computador. Os pacotes completos wine64 e libwine declaram juntos 743.580 KiB instalados, antes de dependências e de um prefixo. Não são instalados no telefone.

O `readelf` identificou `libc.so.6` no loader e no servidor. A ntdll Unix depende de `libc.so.6` e `libunwind.so.8`, que requer liblzma. O loader referencia símbolos até GLIBC_2.34, o servidor e ntdll até GLIBC_2.38. A adaptação pelo Box64 cobre apenas o que foi exercitado. O lado Windows ainda requer outros módulos PE, fontes, suporte a processos filhos e comunicação com o wineserver. Bibliotecas de áudio, gráficos e impressão dos pacotes completos ficaram fora deste teste.

## Reprodução e evidências

Execute primeiro os [comandos de compilação](../README.md#compilar-e-verificar). A suíte de testes extrai os APKs reais e passa pelo gerenciador Kotlin. O [ensaio do prefixo](../wine/prefix-lab.sh) é manual, separado do CI e exclusivo para Linux. Ele usa as mesmas bibliotecas, mais wineserver64, wineboot.exe, ntdll.dll e arquivos NLS extraídos apenas no host. Executa em pastas temporárias novas, grava stdout, stderr e código de saída para cada etapa e termina com erro se o prefixo não foi confirmado.

```bash
bash wine/prefix-lab.sh "$(command -v qemu-aarch64)" "$lab/bionic"
```

| Ensaio local em QEMU user-mode ARM64 + Bionic AOSP 14 | Resultado observado |
| --- | --- |
| ARM64, interpretador x64, Dynarec x64, Unix dinâmico | Saídas 42, 37, 37 e 38. O controle Unix sem a biblioteca saiu com 3. |
| `wine64 --version` | stdout `wine-10.0 (Debian 10.0~repack-6)`, saída 0, sem timeout. A Bionic avisou sobre a ausência de linkerconfig no ambiente reduzido. |
| `wine64 wineboot.exe --init` | stdout vazio. Falha `wine: could not exec the wine loader`. Foram observados códigos 1 e 134 em tentativas distintas. Em uma delas a Bionic detectou um mutex destruído no encerramento. |
| Entrada seguinte do [carregador Wine](https://github.com/wine-mirror/wine/blob/wine-10.0/dlls/ntdll/unix/loader.c) com `WINELOADERNOEXEC=1` | stdout vazio. Criou a pasta de configuração e o arquivo wineserver. Erro de charset e `Pointer tag ... was truncated` na Bionic, SIGABRT, saída 134. Sem registro e drive C. |

Esses erros não identificam isoladamente a causa no Android físico. A reexecução de um ELF ARM64 pelo QEMU em modo usuário depende do host. O teste com NLS eliminou os avisos de arquivos de localização ausentes. Persistem problemas na fronteira glibc/Bionic. Não foram desativadas as proteções de memória. O teste de prefixo não é oferecido no aparelho porque falta um conjunto completo de módulos e o gerenciador controla somente o filho direto. O próximo passo técnico é isolar a reexecução, a tradução de locale e a origem do ponteiro entregue a free, além de validar o ciclo de vida do wineserver antes de qualquer tentativa gráfica.

## Conferência física pendente

O ADB não encontrou aparelho conectado. A compilação do APK de instrumentação não executa testes físicos. No Redmi Note 8 Pro e no Galaxy A22, confirme a variante real, ABI e Android. Instale os três APKs de uma mesma compilação, use CONFIG e repita ARM64, interpretador, Unix e Wine. Exporte o diagnóstico. Verifique assinaturas, links privados, acesso ao diretório nativo do módulo, cancelamento, espaço livre e remoção independente. Teste Dynarec separadamente. Não extrapole resultados antigos do Redmi nem resultados de QEMU para esta versão.

## Compilação local 0.2.4

O Gradle Wrapper com JDK 17, SDK 35, Build Tools 35.0.0 e NDK 28.2.13676358 executou a limpeza dos três módulos, compilação Debug, testes e Lint. Após um ajuste de estilo Kotlin, a verificação final passou com **26 testes JVM, zero falhas e zero omissões**. Inclui Robolectric, respostas controladas de rede e os ELF dos APKs sob QEMU. O teste final de versão levou 194 ms no laboratório. Lint sem erros, com três avisos preexistentes no app (orientação fixa e duas estimativas de armazenamento) e nenhum nos módulos.

| APK | Debug local em bytes | Release assinada para ensaio em bytes |
| --- | ---: | ---: |
| EasyExe | 9.972.027 | 7.300.695 |
| EasyExe Box64 | 5.808.756 | 5.276.804 |
| EasyExe Wine Lab | 470.549 | 443.661 |

As variantes Release compilaram localmente. O ensaio de assinatura com chave descartável recusou uma versão divergente e passou com a versão correta. Foram verificados alinhamento, assinaturas comuns, arquivos nativos, avisos e somas. Os tamanhos podem mudar com a chave e o ambiente de compilação. A sintaxe YAML e os comandos Bash do workflow foram conferidos localmente. A criação do rascunho no GitHub e a atualização a partir de uma Release pública ainda precisam de validação pelo mantenedor.
