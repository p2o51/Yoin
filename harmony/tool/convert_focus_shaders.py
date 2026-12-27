#!/usr/bin/env python3
"""Writes shaders/focus_{pool,base,cover,line}.frag from Android's Focus shaders, and the uniform tables.

Android's AGSL (FocusInkShaders.kt) is the source; the .frag files are never edited by hand. Run from harmony/:

    git show origin/main:app/src/main/java/com/gpo/yoin/ui/nowplaying/focusink/FocusInkShaders.kt > /tmp/shaders.kt
    python3 tool/convert_focus_shaders.py /tmp/shaders.kt            # writes
    python3 tool/convert_focus_shaders.py /tmp/shaders.kt --check    # fails if the files are out of date

What changes on the way:
 - `x.eval(px)` becomes `texture(x, uv)`: Flutter samplers take 0..1, so each is divided by its image's size.
 - Flutter has no repeating tile mode: the paper's tiles are read through fract().
 - `uCoordK` (offset xy, scale z) turns FlutterFragCoord, which is in the canvas's own units, into the stage's
   device px; a pass is then the same whether it draws into an image or straight onto the canvas.
 - `uPoolSize` and `uAtlasSize` carry the image sizes the divisions need.
 - The status bar's scrim is measured from the window's top, not from the cover's.
 - On the way in and out the cover pass draws no box round the moving cover (CARD): past a side that doesn't dissolve
   there is only the card's own soft edge, not a strip of the outermost pixels as wide as the pass reaches, and past
   one that dissolves in part the solid ground runs out, until the cover is in its place.

The tables (float offset and size, sampler index) go into lib/nowplaying/focus_ink/ink_shaders.dart between its
"generated" marks: looking a uniform up by name fails in the fork's release engine.
"""

import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
TABLES = ROOT / "lib" / "nowplaying" / "focus_ink" / "ink_shaders.dart"
PASSES = {"POOL": "pool", "BASE": "base", "COVER": "cover", "LINE": "line"}
FLOATS = {"float": 1, "vec2": 2, "vec3": 3, "vec4": 4}

# What each sampler's pixel coordinates are divided by.
SIZES = {
    "uSmall": "32.",
    "uBand": "32.",
    "uSmallB": "32.",
    "uPrev": "uRes",
    "uPoolA": "uPoolSize.xy",
    "uPoolB": "uPoolSize.zw",
    "uCovA": "uCovSizeA",
    "uCovB": "uCovSizeB",
    "uCovA1": "128.",
    "uCovA2": "32.",
    "uCovB1": "128.",
    "uCovB2": "32.",
    "uAtlasR": "uAtlasSize.xy",
    "uAtlasB": "uAtlasSize.zw",
}

SCRIM_AT = "smoothstep(0., uScrim.z, L.y)"

CARD = [
    (
        "  if (outside > .5 && (sideOnly || melt < .002)) {\n",
        """  // how far past a side that doesn't dissolve, and the card's edge there: soft while the cover moves, the
  // picture's own once it is in its place
  float past = -1e3;
  if (uEdgeM.x < .001) past = max(past, -L.x);
  if (uEdgeM.y < .001) past = max(past, -L.y);
  if (uEdgeM.z < .001) past = max(past, L.x - W);
  if (uEdgeM.w < .001) past = max(past, L.y - H);
  float placed = 1. - clamp(rc / 16., 0., 1.);
  float soft = (22. * fr + 16. * melt) * (1. - placed);
  float own = 1. - smoothstep(-soft, aa + min(8. * fr, 5.), past + max(fib * fr * (1. - placed), 0.));
  // (gone within the pass's reach, however wide the edge has become toward the foot)
  ra *= 1. - smoothstep(0., 5., past) * smoothstep(0., .1, melt);
  if (outside > .5 && melt < .002) {
""",
    ),
    ("  if (outside < .5 && (eB0 > ", "  if ((outside < .5 || sideOnly) && (eB0 > "),
    ("float ta = mix(ra, 1., melt)", "float ta = mix(ra, own, melt)"),
    (
        "min(mix(1., uv.x, uEdgeM.x), mix(1., uv.y, uEdgeM.y)))), uSolid), melt);",
        "min(mix(1., uv.x, uEdgeM.x), mix(1., uv.y, uEdgeM.y)))) * ground, uSolid) * own, melt);",
    ),
    (
        "  a = mix(ra, mix(mix(a, fringe, .74), ",
        """  // (the solid ground past a side that dissolves in part: none of it until the cover is in its place)
  float over = max(max(-L.x, L.x - W), max(-L.y, L.y - H));
  float ground = 1. - smoothstep(0., 20., over) * (1. - smoothstep(.6, 1., placed));
  a = mix(ra, mix(mix(a, fringe, .74), """,
    ),
]


