#!/usr/bin/env python3
"""Static Mixin target audit for the RTX Remix Minecraft 26.3 port.

Parses every mixin source file, resolves its target classes against the
patched Minecraft jar and the NeoForge universal jar (class files are parsed
directly; the bytecode scan is equivalent to `javap -c -p`), and verifies:

  * the mixin is listed in its config and every config entry has a source file
  * each @Mixin target class exists
  * each injector `method = "..."` selector matches a method declared in the
    target (name, and the descriptor when one is given)
  * each @At(INVOKE / INVOKE_ASSIGN / FIELD / NEW) target occurs in the
    bytecode of the matched target method(s), honouring `ordinal`/`opcode`
  * @Shadow fields/methods, @Accessor fields and @Invoker methods exist

`require = 0` injectors are reported as SOFT (they will not crash at runtime).

Usage: python mixin_audit.py [--repo PATH] [--jar JAR ...] [--verbose]
Exit status: 0 when nothing FAILs, 1 otherwise.
"""
import argparse
import glob
import json
import os
import re
import struct
import sys
import zipfile

REPO = r"C:\Users\ikerm\Desktop\mod\rtx-remix-minecraft"
VER = r"versions\26.3"
DEFAULT_JARS = [
    os.path.join(REPO, VER, r"neoforge\build\moddev\artifacts\minecraft-patched-26.3.0.103.jar"),
] + glob.glob(os.path.expanduser(
    r"~\.gradle\caches\modules-2\files-2.1\net.neoforged\neoforge\26.3.0.103\*\neoforge-26.3.0.103-universal.jar"))

CONFIGS = [  # (config json, java source root of its package)
    (r"minecraft\main\resources\rtx-remix-renderer.mixins.json", r"minecraft\main\java"),
    (r"neoforge\src\main\resources\rtx-remix-renderer.neoforge.mixins.json", r"neoforge\src\main\java"),
]

INJECTORS = {"Inject", "Redirect", "ModifyArg", "ModifyArgs", "ModifyVariable", "ModifyConstant",
             "ModifyExpressionValue", "ModifyReturnValue", "WrapOperation", "WrapWithCondition",
             "WrapMethod", "ModifyReceiver"}
OPCODES = {"GETSTATIC": 178, "PUTSTATIC": 179, "GETFIELD": 180, "PUTFIELD": 181}
JAVA_LANG = {"String", "Object", "Integer", "Long", "Boolean", "Float", "Double", "Short", "Byte",
             "Character", "Number", "Runnable", "Thread", "Class", "Iterable", "Void", "Enum",
             "Record", "CharSequence", "StringBuilder", "ThreadLocal", "AutoCloseable", "Throwable",
             "Exception", "RuntimeException", "Math", "System", "Comparable", "Override"}
PRIMS = {"void": "V", "boolean": "Z", "byte": "B", "char": "C", "short": "S", "int": "I",
         "long": "J", "float": "F", "double": "D"}
MODIFIERS = {"public", "private", "protected", "static", "final", "abstract", "native",
             "synchronized", "transient", "volatile", "default", "strictfp"}

# ----------------------------------------------------------------------------- class files


