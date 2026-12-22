#!/usr/bin/env python3
"""Unit and integration tests for scripts/check-zh-copy.py (stdlib only)."""

from __future__ import annotations

import importlib.util
import io
import json
import sys
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path

SCRIPT_PATH = Path(__file__).resolve().parent / "check-zh-copy.py"
REPO_ROOT = SCRIPT_PATH.parent.parent

spec = importlib.util.spec_from_file_location("check_zh_copy", SCRIPT_PATH)
assert spec is not None and spec.loader is not None
check_zh_copy = importlib.util.module_from_spec(spec)
sys.modules[spec.name] = check_zh_copy
spec.loader.exec_module(check_zh_copy)


def run_cli(args: list[str]) -> tuple[int, str, str]:
    stdout_buf = io.StringIO()
    stderr_buf = io.StringIO()
    with redirect_stdout(stdout_buf), redirect_stderr(stderr_buf):
        code = check_zh_copy.main(args)
    return code, stdout_buf.getvalue(), stderr_buf.getvalue()


def create_minimal_repo(tmp: Path) -> None:
    """Create a minimal 5-platform fixture repository reusing the real rules config."""
    rules_src = REPO_ROOT / "docs/i18n/zh-copy-rules.json"
    rules_data = json.loads(rules_src.read_text(encoding="utf-8"))
    # Keep only the 5 platforms with minimal files for isolated fixture testing.
    rules_data["targets"] = [
        {
            "platform": "android",
            "format": "android_xml",
            "scope": "client",
            "globs": ["app/src/main/res/values-zh-rCN/strings*.xml"],
            "minFiles": 1,
        },
        {
            "platform": "desktop",
            "format": "android_xml",
            "scope": "client",
            "globs": ["desktopApp/src/main/composeResources/values-zh/strings*.xml"],
            "minFiles": 1,
        },
        {
            "platform": "wear",
            "format": "android_xml",
            "scope": "client",
            "files": ["wear/src/main/res/values-zh-rCN/strings.xml"],
            "globs": ["wear/src/main/res/values-zh-rCN/strings*.xml"],
            "minFiles": 1,
        },
        {
            "platform": "ios",
            "format": "xcstrings",
            "scope": "client",
            "files": [
                "iosApp/Yoin/Localizable.xcstrings",
                "iosApp/YoinShare/Share.xcstrings",
            ],
        },
        {
            "platform": "harmony",
            "format": "dart_strings",
            "scope": "client",
            "files": ["harmony/lib/desktop/desktop_strings.dart"],
            "globs": ["harmony/lib/**/*strings*.dart"],
            "minFiles": 1,
        },
    ]

    (tmp / "docs/i18n").mkdir(parents=True)
    (tmp / "docs/i18n/zh-copy-rules.json").write_text(
        json.dumps(rules_data, ensure_ascii=False, indent=2),
        encoding="utf-8",
    )
    (tmp / "docs/i18n/zh-copy-baseline.json").write_text(
        json.dumps({"schemaVersion": 1, "rulesVersion": "1.0.0", "entries": []}),
        encoding="utf-8",
    )

    files = {
        "app/src/main/res/values-zh-rCN/strings_nowplaying.xml": (
            '<?xml version="1.0" encoding="utf-8"?>\n'
            "<resources>\n"
            '  <string name="ok_title">正在播放</string>\n'
            '  <string name="np_shelf_hint">点击此处以展开关于/笔记</string>\n'
            "</resources>\n"
        ),
        "desktopApp/src/main/composeResources/values-zh/strings.xml": (
            '<?xml version="1.0" encoding="utf-8"?>\n'
            "<resources>\n"
            '  <string name="about_artist">艺术家</string>\n'
            "</resources>\n"
        ),
        "wear/src/main/res/values-zh-rCN/strings.xml": (
            '<?xml version="1.0" encoding="utf-8"?>\n'
            "<resources>\n"
            '  <string name="wear_play">播放</string>\n'
            "</resources>\n"
        ),
        "iosApp/Yoin/Localizable.xcstrings": json.dumps(
            {
                "sourceLanguage": "en",
                "strings": {
                    "Play": {
                        "localizations": {
                            "zh-Hans": {
                                "stringUnit": {"state": "translated", "value": "播放"}
                            }
                        }
                    }
                },
                "version": "1.0",
            },
            ensure_ascii=False,
        ),
        "iosApp/YoinShare/Share.xcstrings": json.dumps(
            {
                "sourceLanguage": "en",
                "strings": {
                    "Done": {
                        "localizations": {
                            "zh-Hans": {
                                "stringUnit": {"state": "translated", "value": "完成"}
                            }
                        }
                    }
                },
                "version": "1.0",
            },
            ensure_ascii=False,
        ),
        "harmony/lib/desktop/desktop_strings.dart": (
            "class DesktopStrings {\n"
            "  String get play => _zh ? '播放' : 'Play';\n"
            "}\n"
        ),
    }

    for rel, content in files.items():
        path = tmp / rel
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content, encoding="utf-8")


