#!/usr/bin/env python3
"""Turns Maven test failures and compile errors into GitHub Actions annotations.

Annotations show on the run's summary page and on pull requests, readable without opening the log.
Usage (in CI, after a failed `mvn verify | tee mvn.log`): annotate-failures.py backend mvn.log
"""
import glob
import os
import re
import sys
import xml.etree.ElementTree as ET

MAX_ANNOTATIONS = 40
MAX_MESSAGE = 900


def escape(text):
    """GitHub workflow-command escaping for the message part."""
    return text.replace("%", "%25").replace("\r", "").replace("\n", "%0A")


def escape_property(text):
    return escape(text).replace(":", "%3A").replace(",", "%2C")


def emit(title, message, file=None, line=None):
    props = [f"title={escape_property(title)}"]
    if file:
        props.append(f"file={escape_property(file)}")
        if line:
            props.append(f"line={line}")
    print(f"::error {','.join(props)}::{escape(message[:MAX_MESSAGE])}")


def test_failures(module):
    found = []
    for report in sorted(glob.glob(f"{module}/target/surefire-reports/TEST-*.xml")
                         + glob.glob(f"{module}/target/failsafe-reports/TEST-*.xml")):
        try:
            root = ET.parse(report).getroot()
        except ET.ParseError:
            continue
        for case in root.iter("testcase"):
            for kind in ("failure", "error"):
                problem = case.find(kind)
                if problem is None:
                    continue
                cls = case.get("classname", "?")
                name = case.get("name", "?")
                body = (problem.get("message") or "") + "\n" + (problem.text or "")
                # Keep the message and the first frames that point into our code.
                lines = [l for l in body.splitlines() if l.strip()]
                head = lines[:6]
                ours = [l.strip() for l in lines if "dev.dblens" in l and l.strip().startswith("at ")][:3]
                source = f"{module}/src/test/java/" + cls.split("$")[0].replace(".", "/") + ".java"
                line = None
                for frame in ours:
                    m = re.search(r"\((\w+\.java):(\d+)\)", frame)
                    if m and cls.split(".")[-1].split("$")[0] in m.group(1):
                        line = m.group(2)
                        break
                extra = [f for f in ours if all(f not in h for h in head)]
                found.append((f"{cls.split('.')[-1]}.{name} ({kind})", "\n".join(head + extra),
                              source if os.path.exists(source) else None, line))
    return found


def compile_errors(log):
    found = []
    if not log or not os.path.exists(log):
        return found
    pattern = re.compile(r"\[ERROR\] (/\S+\.java):\[(\d+),\d+\] (.*)")
    with open(log, encoding="utf-8", errors="replace") as f:
        for text in f:
            m = pattern.search(text)
            if m:
                path = m.group(1)
                rel = path[path.find("backend/"):] if "backend/" in path else path
                found.append((f"Compile error in {os.path.basename(path)}", m.group(3), rel, m.group(2)))
    return found


def main():
    module = sys.argv[1] if len(sys.argv) > 1 else "backend"
    log = sys.argv[2] if len(sys.argv) > 2 else None
    problems = compile_errors(log) + test_failures(module)
    if not problems and log and os.path.exists(log):
        # Neither: surface the last [ERROR] lines so the cause is still visible.
        with open(log, encoding="utf-8", errors="replace") as f:
            errors = [l.rstrip() for l in f if l.startswith("[ERROR]")]
        if errors:
            problems.append(("Maven build failed", "\n".join(errors[:25]), None, None))
    for title, message, file, line in problems[:MAX_ANNOTATIONS]:
        emit(title, message, file, line)
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary:
        with open(summary, "a", encoding="utf-8") as out:
            out.write(f"### {module}: {len(problems)} problem(s)\n\n")
            for title, message, _, _ in problems[:MAX_ANNOTATIONS]:
                out.write(f"- **{title}**\n\n```\n{message[:MAX_MESSAGE]}\n```\n")
    print(f"{len(problems)} problem(s) annotated", file=sys.stderr)


if __name__ == "__main__":
    main()
