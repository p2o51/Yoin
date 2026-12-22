#!/usr/bin/env python3
"""Unified cross-platform Simplified Chinese copy guardrail for Yoin.

Zero external dependencies (Python 3 standard library only).
Reads shared rules from `docs/i18n/zh-copy-rules.json` and the incremental
legacy baseline whitelist from `docs/i18n/zh-copy-baseline.json`.
"""

from __future__ import annotations

import argparse
import json
import re
import sys
import xml.etree.ElementTree as ET
from dataclasses import dataclass
from pathlib import Path
from typing import Any

CJK_RE = re.compile(r"[\u3400-\u9fff]")

DART_MEMBER_RE = re.compile(
    r"^\s*(?:static\s+)?(?:const\s+|final\s+)?"
    r"(?:(?:String|List<[^>]+>|Map<[^>]+>)\s+(?:get\s+)?|get\s+)"
    r"([A-Za-z_][A-Za-z0-9_]*)\b"
)
DART_CONST_ASSIGN_RE = re.compile(
    r"^\s*(?:static\s+)?(?:const|final)\s+([A-Za-z_][A-Za-z0-9_]*)\s*="
)
DART_SWITCH_ARM_RE = re.compile(r"^\s*([A-Za-z_][A-Za-z0-9_.]*)\s*=>")
DART_STRING_TOKEN_RE = re.compile(
    r"""(?P<raw>r?)(?P<quote>'''|\"\"\"|'|\")(?P<body>.*?)(?<!\\)(?P=quote)""",
    re.DOTALL,
)


@dataclass(frozen=True)
class CopyEntry:
    platform: str
    file: str
    key: str
    value: str


@dataclass(frozen=True)
class CompiledRule:
    rule_id: str
    category: str
    scopes: frozenset[str]
    pattern: re.Pattern[str]
    exclude_patterns: tuple[re.Pattern[str], ...]
    message: str
    suggestion: str


@dataclass(frozen=True)
class Finding:
    platform: str
    file: str
    key: str
    rule_id: str
    value: str
    message: str
    suggestion: str

    def identity(self) -> tuple[str, str, str, str]:
        return (self.platform, self.file, self.key, self.rule_id)


def compile_rules(raw_rules: list[dict[str, Any]], scope: str) -> list[CompiledRule]:
    compiled: list[CompiledRule] = []
    for item in raw_rules:
        scopes = frozenset(item.get("scopes", ["client"]))
        if scope not in scopes:
            continue
        flags = 0
        for flag_name in item.get("flags", []):
            flags |= getattr(re, flag_name)
        exclude_patterns = tuple(
            re.compile(pat, flags) for pat in item.get("excludePatterns", [])
        )
        compiled.append(
            CompiledRule(
                rule_id=item["id"],
                category=item.get("category", ""),
                scopes=scopes,
                pattern=re.compile(item["pattern"], flags),
                exclude_patterns=exclude_patterns,
                message=item["message"],
                suggestion=item["suggestion"],
            )
        )
    return compiled


def resolve_target_files(root: Path, target: dict[str, Any]) -> tuple[list[Path], list[str]]:
    errors: list[str] = []
    matched: dict[Path, None] = {}
    platform = target["platform"]

    for rel_str in target.get("files", []):
        path = root / rel_str
        if not path.is_file():
            errors.append(
                f"[{platform}] 缺失必需的目标词库文件：{rel_str}"
            )
        else:
            matched[path] = None

    for pattern in target.get("globs", []):
        hits = sorted(p for p in root.glob(pattern) if p.is_file())
        min_files = int(target.get("minFiles", 1))
        if len(hits) < min_files:
            errors.append(
                f"[{platform}] 目标匹配模式 '{pattern}' 仅找到 {len(hits)} 个文件（要求至少 {min_files} 个）"
            )
        for hit in hits:
            matched[hit] = None

    files = sorted(matched.keys(), key=lambda p: p.relative_to(root).as_posix())
    return files, errors


