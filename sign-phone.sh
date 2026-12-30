#!/usr/bin/env bash
set -euo pipefail
umask 077
if [ -r "$HOME/Android/env.sh" ]; then source "$HOME/Android/env.sh"; fi
cd "$(dirname "$0")"
private="$HOME/Android/keys/NativeBack"
if [ "$(id -u)" = 0 ]; then echo '请使用普通 Termux 会话。' >&2; exit 2; fi
input=bridge/build/outputs/apk/release/bridge-release-unsigned.apk
test -s "$input"
for f in java_init.list native_init.list scope.list module.prop; do
    unzip -p "$input" "META-INF/xposed/$f" | cmp - "bridge/src/main/resources/META-INF/xposed/$f"
done
# In addition to our own library, the Miuix / AndroidX stack brings in
# the graphics-path 1.1.0 arm64 implementation. Do not accept any other packaged libraries.
test "$(unzip -Z1 "$input" | grep '^lib/.*[.]so$' | LC_ALL=C sort)" = "$(printf '%s\n' lib/arm64-v8a/libandroidx.graphics.path.so lib/arm64-v8a/libnativeback.so)"
test "$(unzip -p "$input" lib/arm64-v8a/libandroidx.graphics.path.so | sha256sum | cut -d' ' -f1)" = 17ee8d0a8f3c2a7b7b2f0b4e1a93c09e4fbdd1c9bfb335fee238c2767c2c03c1
unzip -p "$input" lib/arm64-v8a/libnativeback.so | cmp - bridge/build/native/arm64-v8a/libnativeback.so
python tools/port_overview.py --check
python tools/port_panel.py --check
for doc in bridge/src/main/resources/META-INF/NativeBack-*.txt; do
    test -s "$doc"
    unzip -p "$input" "META-INF/${doc##*/}" | cmp - "$doc"
done
test "$(apkanalyzer manifest application-id "$input")" = dev.local.nativeback
version=$(apkanalyzer manifest version-name "$input")
[[ $version =~ ^[0-9]+[.][0-9]+([.][0-9]+)?$ ]]
out="NativeBack-$version-api102.apk"
if [ ! -e "$private" ]; then
    if compgen -G 'NativeBack-*-api102.apk' >/dev/null; then
        echo '检测到现有发行包，请先恢复私有签名文件。' >&2
        exit 1
    fi
    mkdir -p "$private"
    openssl rand -hex 32 > "$private/pass"
    keytool -genkeypair -storetype PKCS12 -keystore "$private/nativeback.p12" -storepass:file "$private/pass" \
        -alias nativeback -keyalg RSA -keysize 3072 -sigalg SHA256withRSA -validity 10000 \
        -dname 'CN=NativeBack Local Android Build' -noprompt
fi
test -s "$private/nativeback.p12" && test -s "$private/pass" || { echo '签名文件不完整。' >&2; exit 1; }
candidate="$private/build.apk"
apksigner sign --ks "$private/nativeback.p12" --ks-key-alias nativeback --ks-pass "file:$private/pass" \
    --v4-signing-enabled false --out "$candidate" "$input"
apksigner verify --verbose --print-certs "$candidate"
zipalign -c -P 16 4 "$candidate"
cp -f "$candidate" "$out"
cmp "$out" "$candidate"
sha256sum "$out" | tee "$out.sha256"
