#!/usr/bin/env python3
"""Give the pinned Apple Music 7.0.0 build a monotonic TV-specific version.

The file name and installed application label remain Apple Music. Only the
manifest's versionName/versionCode change; the original version is retained
as the base of the version string. Input is the unsigned base APK.
"""
import argparse
import struct
import zipfile
from pathlib import Path

BASE_CODE = 1614
BASE_NAME = "7.0.0"

def patch(xml: bytes, build: int) -> bytes:
    if not 1 <= build <= 100000:
        raise ValueError("Expected a positive TV build number")
    doc = bytearray(xml)
    kind, header, size = struct.unpack_from("<HHI", doc)
    assert kind == 3 and header == 8 and size == len(doc), "Invalid binary XML"
    offset = header
    pool_start = pool_size = None
    root = None
    while offset < len(doc):
        kind, h, size = struct.unpack_from("<HHI", doc, offset)
        assert h >= 8 and size >= h and offset + size <= len(doc)
        if kind == 1:
            pool_start, pool_size = offset, size
        elif kind == 0x102:
            root = offset
            break
        offset += size
    assert pool_start is not None and root is not None
    pool = doc[pool_start:pool_start+pool_size]
    _, ph, _ = struct.unpack_from("<HHI", pool)
    count, styles, flags, start, style_start = struct.unpack_from("<5I", pool, 8)
    assert ph == 28 and styles == 0 and style_start == 0 and flags == 0
    assert start == ph + 4 * count, "Unexpected string pool"
    offsets = list(struct.unpack_from("<" + "I" * count, pool, ph))
    def string(index):
        pos = start + offsets[index]
        length, = struct.unpack_from("<H", pool, pos)
        assert length < 0x8000
        return pool[pos+2:pos+2+length*2].decode("utf-16-le")
    assert string(struct.unpack_from("<I", doc, root+20)[0]) == "manifest"
    attr_start, attr_size, attr_count = struct.unpack_from("<HHH", doc, root+24)
    assert attr_size == 20
    found = set()
    for i in range(attr_count):
        p = root+16+attr_start+i*attr_size
        ns, name, raw, value_size, zero, value_type, data = struct.unpack_from("<IIIHBBI", doc, p)
        if ns == 0xffffffff or string(ns) != "http://schemas.android.com/apk/res/android":
            continue
        if string(name) == "versionCode":
            assert value_type == 0x10 and data == BASE_CODE
            struct.pack_into("<I", doc, p+16, BASE_CODE+build)
            found.add("code")
        elif string(name) == "versionName":
            assert value_type == 3 and string(data) == BASE_NAME and raw == data
            struct.pack_into("<I", doc, p+8, count)
            struct.pack_into("<I", doc, p+16, count)
            found.add("name")
    assert found == {"name","code"}
    # Append a new string to avoid changing any other attributes that reference 7.0.0.
    name = f"{BASE_NAME}-TV.{build}"
    encoded = struct.pack("<H",len(name)) + name.encode("utf-16-le") + b"\0\0"
    data = bytes(pool[start:])
    data_off = len(data)
    data += encoded
    data += b"\0" * (-len(data) % 4)
    new_size = ph + 4*(count+1) + len(data)
    new_pool = struct.pack("<HHI5I",1,ph,new_size,count+1,0,flags,start+4,0)
    new_pool += struct.pack("<" + "I"*(count+1),*offsets,data_off) + data
    assert len(new_pool) == new_size
    doc[pool_start:pool_start+pool_size] = new_pool
    struct.pack_into("<I", doc, 4, len(doc))
    return bytes(doc)

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("input_apk", type=Path)
    parser.add_argument("output_apk", type=Path)
    parser.add_argument("tv_build", type=int)
    args = parser.parse_args()
    if args.output_apk.exists():
        raise FileExistsError(args.output_apk)
    with zipfile.ZipFile(args.input_apk) as src, zipfile.ZipFile(args.output_apk,"w") as dst:
        for info in src.infolist():
            b = src.read(info)
            if info.filename == "AndroidManifest.xml":
                b = patch(b,args.tv_build)
            dst.writestr(info,b)

if __name__ == "__main__":
    main()