def extract_android_xml(path: Path, rel_path: str, platform: str) -> list[CopyEntry]:
    tree = ET.parse(path)
    entries: list[CopyEntry] = []
    for elem in tree.getroot():
        if elem.attrib.get("translatable") == "false":
            continue
        name = elem.attrib.get("name", "").strip()
        if elem.tag == "string":
            value = "".join(elem.itertext())
            entries.append(CopyEntry(platform, rel_path, name, value))
        elif elem.tag == "plurals":
            for item in elem.findall("item"):
                quantity = item.attrib.get("quantity", "other")
                value = "".join(item.itertext())
                entries.append(CopyEntry(platform, rel_path, f"{name}[{quantity}]", value))
        elif elem.tag == "string-array":
            for idx, item in enumerate(elem.findall("item")):
                value = "".join(item.itertext())
                entries.append(CopyEntry(platform, rel_path, f"{name}[{idx}]", value))
    return entries


def extract_xcstrings(path: Path, rel_path: str, platform: str) -> list[CopyEntry]:
    data = json.loads(path.read_text(encoding="utf-8"))
    entries: list[CopyEntry] = []
    for key, entry in data.get("strings", {}).items():
        localizations = entry.get("localizations", {})
        zh = localizations.get("zh-Hans")
        if not zh:
            continue
        string_unit = zh.get("stringUnit")
        if isinstance(string_unit, dict) and isinstance(string_unit.get("value"), str):
            entries.append(CopyEntry(platform, rel_path, key, string_unit["value"]))
        variations = zh.get("variations")
        if isinstance(variations, dict):
            for var_type, var_map in variations.items():
                if not isinstance(var_map, dict):
                    continue
                for var_key, var_entry in var_map.items():
                    if not isinstance(var_entry, dict):
                        continue
                    su = var_entry.get("stringUnit")
                    if isinstance(su, dict) and isinstance(su.get("value"), str):
                        entries.append(
                            CopyEntry(
                                platform,
                                rel_path,
                                f"{key}[{var_type}:{var_key}]",
                                su["value"],
                            )
                        )
    return entries


def strip_dart_comments(text: str) -> str:
    """Strip // and /* */ comments while preserving string literals and newlines."""
    out: list[str] = []
    i = 0
    n = len(text)
    state = "code"  # code | sq | dq | tsq | tdq | rsq | rdq | rtsq | rtdq

    while i < n:
        ch = text[i]
        nxt = text[i + 1] if i + 1 < n else ""
        tri = text[i : i + 3]

        if state == "code":
            if ch == "/" and nxt == "/":
                while i < n and text[i] != "\n":
                    i += 1
                continue
            if ch == "/" and nxt == "*":
                i += 2
                while i + 1 < n and not (text[i] == "*" and text[i + 1] == "/"):
                    if text[i] == "\n":
                        out.append("\n")
                    i += 1
                i += 2
                continue
            if ch == "r" and i + 1 < n and text[i + 1] in ("'", '"'):
                q3 = text[i + 1 : i + 4]
                if q3 == "'''":
                    state = "rtsq"
                    out.append("r'''")
                    i += 4
                    continue
                if q3 == '"""':
                    state = "rtdq"
                    out.append('r"""')
                    i += 4
                    continue
                state = "rsq" if text[i + 1] == "'" else "rdq"
                out.append(text[i : i + 2])
                i += 2
                continue
            if tri == "'''":
                state = "tsq"
                out.append(tri)
                i += 3
                continue
            if tri == '"""':
                state = "tdq"
                out.append(tri)
                i += 3
                continue
            if ch == "'":
                state = "sq"
                out.append(ch)
                i += 1
                continue
            if ch == '"':
                state = "dq"
                out.append(ch)
                i += 1
                continue
            out.append(ch)
            i += 1
            continue

        if state in ("rsq", "rdq"):
            quote = "'" if state == "rsq" else '"'
            out.append(ch)
            if ch == quote:
                state = "code"
            i += 1
            continue

        if state in ("rtsq", "rtdq"):
            quote3 = "'''" if state == "rtsq" else '"""'
            if tri == quote3:
                out.append(tri)
                i += 3
                state = "code"
                continue
            out.append(ch)
            i += 1
            continue

        if state in ("sq", "dq"):
            quote = "'" if state == "sq" else '"'
            out.append(ch)
            if ch == "\\" and i + 1 < n:
                out.append(text[i + 1])
                i += 2
                continue
            if ch == quote:
                state = "code"
            i += 1
            continue

        if state in ("tsq", "tdq"):
            quote3 = "'''" if state == "tsq" else '"""'
            if ch == "\\" and i + 1 < n:
                out.append(ch)
                out.append(text[i + 1])
                i += 2
                continue
            if tri == quote3:
                out.append(tri)
                i += 3
                state = "code"
                continue
            out.append(ch)
            i += 1
            continue

    return "".join(out)