def fragments(src):
    """Every string constant of the Kotlin file, its `A + B + \"\"\"…\"\"\"` sums joined."""
    found = {}
    whole = re.compile(r'val (\w+)(?:: String)? = ((?:(?:\w+|"""[^"]*(?:"{1,2}[^"]+)*""")(?:\s*\+\s*)?)+)')
    for m in whole.finditer(src):
        parts = re.findall(r'"""(.*?)"""|(\w+)', m.group(2), re.S)
        if '"""' not in m.group(2):
            continue
        found[m.group(1)] = "".join(text if text or not name else found[name] for text, name in parts)
    return found


def textures(code):
    """`name.eval(arg)` to `texture(name, …)`, inside out."""
    call = re.compile(r"(\w+)\.eval\(")
    out, at = "", 0
    while m := call.search(code, at):
        out += code[at : m.start()]
        end, depth = m.end(), 1
        while depth:
            depth += {"(": 1, ")": -1}.get(code[end], 0)
            end += 1
        arg, name = textures(code[m.end() : end - 1]), m.group(1)
        if name == "uGrainTile":
            out += f"texture({name}, fract((floor({arg}) + .5) / 128.))"
        elif name == "uGranTile":
            out += f"texture({name}, fract(({arg}) / 256.))"
        else:
            out += f"texture({name}, ({arg}) / {SIZES[name]})"
        at = end
    return out + code[at:]


def replaced(code, old, new, times):
    assert code.count(old) == times, f"{old!r}: expected {times}, found {code.count(old)}"
    return code.replace(old, new)


def convert(code, name):
    if name == "cover":
        code = replaced(code, SCRIM_AT, "smoothstep(0., uScrim.z, P.y / uPx)", 2)
        for old, new in CARD:
            code = replaced(code, old, new, 1)
    code = textures(code).replace("uniform shader ", "uniform sampler2D ")
    code = code.replace("uniform vec4 uPoolScale;", "uniform vec4 uPoolScale;\nuniform vec4 uPoolSize;", 1)
    code = code.replace("uniform sampler2D uAtlasB;", "uniform sampler2D uAtlasB;\nuniform vec4 uAtlasSize;", 1)
    head, body = code.split("half4 main(float2 fc) {")
    body = re.sub(r"return half4\((.*)\);", lambda m: f"{{ fragColor = vec4({m.group(1)}); return; }}", body)
    # the uniforms come first: GLSL needs them before the functions that read them
    line = re.compile(r"^uniform [^;]+;.*\n", re.M)
    uniforms = list(dict.fromkeys(u.split(";")[0] + ";" for u in line.findall(head)))
    return (
        "#version 460 core\n"
        "// GENERATED by tool/convert_focus_shaders.py from Android's FocusInkShaders.kt. Do not edit.\n"
        "#include <flutter/runtime_effect.glsl>\n"
        "precision highp float;\n"
        "uniform vec3 uCoordK;\n" + "\n".join(uniforms) + "\nout vec4 fragColor;\n"
        + line.sub("", head)
        + "void main() {\n  vec2 fc = FlutterFragCoord().xy * uCoordK.z + uCoordK.xy;"
        + body.rstrip()
        + "\n"
    )


def table(code, name):
    """The Dart constants of one pass."""
    title = name.capitalize()
    slots, samplers, at = [], [], 0
    for kind, uniform, count in re.findall(r"^uniform (\w+) (\w+)(?:\[(\d+)\])?;", code, re.M):
        if kind == "sampler2D":
            samplers.append(uniform)
        else:
            size = FLOATS[kind] * int(count or 1)
            slots.append((uniform, at, size))
            at += size
    out = [f"/// Where shaders/focus_{name}.frag keeps its uniforms.", f"abstract final class {title}Slots {{"]
    out += [f"  static const {u} = InkSlot({o}, {n});" for u, o, n in slots]
    out += [f"  static const all = <String, InkSlot>{{"]
    out += [f"    '{u}': {u}," for u, _, _ in slots]
    out += ["  };", f"  static const floats = {at};", "}", ""]
    out += [f"/// The samplers of shaders/focus_{name}.frag, in order.", f"enum {title}Sampler {{ {', '.join(samplers)} }}", ""]
    return "\n".join(out)


def main():
    paths = [a for a in sys.argv[1:] if not a.startswith("--")]
    if len(paths) != 1:
        sys.exit(__doc__)
    source = fragments(Path(paths[0]).read_text(encoding="utf-8"))
    files, tables = {}, []
    for const, name in PASSES.items():
        code = convert(source[const], name)
        files[ROOT / "shaders" / f"focus_{name}.frag"] = code
        tables.append(table(code, name))
    dart = TABLES.read_text(encoding="utf-8")
    begin, end = "// <generated by tool/convert_focus_shaders.py>\n", "// </generated>\n"
    files[TABLES] = dart[: dart.index(begin) + len(begin)] + "\n" + "\n".join(tables) + "\n" + dart[dart.index(end) :]
    if "--check" in sys.argv:
        stale = [str(p.relative_to(ROOT)) for p, text in files.items() if not p.exists() or p.read_text(encoding="utf-8") != text]
        sys.exit("out of date: " + ", ".join(stale) if stale else 0)
    for path, text in files.items():
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding="utf-8")
        print("wrote", path.relative_to(ROOT))


if __name__ == "__main__":
    main()
