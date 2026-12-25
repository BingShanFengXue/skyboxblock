#!/usr/bin/env python3
"""Check current contributor names for both Minecraft release lines (stdlib only).

Run from any directory::

    python tools/check-contributor-names.py
    python tools/check-contributor-names.py --jar-1211 build/libs/APP.jar \
        --jar-262 mc26.2/build/libs/APP-mc26.2.jar

JAR arguments are optional and never auto-select old/frozen build artifacts. This
check reads files only; it does not build, launch Minecraft, or rewrite reports.
Historical worklogs and third-party copyright/attribution notices are excluded.
Model spelling is compared case-insensitively; suffixes remain part of the name.
"""
from __future__ import annotations

import argparse
import json
import re
import sys
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
EXPECTED = (
    "GPT-6.1-terra",
    "GPT-6.1-sol",
    "GPT-6.2-sol",
    "GPT-6.2-astra",
    "GPT-6.3-astra",
    "DeepSeek-V4.1-Flash-1017",
    "DeepSeek-V4.1-Flash-1214",
)
EXPECTED_KEYS = {name.casefold() for name in EXPECTED}
MODEL = re.compile(
    r"(?<![\w-])(?:GPT-\d+(?:\.\d+)+(?:-[A-Za-z0-9]+)*|DeepSeek-V\d+(?:\.\d+)+(?:-[A-Za-z0-9]+)*)",
    re.IGNORECASE,
)
CREDIT_LINE = re.compile(r"^\s*(?:-\s*)?(?:\*\*)?AI\s*(?:署名|协作)(?:\*\*)?\s*[：:]\s*(.*)$")
HEADING = re.compile(r"^(#{1,6})\s+(.+?)\s*#*\s*$")
SOURCE_METADATA = {
    "1.21.1": "src/main/resources/fabric.mod.json",
    "26.2": "mc26.2/src/main/resources/fabric.mod.json",
}
CURRENT_DOCUMENTS = ("README.md", "mc26.2/README.md", "output/modrinth/body.md")
CURRENT_NOTICES = ("THIRD_PARTY_NOTICES.md", "mc26.2/THIRD_PARTY_NOTICES.md")