class ClassFile:
    def __init__(self, data):
        self.cp = cp = [None]
        n = struct.unpack(">H", data[8:10])[0]
        i, k = 10, 1
        while k < n:
            t = data[i]
            if t == 1:
                ln = struct.unpack(">H", data[i + 1:i + 3])[0]
                cp.append(("utf", data[i + 3:i + 3 + ln].decode("utf-8", "replace")))
                i += 3 + ln
            elif t in (3, 4):
                cp.append(None); i += 5
            elif t in (5, 6):
                cp += [None, None]; i += 9; k += 1
            elif t in (7, 8, 16, 19, 20):
                cp.append((t, struct.unpack(">H", data[i + 1:i + 3])[0])); i += 3
            elif t in (9, 10, 11, 12):
                cp.append((t,) + struct.unpack(">HH", data[i + 1:i + 5])); i += 5
            elif t in (17, 18):
                cp.append(None); i += 5
            elif t == 15:
                cp.append(None); i += 4
            else:
                raise ValueError("bad cp tag %d" % t)
            k += 1
        self.access, this, sup, ic = struct.unpack(">HHHH", data[i:i + 8])
        i += 8
        self.name = self.cls(this)
        self.super = self.cls(sup) if sup else None
        self.interfaces = [self.cls(struct.unpack(">H", data[i + 2 * j:i + 2 * j + 2])[0]) for j in range(ic)]
        i += 2 * ic
        self.fields, self.methods = [], []
        for kind in (self.fields, self.methods):
            c = struct.unpack(">H", data[i:i + 2])[0]; i += 2
            for _ in range(c):
                acc, ni, di, ac = struct.unpack(">HHHH", data[i:i + 8]); i += 8
                code = None
                for _ in range(ac):
                    an, ln = struct.unpack(">HI", data[i:i + 6])
                    if kind is self.methods and self.utf(an) == "Code":
                        clen = struct.unpack(">I", data[i + 10:i + 14])[0]
                        code = data[i + 14:i + 14 + clen]
                    i += 6 + ln
                kind.append({"access": acc, "name": self.utf(ni), "desc": self.utf(di), "code": code})

    def utf(self, idx):
        return self.cp[idx][1]

    def cls(self, idx):
        return self.utf(self.cp[idx][1])

    def ref(self, idx):
        _, ci, nti = self.cp[idx]
        _, ni, di = self.cp[nti]
        return self.cls(ci), self.utf(ni), self.utf(di)

    def instructions(self, m):
        """Yield (opcode, owner, name, desc) for member/type instructions of method m."""
        if m.get("_insns") is not None:
            return m["_insns"]
        out, code = [], m["code"]
        if code is None:
            m["_insns"] = out
            return out
        pc = 0
        while pc < len(code):
            op = code[pc]
            if 0xb2 <= op <= 0xb8 or op == 0xb9:
                out.append((op,) + self.ref(struct.unpack(">H", code[pc + 1:pc + 3])[0]))
            elif op in (0xbb, 0xbd, 0xc0, 0xc1):
                out.append((op, self.cls(struct.unpack(">H", code[pc + 1:pc + 3])[0]), None, None))
            pc += insn_len(code, pc)
        m["_insns"] = out
        return out


def insn_len(code, pc):
    op = code[pc]
    if op in (0x10, 0x12, 0xa9, 0xbc) or 0x15 <= op <= 0x19 or 0x36 <= op <= 0x3a:
        return 2
    if op in (0x11, 0x13, 0x14, 0x84, 0xbb, 0xbd, 0xc0, 0xc1, 0xc6, 0xc7) or 0x99 <= op <= 0xa8 \
            or 0xb2 <= op <= 0xb8:
        return 3
    if op == 0xc5:
        return 4
    if op in (0xb9, 0xba, 0xc8, 0xc9):
        return 5
    if op == 0xc4:
        return 6 if code[pc + 1] == 0x84 else 4
    if op in (0xaa, 0xab):
        p = (pc + 4) & ~3
        if op == 0xaa:
            lo, hi = struct.unpack(">ii", code[p + 4:p + 12])
            return p + 12 + (hi - lo + 1) * 4 - pc
        npairs = struct.unpack(">i", code[p + 4:p + 8])[0]
        return p + 8 + npairs * 8 - pc
    return 1


class ClassPath:
    def __init__(self, jars):
        self.index, self.cache = {}, {}
        for j in jars:
            z = zipfile.ZipFile(j)
            for n in z.namelist():
                if n.endswith(".class") and not n.startswith("META-INF/"):
                    self.index.setdefault(n[:-6], z)

    def has(self, name):
        return name in self.index

    def get(self, name):
        if name not in self.index:
            return None
        if name not in self.cache:
            self.cache[name] = ClassFile(self.index[name].read(name + ".class"))
        return self.cache[name]

    def hierarchy(self, name):
        seen, todo = [], [name]
        while todo:
            n = todo.pop(0)
            if n in seen or n is None:
                continue
            c = self.get(n)
            if c is None:
                continue
            seen.append(n)
            todo.append(c.super)
            todo.extend(c.interfaces)
        return [self.get(n) for n in seen]

# ----------------------------------------------------------------------------- java source


TOKEN_RE = re.compile(r'''
    (?P<ws>\s+) | (?P<lc>//[^\n]*) | (?P<bc>/\*.*?\*/) |
    (?P<str>"(?:\\.|[^"\\])*") | (?P<chr>'(?:\\.|[^'\\])+') |
    (?P<id>[A-Za-z_$][\w$]*) | (?P<num>\d[\w.]*) | (?P<dots>\.\.\.) | (?P<p>.)
''', re.S | re.X)


