#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
sdk=${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Android/Sdk}}
platform="$sdk/platforms/android-36/android.jar"
build_tools="$sdk/build-tools/36.0.0"
out=build/apk
apk=dist/trama-0.4.0.apk
mkdir -p "$out" dist
work=$(mktemp -d "$out/work.XXXXXX")
trap 'rm -rf "$work"' EXIT
mkdir -p "$work"/{classes,dex,java}
"$build_tools/aapt2" compile --dir res -o "$work/resources.zip"
"$build_tools/aapt2" link -I "$platform" --manifest AndroidManifest.xml \
  --java "$work/java" -A assets -o "$work/resources.apk" "$work/resources.zip"
find src "$work/java" -name '*.java' | sort > "$work/sources.txt"
javac --release 11 -encoding UTF-8 -classpath "$platform" -d "$work/classes" @"$work/sources.txt"
jar cf "$work/classes.jar" -C "$work/classes" .
"$build_tools/d8" --min-api 26 --lib "$platform" --output "$work/dex" "$work/classes.jar"
cp "$work/resources.apk" "$work/unsigned.apk"
python3 - "$work" <<'ZIP'
import sys
from pathlib import Path
from zipfile import ZipFile

build = Path(sys.argv[1])
with ZipFile(build / "unsigned.apk", "a") as apk:
    for dex in sorted((build / "dex").glob("classes*.dex")):
        apk.write(dex, dex.name)
ZIP
"$build_tools/zipalign" -f 4 "$work/unsigned.apk" "$work/aligned.apk"
key=${TRAMA_KEYSTORE:-$out/local-signing.jks}
if [[ -z ${TRAMA_KEYSTORE:-} && ! -f $key ]]; then
  keytool -genkeypair -keystore "$key" -storepass android -keypass android \
    -alias trama -keyalg RSA -keysize 2048 -validity 10000 -dname 'CN=Trama Local Build'
fi
"$build_tools/apksigner" sign --ks "$key" --ks-key-alias "${TRAMA_KEY_ALIAS:-trama}" \
  --ks-pass "${TRAMA_KS_PASS:-pass:android}" --out "$work/signed.apk" "$work/aligned.apk"
"$build_tools/apksigner" verify --verbose "$work/signed.apk"
mv "$work/signed.apk" "$apk"
ls -lh "$apk"