class Audit:
    def __init__(self) -> None:
        self.checks: list[dict[str, object]] = []

    def check(self, location: str, requirement: str, passed: bool, detail: str = "") -> None:
        item: dict[str, object] = {
            "location": location, "requirement": requirement, "passed": bool(passed)
        }
        if detail:
            item["detail"] = detail
        self.checks.append(item)

    def names(self, location: str, values: object) -> list[str] | None:
        if not isinstance(values, list) or not all(isinstance(value, str) for value in values):
            self.check(location, "list of model-name strings", False, repr(values))
            return None
        # Exact whole entries exclude descriptions, provider/channel prefixes,
        # whitespace, links, Fabric person objects and role annotations.
        keys = [value.casefold() for value in values]
        pure = all(key in EXPECTED_KEYS for key in keys)
        self.check(location, "model names only (case-insensitive)", pure, repr(values) if not pure else "")
        unique = len(keys) == len(set(keys))
        self.check(location, "no duplicate models", unique)
        matches = set(keys) == EXPECTED_KEYS
        if not matches:
            missing = sorted(EXPECTED_KEYS - set(keys))
            extra = sorted(set(keys) - EXPECTED_KEYS)
            detail = f"missing={missing}; unexpected={extra}"
        else:
            detail = ""
        self.check(location, "complete current model set", matches, detail)
        return keys if pure and unique and matches else None

    def metadata(self, location: str, data: bytes) -> list[str] | None:
        try:
            metadata = json.loads(data.decode("utf-8-sig"))
        except (UnicodeError, ValueError) as exc:
            self.check(location, "valid UTF-8 JSON", False, str(exc))
            return None
        if not isinstance(metadata, dict):
            self.check(location, "metadata object", False)
            return None
        self.check(location, "project metadata identity", metadata.get("id") == "skyboxblock")
        self.check(location, "project author retained", metadata.get("authors") == ["Bing6512"])
        return self.names(location + ":contributors", metadata.get("contributors"))

    def authors(self, location: str, text: str) -> list[str] | None:
        lines = text.splitlines()
        sections = []
        for index, line in enumerate(lines):
            heading = HEADING.match(line)
            if heading and heading[2].casefold() == "ai-assisted contributors":
                sections.append((index, len(heading[1])))
        if len(sections) != 1:
            self.check(location, "one current AI-assisted contributors section", False,
                       f"found {len(sections)}")
            return None
        start, level = sections[0]
        end = len(lines)
        for index in range(start + 1, len(lines)):
            heading = HEADING.match(lines[index])
            if heading and len(heading[1]) <= level:
                end = index
                break
        names = []
        for index in range(start + 1, end):
            line = lines[index].strip()
            if not line:
                continue
            match = re.fullmatch(r"[-*+]\s+(?:\*\*([^*]+)\*\*|`([^`]+)`|([^`*]+))", line)
            if match:
                names.append(next(value for value in match.groups() if value is not None))
            elif not names and not MODEL.search(line) and not re.match(r"[-*+]\s+", line):
                # Generic applicability/licensing prose before the first name
                # is not an individual contributor entry.
                continue
            else:
                self.check(f"{location}:{index + 1}", "name-only contributor bullet", False, line)
        outside = "\n".join(lines[:start] + lines[end:])
        stale = MODEL.findall(outside)
        self.check(location, "no model credits outside current list", not stale, repr(stale) if stale else "")
        return self.names(location + ":AI-assisted contributors", names)

    def document(self, location: str, text: str) -> list[str] | None:
        matches = [(index, CREDIT_LINE.match(line)) for index, line in enumerate(text.splitlines(), 1)
                   if CREDIT_LINE.match(line)]
        if len(matches) != 1:
            self.check(location, "one current AI credit line", False, f"found {len(matches)}")
            return None
        index, match = matches[0]
        assert match is not None
        content = match[1]
        # The first Chinese full stop separates the name list from its AUTHORS
        # reference. Decimal dots inside model versions are never separators.
        listing = content.split("。", 1)[0]
        names = MODEL.findall(listing)
        residue = MODEL.sub("", listing)
        residue = re.sub(r"[\s*`、,，;；]", "", residue)
        self.check(f"{location}:{index}", "credit list has names and separators only", not residue,
                   f"unexpected text: {residue!r}" if residue else "")
        remainder = content.partition("。")[2]
        self.check(f"{location}:{index}", "no additional models after credit list", not MODEL.search(remainder))
        outside = "\n".join(line for number, line in enumerate(text.splitlines(), 1) if number != index)
        # README release-history links identify frozen reviews, not current
        # contributor lists. Only remove links into documentation trees.
        outside = re.sub(r"\[[^\]\n]+\]\(<?(?:\.\./)?docs/[^)]+\)", "", outside)
        stale = MODEL.findall(outside)
        self.check(location, "no model credits outside current list", not stale, repr(stale) if stale else "")
        return self.names(f"{location}:{index}", names)

    def notice(self, location: str, text: str) -> None:
        stale = MODEL.findall(text)
        self.check(location, "AI credits use shared AUTHORS instead of old model/role prose",
                   not stale, repr(stale) if stale else "")
        self.check(location, "shared AUTHORS attribution reference retained",
                   re.search(r"\[[^\]\n]+\]\(<?(?:\.\./)?AUTHORS\.md>?\)", text, re.IGNORECASE) is not None)

    def same(self, location: str, left: list[str] | None, right: list[str] | None) -> None:
        # Ordering is presentational; the contributors themselves must match.
        self.check(location, "same model set", left is not None and right is not None and set(left) == set(right))


def read_file(audit: Audit, root: Path, relative: str) -> bytes | None:
    try:
        return (root / relative).read_bytes()
    except OSError as exc:
        audit.check(relative, "readable current file", False, str(exc))
        return None


def decode(audit: Audit, location: str, data: bytes) -> str | None:
    try:
        return data.decode("utf-8-sig")
    except UnicodeError as exc:
        audit.check(location, "UTF-8 text", False, str(exc))
        return None


