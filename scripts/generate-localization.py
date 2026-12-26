#!/usr/bin/env python3
"""Validate all four translations and generate the KMP catalog (no runtime dependencies)."""
import argparse
import json
import re
import runpy
import subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / 'localization/strings.json'
LANGUAGES = {'zh-Hans', 'zh-Hant', 'en', 'ja'}


def validate(catalog):
    runpy.run_path(str(ROOT / 'scripts/ios-localization.py'))['validate'](catalog)
    for key, row in catalog.items():
        assert set(row) == LANGUAGES, f'Missing translation: {key}'
        placeholders = sorted(re.findall(r'\{\d+\}', key))
        for tag, text in row.items():
            assert text.strip(), f'Empty {tag} translation: {key}'
            assert sorted(re.findall(r'\{\d+\}', text)) == placeholders, f'Placeholder mismatch ({tag}): {key}'
    for base in ('android/app/src/main/java', 'android/shared/src/commonMain/kotlin'):
        for path in (ROOT / base).rglob('*.kt'):
            for match in re.finditer(r'\btr\(("(?:[^"\\]|\\.)*")', path.read_text()):
                key = json.loads(match.group(1))
                assert key in catalog, f'Missing catalog key in {path}: {key}'


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--check', action='store_true')
    args = parser.parse_args()
    catalog = json.loads(SOURCE.read_text())
    validate(catalog)
    if not args.check:
        subprocess.run(['./gradlew', ':shared:generateTranslations'], cwd=ROOT / 'android', check=True)
    print(f'Validated {len(catalog)} strings in four languages.')