class CheckZhCopyTests(unittest.TestCase):
    def test_real_repository_passes(self) -> None:
        code, out, err = run_cli(["--root", str(REPO_ROOT)])
        self.assertEqual(code, 0, msg=f"stdout={out}\nstderr={err}")
        for platform in ("android=", "desktop=", "harmony=", "ios=", "wear="):
            self.assertIn(platform, out)

    def test_clean_fixture_passes_and_respects_legal_exception(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            root = Path(td)
            create_minimal_repo(root)
            code, out, err = run_cli(["--root", str(root)])
            self.assertEqual(code, 0, msg=f"stdout={out}\nstderr={err}")

    def test_missing_target_file_fails_without_silent_skip(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            root = Path(td)
            create_minimal_repo(root)
            (root / "iosApp/YoinShare/Share.xcstrings").unlink()
            code, _out, err = run_cli(["--root", str(root)])
            self.assertNotEqual(code, 0)
            self.assertIn("iosApp/YoinShare/Share.xcstrings", err)

    def test_blocks_new_violations_across_all_five_platforms(self) -> None:
        cases = [
            (
                "android",
                "app/src/main/res/values-zh-rCN/strings_nowplaying.xml",
                '  <string name="bad_term">音乐手账</string>\n</resources>\n',
                "</resources>\n",
                "bad_term",
                "forbidden.shouzhang",
            ),
            (
                "desktop",
                "desktopApp/src/main/composeResources/values-zh/strings.xml",
                '  <string name="bad_artist">未知艺人</string>\n</resources>\n',
                "</resources>\n",
                "bad_artist",
                "term.artist",
            ),
            (
                "wear",
                "wear/src/main/res/values-zh-rCN/strings.xml",
                '  <string name="bad_sep">评分 %1$s · 长按清除</string>\n</resources>\n',
                "</resources>\n",
                "bad_sep",
                "format.glyph_separator",
            ),
            (
                "harmony",
                "harmony/lib/desktop/desktop_strings.dart",
                "  String snackRated(String s, String t) => _zh ? '已评 4 · 标题' : 'Rated';\n}\n",
                "}\n",
                "snackRated",
                "format.rated_prefix",
            ),
        ]

        for platform, rel, replacement, needle, expected_key, expected_rule in cases:
            with self.subTest(platform=platform):
                with tempfile.TemporaryDirectory() as td:
                    root = Path(td)
                    create_minimal_repo(root)
                    target = root / rel
                    target.write_text(
                        target.read_text(encoding="utf-8").replace(needle, replacement),
                        encoding="utf-8",
                    )
                    code, _out, err = run_cli(["--root", str(root)])
                    self.assertNotEqual(code, 0)
                    self.assertIn(rel, err)
                    self.assertIn(expected_key, err)
                    self.assertIn(expected_rule, err)

        # Also test iOS xcstrings violation (curly quotes + old term)
        with tempfile.TemporaryDirectory() as td:
            root = Path(td)
            create_minimal_repo(root)
            ios_file = root / "iosApp/Yoin/Localizable.xcstrings"
            data = json.loads(ios_file.read_text(encoding="utf-8"))
            data["strings"]["Identify song"] = {
                "localizations": {
                    "zh-Hans": {
                        "stringUnit": {"state": "translated", "value": "识别歌曲“测试”"}
                    }
                }
            }
            ios_file.write_text(json.dumps(data, ensure_ascii=False), encoding="utf-8")
            code, _out, err = run_cli(["--root", str(root)])
            self.assertNotEqual(code, 0)
            self.assertIn("iosApp/Yoin/Localizable.xcstrings", err)
            self.assertIn("Identify song", err)
            self.assertIn("term.identify_song", err)
            self.assertIn("punctuation.curly_quotes", err)

    def test_baseline_suppression_and_stale_entry_detection(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            root = Path(td)
            create_minimal_repo(root)
            dart_file = root / "harmony/lib/desktop/desktop_strings.dart"
            original = dart_file.read_text(encoding="utf-8")
            dart_file.write_text(
                original.replace(
                    "}\n",
                    "  String get legacyArtist => _zh ? '艺人' : 'Artist';\n}\n",
                ),
                encoding="utf-8",
            )

            # Fails before baselining
            code, _out, _err = run_cli(["--root", str(root)])
            self.assertNotEqual(code, 0)

            # Update baseline -> now passes
            code, _out, _err = run_cli(["--root", str(root), "--update-baseline"])
            self.assertEqual(code, 0)
            code, _out, _err = run_cli(["--root", str(root)])
            self.assertEqual(code, 0)

            # Fix the legacy copy -> script flags stale baseline entry
            dart_file.write_text(original, encoding="utf-8")
            code, _out, err = run_cli(["--root", str(root)])
            self.assertNotEqual(code, 0)
            self.assertIn("legacyArtist", err)
            self.assertIn("--prune-baseline", err)

            # Prune baseline -> passes again
            code, _out, _err = run_cli(["--root", str(root), "--prune-baseline"])
            self.assertEqual(code, 0)
            code, _out, _err = run_cli(["--root", str(root)])
            self.assertEqual(code, 0)


if __name__ == "__main__":
    unittest.main()
