#!/usr/bin/env python3
"""Register-type trace gate for MainActivity.onCreate (TAKER OTP Pro 4.4).
Walks every instruction of onCreate in the BUILT classes4.dex, tracking each
register's type along ALL branches (worklist over the CFG), and asserts every
invoke's argument registers hold the types its signature expects.
This catches the class of bug the duplicate-register grep missed: a live
register clobbered with a wide constant and later passed as a boolean/int
(VerifyError "register v2 has type Low-half Constant but expected Boolean").
Exit 0 = PASS, 1 = FAIL (violations printed).
"""
import re
import subprocess
import sys

DEX = sys.argv[1] if len(sys.argv) > 1 else "pg-otp-6.1.0-aligned.apk"
TARGET = sys.argv[2] if len(sys.argv) > 2 else "com.unlimitade.sumonarif.MainActivity.onCreate:(Landroid/os/Bundle;)V"

# ---- type lattice ----
# int (includes boolean/byte/char/short/float constants), ref, wide-low, wide-high,
# unknown (method entry / unmerged), conflict (two paths disagree)
INT, REF, WLO, WHI, UNK, CON = "int", "ref", "wlo", "whi", "unk", "conflict"
ZERO = "zero"  # int constant 0 — also a legal null reference (standard dx null arg)


def join(a, b):
    if a == b:
        return a
    if a == UNK:
        return b
    if b == UNK:
        return a
    if a == ZERO:
        return INT if b == INT else (REF if b == REF else CON)
    if b == ZERO:
        return INT if a == INT else (REF if a == REF else CON)
    return CON


def sig_params(sig):
    """'(Ljava/lang/String;IZJ)V' -> ['ref','ref','int','wide']"""
    inner = sig[sig.index("(") + 1:sig.index(")")]
    out, i = [], 0
    while i < len(inner):
        c = inner[i]
        if c in "ZBCSIF":
            out.append("int")
            i += 1
        elif c in "JD":
            out.append("wide")
            i += 1
        elif c == "L":
            j = inner.index(";", i)
            out.append("ref")
            i = j + 1
        elif c == "[":
            while inner[i] == "[":
                i += 1
            if inner[i] == "L":
                i = inner.index(";", i) + 1
            else:
                i += 1
            out.append("ref")
        else:
            out.append("ref")
            i += 1
    return out


def sig_return(sig):
    r = sig[sig.index(")") + 1:]
    if r == "V":
        return None
    if r in ("Z", "B", "C", "S", "I", "F"):
        return "int"
    if r in ("J", "D"):
        return "wide"
    return "ref"


def parse_regs(s):
    """'{v0, v1, v2, v3}' or '{v0 .. v3}' -> [0,1,2,3]"""
    s = s.strip()
    m = re.match(r"\{v(\d+) \.\. v(\d+)\}", s)
    if m:
        return list(range(int(m.group(1)), int(m.group(2)) + 1))
    return [int(x) for x in re.findall(r"v(\d+)", s)]


