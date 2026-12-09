#!/usr/bin/env python3
"""Publish an update AFTER the release APK is signed (parent runs this).

  python3 tools/publish_update.py <old-signed.apk> <new-signed.apk> \\
      <versionName> <versionCode> <changes_en.json> <changes_ar.json>

Builds the TKUP1 patch (old signed APK -> new signed APK, same signer),
uploads the patch + docs/version.json to bot403961-ctrl/taker-otp-pro-v5
(branch 6.1.0), and prints the manifest URL + patch size. The manifest
is what the app checks on launch; the patch is what it downloads —
never the full APK.

Upload uses the same GitHub connector helper as push_v6_1_*.py
(imports push_v6_1_1_branch from ~/workspace/apk-build).
"""
import base64
import hashlib
import json
import os
import subprocess
import sys

sys.path.insert(0, os.path.expanduser("~/workspace/apk-build"))
import push_v6_1_1_branch as P

BRANCH = "6.1.0"
PAGES_BASE = "https://bot403961-ctrl.github.io/taker-otp-pro-v5"


def sha256_file(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def upload(repo_path, local_path, message):
    data = open(local_path, "rb").read()
    status, cur = P.call("GET", f"/repos/{P.OWNER}/{P.REPO}/contents/{repo_path}?ref={BRANCH}")
    sha = cur.get("sha") if status == 200 else None
    if status not in (200, 404):
        raise SystemExit(f"GET FAILED {repo_path}: HTTP {status}: {json.dumps(cur)[:300]}")
    payload = {"message": message, "content": base64.b64encode(data).decode("ascii"),
               "branch": BRANCH}
    if sha:
        payload["sha"] = sha
    status, resp = P.call("PUT", f"/repos/{P.OWNER}/{P.REPO}/contents/{repo_path}", payload)
    if status not in (200, 201):
        raise SystemExit(f"PUT FAILED {repo_path}: HTTP {status}: {json.dumps(resp)[:500]}")
    print(f"OK {repo_path} ({len(data)} bytes) commit {resp['commit']['sha'][:7]}")


def main():
    old_apk, new_apk, vname, vcode, en_path, ar_path = sys.argv[1:7]
    vcode = int(vcode)
    changes_en = json.load(open(en_path, encoding="utf-8"))
    changes_ar = json.load(open(ar_path, encoding="utf-8"))
    tools = os.path.dirname(os.path.abspath(__file__))
    patch_path = f"/tmp/patch-{vname}.tkup"
    subprocess.run([sys.executable, os.path.join(tools, "make_patch.py"),
                    old_apk, new_apk, patch_path, "--verify"], check=True)
    patch_sha = sha256_file(patch_path)
    patch_size = os.path.getsize(patch_path)
    manifest = {
        "versionName": vname,
        "versionCode": vcode,
        "changes_en": changes_en,
        "changes_ar": changes_ar,
        "patchUrl": f"{PAGES_BASE}/patch-{vname}.tkup",
        "patchSha256": patch_sha,
        "patchSize": patch_size,
        "patchBaseSha256": sha256_file(old_apk),
        "apkSha256": sha256_file(new_apk),
        "apkSize": os.path.getsize(new_apk),
    }
    manifest_path = "/tmp/version-publish.json"
    with open(manifest_path, "w", encoding="utf-8") as f:
        json.dump(manifest, f, ensure_ascii=False, indent=2)
    msg = f"TAKER Vault {vname}: publish update manifest + TKUP1 patch ({patch_size} bytes)"
    upload(f"patch-{vname}.tkup", patch_path, msg)
    upload("docs/version.json", manifest_path, msg)
    print(f"MANIFEST URL: {PAGES_BASE}/version.json")
    print(f"PATCH SIZE: {patch_size} bytes (new APK {manifest['apkSize']} bytes)")
    print(f"PATCH SHA-256: {patch_sha}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
