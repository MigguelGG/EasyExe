#!/usr/bin/env bash
# Run after assembleRelease, from the repository root. No secrets in Gradle or APKs.
set -euo pipefail
umask 077
tag=${GITHUB_REF_NAME:?}
[[ $tag =~ ^v(0|[1-9][0-9]{0,8})\.(0|[1-9][0-9]{0,8})\.(0|[1-9][0-9]{0,8})$ ]] || exit 1
tools="${ANDROID_HOME:?}/build-tools/35.0.0"
version=$("$tools/aapt" dump badging app/build/outputs/apk/release/app-release-unsigned.apk |
    sed -n "s/^package: .*versionName='\([^']*\)'.*/\1/p")
[[ $tag == "v$version" ]] || { echo "A tag não corresponde ao versionName." >&2; exit 1; }
key=$(mktemp "${RUNNER_TEMP:?}/easyexe.XXXXXXXX")
trap 'rm -f -- "$key"' EXIT
printf '%s' "${SIGNING_KEY_BASE64:?}" | base64 --decode > "$key"
unset SIGNING_KEY_BASE64
mkdir -p dist
for project in app box64 wine; do
    case "$project" in
        app) name=EasyExe ;;
        box64) name=EasyExe-Box64 ;;
        wine) name=EasyExe-Wine-Lab ;;
    esac
    "$tools/apksigner" sign --ks "$key" --ks-key-alias "${SIGNING_ALIAS:?}" \
        --ks-pass env:SIGNING_STORE_PASSWORD --key-pass env:SIGNING_KEY_PASSWORD \
        --v4-signing-enabled false --out "dist/$name.apk" \
        "$project/build/outputs/apk/release/$project-release-unsigned.apk"
done
unset SIGNING_STORE_PASSWORD SIGNING_KEY_PASSWORD
bash experiments/box64/verify-apks.sh dist/EasyExe{,-Box64,-Wine-Lab}.apk
tar -cf dist/Wine-source.tar -C wine/build/source .
(cd dist && sha256sum *.apk Wine-source.tar > SHA256SUMS)
