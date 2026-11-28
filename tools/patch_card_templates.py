"""把 Viki Words Basic「认词」模板的正面（qfmt）换成指定文件。

用法：python tools/patch_card_templates.py <collection.anki2> <front_html>

templates 表每行是 protobuf（config 字段）：field 1=qfmt, field 2=afmt。
这里只替换 field 1，并 bump notetypes.mtime_secs，让 Anki 重新渲染卡片。
"""
from __future__ import annotations

import sqlite3
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from patch_notetype_css import build, parse_fields, MODEL_NAME  # noqa: E402


def main() -> int:
    db = Path(sys.argv[1])
    front = Path(sys.argv[2]).read_text(encoding="utf-8")
    con = sqlite3.connect(db)
    con.create_collation("unicase", lambda a, b: (a.casefold() > b.casefold()) - (a.casefold() < b.casefold()))
    nt = con.execute("select id from notetypes where name = ?", (MODEL_NAME,)).fetchone()
    if not nt:
        print("notetype not found")
        return 1
    nt_id = nt[0]
    for name, cfg in con.execute("select name, config from templates where ntid = ?", (nt_id,)).fetchall():
        fields = parse_fields(cfg)
        idx = next((i for i, (fno, wt, _) in enumerate(fields) if fno == 1 and wt == 2), None)
        if idx is None:
            print(f"template {name}: qfmt not found")
            return 1
        old = bytes(fields[idx][2])
        fields[idx] = (1, 2, front.encode("utf-8"))
        new = build(fields)
        print(f"template {name}: qfmt {len(old)} -> {len(new)} fields")
        if name == "认词":
            con.execute("update templates set config = ? where ntid = ? and name = ?", (new, nt_id, name))
    con.execute("update notetypes set mtime_secs = mtime_secs + 1 where id = ?", (nt_id,))
    con.commit()
    con.close()
    print("patched")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
