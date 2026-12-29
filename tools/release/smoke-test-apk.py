#!/usr/bin/env python3
"""Cold-launch smoke test for a shrunk Android release APK on a connected device/emulator."""

import argparse
from collections import defaultdict
from pathlib import Path
import re
import subprocess
import sys
import time

import apps


THREADTIME_RE = re.compile(
    r"^\d{2}-\d{2}\s+\d{2}:\d{2}:\d{2}\.\d+\s+(\d+)\s+\d+\s+([VDIWEFA])\s+([^:]+):\s*(.*)$"
)


def _package_pattern(package: str) -> re.Pattern[str]:
    escaped = re.escape(package)
    # Match exact package or subprocess (<pkg>:foo), never a suffix variant like <pkg>.debug.
    return re.compile(rf"(?<![A-Za-z0-9_.]){escaped}(?::[A-Za-z0-9_.-]+)?(?![A-Za-z0-9_.])")


def find_crashes(logcat_text: str, package: str) -> list[str]:
    """Return crash/ANR excerpts from `adb logcat -d -v threadtime` attributable to `package`."""
    pkg_re = _package_pattern(package)
    anr_re = re.compile(rf"\bANR in (?:{pkg_re.pattern}|Window\{{[^}}]*{pkg_re.pattern}(?=/|\}}))")
    findings: list[str] = []

    android_runtime_by_pid: dict[str, list[str]] = defaultdict(list)
    native_blocks_by_pid: dict[str, list[str]] = defaultdict(list)
    unparsed_fatal: list[str] = []
    in_unparsed_fatal = False

    for line in logcat_text.splitlines():
        if anr_re.search(line):
            findings.append(line.strip())

        match = THREADTIME_RE.match(line)
        if not match:
            if "FATAL EXCEPTION" in line:
                if in_unparsed_fatal:
                    _flush_fatal_block(unparsed_fatal, pkg_re, findings)
                in_unparsed_fatal = True
                unparsed_fatal = [line]
            elif in_unparsed_fatal:
                unparsed_fatal.append(line)
                if len(unparsed_fatal) >= 40:
                    _flush_fatal_block(unparsed_fatal, pkg_re, findings)
                    in_unparsed_fatal = False
                    unparsed_fatal = []
            continue

        pid, _level, tag, message = match.groups()
        tag = tag.strip()

        if tag == "AndroidRuntime":
            if "FATAL EXCEPTION" in message:
                if android_runtime_by_pid[pid]:
                    _flush_fatal_block(android_runtime_by_pid[pid], pkg_re, findings)
                android_runtime_by_pid[pid] = [line]
            elif android_runtime_by_pid[pid]:
                android_runtime_by_pid[pid].append(line)
        elif tag in ("DEBUG", "libc"):
            if "Fatal signal" in message or "*** ***" in message:
                if native_blocks_by_pid[pid]:
                    _flush_native_block(native_blocks_by_pid[pid], pkg_re, findings)
                native_blocks_by_pid[pid] = [line]
            elif ">>> " in message and not native_blocks_by_pid[pid]:
                native_blocks_by_pid[pid] = [line]
            elif native_blocks_by_pid[pid]:
                native_blocks_by_pid[pid].append(line)

    for block in android_runtime_by_pid.values():
        _flush_fatal_block(block, pkg_re, findings)
    for block in native_blocks_by_pid.values():
        _flush_native_block(block, pkg_re, findings)
    if in_unparsed_fatal:
        _flush_fatal_block(unparsed_fatal, pkg_re, findings)

    return findings


def _flush_fatal_block(block: list[str], pkg_re: re.Pattern[str], findings: list[str]) -> None:
    text = "\n".join(block)
    process_match = re.search(r"Process:\s*([^\s,]+)", text)
    if process_match:
        if pkg_re.fullmatch(process_match.group(1)):
            findings.append("\n".join(block[:40]))
        return
    if pkg_re.search(text):
        findings.append("\n".join(block[:40]))


def _flush_native_block(block: list[str], pkg_re: re.Pattern[str], findings: list[str]) -> None:
    text = "\n".join(block)
    if "Fatal signal" not in text and ">>> " not in text:
        return
    process_match = re.search(r">>>\s*([^\s<]+)\s*<<<", text)
    if process_match:
        if pkg_re.fullmatch(process_match.group(1)):
            findings.append("\n".join(block[:40]))
        return
    if pkg_re.search(text):
        findings.append("\n".join(block[:40]))


DEFAULT_ADB_TIMEOUT_SECONDS = 120
LOGCAT_FALLBACK_TIMEOUT_SECONDS = 30
AM_START_ERROR_RE = re.compile(r"^Error(?:\s+type\b|:)")


