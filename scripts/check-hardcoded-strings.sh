#!/usr/bin/env bash
# Flags user-visible string literals left under app/src/main/java/.../ui/ and in the shared UI (ui/*/src/*Main).
# Exits 0 when nothing remains. Exits 1 and prints file:line hits otherwise.
#
# Skips @Preview bodies (including multi-line signatures and private *preview* helpers/vals),
# demo/sample fixture files (*Previews.kt, *Samples.kt, ui/tips/Tip*, ui/memories/copy/),
# Compose animation debug labels (animate*AsState / updateTransition / AnimatedContent),
# Log calls, throw/require/check/error messages, and lines marked i18n-allow.
set -euo pipefail

root="$(cd "$(dirname "$0")/.." && pwd)"
exec python3 - "$root" <<'PY'
import re
import sys
from pathlib import Path

root = Path(sys.argv[1])
ui = root / "app/src/main/java/com/gpo/yoin/ui"
skip_dirs = {ui / "memories/copy", ui / "tips"}

string_re = re.compile(r'"(?:\\.|[^"\\])*"')
cjk_re = re.compile(r"[\u3400-\u9fff]")
preview_ann = re.compile(r"@Preview\b")
decl_re = re.compile(r"\b(?:fun|val)\s+([A-Za-z0-9_]+)")
log_re = re.compile(r"\bLog\.[vdiwewtf]\s*\(")
internal_re = re.compile(
    r"\b(require|requireNotNull|check|checkNotNull|error|throw|TODO|println)\s*\("
)
anim_ctx_re = re.compile(
    r"\b(animate\w+AsState|AnimatedContent|AnimatedVisibility|Crossfade|updateTransition|rememberInfiniteTransition)\b"
)
ui_hint = re.compile(
    r"("
    r"\bText\s*\(|\bBasicText\s*\(|\bAnnotatedString\s*\("
    r"|contentDescription\s*="
    r"|\btext\s*=|\blabel\s*=|\btitle\s*=|\bplaceholder\s*="
    r"|\bsupportingText\s*=|\bheadline\s*=|\bmessage\s*="
    r"|\bconfirmText\s*=|\bdismissText\s*=|\bactionLabel\s*="
    r"|\bhints\s*=|\bdescription\s*="
    r")"
)
domain_url_re = re.compile(r"^[a-z0-9.-]+\.[a-z]{2,}(/\S*)?(\s*↗)?$")
camel_tag_re = re.compile(r"^[a-z][A-Za-z0-9_$]*$")
key_prefix_re = re.compile(r"^(?:AIza|sk-|pk-|ghp_)[…\.]+$")

def strip_comment_keep_strings(line: str) -> str:
    out = []
    i = 0
    in_str = False
    esc = False
    while i < len(line):
        c = line[i]
        if in_str:
            out.append(c)
            if esc:
                esc = False
            elif c == "\\":
                esc = True
            elif c == '"':
                in_str = False
            i += 1
            continue
        if c == '"':
            in_str = True
            out.append(c)
            i += 1
            continue
        if c == "/" and i + 1 < len(line) and line[i + 1] == "/":
            break
        out.append(c)
        i += 1
    return "".join(out)

def has_english_word_outside_templates(body: str) -> bool:
    without_esc = re.sub(r"\\[ntr\"'\\]", " ", body)
    without_tpl = re.sub(r"\$\{[^}]*\}|\$[A-Za-z_][A-Za-z0-9_]*", " ", without_esc)
    without_fmt = re.sub(r"%[0-9$]*[.0-9]*[sdif]", " ", without_tpl)
    return any(ch.isalpha() for ch in without_fmt)

hits = []
shared_ui = [p for d in sorted(root.glob("ui/*/src/*Main")) for p in sorted(d.rglob("*.kt"))]
for path in sorted(ui.rglob("*.kt")) + shared_ui:
    if any(sd in path.parents or path.parent == sd for sd in skip_dirs):
        continue
    if path.name.endswith(("Previews.kt", "Samples.kt")) or path.name == "MemoryNarrationSource.kt":
        continue
    text = path.read_text(encoding="utf-8")
    lines = text.splitlines()
    in_block = False
    preview_depth = None
    depth = 0
    pending_preview = False
    awaiting_preview_open = False
    for n, raw in enumerate(lines, 1):
        code = raw
        if in_block:
            if "*/" in code:
                code = code.split("*/", 1)[1]
                in_block = False
            else:
                continue
        while "/*" in code:
            pre, _, rest = code.partition("/*")
            if "*/" in rest:
                code = pre + rest.split("*/", 1)[1]
            else:
                code = pre
                in_block = True
                break
        stripped = strip_comment_keep_strings(code)
        if preview_ann.search(stripped):
            pending_preview = True
        dm = decl_re.search(stripped)
        if dm and (pending_preview or "preview" in dm.group(1).lower()):
            pending_preview = False
            awaiting_preview_open = True
        opens = stripped.count("{") + stripped.count("(")
        closes = stripped.count("}") + stripped.count(")")
        if awaiting_preview_open and opens > 0:
            preview_depth = depth
            awaiting_preview_open = False
        in_preview = preview_depth is not None or awaiting_preview_open
        depth += opens - closes
        if preview_depth is not None and depth <= preview_depth and not awaiting_preview_open:
            preview_depth = None
        if in_preview or "i18n-allow" in raw:
            continue
        if log_re.search(stripped) or internal_re.search(stripped):
            continue
        if ".getString(" in stripped:
            continue
        if not ui_hint.search(stripped) and not cjk_re.search(stripped):
            continue
        window_ctx = "\n".join(lines[max(0, n - 6):min(len(lines), n + 1)])
        for m in string_re.finditer(stripped):
            lit = m.group(0)
            body = lit[1:-1]
            if not body or body.strip() in {"·", "—", "•", "-", "–", "…", "/"}:
                continue
            if body.startswith(("@", "http")) or domain_url_re.match(body) or key_prefix_re.match(body):
                continue
            if re.search(r"\blabel\s*=\s*" + re.escape(lit), stripped) and (
                anim_ctx_re.search(window_ctx) or camel_tag_re.match(body)
            ):
                continue
            has_cjk = cjk_re.search(body) is not None
            has_prose_letter = has_english_word_outside_templates(body)
            if not has_prose_letter and not has_cjk:
                continue
            if ui_hint.search(stripped) or has_cjk:
                rel = path.relative_to(root)
                hits.append(f"{rel}:{n}: {lit}")

if hits:
    print(f"{len(hits)} hardcoded UI string(s):")
    print("\n".join(hits))
    sys.exit(1)
print("0 hardcoded UI strings")
PY
