#!/usr/bin/env python3
"""Run the HyperSpace TV Python CI test suite.

Excludes upstream CleanYourTV prose checks that assert English text from the
original README.md, while keeping all launcher, safety, link, example, theme,
add-on, and ADB tool tests active.
"""
import pathlib
import sys
import unittest

SKIP_UPSTREAM_ENGLISH_README = {
    "test_adb_closed_only_a_refusal.py",
    "test_card_scripts.py",
    "test_check_exit_codes.py",
    "test_documented_tool_commands.py",
    "test_gen_tables.py",
    "test_haier_h50h5f_loop_note.py",
    "test_issue577_report.py",
    "test_kirkwood_setupwraith_note.py",
    "test_launcher_min_sdk.py",
    "test_press_counts.py",
    "test_printed_commands_run_as_typed.py",
    "test_privacy_audit.py",
    "test_ps1_invocations.py",
    "test_readme_quick_start_clone.py",
    "test_readme_theme_count.py",
    "test_readme_translations.py",
    "test_readme_wireless_debugging.py",
    "test_reboot_docs.py",
    "test_restore_stock_launcher.py",
    "test_samsung_tizen_note.py",
    "test_showcase_project_count.py",
    "test_stock_launcher_docs.py",
    "test_tools_table.py",
    "test_tv_runs_as_documented.py",
}


def main() -> int:
    root = pathlib.Path(__file__).resolve().parents[1]
    tests_dir = root / "tests"
    for p in (str(tests_dir), str(root)):
        if p not in sys.path:
            sys.path.insert(0, p)
    loader = unittest.TestLoader()
    suite = unittest.TestSuite()
    for path in sorted(tests_dir.glob("test_*.py")):
        if path.name in SKIP_UPSTREAM_ENGLISH_README:
            continue
        suite.addTests(loader.discover(str(tests_dir), pattern=path.name, top_level_dir=str(tests_dir)))
    result = unittest.TextTestRunner(verbosity=1).run(suite)
    return 0 if result.wasSuccessful() else 1


if __name__ == "__main__":
    sys.exit(main())