def _extract_dart_literals_on_line(line: str) -> list[str]:
    """Extract string literals on a single comment-stripped Dart line."""
    literals: list[str] = []
    i = 0
    n = len(line)
    while i < n:
        ch = line[i]
        is_raw = False
        if ch == "r" and i + 1 < n and line[i + 1] in ("'", '"'):
            is_raw = True
            i += 1
            ch = line[i]
        if ch in ("'", '"'):
            quote = ch
            i += 1
            buf: list[str] = []
            while i < n:
                c = line[i]
                if not is_raw and c == "\\" and i + 1 < n:
                    nxt = line[i + 1]
                    if nxt == "n":
                        buf.append("\n")
                    elif nxt == "t":
                        buf.append("\t")
                    else:
                        buf.append(nxt)
                    i += 2
                    continue
                if c == quote:
                    i += 1
                    break
                buf.append(c)
                i += 1
            literals.append("".join(buf))
            continue
        i += 1
    return literals


def extract_dart_strings(path: Path, rel_path: str, platform: str) -> list[CopyEntry]:
    code = strip_dart_comments(path.read_text(encoding="utf-8"))
    lines = code.splitlines()

    current_member = ""
    in_switch = False
    switch_brace_depth = 0
    brace_depth = 0
    current_switch_arm = ""

    raw_items: list[tuple[str, str]] = []
    for line in lines:
        member_match = DART_MEMBER_RE.match(line) or DART_CONST_ASSIGN_RE.match(line)
        if member_match:
            current_member = member_match.group(1)
            current_switch_arm = ""
            if "switch" in line:
                in_switch = True
                switch_brace_depth = brace_depth

        if not in_switch and re.search(r"\bswitch\s*\(", line):
            in_switch = True
            switch_brace_depth = brace_depth

        if in_switch:
            arm_match = DART_SWITCH_ARM_RE.match(line)
            if arm_match and arm_match.group(1) not in ("return", "const", "final"):
                current_switch_arm = arm_match.group(1)

        for literal in _extract_dart_literals_on_line(line):
            if CJK_RE.search(literal):
                if current_member and current_switch_arm:
                    base_key = f"{current_member}.{current_switch_arm}"
                elif current_member:
                    base_key = current_member
                else:
                    base_key = "<top_level>"
                raw_items.append((base_key, literal))

        brace_depth += line.count("{") - line.count("}")
        if in_switch and brace_depth <= switch_brace_depth and "}" in line:
            in_switch = False
            current_switch_arm = ""

    # Disambiguate repeated keys deterministically without line numbers.
    counts: dict[str, int] = {}
    entries: list[CopyEntry] = []
    for base_key, value in raw_items:
        counts[base_key] = counts.get(base_key, 0) + 1
        key = base_key if counts[base_key] == 1 else f"{base_key}#{counts[base_key]}"
        entries.append(CopyEntry(platform, rel_path, key, value))
    return entries


