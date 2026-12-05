#!/usr/bin/env python3
"""Pack the reviewed, named-array mode 3 equations for the receiver runtime."""

import argparse
import hashlib
import json
import struct
from pathlib import Path

OPERATIONS = {
    "BVV": 0,
    "BVS": 1,
    "Extract": 2,
    "ZeroExt": 3,
    "SignExt": 4,
    "Concat": 5,
    "If": 6,
    "UGT": 7,
    "ULT": 8,
    "__eq__": 9,
    "__invert__": 10,
    "__add__": 11,
    "__sub__": 12,
    "__mul__": 13,
    "__and__": 14,
    "__or__": 15,
    "__xor__": 16,
    "__lshift__": 17,
    "__rshift__": 18,
    "LShR": 19,
    "ULE": 20,
    "And": 21,
    "Not": 22,
    "Or": 23,
}
ARRAYS = {"hash": 0, "matrix": 1, "work": 2, "seed": 3}


def pack(circuit):
    if circuit["schema"] != "g-n-semantic-circuit-v1":
        raise ValueError("Unsupported semantic circuit")
    if circuit["arrays"] != {"seed": 21, "hash": 20, "matrix": 35, "work": 210}:
        raise ValueError("Unexpected mode 3 arrays")
    nodes = circuit["nodes"]
    statements = circuit["statements"]
    names = [statement["bind"] for statement in statements
             if statement["kind"] == "read"]
    if len(names) != len(set(names)):
        raise ValueError("A scalar is bound more than once")
    slots = {name: index for index, name in enumerate(names)}
    if len(circuit["aux10"]) != 10:
        raise ValueError("Mode 3 finalizer needs ten aux equations")
    output = bytearray()
    output += struct.pack(">5I", 0x4D334551, 1, len(nodes), len(slots), len(statements))
    for root in circuit["aux10"]:
        output += struct.pack(">I", root["node"])
    for index, node in enumerate(nodes):
        operation = OPERATIONS[node["op"]]
        bits = node["bits"]
        if not 1 <= bits <= 64:
            raise ValueError((index, "width", bits))
        literal = 0
        children = []
        if node["op"] == "BVV":
            literal = node["args"][0]["literal"]
        elif node["op"] == "BVS":
            literal = slots[node["args"][0]["literal"]]
        else:
            for ref in node["args"]:
                if "node" in ref:
                    if not 0 <= ref["node"] < index:
                        raise ValueError((index, "non-topological expression"))
                    children.append(ref["node"])
                else:
                    value = ref["literal"]
                    if not 0 <= value <= 64:
                        raise ValueError((index, "unexpected expression literal", value))
                    children.append(-value - 1)
        if len(children) > 32:
            raise ValueError((index, "too many operands"))
        output += struct.pack(">4BQ", operation, bits, len(children), 0,
                              literal & 0xFFFFFFFFFFFFFFFF)
        for child in children:
            output += struct.pack(">i", child)
    for statement in statements:
        array = ARRAYS[statement["array"]]
        index = statement["index"]["node"]
        if statement["kind"] == "read":
            kind, slot, value = 0, slots[statement["bind"]], -1
        elif statement["kind"] == "write":
            if array == ARRAYS["seed"]:
                raise ValueError("Seed is read-only")
            kind, slot, value = 1, 0, statement["value"]["node"]
        else:
            raise ValueError("Unknown semantic statement")
        output += struct.pack(">BBHii", kind, array, slot, index, value)
    return bytes(output)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("semantic_json", type=Path)
    parser.add_argument("binary_output", type=Path)
    args = parser.parse_args()
    source = args.semantic_json.read_bytes()
    encoded = pack(json.loads(source))
    args.binary_output.parent.mkdir(parents=True, exist_ok=True)
    args.binary_output.write_bytes(encoded)
    print(json.dumps({"semantic_sha256": hashlib.sha256(source).hexdigest(),
                      "binary_sha256": hashlib.sha256(encoded).hexdigest(),
                      "binary_bytes": len(encoded), "output": str(args.binary_output)}))


if __name__ == "__main__":
    main()
