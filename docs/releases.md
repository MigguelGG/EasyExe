# Preparação de Releases

O [workflow](../.github/workflows/easyexe.yml) separa compilação de teste, assinatura e criação do rascunho. O fluxo não muda a visibilidade do repositório. A decisão de publicar cabe ao mantenedor.

## Antes da primeira tag

1. Gere uma chave de distribuição duradoura fora do repositório, por exemplo pelo Android Studio. Mantenha cópias protegidas e testadas da chave, alias e senhas. Registre a impressão SHA-256 do certificado. Perder a chave pode interromper atualizações. Consulte [assinatura Android](https://developer.android.com/studio/publish/app-signing).
2. Configure o ambiente **release** no GitHub. Restrinja as tags autorizadas e use aprovação de revisor quando disponível. Proteja a criação das tags para que apenas código revisado receba credenciais de assinatura.
3. Cadastre os segredos do ambiente `SIGNING_KEY_BASE64` (keystore em Base64, sem quebras de linha), `SIGNING_ALIAS`, `SIGNING_STORE_PASSWORD` e `SIGNING_KEY_PASSWORD`. Base64 é codificação e deve receber a mesma proteção do arquivo. Nunca grave esses valores no projeto, em logs ou no APK. Os três pacotes usam o mesmo certificado.
4. Atualize o `versionName` do app em formato estável X.Y.Z e incremente o `versionCode` de cada pacote alterado. Verifique migração, instalação e atualização sobre a versão pública anterior sem perda de dados. Um APK Debug com o mesmo identificador e outro certificado não poderá ser atualizado diretamente pela Release.

## Quando o mantenedor decidir lançar

- Selecione um commit revisado com testes e validação física. Envie uma tag `vX.Y.Z` que corresponda ao `versionName`. Um push na main ou a execução manual cria apenas artefatos Debug.
- O job de build testa o Debug e gera os três Release sem chave. O job `draft` baixa os artefatos, [assina com apksigner](../scripts/sign-release.sh), confere alinhamento, conteúdo e certificado comum. Chave ausente, tag divergente ou assinatura inválida interrompem o fluxo. O arquivo temporário da chave é removido ao encerrar o script.
- O comando `gh release create --draft --verify-tag` usa o token temporário do GitHub somente no passo de criação do rascunho. Revise as notas, os três APKs, os hashes em `SHA256SUMS` e os fontes em `Wine-source.tar`. Verifique os certificados com `apksigner verify --print-certs` contra a impressão registrada. Mantenha os fontes acessíveis nas mesmas condições que o APK Wine Lab.
- Publique manualmente somente quando desejar. A [API de última Release](https://docs.github.com/en/rest/releases/releases#get-the-latest-release) ignora rascunhos e pré-lançamentos. O EasyExe não usa autenticação. Com o repositório privado, a consulta pública pode retornar 404 mesmo que haja versões internas.
- Após uma Release pública estável, confira em um aparelho com versão anterior se **VERIFICAR ATUALIZAÇÕES** abre a página oficial após toque em **ABRIR RELEASE**. Confirme a atualização pelo instalador Android e repita a consulta. Não há permissão de instalação de pacotes no EasyExe.

O teste local de assinatura é independente dos segredos reais. Uma chave descartável só serve para conferir o processo e nunca deve ser reutilizada para distribuição.
