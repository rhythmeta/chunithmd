"""One-off Markdown import. The static bundle builder reads dan.json. Redirect stdout to a
temporary file and review its diff before replacing a manually edited catalog.
"""
import html
import json
from pathlib import Path
import re
import sys


def cells(row):
    return [html.unescape(re.sub(r"\\([_*\[\]|])", r"\1", value))
            for value in row[2:-2].split(" | ")]


def recovery(value):
    if value == "—":
        return None
    rule, amount = value.replace(" ", "").split("+")
    trigger = {"": "betweenTracks", "A以上": "attackOrBetter", "ATTACK以上": "attackOrBetter",
               "每1000连击": "combo1000", "JC": "justiceCritical", "J": "justice"}[rule]
    return {"trigger": trigger, "amount": int(amount)}


def chart(title, difficulty, level):
    level, _, constant = level.partition("（定数 ")
    result = dict(title=title, difficulty=difficulty, level=level)
    if title.endswith(("（6 种模式随机）", "（3 种谱面随机）", "（随机，仅确认此曲）")):
        result["title"] = title.rsplit("（", 1)[0]
        result["displayTitle"] = title
    if constant:
        result["constant"] = float(constant.rstrip("）"))
    return result


def convert(source):
    tables, appendix = source.split('<a id="appendix"></a>')
    versions = []
    pools = {}


    def track(value):
        if not value.startswith("[随机 "):
            title, info = value.split("<br>")
            return chart(title, *info.split(" ", 1))
        label, _, status, pool_id = re.fullmatch(
            r"\[随机 (.+?) · (\d+) 谱(（估算）|（暂定）)?\]\(#([^)]+)\)", value
        ).groups()
        metadata = {"label": label}
        if status:
            metadata["status"] = {"（估算）": "estimated", "（暂定）": "provisional"}[status]
        if pools.setdefault(pool_id, metadata) != metadata:
            raise ValueError(f"Inconsistent pool reference {pool_id}")
        return {"poolId": pool_id}

    for line in tables.splitlines():
        if line.startswith("## "):
            classes = []
            versions.append(dict(name=line[3:], classes=classes))
        elif line.startswith("### "):
            courses = []
            classes.append(dict(name=line[4:], courses=courses))
        elif line.startswith("| **"):
            header, damage, life, heal, a, b, c = cells(line)
            name, _, note = header.partition("<br>")
            rule = {"A以下": "attackOrWorse", "J以下": "justiceOrWorse", "J以外": "exceptJustice",
                    "M以下": "miss", "MISS": "miss"}
            condition, *loss = re.split(r"\s*[−-]", damage)
            course = dict(name=name[2:-2], life=int(life), damage=rule[condition])
            if loss:
                course["loss"] = int(loss[0])
            course["recovery"] = recovery(heal)
            if note:
                course["note"] = note.replace("<br>", "\n")
            course["tracks"] = [track(v) for v in (a, b, c)]
            courses.append(course)

    # Store a chart's version changes once. Pool definitions never embed rendered charts.
    names = [v["name"] for v in versions]
    levels = {}
    sections = appendix.split('<a id="')[1:]
    for section in sorted(sections, key=lambda s: "-lv" not in s.split('"', 1)[0]):
        pool_id = section.split('"', 1)[0]
        if pool_id not in pools:
            continue
        pool = pools[pool_id]
        version = names[int(pool_id[1:].split("-")[0])]
        charts = [chart(*cells(line)) for line in section.splitlines()
                  if line.startswith("| ") and not line.startswith("| 曲名 |")]
        if pool["label"].startswith("Lv "):
            level = pool["label"][3:]
            pool["rule"] = {"levels": [level]}
            for t in charts:
                if t["level"] != level:
                    raise ValueError(f"Wrong level in {pool_id}: {t}")
                levels.setdefault((t["title"], t["difficulty"]), {})[version] = level
        else:
            # Thematic sets have curated membership, including exceptions to artist/category filters.
            if {t["difficulty"] for t in charts} != {"MASTER"}:
                raise ValueError(f"Expected MASTER in {pool_id}")
            rule = {"difficulty": "MASTER", "songIds": [t["title"] for t in charts]}
            pool["rule"] = rule
            for t in charts:
                if "constant" in t:
                    rule.setdefault("constants", {})[t["title"]] = t["constant"]
                if levels.get((t["title"], t["difficulty"]), {}).get(version) != t["level"]:
                    rule.setdefault("levelOverrides", {})[t["title"]] = t["level"]

    history = {}
    for (title, difficulty), by_version in sorted(levels.items()):
        previous = ""
        changes = {}
        for name in names:
            current = by_version.get(name, "")
            if current != previous:
                changes[name] = current
            previous = current
        history.setdefault(title, {})[difficulty] = changes
    return {"versions": versions[::-1], "pools": pools}, {"versions": names, "changes": history}


if __name__ == "__main__":
    path = Path(sys.argv[1]) if len(sys.argv) > 1 else Path(__file__).resolve().parents[1] / "CHUNITHM-段位认定.md"
    catalog, history = convert(path.read_text(encoding="utf-8"))
    if "--history" in sys.argv:
        print(json.dumps(history, ensure_ascii=False, indent=2))
        sys.exit()
    # Keep each chart on a single line so pool updates are easy to review.
    output = json.dumps(catalog, ensure_ascii=False, indent=2)
    print(re.sub(r'\{\n +"(?:title|poolId)": [^\n]+(?:\n +"(?:difficulty|level|constant|displayTitle)": [^\n]+)*\n +\}',
                 lambda m: json.dumps(json.loads(m[0]), ensure_ascii=False), output))
