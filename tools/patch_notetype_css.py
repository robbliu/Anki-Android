"""把 Viki Words Basic 的卡片 CSS 换成暖橙版（直接改 collection.anki2 里的 protobuf）

用法：python tools/patch_notetype_css.py <collection.anki2> <new_css_file>

做法：解析 notetypes.config 的 protobuf，找到那条装着旧 CSS 的字节字段，
原位替换为新 CSS（保持其余字段不变），并 bump mtime_secs，让 Anki 认为牌组类型已更新。
"""
from __future__ import annotations

import sqlite3
import sys
from pathlib import Path

MODEL_NAME = "Viki Words Basic"


def read_varint(buf: bytearray, i: int) -> tuple[int, int]:
    shift = 0
    val = 0
    while True:
        b = buf[i]
        i += 1
        val |= (b & 0x7F) << shift
        if not b & 0x80:
            return val, i
        shift += 7


def encode_varint(v: int) -> bytes:
    out = bytearray()
    while True:
        b = v & 0x7F
        v >>= 7
        if v:
            out.append(b | 0x80)
        else:
            out.append(b)
            return bytes(out)


def parse_fields(buf: bytes) -> list[tuple[int, int, object]]:
    """返回 [(field_no, wire_type, value)]，value 对 length-delimited 是 bytes。"""
    i = 0
    out = []
    n = len(buf)
    while i < n:
        key, i = read_varint(bytearray(buf), i)
        fno, wt = key >> 3, key & 7
        if wt == 0:
            v, i = read_varint(bytearray(buf), i)
            out.append((fno, wt, v))
        elif wt == 2:
            ln, i = read_varint(bytearray(buf), i)
            out.append((fno, wt, buf[i:i + ln]))
            i += ln
        elif wt == 5:
            out.append((fno, wt, buf[i:i + 4]))
            i += 4
        elif wt == 1:
            out.append((fno, wt, buf[i:i + 8]))
            i += 8
        else:
            raise ValueError(f"unsupported wire type {wt} at {i}")
    return out


def build(fields: list[tuple[int, int, object]]) -> bytes:
    out = bytearray()
    for fno, wt, val in fields:
        out += encode_varint((fno << 3) | wt)
        if wt == 0:
            out += encode_varint(int(val))
        elif wt == 2:
            out += encode_varint(len(val))
            out += bytes(val)
        elif wt == 5:
            out += bytes(val)
        elif wt == 1:
            out += bytes(val)
    return bytes(out)


def patch_config(config: bytes, new_css: str) -> bytes | None:
    fields = parse_fields(config)
    changed = False
    for idx, (fno, wt, val) in enumerate(fields):
        if wt == 2 and "vw-card" in val.decode("utf-8", "ignore"):
            fields[idx] = (fno, 2, new_css.encode("utf-8"))
            changed = True
    if not changed:
        return None
    return build(fields)


def main() -> int:
    db = Path(sys.argv[1])
    css = Path(sys.argv[2]).read_text(encoding="utf-8")
    con = sqlite3.connect(db)
    # Anki 的表用了自定义排序规则 unicase，sqlite3 不认，按 casefold 近似注册
    con.create_collation("unicase", lambda a, b: (a.casefold() > b.casefold()) - (a.casefold() < b.casefold()))
    row = con.execute(
        "select id, config from notetypes where name = ?", (MODEL_NAME,)
    ).fetchone()
    if not row:
        print(f"notetype {MODEL_NAME} not found")
        return 1
    nt_id, config = row
    if "vw-card" not in config.decode("utf-8", "ignore"):
        print("config 里没找到旧 CSS，放弃")
        return 1
    new_config = patch_config(config, css)
    if new_config is None:
        print("替换失败：没定位到 CSS 字段")
        return 1
    con.execute(
        "update notetypes set config = ?, mtime_secs = mtime_secs + 1 where id = ?",
        (new_config, nt_id),
    )
    con.commit()
    con.close()
    print(f"patched notetype {nt_id}: {len(config)} -> {len(new_config)} bytes")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
