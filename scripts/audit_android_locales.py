#!/usr/bin/env python3
"""Audit Android string resources for missing keys and broken format arguments.

Run from the repository root:
    python scripts/audit_android_locales.py
    python scripts/audit_android_locales.py --require-complete fr

Missing translations are reported because Android falls back to the default resource.
Only malformed XML, duplicate resource names, and mismatched format arguments fail the
default audit. Use --require-complete for locales that must not rely on that fallback.
"""

from __future__ import annotations

import argparse
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path


RESOURCE_DIR = Path("app/src/main/res")
DEFAULT_FILE = RESOURCE_DIR / "values" / "strings.xml"
FORMAT_ARGUMENT = re.compile(r"(?<!%)%(?:([1-9][0-9]*)\$)?([sd])")


def load_resources(path: Path) -> dict[str, dict[str, ET.Element]]:
    root = ET.parse(path).getroot()
    resources: dict[str, dict[str, ET.Element]] = {
        "string": {},
        "plurals": {},
        "string-array": {},
    }
    for kind in resources:
        for element in root.findall(kind):
            if element.get("translatable", "true").lower() == "false":
                continue
            name = element.get("name")
            if not name:
                continue
            if name in resources[kind]:
                raise ValueError(f"{path}: duplicate {kind} resource {name!r}")
            resources[kind][name] = element
    return resources


def format_signature(element: ET.Element) -> list[tuple[str | None, str]]:
    text = "".join(element.itertext())
    return sorted((index, conversion) for index, conversion in FORMAT_ARGUMENT.findall(text))


def plural_items(element: ET.Element) -> dict[str, ET.Element]:
    return {item.get("quantity", ""): item for item in element.findall("item")}


def array_items(element: ET.Element) -> list[ET.Element]:
    return element.findall("item")


def check_placeholders(
    locale: str,
    base: dict[str, dict[str, ET.Element]],
    translated: dict[str, dict[str, ET.Element]],
) -> list[str]:
    errors: list[str] = []

    for name, base_element in base["string"].items():
        translated_element = translated["string"].get(name)
        if translated_element is not None and format_signature(base_element) != format_signature(translated_element):
            errors.append(f"{locale}: string/{name} has different format arguments")

    for name, base_element in base["plurals"].items():
        translated_element = translated["plurals"].get(name)
        if translated_element is None:
            continue
        base_items = plural_items(base_element)
        translated_items = plural_items(translated_element)
        if "other" not in translated_items:
            errors.append(f"{locale}: plurals/{name} has no 'other' quantity")
        for quantity, translated_item in translated_items.items():
            base_item = base_items.get(quantity) or base_items.get("other")
            if base_item is not None and format_signature(base_item) != format_signature(translated_item):
                errors.append(f"{locale}: plurals/{name}[{quantity}] has different format arguments")

    for name, base_element in base["string-array"].items():
        translated_element = translated["string-array"].get(name)
        if translated_element is None:
            continue
        base_values = array_items(base_element)
        translated_values = array_items(translated_element)
        if len(base_values) != len(translated_values):
            errors.append(f"{locale}: string-array/{name} has {len(translated_values)} items; expected {len(base_values)}")
            continue
        for index, (base_item, translated_item) in enumerate(zip(base_values, translated_values)):
            if format_signature(base_item) != format_signature(translated_item):
                errors.append(f"{locale}: string-array/{name}[{index}] has different format arguments")

    return errors


def missing_resources(
    base: dict[str, dict[str, ET.Element]],
    translated: dict[str, dict[str, ET.Element]],
) -> dict[str, list[str]]:
    return {
        kind: sorted(set(base[kind]) - set(translated[kind]))
        for kind in base
    }


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--require-complete",
        action="append",
        default=[],
        metavar="LOCALE",
        help="fail if this locale is missing any translatable string, plural, or array (repeatable)",
    )
    args = parser.parse_args()

    try:
        base = load_resources(DEFAULT_FILE)
        locales = sorted(
            path for path in RESOURCE_DIR.glob("values-*")
            if (path / "strings.xml").is_file()
        )
        errors: list[str] = []
        failures = False
        for path in locales:
            locale = path.name.removeprefix("values-")
            translated = load_resources(path / "strings.xml")
            missing = missing_resources(base, translated)
            errors.extend(check_placeholders(locale, base, translated))
            total = sum(len(resources) for resources in base.values())
            missing_count = sum(len(names) for names in missing.values())

            if missing_count:
                summary = ", ".join(f"{kind}={len(names)}" for kind, names in missing.items() if names)
                print(f"WARN {locale}: {total - missing_count}/{total} resources translated ({summary} missing)")
            else:
                print(f"OK   {locale}: all {total} translatable resources present")

            if locale in args.require_complete and missing_count:
                for kind, names in missing.items():
                    for name in names:
                        errors.append(f"{locale}: missing {kind}/{name}")
                failures = True

        if errors:
            print("\nLocale audit errors:", file=sys.stderr)
            for error in errors:
                print(f"- {error}", file=sys.stderr)
            failures = True
        return 1 if failures else 0
    except (ET.ParseError, OSError, ValueError) as error:
        print(f"Locale audit failed: {error}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