def tokenize(src):
    out = []
    for m in TOKEN_RE.finditer(src):
        k = m.lastgroup
        if k in ("ws", "lc", "bc"):
            continue
        v = m.group()
        if k == "str":
            v = ("S", bytes(v[1:-1], "utf-8").decode("unicode_escape"))
        out.append((k, v))
    return out


class Src:
    def __init__(self, path, known_classes):
        self.path = path
        self.name = os.path.splitext(os.path.basename(path))[0]
        self.known = known_classes
        self.toks = tokenize(open(path, encoding="utf-8").read())
        self.pkg, self.imports, self.wild = "", {}, []
        self.consts, self.members = {}, []
        self.mixin = None
        self.is_interface = False
        self._parse()

    # -- helpers
    def tv(self, i):
        return self.toks[i][1] if i < len(self.toks) else None

    def _qualified(self, i):
        parts = [self.tv(i)]
        i += 1
        while self.tv(i) == "." and self.toks[i + 1][0] == "id":
            parts.append(self.tv(i + 1)); i += 2
        return ".".join(parts), i

    def _parse(self):
        t, i = self.toks, 0
        # header
        while i < len(t):
            v = self.tv(i)
            if v == "package":
                self.pkg, i = self._qualified(i + 1)
            elif v == "import":
                static = self.tv(i + 1) == "static"
                q, i = self._qualified(i + 2 if static else i + 1)
                if self.tv(i) == "." and self.tv(i + 1) == "*":
                    if not static:
                        self.wild.append(q)
                    i += 2
                elif not static:
                    self.imports[q.rsplit(".", 1)[-1]] = q
            elif v == "@":
                ann, i = self._annotation(i)
                if ann["@"] == "Mixin":
                    self.mixin = ann
                continue
            elif v in ("class", "interface"):
                self.is_interface = v == "interface"
                while self.tv(i) != "{":
                    i += 1
                self._body(i + 1)
                return
            i += 1

    def _annotation(self, i):
        name, i = self._qualified(i + 1)
        ann = {"@": name.rsplit(".", 1)[-1]}
        if self.tv(i) == "(":
            i += 1
            if self.tv(i) != ")":
                if self.toks[i][0] == "id" and self.tv(i + 1) == "=":
                    while True:
                        key = self.tv(i)
                        val, i = self._value(i + 2)
                        ann[key] = val
                        if self.tv(i) == ",":
                            i += 1; continue
                        break
                else:
                    ann["value"], i = self._value(i)
            assert self.tv(i) == ")", (self.path, i, self.toks[i - 3:i + 3])
            i += 1
        return ann, i

    def _value(self, i):
        v = self.toks[i]
        if v[1] == "@":
            return self._annotation(i)
        if v[1] == "{":
            arr, i = [], i + 1
            while self.tv(i) != "}":
                x, i = self._value(i)
                arr.append(x)
                if self.tv(i) == ",":
                    i += 1
            return arr, i + 1
        parts = []
        while True:
            tok = self.toks[i]
            if isinstance(tok[1], tuple):
                parts.append(tok[1][1]); i += 1
            elif tok[0] == "id":
                q, i = self._qualified(i)
                if q.endswith(".class"):
                    return ("class", q[:-6]), i
                if q in ("true", "false"):
                    return q == "true", i
                parts.append(("ref", q))
            elif tok[0] == "num" or tok[1] == "-":
                neg = tok[1] == "-"
                if neg:
                    i += 1
                num = self.tv(i)
                i += 1
                try:
                    return (-1 if neg else 1) * int(num.rstrip("Ll")), i
                except ValueError:
                    return num, i
            else:
                raise ValueError("unexpected %r in %s" % (tok, self.path))
            if self.tv(i) == "+":
                i += 1; continue
            break
        if len(parts) == 1 and isinstance(parts[0], tuple):
            return parts[0], i
        return [("concat", parts)], i

    def _body(self, i):
        """Walk the main type body collecting annotated members and string constants."""
        t = self.toks
        pending = []
        while i < len(t) and self.tv(i) != "}":
            if self.tv(i) == "@" and self.tv(i + 1) != "interface":
                ann, i = self._annotation(i)
                pending.append(ann)
                continue
            if self.tv(i) == ";":
                i += 1; continue
            if self.tv(i) == "{":  # initializer block
                i = self._skip(i); continue
            decl, start = [], i
            depth = 0
            while True:
                v = self.tv(i)
                if v in ("(", "<"):
                    depth += 1
                elif v in (")", ">"):
                    depth -= 1
                if depth == 0 and v in ("{", ";", "="):
                    break
                decl.append(t[i]); i += 1
            stop = self.tv(i)
            member = self._decl(decl, pending)
            if stop == "=":
                j = i + 1
                expr = []
                d = 0
                while not (d == 0 and self.tv(j) == ";"):
                    if self.tv(j) in ("(", "{", "["):
                        d += 1
                    elif self.tv(j) in (")", "}", "]"):
                        d -= 1
                    expr.append(t[j]); j += 1
                if member and member["kind"] == "field" and member["type"] == "String" \
                        and all(isinstance(x[1], tuple) or x[1] == "+" for x in expr):
                    self.consts[member["name"]] = "".join(x[1][1] for x in expr if isinstance(x[1], tuple))
                i = j + 1
            elif stop == "{":
                i = self._skip(i)
            else:
                i += 1
            if member:
                self.members.append(member)
            pending = []

    def _skip(self, i):
        d = 0
        while True:
            v = self.tv(i)
            if v == "{":
                d += 1
            elif v == "}":
                d -= 1
                if d == 0:
                    return i + 1
            i += 1

    def _decl(self, decl, anns):
        vals = [x[1] for x in decl]
        if any(v in ("class", "interface", "enum", "record") for v in vals if isinstance(v, str)):
            return None
        # drop leading modifiers / generic method type params / nested annotations
        k = 0
        while k < len(vals) and (vals[k] in MODIFIERS):
            k += 1
        if k < len(vals) and vals[k] == "<":
            d = 0
            while True:
                d += vals[k] == "<"
                d -= vals[k] == ">"
                k += 1
                if d == 0:
                    break
        vals = vals[k:]
        if "(" in vals:
            p = vals.index("(")
            name = vals[p - 1]
            rtype = vals[:p - 1]
            params = self._split_params(vals[p + 1:len(vals) - 1 - vals[::-1].index(")")])
            return {"kind": "method", "name": name, "type": rtype, "params": params, "anns": anns}
        if not vals:
            return None
        return {"kind": "field", "name": vals[-1], "type": "".join(v for v in vals[:-1] if isinstance(v, str)),
                "type_toks": vals[:-1], "anns": anns}

    @staticmethod
    def _split_params(vals):
        params, cur, d, j = [], [], 0, 0
        while j < len(vals):
            v = vals[j]
            if v == "@":  # parameter annotation, maybe with args
                j += 2
                while j < len(vals) and vals[j] == ".":
                    j += 2
                if j < len(vals) and vals[j] == "(":
                    dd = 0
                    while True:
                        dd += vals[j] == "("
                        dd -= vals[j] == ")"
                        j += 1
                        if dd == 0:
                            break
                continue
            if v == "<":
                d += 1
            elif v == ">":
                d -= 1
            if v == "," and d == 0:
                params.append(cur[:-1]); cur = []
            elif v != "final" or cur:
                cur.append(v)
            j += 1
        if cur:
            params.append(cur[:-1])
        return params

    # -- type resolution
    def resolve_class(self, q):
        """Java source name (simple or dotted) -> internal name, or None."""
        parts = q.split(".")
        head = parts[0]
        base = None
        if head in self.imports:
            base = self._binary(self.imports[head])
        elif head in JAVA_LANG:
            base = "java/lang/" + head
        else:
            for cand in [self.pkg + "." + head] + [w + "." + head for w in self.wild]:
                b = self._binary(cand)
                if b and (b in self.known or b.startswith("java/")):
                    base = b
                    break
            if base is None and len(parts) > 1:  # fully-qualified name
                b = self._binary(q)
                if b in self.known:
                    return b
        if base is None:
            return None
        return base + "".join("$" + p for p in parts[1:])

    def _binary(self, dotted):
        parts = dotted.split(".")
        for cut in range(len(parts), 0, -1):
            cand = "/".join(parts[:cut]) + "".join("$" + p for p in parts[cut:])
            if cand in self.known:
                return cand
        return dotted.replace(".", "/")

    def type_desc(self, toks):
        toks = [v for v in toks if isinstance(v, str)]
        out, d = [], 0
        for v in toks:  # strip generics
            if v == "<":
                d += 1
            elif v == ">":
                d -= 1
            elif d == 0 and v not in MODIFIERS:
                out.append(v)
        dims = 0
        while out and out[-1] in ("]", "..."):
            if out[-1] == "...":
                dims += 1; out.pop()
            else:
                dims += 1; out = out[:-2]
        name = "".join(out)
        if name in PRIMS:
            base = PRIMS[name]
        else:
            r = self.resolve_class(name)
            if r is None:
                return None
            base = "L" + r + ";"
        return "[" * dims + base

    def method_desc(self, m):
        ps = [self.type_desc(p) for p in m["params"]]
        r = self.type_desc(m["type"])
        if r is None or any(p is None for p in ps):
            return None
        return "(" + "".join(ps) + ")" + r


