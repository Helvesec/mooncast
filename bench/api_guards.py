"""Conservative local SDK bounds for instructions printed by dexdump -d.

Each method starts without a guard, even when its callers or class names suggest one.
Only a comparison of Build.VERSION.SDK_INT with a known integer establishes a bound.
Unknown control flow gives no exemption; exception handlers start without a bound too.
"""
import collections
import re

HEADER = re.compile(r"^[0-9a-f]+:\s+\|\[[0-9a-f]+\] (.*)$")
INSTRUCTION = re.compile(r"^[0-9a-f]+:.*?\|([0-9a-f]+): (.*)$")
HANDLER = re.compile(r"^ +(?:L[^;]+;|<any>) -> 0x([0-9a-f]+)$")
SDK = object()
GET_SDK = re.compile(r"sget (v\d+), Landroid/os/Build\$VERSION;\.SDK_INT:I // field@")
CONSTANT = re.compile(r"const(?:/4|/16|/high16)? (v\d+), #int (-?\d+)\b")
MOVE = re.compile(r"move(?:/from16|/16)? (v\d+), (v\d+)$")
BRANCH = re.compile(r"if-(eq|ne|lt|ge|gt|le)(z)? (v\d+)"
                    r"(?:, (v\d+))?, ([0-9a-f]+)$")
GOTO = re.compile(r"goto(?:/16|/32)? ([0-9a-f]+)$")
INVERSE = {"eq": "ne", "ne": "eq", "lt": "ge", "ge": "lt", "gt": "le", "le": "gt"}
REVERSE = {"eq": "eq", "ne": "ne", "lt": "gt", "ge": "le", "gt": "lt", "le": "ge"}


def join(previous, incoming):
    """Only facts true on every incoming path survive a join."""
    if previous is None:
        return incoming
    before, known = previous
    after, values = incoming
    return min(before, after), {reg: value for reg, value in known.items()
                               if reg in values and values[reg] == value}


def branch_bound(state, operation, left, right):
    bound, known = state
    a, b = known.get(left), known.get(right) if right is not None else 0
    if b is SDK:
        a, b = b, a
        operation = REVERSE[operation]
    if a is SDK and isinstance(b, int):
        if operation in ("ge", "eq"):
            bound = max(bound, b)
        elif operation == "gt":
            bound = max(bound, b + 1)
    return bound, known


def after_instruction(text, state):
    """Track only integer constants, SDK_INT and plain moves; invalidate other writes."""
    bound, known = state
    values = dict(known)
    found = GET_SDK.match(text)
    if found:
        values[found.group(1)] = SDK
        return bound, values
    found = CONSTANT.match(text)
    if found:
        values[found.group(1)] = int(found.group(2))
        return bound, values
    plain = text.split(" //", 1)[0]
    found = MOVE.fullmatch(plain)
    if found:
        target, source = found.groups()
        values.pop(target, None)
        if source in known:
            values[target] = known[source]
        return bound, values
    opcode = plain.split(" ", 1)[0]
    # These instructions cannot change an integer register in their caller.
    if opcode.startswith(("invoke-", "if-", "goto", "return", "iput", "sput", "aput",
                          "monitor-")) or opcode in ("nop", "throw"):
        return state
    # Losing extra register facts is safe. In particular wide results overwrite two
    # registers, and unrecognised opcodes must never leave a stale SDK_INT or constant.
    return bound, {}


def method_bounds(instructions, handlers):
    """Return address -> proven minimum, or no bounds for unsupported/malformed flow."""
    if (not instructions or not any(GET_SDK.match(text) for _, text in instructions)
            or len({at for at, _ in instructions}) != len(instructions)):
        return {}
    code = dict(instructions)
    addresses = sorted(code)
    next_at = dict(zip(addresses, addresses[1:]))
    edges = {}
    for at, text in instructions:
        plain = text.split(" //", 1)[0]
        opcode = plain.split(" ", 1)[0]
        if "switch" in opcode or "payload" in opcode:
            return {}
        if opcode.startswith("if-"):
            found = BRANCH.fullmatch(plain)
            if not found or at not in next_at:
                return {}
            op, zero, left, right, target = found.groups()
            if bool(zero) == bool(right):
                return {}
            edges[at] = [(int(target, 16), (op, left, right)),
                         (next_at[at], (INVERSE[op], left, right))]
        elif opcode.startswith("goto"):
            found = GOTO.fullmatch(plain)
            if not found:
                return {}
            edges[at] = [(int(found.group(1), 16), None)]
        elif opcode.startswith("return") or opcode == "throw":
            edges[at] = []
        else:
            edges[at] = [(next_at[at], None)] if at in next_at else []
    if any(target not in code for outgoing in edges.values() for target, _ in outgoing):
        return {}
    if any(target not in code for target in handlers):
        return {}
    states = {}
    pending = collections.deque()

    def arrive(at, state):
        merged = join(states.get(at), state)
        if states.get(at) != merged:
            states[at] = merged
            pending.append(at)

    for entry in [addresses[0], *handlers]:
        arrive(entry, (0, {}))
    while pending:
        at = pending.popleft()
        state = after_instruction(code[at], states[at])
        for target, comparison in edges[at]:
            arrive(target, branch_bound(state, *comparison) if comparison else state)
    return {at: state[0] for at, state in states.items()}


def guarded_levels(lines):
    """The minimum SDK proven at each (method, address), with no caller assumptions."""
    result = {}
    place = None
    instructions = []
    handlers = []

    def finish():
        if place:
            result.update({(place, at): bound
                           for at, bound in method_bounds(instructions, handlers).items()})

    for line in lines:
        header = HEADER.match(line)
        if header or line.startswith("Class #"):
            finish()
            place = header.group(1) if header else None
            instructions, handlers = [], []
            continue
        instruction = INSTRUCTION.match(line)
        if place and instruction:
            instructions.append((int(instruction.group(1), 16), instruction.group(2)))
        handler = HANDLER.match(line)
        if place and handler:
            handlers.append(int(handler.group(1), 16))
    finish()
    return result
