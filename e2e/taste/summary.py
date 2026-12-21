#!/usr/bin/env python3
"""Render Taste (Tandoor compatibility) JUnit results as Markdown (for $GITHUB_STEP_SUMMARY).

    summary.py <tandoor-version> [results-dir]
"""

import glob
import os
import sys
import xml.etree.ElementTree as ET

version = sys.argv[1] if len(sys.argv) > 1 else "?"
results_dir = sys.argv[2] if len(sys.argv) > 2 else "shared/build/test-results/taste"

passed, failed, skipped = [], [], []
for path in sorted(glob.glob(os.path.join(results_dir, "*.xml"))):
    for case in ET.parse(path).getroot().iter("testcase"):
        name = f"{case.get('classname', '').rsplit('.', 1)[-1]}.{case.get('name')}"
        skip = case.find("skipped")
        if skip is not None:
            skipped.append((name, (skip.get("message") or "").strip()))
            continue
        problem = case.find("failure")
        if problem is None:
            problem = case.find("error")
        if problem is None:
            passed.append(name)
        else:
            # first line of the message is enough to see which field/endpoint broke
            message = (problem.get("message") or problem.text or "").strip().splitlines()
            failed.append((name, message[0][:300] if message else ""))

if not passed and not failed and not skipped:
    print(f"### Taste · Tandoor `{version}`\n\nNo results found (did the server start?).")
    sys.exit(0)

icon = "✅" if not failed else "❌"
print(f"### {icon} Taste · Tandoor `{version}`\n")
print(f"**{len(passed)} passed, {len(failed)} failed, {len(skipped)} skipped**\n")

if failed:
    print("| Test | Failure |")
    print("| --- | --- |")
    for name, message in failed:
        escaped = message.replace("|", "\\|")
        print(f"| `{name}` | {escaped} |")

if skipped:
    print("\n<details><summary>Skipped (known Tandoor bugs)</summary>\n")
    for name, message in skipped:
        print(f"- `{name}`: {message[:300]}")
    print("\n</details>")