def extract_entries_for_file(
    path: Path, rel_path: str, platform: str, fmt: str
) -> list[CopyEntry]:
    if fmt == "android_xml":
        return extract_android_xml(path, rel_path, platform)
    if fmt == "xcstrings":
        return extract_xcstrings(path, rel_path, platform)
    if fmt == "dart_strings":
        return extract_dart_strings(path, rel_path, platform)
    raise ValueError(f"Unsupported target format: {fmt}")


def scan_repository(
    root: Path,
    rules_config: dict[str, Any],
    scope: str = "client",
) -> tuple[list[Finding], list[str], dict[str, int]]:
    compiled_rules = compile_rules(rules_config.get("rules", []), scope=scope)
    exceptions = {
        (e["platform"], e["file"], e["key"], e["ruleId"])
        for e in rules_config.get("exceptions", [])
    }

    target_errors: list[str] = []
    findings: list[Finding] = []
    scanned_counts: dict[str, int] = {}

    for target in rules_config.get("targets", []):
        if target.get("scope", "client") != scope:
            continue
        platform = target["platform"]
        fmt = target["format"]
        files, errs = resolve_target_files(root, target)
        target_errors.extend(errs)
        count = 0
        for file_path in files:
            rel_path = file_path.relative_to(root).as_posix()
            entries = extract_entries_for_file(file_path, rel_path, platform, fmt)
            count += len(entries)
            for entry in entries:
                for rule in compiled_rules:
                    if not rule.pattern.search(entry.value):
                        continue
                    if any(ex.search(entry.value) for ex in rule.exclude_patterns):
                        continue
                    ident = (entry.platform, entry.file, entry.key, rule.rule_id)
                    if ident in exceptions:
                        continue
                    findings.append(
                        Finding(
                            platform=entry.platform,
                            file=entry.file,
                            key=entry.key,
                            rule_id=rule.rule_id,
                            value=entry.value,
                            message=rule.message,
                            suggestion=rule.suggestion,
                        )
                    )
        scanned_counts[platform] = scanned_counts.get(platform, 0) + count

    findings.sort(key=lambda f: f.identity())
    return findings, target_errors, scanned_counts


def load_baseline(baseline_path: Path) -> list[dict[str, Any]]:
    data = json.loads(baseline_path.read_text(encoding="utf-8"))
    return list(data.get("entries", []))


def write_baseline(
    baseline_path: Path, rules_version: str, findings: list[Finding]
) -> None:
    payload = {
        "schemaVersion": 1,
        "rulesVersion": rules_version,
        "description": (
            "Incremental legacy baseline for Simplified Chinese copy guardrail. "
            "Entries here represent pre-existing violations locked on main; "
            "do NOT add new violations here — remove entries as legacy strings are fixed."
        ),
        "entries": [
            {
                "platform": f.platform,
                "file": f.file,
                "key": f.key,
                "ruleId": f.rule_id,
                "sample": f.value,
            }
            for f in sorted(findings, key=lambda x: x.identity())
        ],
    }
    baseline_path.write_text(
        json.dumps(payload, ensure_ascii=False, indent=2) + "\n",
        encoding="utf-8",
    )


