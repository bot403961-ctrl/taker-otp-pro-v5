#!/usr/bin/env python3
"""Generate a TKUP1 binary patch: old APK -> new APK.

Format (must match Updater.applyPatch in the app):
  header: "TKUP1" (5 bytes) + newSize u64 BE + oldSha256 (32) + newSha256 (32)
  ops: 0x00 COPY: oldOffset u64 BE + length u32 BE
       0x01 DATA: length u32 BE + bytes
The applier verifies the old APK hash and the rebuilt APK hash, so a
patch only ever applies to the exact APK it was built from.

Block delta: the old file is indexed by 4 KiB blocks (adler32); the new
file is scanned for matching blocks and the rest is emitted as DATA.
For a version-bump rebuild (same sources, new versionCode/Name) the
patch is a few KiB against a ~265 KiB APK — that is the whole point:
the user downloads the small patch, never the full APK.

  python3 tools/make_patch.py old.apk new.apk out.tkup [--verify]
--verify re-applies the patch to the old file and checks the rebuilt
bytes are identical to the new file (SHA-256 + byte compare).
"""
import argparse
import hashlib
import struct
import sys
import zlib

BLOCK = 4096


def sha256(data):
    return hashlib.sha256(data).digest()


def build_patch(old, new):
    index = {}
    for off in range(0, len(old), BLOCK):
        blk = old[off:off + BLOCK]
        index.setdefault(zlib.adler32(blk), []).append(off)
    ops = []
    data = bytearray()
    pos = 0
    n = len(new)
    while pos < n:
        win_len = min(BLOCK, n - pos)
        window = new[pos:pos + win_len]
        hit = None
        for off in index.get(zlib.adler32(window), ()):  # candidates
            if old[off:off + win_len] == window:
                hit = off
                break
        if hit is not None:
            if data:
                ops.append((1, bytes(data)))
                data.clear()
            ops.append((0, hit, win_len))
            pos += win_len
        else:
            data.append(new[pos])
            pos += 1
    if data:
        ops.append((1, bytes(data)))
    out = bytearray()
    out += b"TKUP1"
    out += struct.pack(">Q", n)
    out += sha256(old)
    out += sha256(new)
    for op in ops:
        if op[0] == 0:
            out += b"\x00" + struct.pack(">QI", op[1], op[2])
        else:
            out += b"\x01" + struct.pack(">I", len(op[1])) + op[1]
    return bytes(out), ops


def apply_patch(old, patch):
    assert patch[:5] == b"TKUP1", "bad patch magic"
    new_size = struct.unpack(">Q", patch[5:13])[0]
    old_sha, new_sha = patch[13:45], patch[45:77]
    assert sha256(old) == old_sha, "patch base hash mismatch"
    out = bytearray()
    p = 77
    while len(out) < new_size:
        t = patch[p]
        p += 1
        if t == 0x00:
            off, ln = struct.unpack(">QI", patch[p:p + 12])
            p += 12
            out += old[off:off + ln]
        elif t == 0x01:
            (ln,) = struct.unpack(">I", patch[p:p + 4])
            p += 4
            out += patch[p:p + ln]
            p += ln
        else:
            raise ValueError(f"bad patch op: {t}")
    assert len(out) == new_size, "rebuilt size mismatch"
    assert sha256(bytes(out)) == new_sha, "rebuilt APK hash mismatch"
    return bytes(out)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("old_apk")
    ap.add_argument("new_apk")
    ap.add_argument("out_patch")
    ap.add_argument("--verify", action="store_true")
    args = ap.parse_args()
    old = open(args.old_apk, "rb").read()
    new = open(args.new_apk, "rb").read()
    patch, ops = build_patch(old, new)
    open(args.out_patch, "wb").write(patch)
    n_copy = sum(1 for o in ops if o[0] == 0)
    n_data = sum(1 for o in ops if o[0] == 1)
    print(f"patch: {len(patch)} bytes (old {len(old)} -> new {len(new)}), "
          f"{n_copy} COPY ops, {n_data} DATA ops, "
          f"{100.0 * len(patch) / len(new):.1f}% of new APK")
    if args.verify:
        rebuilt = apply_patch(old, patch)
        assert rebuilt == new, "verify FAILED: rebuilt bytes differ"
        print("verify: OK — rebuilt APK is byte-identical to the new APK")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