def _run_adb(
    adb: str,
    *args: str,
    check: bool = True,
    timeout: float = DEFAULT_ADB_TIMEOUT_SECONDS,
) -> subprocess.CompletedProcess[str]:
    result = subprocess.run(
        [adb, *args],
        text=True,
        errors="replace",
        capture_output=True,
        timeout=timeout,
    )
    if check and result.returncode != 0:
        detail = (result.stdout + result.stderr).strip()
        raise RuntimeError(f"adb {' '.join(args)} failed (exit {result.returncode}): {detail}")
    return result


def _best_effort_logcat_crashes(adb: str, package: str) -> str:
    try:
        logcat = _run_adb(
            adb,
            "logcat",
            "-d",
            "-v",
            "threadtime",
            check=False,
            timeout=LOGCAT_FALLBACK_TIMEOUT_SECONDS,
        )
    except Exception as exc:
        return f"\n(failed to fetch logcat: {exc})"
    if logcat.returncode != 0:
        detail = (logcat.stdout + logcat.stderr).strip()
        suffix = f": {detail}" if detail else ""
        return f"\n(failed to fetch logcat, exit {logcat.returncode}{suffix})"
    crashes = find_crashes(logcat.stdout, package)
    if not crashes:
        return ""
    joined = "\n---\n".join(crashes)
    return f"\nCrash or ANR detected in logcat for {package}:\n{joined}"


def resolve_launcher_component(output: str, package: str) -> str:
    prefix = f"{package}/"
    for line in reversed(output.splitlines()):
        candidate = line.strip()
        if candidate.startswith(prefix):
            return candidate
    raise RuntimeError(f"Could not resolve launcher activity for {package}: {output.strip()!r}")


def check_am_start_output(output: str) -> None:
    lines = [line.strip() for line in output.splitlines()]
    for stripped in lines:
        if AM_START_ERROR_RE.match(stripped) or "Exception" in stripped:
            raise RuntimeError(f"am start -W reported an error:\n{output.strip()}")
    statuses = [line for line in lines if line.startswith("Status:")]
    if not statuses or any(status != "Status: ok" for status in statuses):
        raise RuntimeError(f"am start -W did not report Status: ok:\n{output.strip()}")


def smoke_test(apk: Path, package: str, wait_seconds: float, adb: str, uninstall: bool) -> None:
    if not apk.is_file():
        raise FileNotFoundError(f"APK not found: {apk}")
    if wait_seconds < 0:
        raise ValueError(f"--wait must be non-negative (got {wait_seconds})")

    _run_adb(adb, "install", "-r", str(apk))
    try:
        resolved = _run_adb(
            adb,
            "shell",
            "cmd",
            "package",
            "resolve-activity",
            "--brief",
            "-c",
            "android.intent.category.LAUNCHER",
            package,
        )
        component = resolve_launcher_component(resolved.stdout, package)

        _run_adb(adb, "logcat", "-c")
        try:
            launch = _run_adb(adb, "shell", "am", "start", "-S", "-W", "-n", component)
            check_am_start_output(launch.stdout + "\n" + launch.stderr)
        except Exception as exc:
            crash_info = _best_effort_logcat_crashes(adb, package)
            raise RuntimeError(f"{exc}{crash_info}") from exc

        if wait_seconds > 0:
            time.sleep(wait_seconds)

        logcat = _run_adb(adb, "logcat", "-d", "-v", "threadtime")
        crashes = find_crashes(logcat.stdout, package)
        if crashes:
            joined = "\n---\n".join(crashes)
            raise RuntimeError(f"Crash or ANR detected in logcat for {package}:\n{joined}")

        pid_result = _run_adb(adb, "shell", "pidof", package, check=False)
        pids = pid_result.stdout.strip()
        if not pids:
            raise RuntimeError(
                f"Process {package} is not running after {wait_seconds:g}s (exited or crashed silently)"
            )

        print(f"Launched {component} (pid={pids})")
        print(launch.stdout.strip())
    finally:
        if uninstall:
            _run_adb(adb, "uninstall", package, check=False)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apk", type=Path, required=True, help="Path to the release APK to install and launch")
    parser.add_argument("--package", default=None, help="Android applicationId (defaults to RELEASE_APP in apps.py)")
    parser.add_argument("--wait", type=float, default=5.0, help="Seconds to stay open after am start -W")
    parser.add_argument("--adb", default="adb", help="Path to adb binary")
    parser.add_argument("--uninstall", action="store_true", help="Uninstall the package after the smoke test")
    args = parser.parse_args()
    package = args.package or apps.current()["applicationId"]
    smoke_test(args.apk.resolve(), package, args.wait, args.adb, args.uninstall)


if __name__ == "__main__":
    try:
        main()
    except Exception as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        sys.exit(1)