def check_jar(audit: Audit, path: Path, line: str, source_names: list[str] | None,
              authors_names: list[str] | None) -> list[str] | None:
    label = f"{line} JAR {path}"
    try:
        with zipfile.ZipFile(path) as archive:
            members = archive.namelist()
            for required in ("fabric.mod.json", "AUTHORS.md"):
                count = members.count(required)
                audit.check(label + "!/" + required, "exactly one packaged entry", count == 1,
                            f"found {count}" if count != 1 else "")
            jar_names = None
            if members.count("fabric.mod.json") == 1:
                jar_names = audit.metadata(label + "!/fabric.mod.json", archive.read("fabric.mod.json"))
                audit.same(label + ":metadata versus source", jar_names, source_names)
            if members.count("AUTHORS.md") == 1:
                text = decode(audit, label + "!/AUTHORS.md", archive.read("AUTHORS.md"))
                if text is not None:
                    packaged_authors = audit.authors(label + "!/AUTHORS.md", text)
                    audit.same(label + ":AUTHORS versus workspace", packaged_authors, authors_names)
                    audit.same(label + ":AUTHORS versus metadata", packaged_authors, jar_names)
            # These current documents are not normally bundled. If included,
            # inspect their lists too, without touching nested dependency JARs,
            # third-party license trees or frozen historical documentation.
            for member in CURRENT_DOCUMENTS:
                if member in members:
                    audit.check(label + "!/" + member, "exactly one packaged entry", members.count(member) == 1)
                    text = decode(audit, label + "!/" + member, archive.read(member))
                    if text is not None:
                        names = audit.document(label + "!/" + member, text)
                        audit.same(label + "!/" + member + ":versus metadata", names, jar_names)
            for member in CURRENT_NOTICES:
                if member in members:
                    audit.check(label + "!/" + member, "exactly one packaged entry", members.count(member) == 1)
                    text = decode(audit, label + "!/" + member, archive.read(member))
                    if text is not None:
                        audit.notice(label + "!/" + member, text)
            return jar_names
    except (OSError, zipfile.BadZipFile, RuntimeError, ValueError, NotImplementedError) as exc:
        audit.check(label, "readable valid JAR", False, str(exc))
        return None


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--root", type=Path, default=ROOT, help="repository root (default: script parent)")
    parser.add_argument("--jar-1211", type=Path, help="optional Minecraft 1.21.1 JAR")
    parser.add_argument("--jar-262", type=Path, help="optional Minecraft 26.2 JAR")
    parser.add_argument("--json", action="store_true", help="emit a JSON report to stdout instead of a text summary")
    args = parser.parse_args(argv)
    audit = Audit()
    root = args.root.resolve()
    sources = {}
    for line, relative in SOURCE_METADATA.items():
        data = read_file(audit, root, relative)
        sources[line] = audit.metadata(relative, data) if data is not None else None
    audit.same("1.21.1 versus 26.2 source metadata", sources["1.21.1"], sources["26.2"])
    data = read_file(audit, root, "AUTHORS.md")
    authors_names = None
    if data is not None:
        text = decode(audit, "AUTHORS.md", data)
        if text is not None:
            authors_names = audit.authors("AUTHORS.md", text)
            audit.same("AUTHORS versus source metadata", authors_names, sources["1.21.1"])
    for relative in CURRENT_DOCUMENTS:
        data = read_file(audit, root, relative)
        if data is not None:
            text = decode(audit, relative, data)
            if text is not None:
                names = audit.document(relative, text)
                audit.same(relative + ":versus AUTHORS", names, authors_names)
    for relative in CURRENT_NOTICES:
        data = read_file(audit, root, relative)
        if data is not None:
            text = decode(audit, relative, data)
            if text is not None:
                audit.notice(relative, text)
    jars = {}
    for line, path in (("1.21.1", args.jar_1211), ("26.2", args.jar_262)):
        if path is not None:
            jars[line] = check_jar(audit, path, line, sources[line], authors_names)
    if len(jars) == 2:
        audit.same("1.21.1 versus 26.2 JAR metadata", jars["1.21.1"], jars["26.2"])
    failures = [item for item in audit.checks if not item["passed"]]
    report = {
        "passed": not failures,
        "expectedModels": list(EXPECTED),
        "caseInsensitive": True,
        "jarLinesChecked": list(jars),
        "checks": len(audit.checks),
        "failedChecks": len(failures),
        "checksDetail": audit.checks,
    }
    if args.json:
        print(json.dumps(report, ensure_ascii=False, indent=2))
    else:
        print(f"{'FAIL' if failures else 'PASS'}: {len(audit.checks)} checks, {len(failures)} failures")
        print("Models (case-insensitive): " + ", ".join(EXPECTED))
        print("JARs: " + (", ".join(jars) if jars else "not requested; workspace-only check"))
        for item in failures:
            print(f"FAIL {item['location']}: {item['requirement']}" +
                  (f" ({item['detail']})" if "detail" in item else ""))
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
