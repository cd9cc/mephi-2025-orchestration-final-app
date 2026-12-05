#!/usr/bin/env python3
"""Remove the ModuleHashes class-file attribute from a module-info.class.

jlink refuses to link a modified module while the JDK jmods still contain
hashes of the original modules. Hashes are build-time integrity metadata and
are not needed in the produced runtime image, so the builder strips them from
the modules it rebuilds.
"""

import struct
import sys


def strip_hashes(path: str) -> int:
    with open(path, "rb") as handle:
        data = handle.read()
    if data[:4] != b"\xca\xfe\xba\xbe":
        raise SystemExit(f"not a class file: {path}")

    out = bytearray(data[:8])
    offset = 8
    cp_count = struct.unpack_from(">H", data, offset)[0]
    out += data[offset:offset + 2]
    offset += 2

    utf8 = {}
    index = 1
    while index < cp_count:
        tag = data[offset]
        out.append(tag)
        offset += 1
        if tag == 1:  # Utf8
            length = struct.unpack_from(">H", data, offset)[0]
            utf8[index] = data[offset + 2:offset + 2 + length].decode("utf-8", "replace")
            out += data[offset:offset + 2 + length]
            offset += 2 + length
        elif tag in (3, 4):  # Integer, Float
            out += data[offset:offset + 4]
            offset += 4
        elif tag in (5, 6):  # Long, Double (take two slots)
            out += data[offset:offset + 8]
            offset += 8
            index += 1
        elif tag in (7, 8, 16, 19, 20):  # Class, String, MethodType, Module, Package
            out += data[offset:offset + 2]
            offset += 2
        elif tag in (9, 10, 11, 12, 17, 18):  # refs, NameAndType, Dynamic, InvokeDynamic
            out += data[offset:offset + 4]
            offset += 4
        elif tag == 15:  # MethodHandle
            out += data[offset:offset + 3]
            offset += 3
        else:
            raise SystemExit(f"unknown constant pool tag {tag} at {offset}")
        index += 1

    # access_flags, this_class, super_class, interfaces
    out += data[offset:offset + 6]
    offset += 6
    interfaces = struct.unpack_from(">H", data, offset)[0]
    out += data[offset:offset + 2]
    offset += 2
    out += data[offset:offset + 2 * interfaces]
    offset += 2 * interfaces

    # fields and methods (empty in module-info, parsed generically)
    for _ in range(2):
        count = struct.unpack_from(">H", data, offset)[0]
        out += data[offset:offset + 2]
        offset += 2
        for _ in range(count):
            out += data[offset:offset + 6]
            offset += 6
            attr_count = struct.unpack_from(">H", data, offset)[0]
            out += data[offset:offset + 2]
            offset += 2
            for _ in range(attr_count):
                length = struct.unpack_from(">I", data, offset + 2)[0]
                out += data[offset:offset + 6 + length]
                offset += 6 + length

    attr_count = struct.unpack_from(">H", data, offset)[0]
    offset += 2
    kept = []
    removed = 0
    for _ in range(attr_count):
        name_index, length = struct.unpack_from(">HI", data, offset)
        raw = data[offset:offset + 6 + length]
        if utf8.get(name_index) == "ModuleHashes":
            removed += 1
        else:
            kept.append(raw)
        offset += 6 + length

    out += struct.pack(">H", len(kept))
    for raw in kept:
        out += raw

    if offset != len(data):
        raise SystemExit(f"trailing bytes: {len(data) - offset}")
    with open(path, "wb") as handle:
        handle.write(out)
    return removed


if __name__ == "__main__":
    total = 0
    for filename in sys.argv[1:]:
        total += strip_hashes(filename)
    print(f"removed ModuleHashes attributes: {total}")
