#!/usr/bin/env python3
"""Disable the library pull gesture in the pinned Apple Music 7.0.0 (1614) dex.

The existing refresh state and callback remain intact for the remote menu.
Replace only the call that attaches the pull-to-refresh modifier with the empty
modifier already loaded into v8; preserve code size and rehash the DEX.
"""
import argparse
import hashlib
import struct
import zlib
from pathlib import Path

OFFSET = 0x27919a
EXPECTED = bytes.fromhex("7120 6702 7000 0c07")
REPLACEMENT = bytes.fromhex("0787 0000 0000 0000")
CONTEXT = bytes.fromhex("6208 0008")

def patch(data: bytes) -> bytes:
    assert data[:4] == b"dex\n", "Not a DEX"
    assert data[OFFSET - len(CONTEXT):OFFSET] == CONTEXT, "Unexpected surrounding instruction"
    assert data[OFFSET:OFFSET + len(EXPECTED)] == EXPECTED, "Unexpected build or already patched"
    dex = bytearray(data)
    dex[OFFSET:OFFSET + len(EXPECTED)] = REPLACEMENT
    dex[12:32] = hashlib.sha1(dex[32:]).digest()
    struct.pack_into("<I", dex, 8, zlib.adler32(dex[12:]) & 0xffffffff)
    return bytes(dex)

if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("input", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    args.output.write_bytes(patch(args.input.read_bytes()))