# ----------------------------------------------------------------------------- audit

class Audit:
    def __init__(self, cp, verbose):
        self.cp, self.verbose = cp, verbose
        self.rows = []  # (status, mixin, member, why)
        self.checks = 0

    def add(self, status, mixin, member, why):
        self.rows.append((status, mixin, member, why))

    def ok(self, mixin, member, why=""):
        self.checks += 1
        if self.verbose:
            self.add("OK", mixin, member, why)

    @staticmethod
    def sval(src, v):
        """Evaluate an annotation value to a string (or list of strings)."""
        if isinstance(v, list):
            if len(v) == 1 and isinstance(v[0], tuple) and v[0][0] == "concat":
                return "".join(src.consts.get(p[1], "<?%s>" % p[1]) if isinstance(p, tuple) else p
                               for p in v[0][1])
            return [Audit.sval(src, x) for x in v]
        if isinstance(v, tuple) and v[0] == "ref":
            return src.consts.get(v[1], "<?%s>" % v[1])
        return v

    @staticmethod
    def as_list(x):
        return x if isinstance(x, list) else [x]

    @staticmethod
    def parse_member(sel):
        """Mixin MemberInfo-ish parse: [Lowner;]name[(desc)ret | :fieldDesc]."""
        owner = None
        m = re.match(r"^L([^;(]+);(.*)$", sel)
        if m:
            owner, sel = m.group(1), m.group(2)
        elif "." in sel.split("(")[0] and not sel.startswith("<"):
            o, sel = sel.split("(")[0].rsplit(".", 1)[0], sel[len(sel.split("(")[0].rsplit(".", 1)[0]) + 1:]
            owner = o.replace(".", "/")
        desc = None
        if "(" in sel:
            sel, desc = sel[:sel.index("(")], sel[sel.index("("):]
        elif ":" in sel:
            sel, desc = sel.split(":", 1)
        return owner, sel, desc

    def run_mixin(self, src):
        mx = src.mixin
        name = src.name
        targets = []
        for v in self.as_list(mx.get("value", [])):
            if isinstance(v, tuple) and v[0] == "class":
                r = src.resolve_class(v[1])
                targets.append((v[1], r))
        for v in self.as_list(self.sval(src, mx["targets"]) if "targets" in mx else []):
            targets.append((v, v.replace(".", "/")))
        if not targets:
            self.add("FAIL", name, "@Mixin", "no target class could be parsed")
            return
        for shown, internal in targets:
            cf = self.cp.get(internal) if internal else None
            if cf is None:
                self.add("FAIL", name, "@Mixin(%s)" % shown,
                         "target class %s not found in jars" % (internal or "<unresolved import>"))
                continue
            self.ok(name, "@Mixin(%s)" % shown)
            for mem in src.members:
                for ann in mem["anns"]:
                    a = ann["@"]
                    if a in INJECTORS:
                        self.check_injector(src, cf, mem, ann)
                    elif a == "Shadow":
                        self.check_shadow(src, cf, mem, ann)
                    elif a == "Accessor":
                        self.check_accessor(src, cf, mem, ann)
                    elif a == "Invoker":
                        self.check_invoker(src, cf, mem, ann)
                    elif a == "Overwrite":
                        self.check_overwrite(src, cf, mem)

    # -- selectors
    def find_methods(self, cf, sel):
        if sel.startswith("/"):
            return None  # regex selector: unsupported
        owner, nm, desc = self.parse_member(sel)
        wildcard = nm.endswith("*")
        nm = nm.rstrip("*")
        res = []
        for m in cf.methods:
            if (m["name"].startswith(nm) if wildcard else m["name"] == nm) and \
                    (desc is None or m["desc"] == desc or (desc.endswith(")") and m["desc"].startswith(desc))):
                res.append(m)
        return res

    def check_injector(self, src, cf, mem, ann):
        a = ann["@"]
        name = src.name
        require = ann.get("require")
        soft = require == 0
        handler = "%s @%s" % (mem["name"], a)
        sels = self.as_list(self.sval(src, ann.get("method", [])))
        if not sels:
            self.add("FAIL", name, handler, "no method selector")
            return
        matched = []
        for sel in sels:
            if "<?" in sel:
                self.add("FAIL", name, handler, "unresolved constant in selector %r" % sel)
                continue
            ms = self.find_methods(cf, sel)
            if ms is None:
                self.add("WARN", name, handler, "regex selector %r not checked" % sel)
                continue
            if not ms:
                _, nm, desc = self.parse_member(sel)
                same = [m["name"] + m["desc"] for m in cf.methods if m["name"] == nm.rstrip("*")]
                inh = [c.name for c in self.cp.hierarchy(cf.name)[1:]
                       if any(m["name"] == nm for m in c.methods)]
                why = "method %r not declared in %s" % (sel, cf.name)
                if same:
                    why += "; overloads present: " + ", ".join(same)
                elif inh:
                    why += "; only inherited from " + ", ".join(inh) + " (Mixin needs it declared in the target)"
                self.add("SOFT" if soft else "FAIL", name, handler, why)
                continue
            _, nm, desc = self.parse_member(sel)
            if desc is None and len(ms) > 1 and not nm.endswith("*"):
                self.add("WARN", name, handler, "selector %r matches %d overloads: %s" %
                         (sel, len(ms), ", ".join(m["desc"] for m in ms)))
            self.ok(name, handler, "method %r" % sel)
            matched.extend(ms)
        if not matched:
            return
        if a == "WrapMethod":
            return
        ats = self.as_list(ann.get("at", []))
        for at in ats:
            if isinstance(at, dict):
                self.check_at(src, cf, matched, at, name, handler, soft, require)

    def check_at(self, src, cf, methods, at, name, handler, soft, require):
        value = self.sval(src, at.get("value", ""))
        if value in ("HEAD", "RETURN", "TAIL", ""):
            return
        if value in ("INVOKE", "INVOKE_ASSIGN", "INVOKE_STRING", "FIELD", "NEW"):
            target = self.sval(src, at.get("target", ""))
            if not isinstance(target, str) or "<?" in target or not target:
                self.add("FAIL", name, handler, "@At(%s) target unresolved: %r" % (value, target))
                return
            ordinal = at.get("ordinal", -1)
            opcode = at.get("opcode")
            if isinstance(opcode, tuple):
                opcode = OPCODES.get(opcode[1].rsplit(".", 1)[-1])
            hits = 0
            near = set()
            for m in methods:
                hits += self.count_at(cf, m, value, target, opcode, near)
            need = (ordinal + 1) if ordinal >= 0 else 1
            label = "@At(%s %s%s)" % (value, target, "" if ordinal < 0 else " ordinal=%d" % ordinal)
            if hits >= need:
                self.ok(name, handler, label)
            else:
                why = "%s: %d match(es) in %s" % (label, hits, ", ".join(m["name"] + m["desc"] for m in methods))
                if near:
                    why += "; similar in bytecode: " + ", ".join(sorted(near)[:4])
                self.add("SOFT" if soft else "FAIL", name, handler, why)
        else:
            self.add("WARN", name, handler, "@At(%s) not checked by this audit" % value)

    def count_at(self, cf, m, value, target, opcode, near):
        insns = cf.instructions(m)
        n = 0
        if value.startswith("INVOKE"):
            owner, nm, desc = self.parse_member(target)
            for op, o, mn, md in insns:
                if 0xb6 <= op <= 0xb9:
                    if mn == nm and (owner is None or o == owner) and (desc is None or md == desc):
                        n += 1
                    elif mn == nm:
                        near.add("L%s;%s%s" % (o, mn, md))
        elif value == "FIELD":
            owner, nm, desc = self.parse_member(target)
            for op, o, mn, md in insns:
                if 0xb2 <= op <= 0xb5:
                    if mn == nm and (owner is None or o == owner) and (desc is None or md == desc) \
                            and (opcode is None or op == opcode):
                        n += 1
                    elif mn == nm:
                        near.add("L%s;%s:%s" % (o, mn, md))
        elif value == "NEW":
            if target.startswith("("):
                cls = target[target.rindex(")") + 1:]
                cls = cls[1:-1] if cls.startswith("L") else cls
                args = target[:target.rindex(")") + 1] + "V"
            else:
                cls = target[1:-1] if target.startswith("L") and target.endswith(";") else target.replace(".", "/")
                args = None
            news = sum(1 for op, o, _, _ in insns if op == 0xbb and o == cls)
            if args is None:
                n = news
            else:
                ctors = sum(1 for op, o, mn, md in insns if op == 0xb7 and o == cls and mn == "<init>" and md == args)
                n = min(news, ctors)
                if news and not ctors:
                    near.update("L%s;<init>%s" % (o, md) for op, o, mn, md in insns
                                if op == 0xb7 and o == cls and mn == "<init>")
        return n

    # -- shadows / accessors / invokers
    def check_shadow(self, src, cf, mem, ann):
        prefix = self.sval(src, ann.get("prefix", "shadow$"))
        nm = mem["name"]
        if nm.startswith(prefix):
            nm = nm[len(prefix):]
        label = "@Shadow %s" % nm
        if mem["kind"] == "field":
            fs = [f for f in cf.fields if f["name"] == nm]
            if not fs:
                self.add("FAIL", src.name, label, "field not declared in %s" % cf.name)
                return
            want = src.type_desc(mem["type_toks"])
            if want and fs[0]["desc"] != want:
                self.add("FAIL", src.name, label, "field type %s, mixin declares %s" % (fs[0]["desc"], want))
                return
            self.ok(src.name, label)
            return
        desc = src.method_desc(mem)
        cands = [(c.name, m) for c in self.cp.hierarchy(cf.name) for m in c.methods if m["name"] == nm]
        if not cands:
            self.add("FAIL", src.name, label, "method not found in %s or its supertypes" % cf.name)
        elif desc and not any(m["desc"] == desc for _, m in cands):
            self.add("FAIL", src.name, label, "descriptor %s not found; have %s" %
                     (desc, ", ".join(o + "." + m["desc"] for o, m in cands)))
        elif desc is None and not any(len(arg_types(m["desc"])) == len(mem["params"]) for _, m in cands):
            self.add("FAIL", src.name, label, "no overload with %d params" % len(mem["params"]))
        else:
            self.ok(src.name, label)

    def check_accessor(self, src, cf, mem, ann):
        nm = self.sval(src, ann.get("value", ""))
        if not nm:
            mm = re.match(r"^(?:[\w]+\$)?(get|is|set)([A-Z]\w*)$", mem["name"])
            nm = mm.group(2)[0].lower() + mm.group(2)[1:] if mm else mem["name"]
        label = "@Accessor %s" % nm
        fs = [f for f in cf.fields if f["name"] == nm]
        if not fs:
            self.add("FAIL", src.name, label, "field not declared in %s" % cf.name)
            return
        ft = fs[0]["desc"]
        want = src.type_desc(mem["type"]) if mem["params"] == [] else src.type_desc(mem["params"][0])
        if want and want != "V" and want != ft:
            self.add("WARN", src.name, label, "field type %s, accessor uses %s" % (ft, want))
        self.ok(src.name, label)

    def check_invoker(self, src, cf, mem, ann):
        nm = self.sval(src, ann.get("value", ""))
        if not nm:
            mm = re.match(r"^(?:[\w]+\$)?(call|invoke|new|create)([A-Z]\w*)$", mem["name"])
            if mm and mm.group(1) in ("new", "create"):
                nm = "<init>"
            else:
                nm = mm.group(2)[0].lower() + mm.group(2)[1:] if mm else mem["name"]
        label = "@Invoker %s" % nm
        _, nm, sdesc = self.parse_member(nm)
        cands = [m for m in cf.methods if m["name"] == nm]
        desc = src.method_desc(mem)
        if not cands:
            self.add("FAIL", src.name, label, "method not declared in %s" % cf.name)
            return
        if sdesc:
            ok = any(m["desc"] == sdesc for m in cands)
        elif desc:
            ok = any(m["desc"].split(")")[0] == desc.split(")")[0] for m in cands)
        else:
            ok = any(len(arg_types(m["desc"])) == len(mem["params"]) for m in cands)
        if ok:
            self.ok(src.name, label)
        else:
            self.add("FAIL", src.name, label, "no overload matching %s; have %s" %
                     (sdesc or desc or "%d params" % len(mem["params"]), ", ".join(m["desc"] for m in cands)))

    def check_overwrite(self, src, cf, mem):
        desc = src.method_desc(mem)
        cands = [m for m in cf.methods if m["name"] == mem["name"]]
        if not cands or (desc and not any(m["desc"] == desc for m in cands)):
            self.add("FAIL", src.name, "@Overwrite %s" % mem["name"], "no matching method %s" % (desc or ""))
        else:
            self.ok(src.name, "@Overwrite %s" % mem["name"])


