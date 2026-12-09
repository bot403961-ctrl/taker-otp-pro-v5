#!/usr/bin/env python3
"""Upload one file to bot403961-ctrl/taker-otp-pro-v5 via the GitHub
contents API, using the GITHUB_TOKEN env var (GitHub Actions). Creates
the file or updates it when it already exists (needs its blob SHA).

  GITHUB_TOKEN=... python3 tools/gh_upload.py <repo-path> <local-file> <branch> <commit-message>

Prints the raw.githubusercontent.com URL of the uploaded file.
Used by the emulator workflow to publish the test patch + test manifest.
"""
import base64
import json
import os
import sys
import urllib.request

OWNER = "bot403961-ctrl"
REPO = "taker-otp-pro-v5"


def call(method, path, payload=None):
    url = "https://api.github.com" + path
    body = json.dumps(payload).encode("utf-8") if payload is not None else None
    req = urllib.request.Request(url, data=body, method=method)
    req.add_header("Accept", "application/vnd.github+json")
    req.add_header("X-GitHub-Api-Version", "2022-11-28")
    req.add_header("User-Agent", "taker-otp-pro-ci/1.0")
    req.add_header("Authorization", "Bearer " + os.environ["GITHUB_TOKEN"])
    if body is not None:
        req.add_header("Content-Type", "application/json")
    try:
        with urllib.request.urlopen(req, timeout=120) as resp:
            return resp.status, json.loads(resp.read().decode("utf-8") or "{}")
    except urllib.error.HTTPError as err:
        return err.code, json.loads(err.read().decode("utf-8", "replace") or "{}")


def main():
    repo_path, local_file, branch, message = sys.argv[1:5]
    token = os.environ.get("GITHUB_TOKEN", "")
    assert token, "GITHUB_TOKEN env var is empty"
    data = open(local_file, "rb").read()
    status, cur = call("GET", f"/repos/{OWNER}/{REPO}/contents/{repo_path}?ref={branch}")
    sha = cur.get("sha") if status == 200 else None
    if status not in (200, 404):
        print(f"GET FAILED {repo_path}: HTTP {status}: {json.dumps(cur)[:300]}")
        return 1
    payload = {"message": message,
               "content": base64.b64encode(data).decode("ascii"),
               "branch": branch}
    if sha:
        payload["sha"] = sha
    status, resp = call("PUT", f"/repos/{OWNER}/{REPO}/contents/{repo_path}", payload)
    if status not in (200, 201):
        print(f"PUT FAILED {repo_path}: HTTP {status}: {json.dumps(resp)[:500]}")
        return 1
    print(f"OK {repo_path} ({len(data)} bytes) commit {resp['commit']['sha'][:7]}")
    print(f"https://raw.githubusercontent.com/{OWNER}/{REPO}/{branch}/{repo_path}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