def main():
    import os
    import tempfile
    tmp = tempfile.mkdtemp()
    subprocess.run(["unzip", "-o", "-q", DEX, "classes.dex", "-d", tmp],
                   check=True, capture_output=True)
    dump = subprocess.run(
        [os.path.expanduser("~/workspace/apk-build/android-sdk/build-tools/34.0.0/dexdump"),
         "-d", os.path.join(tmp, "classes.dex")],
        capture_output=True, text=True,
        # 6.1.4: dex string data can hold CESU-8 surrogate pairs
        # (the plain-flag \uD83C\uDFF3 in the range chips), which are
        # invalid strict UTF-8 — decode lossily, never crash the gate.
        errors="replace").stdout
    # locate the onCreate method block
    lines = dump.split("\n")
    start = None
    for i, ln in enumerate(lines):
        if TARGET in ln:
            start = i
            break
    if start is None:
        print("FAIL: " + TARGET + " not found in classes.dex")
        return 1
    # collect instruction lines until the next method header (line starting with
    # '|' followed by '[' and a method name, or 'catches'/'positions' sections end)
    # registers/ins come from the method header block just above start
    nregs = 10
    nins = 2
    is_static = False
    for k in range(max(0, start - 20), start):
        mreg = re.search(r"registers\s*:\s*(\d+)", lines[k])
        if mreg:
            nregs = int(mreg.group(1))
        mins = re.search(r"^\s*ins\s*:\s*(\d+)", lines[k])
        if mins:
            nins = int(mins.group(1))
        if "STATIC" in lines[k]:
            is_static = True
    print(f"method registers: {nregs}, ins: {nins}, static: {is_static}")
    insns = []  # (offset, op, rest_of_line)
    i = start + 1
    while i < len(lines):
        ln = lines[i]
        m = re.match(r"\s*[0-9a-f]+:\s+[0-9a-f ]+\s+\|([0-9a-f]+):\s+(\S+)(.*)$", ln)
        if m:
            insns.append((int(m.group(1), 16), m.group(2), m.group(3).strip()))
            i += 1
            continue
        if re.match(r"\s*[0-9a-f]+:\s+\|", ln) and "method@" not in ln and "field@" not in ln:
            # header of next method / non-instruction line
            if "com.unlimitade.sumonarif" in ln or ";->" in ln:
                break
        i += 1
    print(f"onCreate: {len(insns)} instructions parsed")
    by_off = {off: (op, rest) for off, op, rest in insns}
    offsets = sorted(by_off)
    # (nregs/nins parsed from the header above)

    def succs(off, op, rest):
        """successor offsets"""
        idx = offsets.index(off)
        nxt = offsets[idx + 1] if idx + 1 < len(offsets) else None
        out = []
        if op.startswith("return") or op == "throw":
            return out
        if op == "goto" or op.startswith("goto/"):
            m = re.search(r"([0-9a-f]+)\s*//\s*\+", rest)
            out.append(int(m.group(1), 16) if m else None)
            return [o for o in out if o is not None]
        if op.startswith("if-"):
            m = re.search(r",\s*([0-9a-f]+)\s*//\s*\+", rest)
            if m:
                out.append(int(m.group(1), 16))
            if nxt is not None:
                out.append(nxt)
            return out
        if op.startswith("packed-switch") or op.startswith("sparse-switch"):
            return [nxt] if nxt is not None else []
        if nxt is not None:
            out.append(nxt)
        return out

    def branch_target(rest):
        m = re.search(r",\s*([0-9a-f]+)\s*//\s*\+", rest)
        return int(m.group(1), 16) if m else None

    violations = []
    # state: off -> tuple of reg types; worklist
    init = [UNK] * nregs
    # Incoming params occupy the last nins registers: `this` first (unless
    # static), then the declared params typed from the method signature
    # (boolean/int -> INT, long/double -> WLO/WHI, ref/array -> REF).
    try:
        sig = TARGET[TARGET.index("("):TARGET.index(")") + 1]
        declared = sig_params(sig)
    except Exception:
        declared = []
    r = nregs - nins
    if not is_static:
        if r < nregs:
            init[r] = REF
        r += 1
    for pt in declared:
        if r >= nregs:
            break
        if pt == "wide":
            init[r] = WLO
            if r + 1 < nregs:
                init[r + 1] = WHI
            r += 2
        elif pt == "int":
            init[r] = INT
            r += 1
        else:
            init[r] = REF
            r += 1
    state = {offsets[0]: tuple(init)}
    work = [offsets[0]]
    visited = set()
    checked_invokes = 0

    def check_invoke(off, op, rest, st):
        nonlocal checked_invokes
        m = re.search(r"\{[^}]*\}\s*,\s*(\S+?);\.(\S+?):\((.*?)\)(\S+)", rest)
        if not m:
            return
        sig = "(" + m.group(3) + ")" + m.group(4)
        params = sig_params(sig)
        regs = parse_regs(re.search(r"\{[^}]*\}", rest).group(0))
        checked_invokes += 1
        # For non-static invokes regs[0] is `this` (must be a ref); the
        # declared parameters start at regs[1]. Static invokes have no `this`.
        ri = 0
        if not op.startswith("invoke-static"):
            if regs and st[regs[0]] not in (REF, ZERO, UNK):
                violations.append(
                    f"0x{off:04x}: {op} `this` v{regs[0]} has type {st[regs[0]]}, expected ref")
            ri = 1
        for pi, p in enumerate(params):
            if p == "wide":
                lo, hi = regs[ri], regs[ri + 1]
                if st[lo] not in (WLO, UNK):
                    violations.append(
                        f"0x{off:04x}: {op} arg{pi} (J/D low) v{lo} has type {st[lo]}, expected wide-low")
                if st[hi] not in (WHI, UNK):
                    violations.append(
                        f"0x{off:04x}: {op} arg{pi} (J/D high) v{hi} has type {st[hi]}, expected wide-high")
                ri += 2
            elif p == "int":
                r = regs[ri]
                if st[r] not in (INT, ZERO, UNK):
                    violations.append(
                        f"0x{off:04x}: {op} arg{pi} (I/Z) v{r} has type {st[r]}, expected int/boolean")
                ri += 1
            else:  # ref (a zero constant is a legal null)
                r = regs[ri]
                if st[r] not in (REF, ZERO, UNK):
                    violations.append(
                        f"0x{off:04x}: {op} arg{pi} (ref) v{r} has type {st[r]}, expected ref")
                ri += 1

    def apply(off, op, rest, st):
        """return new state after this instruction (list copy)"""
        st = list(st)
        mreg = re.match(r"v(\d+)", rest)
        if op in ("const/4", "const/16", "const", "const/high16"):
            mval = re.search(r"#int (-?\d+)", rest)
            st[int(mreg.group(1))] = ZERO if (mval and int(mval.group(1)) == 0) else INT
        elif op in ("const-wide/16", "const-wide/32", "const-wide",
                    "const-wide/high16"):
            r = int(mreg.group(1))
            st[r] = WLO
            st[r + 1] = WHI
        elif op in ("const-string", "const-string/jumbo", "const-class"):
            st[int(mreg.group(1))] = REF
        elif op in ("move", "move-object"):
            a, b = [int(x) for x in re.findall(r"v(\d+)", rest)][:2]
            st[a] = st[b]
        elif op == "move-wide":
            a, b = [int(x) for x in re.findall(r"v(\d+)", rest)][:2]
            st[a] = st[b]
            st[a + 1] = st[b + 1]
        elif op == "move-result":
            st[int(mreg.group(1))] = INT
        elif op == "move-result-object":
            st[int(mreg.group(1))] = REF
        elif op == "move-result-wide":
            r = int(mreg.group(1))
            st[r] = WLO
            st[r + 1] = WHI
        elif op == "move-exception":
            st[int(mreg.group(1))] = REF
        elif op == "new-instance":
            st[int(mreg.group(1))] = REF
        elif op.startswith("iget"):
            r = int(mreg.group(1))
            if "-wide" in op:
                st[r] = WLO
                st[r + 1] = WHI
            elif "-object" in op:
                st[r] = REF
            else:
                st[r] = INT
        elif op.startswith("sget"):
            r = int(mreg.group(1))
            if "-wide" in op:
                st[r] = WLO
                st[r + 1] = WHI
            elif "-object" in op:
                st[r] = REF
            else:
                st[r] = INT
        elif op in ("array-length", "instance-of"):
            st[int(mreg.group(1))] = INT
        elif op in ("int-to-double", "int-to-long", "float-to-double",
                   "float-to-long", "double-to-long", "long-to-double"):
            # 64-bit conversions: result is a wide pair. (Must precede the
            # int branch: "int-to-" would otherwise swallow int-to-double.)
            r = int(mreg.group(1))
            st[r] = WLO
            st[r + 1] = WHI
        elif op in ("int-to-float", "long-to-float", "double-to-float"):
            # 32-bit float result: same lattice slot as int.
            st[int(mreg.group(1))] = INT
        elif op.startswith(("add-int", "sub-int", "mul-int", "div-int",
                    "rem-int", "and-int", "or-int", "xor-int",
                    "shl-int", "shr-int", "ushr-int", "neg-int",
                    "not-int", "long-to-int", "float-to-int",
                    "double-to-int", "cmp-long", "cmpl-float",
                    "cmpg-float", "cmpl-double", "cmpg-double",
                    "rsub-int", "add-float", "sub-float", "mul-float",
                    "div-float", "rem-float", "neg-float")):
            st[int(mreg.group(1))] = INT
        elif op.startswith(("add-long", "sub-long", "mul-long", "div-long",
                    "rem-long", "and-long", "or-long", "xor-long",
                    "shl-long", "shr-long", "ushr-long", "neg-long",
                    "not-long", "add-double", "sub-double", "mul-double",
                    "div-double", "rem-double", "neg-double")):
            r = int(mreg.group(1))
            st[r] = WLO
            st[r + 1] = WHI
        elif op.startswith("check-cast"):
            st[int(mreg.group(1))] = REF
        elif op in ("new-array", "filled-new-array"):
            st[int(mreg.group(1))] = REF
        elif op.startswith("aget"):
            r = int(mreg.group(1))
            if "-wide" in op:
                st[r] = WLO
                st[r + 1] = WHI
            elif "-object" in op:
                st[r] = REF
            else:
                st[r] = INT
        elif op.startswith("invoke"):
            check_invoke(off, op, rest, st)
            m = re.search(r"\((.*?)\)(\S+)\s*//", rest)
            if m:
                ret = sig_return("(" + m.group(1) + ")" + m.group(2))
                # move-result is the immediately following instruction; record
                # the return type keyed by its offset (worklist order is not
                # guaranteed, so no global "pending" state).
                idx = offsets.index(off)
                if idx + 1 < len(offsets):
                    ret_by_off[offsets[idx + 1]] = ret
            else:
                idx = offsets.index(off)
                if idx + 1 < len(offsets):
                    ret_by_off[offsets[idx + 1]] = None
        elif op in ("move-result", "move-result-object", "move-result-wide"):
            pass  # handled above
        # move-result after an invoke uses the recorded return type
        if op.startswith("move-result"):
            ret = ret_by_off.get(off)
            r = int(mreg.group(1))
            if op == "move-result-wide":
                st[r] = WLO
                st[r + 1] = WHI
            elif op == "move-result-object":
                st[r] = REF
            else:
                st[r] = INT if ret in (None, "int") else (REF if ret == "ref" else INT)
        return st

    apply.pending = None
    ret_by_off = {}
    while work:
        off = work.pop()
        if off not in by_off:
            continue
        st = state[off]
        op, rest = by_off[off]
        new = apply(off, op, rest, st)
        for s in succs(off, op, rest):
            if s not in by_off:
                continue
            if s not in state:
                state[s] = tuple(new)
                work.append(s)
            else:
                merged = tuple(join(a, b) for a, b in zip(state[s], new))
                if merged != state[s]:
                    state[s] = merged
                    work.append(s)
    print(f"invoke instructions checked: {checked_invokes}")
    if violations:
        print(f"FAIL: {len(violations)} type violation(s):")
        for v in violations:
            print("  " + v)
        return 1
    print("PASS: no register-type violations in " + TARGET)
    return 0


if __name__ == "__main__":
    sys.exit(main())