def arg_types(desc):
    return re.findall(r"\[*(?:[ZBCSIJFD]|L[^;]+;)", desc[1:desc.index(")")])


# ----------------------------------------------------------------------------- main

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--repo", default=REPO)
    ap.add_argument("--jar", action="append", help="target class jars (default: patched MC + NeoForge universal)")
    ap.add_argument("--verbose", "-v", action="store_true", help="also list passing checks")
    args = ap.parse_args()
    root = os.path.join(args.repo, VER)
    jars = args.jar or DEFAULT_JARS
    for j in jars:
        if not os.path.isfile(j):
            sys.exit("missing jar: " + j)
    cp = ClassPath(jars)
    known = set(cp.index)
    for f in glob.glob(os.path.join(root, "**", "*.java"), recursive=True):
        rel = f.replace("\\", "/")
        if "/java/" in rel:
            known.add(rel.split("/java/", 1)[1][:-5])
    audit = Audit(cp, args.verbose)
    n_mixins = 0
    for cfg_rel, java_rel in CONFIGS:
        cfg_path = os.path.join(root, cfg_rel)
        cfg = json.load(open(cfg_path, encoding="utf-8"))
        pkg_dir = os.path.join(root, java_rel, *cfg["package"].split("."))
        cfg_name = os.path.basename(cfg_path)
        listed = []
        for key in ("mixins", "client", "server"):
            listed += [(key, m) for m in cfg.get(key, [])]
        names = [m for _, m in listed]
        for dup in sorted({m for m in names if names.count(m) > 1}):
            audit.add("FAIL", dup, cfg_name, "listed more than once")
        files = {}
        for f in glob.glob(os.path.join(pkg_dir, "**", "*.java"), recursive=True):
            relname = os.path.relpath(f, pkg_dir)[:-5].replace(os.sep, ".")
            files[relname] = f
        for _, m in listed:
            if m not in files:
                audit.add("FAIL", m, cfg_name, "listed in config but no source file in " + pkg_dir)
        for relname, f in sorted(files.items()):
            src = Src(f, known)
            if src.mixin is None:
                continue
            if relname not in names:
                audit.add("FAIL", relname, cfg_name, "@Mixin class not listed in config (never applied)")
            n_mixins += 1
            audit.run_mixin(src)
    order = {"FAIL": 0, "SOFT": 1, "WARN": 2, "OK": 3}
    rows = sorted(audit.rows, key=lambda r: (order[r[0]], r[1], r[2]))
    w1 = max([len(r[1]) for r in rows] + [5])
    w2 = max([len(r[2]) for r in rows] + [6])
    print("Mixin audit: %d mixins, %d checks passed, jars:\n  %s\n" % (n_mixins, audit.checks, "\n  ".join(jars)))
    if rows:
        print("%-4s  %-*s  %-*s  %s" % ("", w1, "MIXIN", w2, "MEMBER", "WHY"))
        for r in rows:
            print("%-4s  %-*s  %-*s  %s" % (r[0], w1, r[1], w2, r[2], r[3]))
    fails = sum(r[0] == "FAIL" for r in rows)
    print("\n%d FAIL, %d SOFT (require = 0), %d WARN" %
          (fails, sum(r[0] == "SOFT" for r in rows), sum(r[0] == "WARN" for r in rows)))
    return 1 if fails else 0


if __name__ == "__main__":
    sys.exit(main())
