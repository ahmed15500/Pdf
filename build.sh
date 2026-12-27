#!/usr/bin/env bash
set -euo pipefail
umask 077
cd "$(dirname "$0")"

release_key="${PAPERBAT_KEYSTORE:-signing/paperbat.jks}"
case "${1:-}" in
    --test) mode=test ;;
    --release) mode=release ;;
    "")
        if [[ -n "${PAPERBAT_KEYSTORE:-}" || -f "$release_key" ]]; then
            mode=release
        else
            mode=test
        fi
        ;;
    *) printf 'Usage: %s [--test|--release]\n' "$0" >&2; exit 2 ;;
esac
if [[ "$mode" == release && ! -f "$release_key" ]]; then
    printf 'Release builds require the original Paperbat keystore. Set PAPERBAT_KEYSTORE to its path.\n' >&2
    exit 1
fi

if [[ -z "${JAVA_HOME:-}" && -x "$HOME/workspace/tools/jdk17/bin/javac" ]]; then
    export JAVA_HOME="$HOME/workspace/tools/jdk17"
fi
if [[ -n "${JAVA_HOME:-}" ]]; then
    export PATH="$JAVA_HOME/bin:$PATH"
fi
if ! command -v javac >/dev/null || [[ "$(javac -version 2>&1)" != "javac 17"* ]]; then
    printf 'JDK 17 is required with these Android Build Tools. Set JAVA_HOME to a JDK 17 installation.\n' >&2
    exit 1
fi

sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/workspace/tools/android-sdk}}"
tools="$sdk/build-tools/34.0.0"
if [[ ! -x "$tools/aapt2" ]]; then
    tools="$sdk/build-tools/android-14"
fi
android_jar="$sdk/platforms/android-34/android.jar"
if [[ ! -x "$tools/aapt2" || ! -f "$android_jar" ]]; then
    printf 'Install Android SDK Platform 34 and Build Tools 34.0.0, then set ANDROID_SDK_ROOT.\n' >&2
    exit 1
fi

mkdir -p build
stage="$(mktemp -d build/paperbat.XXXXXXXX)"
trap 'rm -rf -- "$stage"' EXIT
mkdir -p "$stage/gen" "$stage/classes" "$stage/dex"

manifest=app/src/main/AndroidManifest.xml
link_flags=()
if [[ "$mode" == test ]]; then
    sed -e 's/android:label="Paperbat"/android:label="Paperbat Test"/' \
        -e 's/android:authorities="com.ahmed.paperbat.apk"/android:authorities="com.ahmed.paperbat.test.apk"/' \
        -e '/android.permission.INTERNET/d' -e '/android.permission.REQUEST_INSTALL_PACKAGES/d' \
        "$manifest" > "$stage/AndroidManifest.xml"
    manifest="$stage/AndroidManifest.xml"
    link_flags+=(--rename-manifest-package com.ahmed.paperbat.test)
fi

"$tools/aapt2" compile --dir app/src/main/res -o "$stage/res.zip"
"$tools/aapt2" link -o "$stage/base.apk" -I "$android_jar" --manifest "$manifest" \
    --java "$stage/gen" "${link_flags[@]}" "$stage/res.zip"
find app/src/main/java "$stage/gen" -name '*.java' > "$stage/sources.txt"
javac -encoding UTF-8 --release 17 -cp "$android_jar" -d "$stage/classes" @"$stage/sources.txt"
mapfile -d '' -t classes < <(find "$stage/classes" -name '*.class' -print0)
"$tools/d8" --lib "$android_jar" --min-api 29 --output "$stage/dex" "${classes[@]}"
zip -qj "$stage/base.apk" "$stage/dex/"classes*.dex
"$tools/zipalign" -f 4 "$stage/base.apk" "$stage/aligned.apk"

if [[ "$mode" == release ]]; then
    key="$release_key"
    alias_name="${PAPERBAT_KEY_ALIAS:-paperbat}"
    export PAPERBAT_STORE_PASSWORD="${PAPERBAT_STORE_PASSWORD:-paperbat-local}"
    export PAPERBAT_KEY_PASSWORD="${PAPERBAT_KEY_PASSWORD:-$PAPERBAT_STORE_PASSWORD}"
    output=Paperbat.apk
else
    mkdir -p signing
    key=signing/paperbat-test.jks
    alias_name=paperbat-test
    export PAPERBAT_STORE_PASSWORD=paperbat-test
    export PAPERBAT_KEY_PASSWORD="$PAPERBAT_STORE_PASSWORD"
    if [[ ! -f "$key" ]]; then
        keytool -genkeypair -keystore "$stage/test.jks" -alias "$alias_name" \
            -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Paperbat Test" \
            -storepass:env PAPERBAT_STORE_PASSWORD -keypass:env PAPERBAT_KEY_PASSWORD
        ln "$stage/test.jks" "$key" 2>/dev/null || [[ -f "$key" ]]
    fi
    output=Paperbat-Test.apk
fi

"$tools/apksigner" sign --ks "$key" --ks-key-alias "$alias_name" \
    --ks-pass env:PAPERBAT_STORE_PASSWORD --key-pass env:PAPERBAT_KEY_PASSWORD \
    --v4-signing-enabled false --out "$stage/signed.apk" "$stage/aligned.apk"
verification="$("$tools/apksigner" verify --verbose --print-certs "$stage/signed.apk")"
if [[ "$mode" == release ]]; then
    original_certificate=28f214d8378d22e86e95b4c24c350671c46505bb57b399622afd5cc792aad875
    certificate="$(sed -n 's/^Signer #1 certificate SHA-256 digest: //p' <<< "$verification")"
    if [[ "$certificate" != "$original_certificate" ]]; then
        printf 'This keystore cannot update the published Paperbat app. Use the key that signed v1.\n' >&2
        exit 1
    fi
fi
printf '%s\n' "$verification"
mv -f -- "$stage/signed.apk" "$output"
"$tools/aapt" dump badging "$output" | sed -n '1,5p'
ls -lh "$output"
