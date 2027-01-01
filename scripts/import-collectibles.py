"""Refresh the offline snapshot from chusandump, or pass a downloaded directory."""
import json
import re
import sys
from pathlib import Path
from urllib.request import urlopen

DATA = Path(__file__).resolve().parents[1] / "data"
HOST = "https://chusandump.rhythmeta.org"
KINDS = ("trophy", "namePlate", "characters", "avatarAccessory", "mapIcon", "systemVoice", "uiframe")
FIXES = json.loads((DATA / "name-fixes.json").read_text(encoding="utf8"))


def read(key):
    if len(sys.argv) > 1:
        return json.loads((Path(sys.argv[1]) / (key + ".json")).read_bytes())
    with urlopen(f"{HOST}/{key}.json", timeout=60) as response:
        return json.load(response)


def dictionary(key):
    strings = read(key)
    for source, (old, new) in FIXES.get(key, {}).items():
        if strings.get(source) == old:
            strings[source] = new
    return strings


def compact(values):
    return {key: value for key, value in values.items() if value not in (None, "", [], {})}


def translated(fields, strings):
    result = {}
    for key, source in fields.items():
        if source and source.strip() not in ("", "-"):
            value = (strings.get(source) or strings.get(source.strip()) or "").strip()
            if value not in ("", "-", source.strip()):
                result[key] = value
    return result


def convert(kind, item, labels, dictionaries):
    songs, characters = {}, {}
    for rule in item.get("conditions", []):
        names = [(rule.get("musicData") or {}).get("musicName")]
        names.extend((rule.get("playMusicData") or {}).get("musicNames", []))
        for name in names:
            if name and name.strip():
                songs[name.strip()] = None
        character = (rule.get("charaData") or {}).get("charaName")
        if character:
            characters[character] = None
    texture = item.get("texture") or ""
    extras = compact(dict(
        characters=list(characters), illustrator=item.get("illustratorName"),
        variants=[{k: v[k] for k in ("charaName", "rank", "images")} for v in item.get("additionalImages", [])],
        voices=[dict(cue=v["cue"], path=v["path"]) for v in item.get("voices", [])
                if re.fullmatch(r"systemVoice/[0-9]+/[0-9]+\.ogg", v["path"])],
        labels=labels, texture=f"{HOST}/{texture}" if re.fullmatch(kind + r"/[\w-]+\.(png|webp)", texture) else None,
    ))
    key = "condition" if kind == "trophy" else "description"
    fields = dict(name=item["name"], genre=item.get("works"), illustrator=item.get("illustratorName"))
    fields[key] = item.get("explainText")
    text = (fields[key] or "").strip()
    result = compact(dict(
        kind=kind, id=item["id"], rare=str(item["rareType"]) if item.get("rareType") is not None else None,
        image=item.get("image") or (item.get("images") or [None])[0], genre=fields["genre"],
        songs=[dict(id=None, title=name) for name in songs], chuni=extras,
        translations=compact({lang: translated(fields, strings) for lang, strings in dictionaries.items()}),
    ))
    result["name"] = item["name"]
    if text and text != "-":
        result[key] = text
    return result


manifest = read("manifest")
rows = []
for kind in KINDS:
    index = read(kind)
    if index["schemaVersion"] != 1 or not index["items"]:
        raise ValueError(kind)
    # UI frame names are version labels. The source publishes no dictionaries for them.
    languages = () if kind == "uiframe" else ("en", "zh-Hans", "zh-Hant")
    dictionaries = {lang: dictionary(f"{kind}.{lang}") for lang in languages}
    rows.extend(convert(kind, item, index.get("voiceTypes", {}), dictionaries) for item in index["items"])
if read("manifest") != manifest:
    raise ValueError("Source changed during download")
print(manifest["version"], len(rows))
(DATA / "collectibles.json").write_text("[\n" + ",\n".join(
    json.dumps(row, ensure_ascii=False, separators=(",", ":")) for row in rows
) + "\n]\n", encoding="utf8")
