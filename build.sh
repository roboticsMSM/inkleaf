#!/usr/bin/env bash
# Builds an app module with the Android SDK tools only (no Gradle, no downloads).
# Usage: ./build.sh pentest [--install]
set -euo pipefail
cd "$(dirname "$0")"
M=${1:?module name}
SDK=${ANDROID_HOME:-$HOME/Android/Sdk}
BT=$SDK/build-tools/35.0.0
JAR=$SDK/platforms/android-35/android.jar
OUT=build/$M
# RELEASE=1 makes the app for others: no Google client of yours inside, and not debuggable.
RELEASE=${RELEASE:-}
[ -n "$RELEASE" ] && OUT=build/$M-release
rm -rf "$OUT"
mkdir -p "$OUT/classes" "$OUT/dex"

# Google client details go from the gitignored secrets.properties into a generated class.
mkdir -p "$OUT/gen"
prop() { if [ -f secrets.properties ]; then sed -n "s/^$1=//p" secrets.properties | tr -d '\r '; fi; }
ID=$(prop GOOGLE_CLIENT_ID)
SECRET=$(prop GOOGLE_CLIENT_SECRET)
if [ -n "$RELEASE" ]; then ID=; SECRET=; fi
DEBUG=(--debug-mode)
[ -n "$RELEASE" ] && DEBUG=()
for v in "$ID" "$SECRET"; do
  [[ "$v" =~ ^[A-Za-z0-9._-]*$ ]] || { echo "unexpected character in secrets.properties" >&2; exit 1; }
done
printf 'package com.inkleaf.%s;\nfinal class Secrets {\n    static final String CLIENT_ID = "%s";\n    static final String CLIENT_SECRET = "%s";\n}\n' \
  "$M" "$ID" "$SECRET" > "$OUT/gen/Secrets.java"

# Libraries: the folders named in <module>/libs.txt (and in $EXTRA_LIBS), filled by tools/fetch.py.
LIBS=()
CP=("$JAR")
RES=()
ASSETS=()
PACKAGES=()
if [ -d "$M/src/main/res" ]; then
  "$BT/aapt2.exe" compile --dir "$M/src/main/res" -o "$OUT/res.zip"
  RES+=(-R "$OUT/res.zip")
fi
mkdir -p "$OUT/lib" "$OUT/assets" "$OUT/jni"
for dir in $( [ -f "$M/libs.txt" ] && tr -d '\r' < "$M/libs.txt" ) ${EXTRA_LIBS:-}; do
  [ -d "$dir" ] || { echo "missing $dir: see tools/fetch.py" >&2; exit 1; }
  for f in "$dir"/*.jar; do [ -f "$f" ] && LIBS+=("$f"); done
  for f in "$dir"/*.aar; do
    [ -f "$f" ] || continue
    n=$(basename "$f" .aar); x=$OUT/lib/$n
    mkdir -p "$x"
    python -I -m zipfile -e "$f" "$x/"
    [ -f "$x/classes.jar" ] && LIBS+=("$x/classes.jar")
    for j in "$x"/libs/*.jar; do [ -f "$j" ] && LIBS+=("$j"); done
    if [ -d "$x/res" ] && [ -n "$(find "$x/res" -type f | head -1)" ]; then
      "$BT/aapt2.exe" compile --dir "$x/res" -o "$OUT/lib/$n.zip"
      RES+=(-R "$OUT/lib/$n.zip")
      PACKAGES+=("$(sed -n 's/.*package="\([^"]*\)".*/\1/p' "$x/AndroidManifest.xml" | head -1)")
    fi
    [ -d "$x/assets" ] && cp -r "$x/assets/." "$OUT/assets/"
    [ -d "$x/jni/arm64-v8a" ] && mkdir -p "$OUT/jni/lib/arm64-v8a" && cp "$x"/jni/arm64-v8a/*.so "$OUT/jni/lib/arm64-v8a/"
  done
done
[ -n "$(ls -A "$OUT/assets")" ] && ASSETS=(-A "$OUT/assets")
EXTRA=()
[ ${#PACKAGES[@]} -gt 0 ] && EXTRA=(--extra-packages "$(IFS=:; echo "${PACKAGES[*]}")" --non-final-ids)
"$BT/aapt2.exe" link -o "$OUT/base.apk" -I "$JAR" --manifest "$M/src/main/AndroidManifest.xml" ${DEBUG[@]+"${DEBUG[@]}"} \
  --auto-add-overlay --java "$OUT/gen" --proguard "$OUT/aapt.pro" ${ASSETS[@]+"${ASSETS[@]}"} ${EXTRA[@]+"${EXTRA[@]}"} ${RES[@]+"${RES[@]}"}
CLASSPATH_ALL=$JAR
for j in ${LIBS[@]+"${LIBS[@]}"}; do CLASSPATH_ALL="$CLASSPATH_ALL;$j"; done
# <module>/stubs: outlines of classes the tablet already has. Compiled to check against, never packed.
if [ -d "$M/stubs" ]; then
  mkdir -p "$OUT/stubs"
  javac -encoding UTF-8 --release 17 -Xlint:-options -classpath "$JAR" -d "$OUT/stubs" $(find "$M/stubs" -name '*.java')
  CLASSPATH_ALL="$CLASSPATH_ALL;$OUT/stubs"
fi
javac -encoding UTF-8 --release 17 -Xlint:-options -classpath "$CLASSPATH_ALL" -d "$OUT/classes" $(find "$M/src/main/java" "$OUT/gen" -name '*.java')
(cd "$OUT/classes" && jar --create --file ../app.jar .)
# <module>/keep.pro: strip what the libraries bring and nothing uses (R8), honouring their own keep rules.
if [ -f "$M/keep.pro" ]; then
  RULES=(--pg-conf "$M/keep.pro" --pg-conf "$OUT/aapt.pro")
  for r in "$OUT"/lib/*/proguard.txt; do [ -s "$r" ] && RULES+=(--pg-conf "$r"); done
  java -cp "$BT/lib/d8.jar" com.android.tools.r8.R8 --release --pg-compat --min-api 29 --lib "$JAR" \
    --output "$OUT/dex" "${RULES[@]}" "$OUT/app.jar" ${LIBS[@]+"${LIBS[@]}"}
else
  "$BT/d8.bat" --min-api 29 --lib "$JAR" --output "$OUT/dex" "$OUT/app.jar" ${LIBS[@]+"${LIBS[@]}"}
fi
(cd "$OUT/dex" && jar --update --file ../base.apk classes*.dex)
[ -d "$OUT/jni/lib" ] && (cd "$OUT/jni" && jar --update --file ../base.apk lib)
"$BT/zipalign.exe" -f 4 "$OUT/base.apk" "$OUT/aligned.apk"

# A local debug key, never committed. Keep it: updates must be signed with the same key.
KS=debug.keystore
[ -f $KS ] || keytool -genkeypair -keystore $KS -storepass android -keypass android \
  -alias debug -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Inkleaf Debug"
"$BT/apksigner.bat" sign --ks $KS --ks-pass pass:android --out "$OUT/$M.apk" "$OUT/aligned.apk"
echo "built $OUT/$M.apk"

if [ "${2:-}" = "--install" ]; then "$SDK/platform-tools/adb.exe" install -r "$OUT/$M.apk"; fi
