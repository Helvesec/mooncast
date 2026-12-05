#!/usr/bin/env python3
"""Compile openphairplay-n-semantic.json into OpenPhairPlayDirectComputation.java.

Reads the semantic circuit graph and produces a Java class that computes
the same function directly, without an interpreter or binary resource.
Each of the 628 statements and the 10 auxiliary outputs is compiled to
straight-line Java operating on a long[] working array.
"""

import json
import sys
from pathlib import Path

# A Java method must stay under 64 KB of bytecode.  Each compiled
# statement is roughly 20-50 bytes, so 300 statements per method
# stays safely below the limit even with multi-line Concat nodes.
MAX_LINES_PER_METHOD = 300


def main():
    if len(sys.argv) != 3:
        print(f"Usage: {sys.argv[0]} <semantic.json> <output.java>",
              file=sys.stderr)
        sys.exit(1)

    input_path = Path(sys.argv[1])
    output_path = Path(sys.argv[2])

    circuit = json.loads(input_path.read_text())

    if circuit["schema"] != "g-n-semantic-circuit-v1":
        raise ValueError("Unsupported schema")
    if circuit["arrays"] != {"seed": 21, "hash": 20, "matrix": 35, "work": 210}:
        raise ValueError("Unexpected arrays")
    if len(circuit["aux10"]) != 10:
        raise ValueError("Expected 10 aux equations")

    compiler = _Compiler(circuit["nodes"], circuit["statements"],
                         circuit["aux10"])
    java_source = compiler.generate()

    output_path.parent.mkdir(parents=True, exist_ok=True)
    output_path.write_text(java_source)

    lines = java_source.count("\n")
    print(f"Generated {output_path.name}: {len(circuit['nodes'])} expressions, "
          f"{len(circuit['statements'])} statements, {lines} lines")


# ──────────────────────────────────────────────────────────────────────
#  Compiler core
# ──────────────────────────────────────────────────────────────────────