def main(argv: list[str] | None = None) -> int:
    default_root = Path(__file__).resolve().parent.parent
    parser = argparse.ArgumentParser(
        description="Check Simplified Chinese copy across Android, Desktop, Wear OS, iOS, and HarmonyOS."
    )
    parser.add_argument(
        "--root",
        type=Path,
        default=default_root,
        help="Repository root directory (defaults to repo root).",
    )
    parser.add_argument(
        "--rules",
        type=Path,
        default=None,
        help="Path to zh-copy-rules.json (defaults to <root>/docs/i18n/zh-copy-rules.json).",
    )
    parser.add_argument(
        "--baseline",
        type=Path,
        default=None,
        help="Path to zh-copy-baseline.json (defaults to <root>/docs/i18n/zh-copy-baseline.json).",
    )
    parser.add_argument(
        "--scope",
        default="client",
        help="Rule scope to run (default: client).",
    )
    parser.add_argument(
        "--update-baseline",
        action="store_true",
        help="Rewrite the baseline file with all currently detected violations.",
    )
    parser.add_argument(
        "--prune-baseline",
        action="store_true",
        help="Remove stale entries from the baseline file (entries that are now fixed).",
    )
    parser.add_argument(
        "--allow-stale-baseline",
        action="store_true",
        help="Warn instead of failing when stale baseline entries are detected.",
    )
    args = parser.parse_args(argv)

    root = args.root.resolve()
    rules_path = (args.rules or (root / "docs/i18n/zh-copy-rules.json")).resolve()
    baseline_path = (args.baseline or (root / "docs/i18n/zh-copy-baseline.json")).resolve()

    if not rules_path.is_file():
        print(f"ERROR: 规则配置文件不存在：{rules_path}", file=sys.stderr)
        return 1

    rules_config = json.loads(rules_path.read_text(encoding="utf-8"))
    rules_version = str(rules_config.get("version", "1.0.0"))

    findings, target_errors, scanned_counts = scan_repository(
        root=root, rules_config=rules_config, scope=args.scope
    )

    if target_errors:
        print("跨端文案校验失败 — 目标词库文件缺失：", file=sys.stderr)
        for err in target_errors:
            print(f"  - {err}", file=sys.stderr)
        return 1

    if args.update_baseline:
        write_baseline(baseline_path, rules_version, findings)
        print(
            f"已更新存量白名单 {baseline_path.relative_to(root)}，共记录 {len(findings)} 条历史违规。"
        )
        return 0

    if not baseline_path.is_file():
        print(f"ERROR: 存量白名单文件不存在：{baseline_path}", file=sys.stderr)
        return 1

    baseline_entries = load_baseline(baseline_path)
    baseline_map = {
        (e["platform"], e["file"], e["key"], e["ruleId"]): e for e in baseline_entries
    }
    finding_map = {f.identity(): f for f in findings}

    new_violations = [f for f in findings if f.identity() not in baseline_map]
    stale_entries = [
        e for ident, e in baseline_map.items() if ident not in finding_map
    ]
    stale_entries.sort(key=lambda e: (e["platform"], e["file"], e["key"], e["ruleId"]))

    if args.prune_baseline:
        active_findings = [f for f in findings if f.identity() in baseline_map]
        write_baseline(baseline_path, rules_version, active_findings)
        print(
            f"已清理 {len(stale_entries)} 条过期白名单记录，当前剩余 {len(active_findings)} 条。"
        )
        return 0 if not new_violations else 1

    total_entries = sum(scanned_counts.values())
    platform_summary = ", ".join(
        f"{plat}={cnt}" for plat, cnt in sorted(scanned_counts.items())
    )

    if new_violations:
        print(
            f"跨端中文文案校验失败：发现 {len(new_violations)} 处未登记违规（共扫描 {total_entries} 条：{platform_summary}）：",
            file=sys.stderr,
        )
        for f in new_violations:
            print(
                f"  - [{f.platform}] {f.file} :: {f.key} ({f.rule_id})\n"
                f"    当前文案：{f.value}\n"
                f"    问题说明：{f.message}\n"
                f"    修改建议：{f.suggestion}",
                file=sys.stderr,
            )

    if stale_entries:
        header = (
            f"发现 {len(stale_entries)} 条已修复但尚未从白名单移除的历史记录"
            "（请运行 `python3 scripts/check-zh-copy.py --prune-baseline` 清理，防止已修复文案回流）："
        )
        print(header, file=sys.stderr)
        for e in stale_entries:
            print(
                f"  - [{e['platform']}] {e['file']} :: {e['key']} ({e['ruleId']})",
                file=sys.stderr,
            )

    if new_violations or (stale_entries and not args.allow_stale_baseline):
        return 1

    print(
        f"跨端中文文案校验通过：共扫描 {total_entries} 条（{platform_summary}），"
        f"0 处新增违规，存量白名单 {len(baseline_entries)} 条。"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
