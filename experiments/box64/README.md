# Laboratórios do Box64

## Android com Bionic

O [procedimento principal](../../README.md#compilar-e-verificar) usa o [Box64 0.4.4](../../box64/build-box64.sh) com o [ELF estático](probe-x86_64.S), o [PIE dinâmico](probe-unix.S) e sua [biblioteca](libunix.c). O [teste JVM](../../app/src/test/java/dev/easyexe/Box64Test.kt) relê esses quatro arquivos do APK, confere os hashes e exercita o mesmo RuntimeManager. Só o teste prefixa a chamada com QEMU e fornece o diretório das bibliotecas Android.

O [script de preparação](prepare-bionic.sh) verifica o digest do [APEX ARM64 do AOSP Android 14](https://android.googlesource.com/platform/prebuilts/runtime/+/98857cec0a64b4524a3d1acfa9848dd7a8f3487b) e extrai linker64, libc, libdl e libm com debugfs em modo de leitura. O host não reproduz o Android completo. A ausência de /linkerconfig/ld.config.txt pode gerar avisos. Os testes exigem o marcador correto mesmo na presença de avisos. Nenhum desses arquivos do AOSP acompanha os APKs.

## Ensaio anterior com Debian e glibc

O teste opcional usa o mesmo `ProcessRunner` do app. Em uma máquina x86-64, o QEMU emula o processo ARM64 do Box64, que interpreta o pequeno ELF Linux x86-64 escrito neste diretório. O teste valida a linha `easyexe-x86_64/1`, a saída 37 e a ausência de timeout. Ele não mede desempenho.

O adaptador só é compilado na suíte JVM quando se informa `-Pbox64Lab`. Apenas o código do programa de teste é compartilhado. Os pacotes Debian e este adaptador ficam fora dos APKs. O teste não depende de binfmt_misc, de root nem de instalação de pacotes globais.

## Reprodução

Use um host Linux x86-64 com JDK 17, SDK e NDK conforme o README principal, GCC, dpkg-deb, curl e qemu-aarch64 no PATH. Na raiz do repositório, execute os comandos em Bash. As versões abaixo são as utilizadas no ensaio.

```bash
set -eu
lab="$(mktemp -d)"
curl -fL 'https://deb.debian.org/debian/pool/main/b/box64/box64_0.4.3-3+dfsg-1_arm64.deb' -o "$lab/box64.deb"
curl -fL 'https://deb.debian.org/debian/pool/main/c/cross-toolchain-base/libc6-arm64-cross_2.41-11cross1_all.deb' -o "$lab/arm-libc.deb"
echo "136cf47a54345d180cdcdb61ac320717d50047d6c0d13ca5e3f6335cd7e1bdbf  $lab/box64.deb" | sha256sum -c -
echo "82cd3a0c6754d36cb5a7acbd9fa64c38080a681608c41165736dc88438acfc71  $lab/arm-libc.deb" | sha256sum -c -
dpkg-deb -x "$lab/box64.deb" "$lab"
dpkg-deb -x "$lab/arm-libc.deb" "$lab"
gcc -nostdlib -static -s -Wl,--build-id=none experiments/box64/probe-x86_64.S -o "$lab/probe-x86_64"
./gradlew -PprobeQemu="$(command -v qemu-aarch64)" -Pbox64Lab="$lab" :app:testDebugUnitTest --tests dev.easyexe.LinuxBox64Test
```

O XML em `app/build/test-results/testDebugUnitTest/TEST-dev.easyexe.LinuxBox64Test.xml` registra os canais reais e o código de saída. A pasta temporária contém apenas insumos do ensaio e pode ser descartada ao final.

## Limites

O Box64 0.4.3 do Debian usa `/lib/ld-linux-aarch64.so.1` e bibliotecas ARM64 da glibc. Com `BOX64_DYNAREC=0` e QEMU 10.0.13, o ensaio terminou com 37. O Box64 avisou sobre suporte parcial a binários estáticos e sobre a localização do limite do heap. Um executável dinâmico precisaria de novas verificações de bibliotecas. A execução em um processo Android com Bionic, políticas SELinux e permissões reais continua pendente. Consulte as [decisões de runtime](../../docs/runtime.md).
