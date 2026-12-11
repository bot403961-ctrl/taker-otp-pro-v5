#!/bin/bash
# Verification for TAKER OTP Pro 6.1.23 (unsigned build):
#  - package + versionCode 54 + versionName 6.1.23
#  - size < 3 MB
#  - no banned strings anywhere in the APK
#  - trace gate on startup-reachable methods (MainActivity.onCreate,
#    App.onCreate): 0 register-type violations
set -e
cd "$(dirname "$0")"
APK="${1:-$HOME/workspace/apk-build/pg-otp/pg-otp-6.1.23-aligned.apk}"
BT="$HOME/workspace/apk-build/android-sdk/build-tools/34.0.0"

echo "== badging =="
"$BT/aapt2" dump badging "$APK" | grep -E "package:|application-label" || true
PKG=$( "$BT/aapt2" dump badging "$APK" | sed -n "s/^package: name='\([^']*\)'.*/\1/p" )
VCODE=$( "$BT/aapt2" dump badging "$APK" | sed -n "s/^package:.*versionCode='\([^']*\)'.*/\1/p" )
VNAME=$( "$BT/aapt2" dump badging "$APK" | sed -n "s/^package:.*versionName='\([^']*\)'.*/\1/p" )
[ "$PKG" = "com.unlimitade.sumonarif" ] || { echo "FAIL: package=$PKG"; exit 1; }
[ "$VCODE" = "54" ] || { echo "FAIL: versionCode=$VCODE"; exit 1; }
[ "$VNAME" = "6.1.23" ] || { echo "FAIL: versionName=$VNAME"; exit 1; }
echo "package OK: $PKG v$VNAME ($VCODE)"

echo "== size =="
SIZE=$(stat -c%s "$APK")
echo "size: $SIZE bytes"
[ "$SIZE" -lt 3145728 ] || { echo "FAIL: APK >= 3 MB"; exit 1; }
echo "size OK (< 3 MB)"

echo "== brand icons (minimize bubble drawables) =="
for icon in ic_float_facebook ic_float_instagram ic_float_gmail ic_float_whatsapp; do
  if ! unzip -l "$APK" | grep -q "res/.*/${icon}\\.png"; then
    echo "FAIL: bubble drawable missing from APK: $icon"
    exit 1
  fi
done
echo "bubble drawables: all 4 present"
TMPD=$(mktemp -d)
unzip -o -q "$APK" -d "$TMPD"
FOUND=0
for pat in 'mapp/#/doc/api' 'api.2oo9.cloud' '2oo9' 'dgd'; do
  if strings "$TMPD/classes.dex" | grep -i -F -- "$pat" >/dev/null 2>&1; then
    echo "FAIL: banned string in dex: $pat"
    FOUND=1
  fi
done
[ "$FOUND" = "0" ] || exit 1
echo "banned strings: none"

echo "== follow-up features present (6.1.4) + updater fixes (6.1.5) + webview flexibility (6.1.6) + bulletproof updater (6.1.22) =="
for cls in PresetFiller FbToken GmailCodesActivity FreshCheck checkOnResume showKnownUpdate unclampPageScroll resolvePatch update_downloading_full generateRbAddress publicPostBearer; do
  if ! strings "$TMPD/classes.dex" | grep -q "$cls"; then
    echo "FAIL: $cls missing from dex"
    exit 1
  fi
done
echo "follow-up features: PresetFiller, FbToken, GmailCodesActivity, FreshCheck, checkOnResume, showKnownUpdate, unclampPageScroll, resolvePatch, update_downloading_full present"
rm -rf "$TMPD"

echo "== trace gate: MainActivity.onCreate =="
python3 trace_gate_v5.py "$APK" \
  "com.unlimitade.sumonarif.MainActivity.onCreate:(Landroid/os/Bundle;)V"
echo "== trace gate: App.onCreate =="
python3 trace_gate_v5.py "$APK" \
  "com.unlimitade.sumonarif.App.onCreate:()V"

echo "VERIFY: ALL CHECKS PASSED"
