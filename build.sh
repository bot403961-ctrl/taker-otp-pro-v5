#!/bin/bash
# TAKER OTP Pro 6.1.23 — clean from-scratch build (javac + d8 + aapt2 + zipalign).
# NO Gradle, NO signing here (parent signs; keystore password is parent-only).
#
# The takersms API key reaches the build ONLY via env var TAKER_API_KEY_OBF
# (XOR mask 'TAKER-OTP-PRO-3.0' cycling + Base64 — same scheme as 4.x).
# The script FAILS LOUDLY if the env var is empty. The plaintext key is
# never printed and never written to any file; only the obfuscated value
# goes into the generated KeyVault.java copy under build/src-gen.
#
# Pipeline test: run with a DUMMY obfuscated value to prove the build works:
#   TAKER_API_KEY_OBF=$(python3 -c "import base64; m=b'TAKER-OTP-PRO-3.0'; d=b'DUMMY-KEY-FOR-PIPELINE-TEST-ONLY'; print(base64.b64encode(bytes(b^m[i%len(m)] for i,b in enumerate(d))).decode())") ./build.sh
# The resulting APK then contains the dummy only — the parent rebuilds with
# the real key before any delivery to the user.
set -e
cd "$(dirname "$0")"

SDK="$HOME/workspace/apk-build/android-sdk"
BT="$SDK/build-tools/34.0.0"
JAVA="$HOME/workspace/apk-build/jdk17/bin"
export PATH="$JAVA:$PATH"
ANDROID_JAR="$SDK/platforms/android-34/android.jar"
OUT="$PWD/build"
APK_OUT="$HOME/workspace/apk-build/pg-otp/pg-otp-6.1.23-aligned.apk"

if [ -z "$TAKER_API_KEY_OBF" ]; then
  echo "ERROR: TAKER_API_KEY_OBF env var is empty — refusing to build without a key." >&2
  echo "Set it to the obfuscated (XOR+Base64) key value and retry." >&2
  exit 1
fi

rm -rf "$OUT"
mkdir -p "$OUT/classes" "$OUT/dex" "$OUT/src-gen"

echo "== 0. key substitution (obfuscated value only, into build copy) =="
cp -r src/com "$OUT/src-gen/"
python3 - "$OUT/src-gen/com/unlimitade/sumonarif/KeyVault.java" << 'PYEOF'
import sys
path = sys.argv[1]
src = open(path).read()
# Replace ONLY the quoted constant assignment (the doc comment above also
# mentions the placeholder text without quotes — leave that alone).
assert '"__TAKER_API_KEY_OBF__"' in src, "placeholder missing in KeyVault.java"
import os
obf = os.environ["TAKER_API_KEY_OBF"]
assert obf and "__TAKER" not in obf, "bad obfuscated key value"
src = src.replace('"__TAKER_API_KEY_OBF__"', '"' + obf + '"', 1)
assert '"__TAKER_API_KEY_OBF__"' not in src, "placeholder still present"
open(path, "w").write(src)
print("KeyVault.java: placeholder replaced (value not printed)")
PYEOF

echo "== 1. aapt2 compile resources =="
"$BT/aapt2" compile --dir res -o "$OUT/compiled.zip"

echo "== 2. aapt2 link =="
"$BT/aapt2" link -o "$OUT/app-unsigned.apk" -I "$ANDROID_JAR" \
  --manifest AndroidManifest.xml -R "$OUT/compiled.zip" --auto-add-overlay

echo "== 3. javac =="
"$JAVA/javac" -encoding UTF-8 -source 8 -target 8 -nowarn \
  -bootclasspath "$ANDROID_JAR" -d "$OUT/classes" \
  "$OUT"/src-gen/com/unlimitade/sumonarif/*.java

echo "== 4. jar classes + d8 (dex) =="
"$JAVA/jar" cf "$OUT/classes.jar" -C "$OUT/classes" .
"$BT/d8" --lib "$ANDROID_JAR" \
  --output "$OUT/dex" "$OUT/classes.jar"

echo "== 5. add classes.dex to APK =="
cp "$OUT/app-unsigned.apk" "$OUT/app-with-dex.apk"
(cd "$OUT/dex" && zip -q ../app-with-dex.apk classes.dex)

echo "== 6. zipalign =="
"$BT/zipalign" -f 4 "$OUT/app-with-dex.apk" "$APK_OUT"

echo "== 7. verify =="
./verify.sh "$APK_OUT"

echo "UNSIGNED ALIGNED APK: $APK_OUT"
echo "NOTE: this build is UNSIGNED (parent signs). Do not deliver to the user."
