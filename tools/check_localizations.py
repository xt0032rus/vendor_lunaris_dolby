#!/usr/bin/env python3
"""Check advertised locale coverage, duplicate keys and Java format contracts."""
from pathlib import Path
import re
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
RES = ROOT / "LunarisDolby/res"
FOLDERS = {
    "en": "values", "ru": "values-ru", "es": "values-es", "pt": "values-pt",
    "fr": "values-fr", "de": "values-de", "it": "values-it", "ar": "values-ar",
    "hi": "values-hi", "bn": "values-bn", "zh-Hans": "values-b+zh+Hans",
    "zh-Hant": "values-b+zh+Hant", "ja": "values-ja", "ko": "values-ko",
    "id": "values-in", "tr": "values-tr", "vi": "values-vi", "th": "values-th",
    "pl": "values-pl", "fa": "values-fa", "uk": "values-uk",
}
FORMAT = re.compile(r"%(?:\d+\$)?[-#+ 0,(]*\d*(?:\.\d+)?[a-zA-Z]")
ANDROID = "{http://schemas.android.com/apk/res/android}"


def strings(folder):
    result = {}
    for path in sorted(folder.glob("*.xml")):
        for node in ET.parse(path).getroot():
            if node.tag != "string":
                continue
            key = node.attrib["name"]
            assert key not in result, f"Duplicate {key} in {folder}"
            result[key] = ("".join(node.itertext()), node.get("translatable") != "false")
    return result


def check():
    base = strings(RES / "values")
    required = {key for key, (_, translate) in base.items() if translate}
    declared = {node.attrib[ANDROID + "name"] for node in
                ET.parse(RES / "xml/locales_config.xml").getroot()}
    assert declared == set(FOLDERS), f"Locale configuration mismatch: {declared}"
    manifest = ET.parse(ROOT / "LunarisDolby/AndroidManifest.xml").getroot()
    application = manifest.find("application")
    assert application.get(ANDROID + "supportsRtl") == "true"
    assert application.get(ANDROID + "localeConfig") == "@xml/locales_config"
    for locale, folder in FOLDERS.items():
        values = strings(RES / folder)
        missing = required - values.keys()
        assert not missing, f"{locale}: missing {sorted(missing)}"
        for key in required:
            text = values[key][0]
            assert text.strip(), f"{locale}: empty {key}"
            assert "__PH" not in text, f"{locale}: unexpanded token in {key}"
            assert sorted(FORMAT.findall(text)) == sorted(FORMAT.findall(base[key][0])), (
                f"{locale}: format mismatch in {key}")
        print(f"{locale}: {len(required)}/{len(required)} strings")
    for folder in RES.glob("values-*"):
        values = strings(folder)
        for key in required & values.keys():
            assert sorted(FORMAT.findall(values[key][0])) == sorted(FORMAT.findall(base[key][0])), (
                f"{folder.name}: format mismatch in {key}")
    overlay = ROOT / "overlay/XiaomiDolbyResCommon/res"
    overlay_base = strings(overlay / "values")
    for folder in FOLDERS.values():
        values = strings(overlay / folder)
        assert overlay_base.keys() <= values.keys(), f"Missing overlay translations: {folder}"
    print("Locale coverage, format contracts, overlay coverage and RTL configuration passed.")


if __name__ == "__main__":
    check()