class _Compiler:
    def __init__(self, nodes, statements, aux10):
        self.nodes = nodes
        self.statements = statements
        self.aux10 = aux10

        # BVV constants: inlined at every use, never assigned to r[].
        self.bvv = {}
        for i, node in enumerate(nodes):
            if node["op"] == "BVV":
                self.bvv[i] = node["args"][0]["literal"]

        # Variable slot map: bind-name -> index in vars[].
        self.slot_map = {}
        for stmt in statements:
            if stmt["kind"] == "read":
                self.slot_map[stmt["bind"]] = len(self.slot_map)

        # 70 blocks: (list-of-reads, single-write).
        self.blocks = []
        reads = []
        for stmt in statements:
            if stmt["kind"] == "read":
                reads.append(stmt)
            elif stmt["kind"] == "write":
                self.blocks.append((list(reads), stmt))
                reads.clear()
        assert not reads, "trailing reads without a write"

        # Tracks which expression indices have been assigned to r[].
        self.computed = set()

    # ── operand helpers ──────────────────────────────────────────────

    def _operand(self, arg):
        """Java expression for a single operand (node ref or literal)."""
        if "literal" in arg:
            return f"{arg['literal']}L"
        idx = arg["node"]
        if idx in self.bvv:
            return f"{self.bvv[idx]}L"
        return f"r[{idx}]"

    def _const(self, arg):
        """Compile-time constant value of an operand, or None."""
        if "literal" in arg:
            return arg["literal"]
        if "node" in arg and arg["node"] in self.bvv:
            return self.bvv[arg["node"]]
        return None

    @staticmethod
    def _mask(bits):
        """Java mask literal for the given bit width."""
        if bits >= 64:
            return "-1L"
        return f"0x{(1 << bits) - 1:x}L"

    # ── dependency resolution ────────────────────────────────────────

    def _deps(self, root):
        """Uncomputed, non-BVV deps of *root* in topological order."""
        needed = set()
        stack = [root]
        while stack:
            idx = stack.pop()
            if idx < 0 or idx in self.computed or idx in needed or idx in self.bvv:
                continue
            node = self.nodes[idx]
            if node["op"] not in ("BVV", "BVS"):
                for arg in node["args"]:
                    if "node" in arg:
                        stack.append(arg["node"])
            needed.add(idx)
        return sorted(needed)

    # ── single-expression compilation ────────────────────────────────

    def _emit(self, idx):
        """Java statement(s) that compute r[idx]."""
        node = self.nodes[idx]
        op = node["op"]
        bits = node["bits"]
        args = node["args"]
        mask = self._mask(bits)

        if op == "BVS":
            slot = self.slot_map[args[0]["literal"]]
            return [f"r[{idx}] = vars[{slot}];"]

        lines = []
        expr = self._op(idx, node, lines)
        if lines:                       # multi-line (Concat)
            lines.append(f"r[{idx}] = r[{idx}] & {mask};")
        else:
            lines.append(f"r[{idx}] = ({expr}) & {mask};")
        return lines

    def _op(self, idx, node, lines):
        """Compile one operation to an expression, or append lines for Concat."""
        op = node["op"]
        args = node["args"]

        if op == "Extract":
            h = self._const(args[0])
            lo = self._const(args[1])
            val = self._operand(args[2])
            if h is not None and lo is not None:
                width = int(h - lo + 1)
                m = self._mask(width)
                if lo == 0:
                    return f"{val} & {m}"
                return f"({val} >>> {int(lo)}) & {m}"
            return (f"({val} >>> (int)({self._operand(args[1])})) "
                    f"& mask((int)({self._operand(args[0])} "
                    f"- {self._operand(args[1])} + 1L))")

        if op == "ZeroExt":
            return self._operand(args[1])

        if op == "SignExt":
            cb = self.nodes[args[1]["node"]]["bits"]
            return f"signExtend({self._operand(args[1])}, {cb})"

        if op == "Concat":
            lines.append(f"r[{idx}] = 0L;")
            for arg in args:
                cb = self.nodes[arg["node"]]["bits"]
                cm = self._mask(cb)
                v = self._operand(arg)
                lines.append(
                    f"r[{idx}] = (r[{idx}] << {cb}) | ({v} & {cm});")
            return None

        if op == "If":
            return (f"({self._operand(args[0])} != 0 "
                    f"? {self._operand(args[1])} "
                    f": {self._operand(args[2])})")

        if op == "UGT":
            return (f"Long.compareUnsigned({self._operand(args[0])}, "
                    f"{self._operand(args[1])}) > 0 ? 1L : 0L")

        if op == "ULT":
            return (f"Long.compareUnsigned({self._operand(args[0])}, "
                    f"{self._operand(args[1])}) < 0 ? 1L : 0L")

        if op == "__eq__":
            return (f"{self._operand(args[0])} == "
                    f"{self._operand(args[1])} ? 1L : 0L")

        if op == "__invert__":
            return f"~{self._operand(args[0])}"

        if op == "__add__":
            return " + ".join(self._operand(a) for a in args)

        if op == "__sub__":
            return f"{self._operand(args[0])} - {self._operand(args[1])}"

        if op == "__mul__":
            return " * ".join(self._operand(a) for a in args)

        if op == "__and__":
            return " & ".join(self._operand(a) for a in args)

        if op == "__or__":
            return " | ".join(self._operand(a) for a in args)

        if op == "__xor__":
            return " ^ ".join(self._operand(a) for a in args)

        if op == "__lshift__":
            cb = self.nodes[args[0]["node"]]["bits"]
            return (f"shiftLeft({self._operand(args[0])}, "
                    f"{self._operand(args[1])}, {cb})")

        if op == "__rshift__":
            cb = self.nodes[args[0]["node"]]["bits"]
            return (f"arithShiftRight({self._operand(args[0])}, "
                    f"{self._operand(args[1])}, {cb})")

        if op == "LShR":
            cb = self.nodes[args[0]["node"]]["bits"]
            return (f"logicShiftRight({self._operand(args[0])}, "
                    f"{self._operand(args[1])}, {cb})")

        if op == "ULE":
            return (f"Long.compareUnsigned({self._operand(args[0])}, "
                    f"{self._operand(args[1])}) <= 0 ? 1L : 0L")

        if op == "And":
            return (f"({self._operand(args[0])} != 0 "
                    f"&& {self._operand(args[1])} != 0) ? 1L : 0L")

        if op == "Not":
            return f"{self._operand(args[0])} == 0 ? 1L : 0L"

        if op == "Or":
            return (f"({self._operand(args[0])} != 0 "
                    f"|| {self._operand(args[1])} != 0) ? 1L : 0L")

        raise ValueError(f"unsupported operation: {op}")

    # ── block code generation ────────────────────────────────────────

    def _index_expr(self, node_idx):
        if node_idx in self.bvv:
            return str(self.bvv[node_idx])
        return f"r[{node_idx}]"

    def _val_expr(self, node_idx):
        if node_idx in self.bvv:
            return str(self.bvv[node_idx])
        return f"r[{node_idx}]"

    def _gen_block(self, reads, write):
        """Return list of ('compute'|'io', java_line) for one block."""
        items = []

        for rd in reads:
            idx_n = rd["index"]["node"]
            for dep in self._deps(idx_n):
                for line in self._emit(dep):
                    items.append(("compute", line))
                self.computed.add(dep)
            slot = self.slot_map[rd["bind"]]
            arr = rd["array"]
            ie = self._index_expr(idx_n)
            items.append(
                ("io",
                 f"vars[{slot}] = {arr}[checkedIndex({ie}, {arr})] & 0xffL;"))

        idx_n = write["index"]["node"]
        val_n = write["value"]["node"]
        for dep in self._deps(idx_n):
            for line in self._emit(dep):
                items.append(("compute", line))
            self.computed.add(dep)
        for dep in self._deps(val_n):
            for line in self._emit(dep):
                items.append(("compute", line))
            self.computed.add(dep)

        arr = write["array"]
        ie = self._index_expr(idx_n)
        ve = self._val_expr(val_n)
        items.append(
            ("io",
             f"{arr}[checkedIndex({ie}, {arr})] = (byte) {ve};"))
        return items

    def _gen_aux(self):
        """Return tagged items for the 10 auxiliary outputs."""
        items = []
        for i, aux in enumerate(self.aux10):
            root = aux["node"]
            for dep in self._deps(root):
                for line in self._emit(dep):
                    items.append(("compute", line))
                self.computed.add(dep)
            ve = self._val_expr(root)
            items.append(("io", f"aux[{i}] = (byte) {ve};"))
        return items

    # ── method splitting ─────────────────────────────────────────────

    @staticmethod
    def _split_items(name, items):
        """Split tagged items into (main_body_entries, sub_methods).

        Each main_body_entry is ('line', text) or ('call', method_name).
        Each sub_method is (method_name, [lines]).
        Large compute segments are split into sub-methods.
        """
        total_compute = sum(1 for t, _ in items if t == "compute")
        if total_compute <= MAX_LINES_PER_METHOD:
            # Everything fits inline.
            return [("line", line) for _, line in items], []

        subs = []
        body = []
        buf = []

        def flush():
            if not buf:
                return
            sn = f"{name}_c{len(subs)}"
            subs.append((sn, list(buf)))
            body.append(("call", sn))
            buf.clear()

        for typ, line in items:
            if typ == "compute":
                buf.append(line)
                if len(buf) >= MAX_LINES_PER_METHOD:
                    flush()
            else:
                flush()
                body.append(("line", line))
        flush()
        return body, subs

    # ── full Java generation ─────────────────────────────────────────

    def generate(self):
        """Return the complete Java source string."""
        # Compile every block and the auxiliary output.
        block_data = []   # (index, read_arrays, write_array, items)
        for bi, (reads, write) in enumerate(self.blocks):
            ra = sorted({r["array"] for r in reads})
            wa = write["array"]
            items = self._gen_block(reads, write)
            block_data.append((bi, ra, wa, items))

        aux_items = self._gen_aux()

        # Assemble the Java source.
        o = _Out()
        self._java_header(o)
        self._java_apply(o, block_data)
        self._java_helpers(o)
        for bi, ra, wa, items in block_data:
            self._java_step(o, bi, ra, wa, items)
        self._java_aux(o, aux_items)
        o.line("}")
        o.line("")
        return str(o)

    # ── Java emitters ────────────────────────────────────────────────

    def _java_header(self, o):
        o.line("package tv.mooncast.receiver.protocol;")
        o.blank()
        o.line("import java.util.Arrays;")
        o.blank()
        o.line("/**")
        o.line(" * Direct computation of the mode 3 hash state transition.")
        o.line(" *")
        o.line(" * Processes four byte arrays (hash[20], matrix[35], work[210],")
        o.line(" * seed[21]) through 70 sequential transformation steps, then")
        o.line(" * returns 10 auxiliary bytes. The seed array is read-only;")
        o.line(" * hash, matrix and work are modified in place.")
        o.line(" *")
        n = len(self.nodes)
        s = len(self.statements)
        v = len(self.slot_map)
        o.line(f" * Generated from openphairplay-n-semantic.json ({n} expressions,")
        o.line(f" * {s} statements, {v} variables).")
        o.line(" */")
        o.line("final class OpenPhairPlayDirectComputation {")
        o.line("    private OpenPhairPlayDirectComputation() { }")
        o.blank()

    def _java_apply(self, o, block_data):
        o.line("    static byte[] apply(byte[] hash, byte[] matrix,")
        o.line("            byte[] work, byte[] seed) {")
        o.line("        if (hash.length != 20 || matrix.length != 35")
        o.line("                || work.length != 210 || seed.length != 21) {")
        o.line("            throw new IllegalArgumentException(")
        o.line("                    \"Invalid mode 3 hash state\");")
        o.line("        }")
        o.line(f"        long[] r = new long[{len(self.nodes)}];")
        o.line(f"        long[] vars = new long[{len(self.slot_map)}];")
        o.line("        try {")
        for bi, _, _, _ in block_data:
            o.line(f"            step{bi:02d}(r, vars, hash, matrix, work, seed);")
        o.line("            byte[] aux = new byte[10];")
        o.line("            computeAux(r, vars, aux);")
        o.line("            return aux;")
        o.line("        } finally {")
        o.line("            Arrays.fill(r, 0);")
        o.line("        }")
        o.line("    }")
        o.blank()

    def _java_helpers(self, o):
        o.line("    private static int checkedIndex(long index, byte[] array) {")
        o.line("        if (index < 0 || index >= array.length) {")
        o.line("            throw new IllegalStateException(")
        o.line("                    \"Mode 3 state index outside array\");")
        o.line("        }")
        o.line("        return (int) index;")
        o.line("    }")
        o.blank()
        o.line("    private static long mask(int bits) {")
        o.line("        return bits == 64 ? -1L : (1L << bits) - 1;")
        o.line("    }")
        o.blank()
        o.line("    private static long signExtend(long value, int bits) {")
        o.line("        long sign = 1L << (bits - 1);")
        o.line("        return (value ^ sign) - sign;")
        o.line("    }")
        o.blank()
        o.line("    private static long shiftLeft(long value, long amount,")
        o.line("            int bits) {")
        o.line("        return amount >= bits ? 0 : value << (int) amount;")
        o.line("    }")
        o.blank()
        o.line("    private static long arithShiftRight(long value,")
        o.line("            long amount, int bits) {")
        o.line("        long signed = signExtend(value, bits);")
        o.line("        return amount >= bits ? signed >> 63")
        o.line("                : signed >> (int) amount;")
        o.line("    }")
        o.blank()
        o.line("    private static long logicShiftRight(long value,")
        o.line("            long amount, int bits) {")
        o.line("        return amount >= bits ? 0 : value >>> (int) amount;")
        o.line("    }")
        o.blank()

    def _java_step(self, o, bi, ra, wa, items):
        name = f"step{bi:02d}"
        body, subs = self._split_items(name, items)

        # Emit sub-methods first.
        for sn, slines in subs:
            o.line(f"    private static void {sn}(long[] r, long[] vars) {{")
            for sl in slines:
                o.line(f"        {sl}")
            o.line("    }")
            o.blank()

        # Main step method.
        o.line(f"    /** Step {bi}: read {ra}, write {wa}. */")
        o.line(f"    private static void {name}(long[] r, long[] vars,")
        o.line("            byte[] hash, byte[] matrix, byte[] work,")
        o.line("            byte[] seed) {")
        for kind, data in body:
            if kind == "call":
                o.line(f"        {data}(r, vars);")
            else:
                o.line(f"        {data}")
        o.line("    }")
        o.blank()

    def _java_aux(self, o, items):
        name = "computeAux"
        body, subs = self._split_items(name, items)

        for sn, slines in subs:
            o.line(f"    private static void {sn}(long[] r, long[] vars) {{")
            for sl in slines:
                o.line(f"        {sl}")
            o.line("    }")
            o.blank()

        o.line("    /** Return the 10 auxiliary bytes from the computed state. */")
        o.line(f"    private static void {name}(long[] r, long[] vars,")
        o.line("            byte[] aux) {")
        for kind, data in body:
            if kind == "call":
                o.line(f"        {data}(r, vars);")
            else:
                o.line(f"        {data}")
        o.line("    }")


class _Out:
    """Line-oriented string builder."""

    def __init__(self):
        self._lines = []

    def line(self, text):
        self._lines.append(text)

    def blank(self):
        self._lines.append("")

    def __str__(self):
        return "\n".join(self._lines)


if __name__ == "__main__":
    main()
