#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
sdk="${ANDROID_HOME:?Set ANDROID_HOME to the Android SDK}"
bt="${BUILD_TOOLS:-$sdk/build-tools/35.0.0}"
jar="${PLATFORM_JAR:-$sdk/platforms/android-35/android.jar}"
out=build/local
src=app/src/main
rm -rf "$out"
mkdir -p "$out"/{cls,dex}
sed 's#<manifest #<manifest package="io.github.raimohan.gpscamera" android:versionName="1.3" android:versionCode="4" #' "$src/AndroidManifest.xml" > "$out/AndroidManifest.xml"
"$bt/aapt2" compile --dir "$src/res" -o "$out/res.zip"
"$bt/aapt2" link -I "$jar" --min-sdk-version 29 --target-sdk-version 35 --manifest "$out/AndroidManifest.xml" -o "$out/raw.apk" "$out/res.zip"
java -m jdk.compiler/com.sun.tools.javac.Main -source 8 -target 8 -Xlint:-options -encoding UTF-8 -bootclasspath "$jar:$bt/core-lambda-stubs.jar" -d "$out/cls" $(find "$src/java" -name '*.java')
"$bt/d8" --min-api 29 --lib "$jar" --output "$out/dex" $(find "$out/cls" -name '*.class')
(cd "$out"/dex && zip -q -0 ../raw.apk *.dex)
"$bt/zipalign" -p -f 4 "$out/raw.apk" "$out/aligned.apk"
ks="${KEYSTORE:-$HOME/.android/gps-camera-local.jks}"
export STOREPASS="${STOREPASS:-android}"
if [[ ! -f "$ks" ]]; then
  if [[ -n "${KEYSTORE:-}" ]]; then
    echo "The specified signing key does not exist." >&2
    exit 1
  fi
  mkdir -p "$(dirname "$ks")"
  keytool -genkeypair -keystore "$ks" -storepass:env STOREPASS -keypass:env STOREPASS -alias gpscamera -keyalg RSA -keysize 3072 -validity 10000 -dname "CN=GPS Camera (local)"
fi
"$bt/apksigner" sign --ks "$ks" --ks-pass env:STOREPASS --out "$out/GPS-Camera.apk" "$out/aligned.apk"
"$bt/apksigner" verify --verbose "$out/GPS-Camera.apk"
