"""打印 Viki Words Basic 的卡片模板（qfmt/afmt），用于改造前后对照。

用法：python tools/dump_card_templates.py <collection.anki2>
"""
from __future__ import annotations

import sqlite3
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from patch_notetype_css import parse_fields, MODEL_NAME  # noqa: E402


def main() -> int:
    db = Path(sys.argv[1])
    con = sqlite3.connect(db)
    con.create_collation("unicase", lambda a, b: (a.casefold() > b.casefold()) - (a.casefold() < b.casefold()))
    nt = con.execute("select id from notetypes where name = ?", (MODEL_NAME,)).fetchone()
    if not nt:
        print("notetype not found")
        return 1
    nt_id = nt[0]
    for name, tpl in con.execute("select name, config from templates where ntid = ? order by ord", (nt_id,)):
        print(f"===== TEMPLATE: {name} =====")
        for fno, wt, val in parse_fields(tpl):
            if wt != 2:
                print(f"  [field {fno}] {val}")
                continue
            text = bytes(val).decode("utf-8", "ignore")
            print(f"  [field {fno} len={len(val)}]")
            print(text)
    con.close()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
