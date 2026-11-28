"""把音节写进 collection.anki2 的 notes.flds（第 10 个字段 Syllable）。

用法：python tools/patch_note_syllables.py <collection.anki2> <syllables.json> [--apply]

默认只统计（dry-run），加 --apply 才写。写回时把 mod 改成当前毫秒、usn 置 -1，
让 Anki 把这条笔记当作本地改动。
"""
from __future__ import annotations

import json
import sqlite3
import sys
import time
from pathlib import Path

SYLLABLE_INDEX = 9
SEP = "\x1f"


def main() -> int:
    db = Path(sys.argv[1])
    syl = json.loads(Path(sys.argv[2]).read_text(encoding="utf-8"))
    apply = "--apply" in sys.argv
    con = sqlite3.connect(db)
    con.create_collation("unicase", lambda a, b: (a.casefold() > b.casefold()) - (a.casefold() < b.casefold()))
    changed = skipped = missing = 0
    rows = con.execute("select id, flds, mod from notes").fetchall()
    updates = []
    now_ms = int(time.time() * 1000)
    for nid, flds, mod in rows:
        parts = flds.split(SEP)
        if len(parts) <= SYLLABLE_INDEX:
            skipped += 1
            continue
        word = parts[0].strip()
        target = syl.get(word, "")
        if not target:
            missing += 1
            continue
        if parts[SYLLABLE_INDEX].strip() == target:
            skipped += 1
            continue
        parts[SYLLABLE_INDEX] = target
        updates.append((SEP.join(parts), max(now_ms, int(mod or 0) + 1), nid))
        changed += 1
    print(f"notes={len(rows)} changed={changed} unchanged={skipped} no_map={missing}")
    if apply and updates:
        con.executemany("update notes set flds = ?, mod = ?, usn = -1 where id = ?", updates)
        con.commit()
        print("applied")
    con.close()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
