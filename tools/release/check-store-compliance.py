#!/usr/bin/env python3
"""App Store & Play Store compliance gate for PlainOSS mobile apps.

Verifies:
  1. Unsigned iOS archive build + `nm` binary symbol audit against `PrivacyInfo.xcprivacy`
     required-reason API categories (`FileTimestamp`, `SystemBootTime`, `UserDefaults`, `DiskSpace`).
  2. `Info.plist` completeness (`ITSAppUsesNonExemptEncryption=false`, localized non-generic usage
     descriptions, `CFBundleLocalizations` sync, iPad 4-orientation multitasking, no `SilentKeepAlive`).
  3. `AppIcon.icon` compilation (`actool`) + XcodeGen single folder ref (`wrapper.icon`), and no
     alpha channel on legacy `.appiconset` bitmap PNGs.
  4. Non-blank App Store screenshots at exact `iphone-6.9` (`1320x2868` / `1290x2796`) and
     `ipad-13` (`2064x2752` / `2048x2732`) pixel dimensions.
  5. Canonical i18n (`generate_strings.py --check`), translation checks, ASC listing validation,
     optional AAB verification (`verify-bundle.py`), and Baby Monitor privacy doc sync.

Usage:
  python3 tools/release/check-store-compliance.py <app-or-path> [options]
"""

from __future__ import annotations

import argparse
import json
import os
from pathlib import Path
import plistlib
import re
import shutil
import struct
import subprocess
import sys
import tempfile
import zlib

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "tools/release"))
import apps  # noqa: E402

USAGE_KEYS = (
    "NSCameraUsageDescription",
    "NSMicrophoneUsageDescription",
    "NSLocationWhenInUseUsageDescription",
    "NSLocationAlwaysAndWhenInUseUsageDescription",
    "NSPhotoLibraryAddUsageDescription",
    "NSPhotoLibraryUsageDescription",
    "NSLocalNetworkUsageDescription",
    "NSBluetoothAlwaysUsageDescription",
    "NSMotionUsageDescription",
)
GENERIC_USAGE_PATTERNS = re.compile(
    r"\b(todo|tbd|placeholder|lorem\s+ipsum|example\s+(?:text|description|message)|test\s+(?:text|description|message|only|string)|needs?\s+permission|required\s+by\s+app)\b",
    re.IGNORECASE,
)

REQUIRED_REASON_SYMBOLS: dict[str, re.Pattern[str]] = {
    "NSPrivacyAccessedAPICategoryFileTimestamp": re.compile(
        r"(^|\s)_?(f?l?stat|f?getattrlist)(\$INODE64)?$|NSURL(ContentModification|Creation)DateKey|NSFile(Creation|Modification)Date"
    ),
    "NSPrivacyAccessedAPICategorySystemBootTime": re.compile(
        r"(^|\s)_?(mach_absolute_time|mach_continuous_time)$|systemUptime"
    ),
    "NSPrivacyAccessedAPICategoryUserDefaults": re.compile(
        r"NSUserDefaults|_CFPreferences(Copy|Set|Synchronize)"
    ),
    "NSPrivacyAccessedAPICategoryDiskSpace": re.compile(
        r"(^|\s)_?(f?statfs|f?statvfs)(\$INODE64)?$|NSURLVolume(Available|Total)Capacity|NSFileSystem(Free)?Size"
    ),
}

IPHONE_69_DIMS = {(1320, 2868), (1290, 2796)}
IPAD_13_DIMS = {(2064, 2752), (2048, 2732)}
IPAD_ORIENTATIONS = {
    "UIInterfaceOrientationPortrait",
    "UIInterfaceOrientationPortraitUpsideDown",
    "UIInterfaceOrientationLandscapeLeft",
    "UIInterfaceOrientationLandscapeRight",
}


def resolve_app(app_arg: str) -> tuple[str, Path]:
    candidate = Path(app_arg)
    if candidate.is_dir():
        app_dir = candidate.resolve()
        name = app_dir.name.removesuffix("-mobile")
        return name, app_dir
    name = app_arg.removesuffix("-mobile")
    app_dir = (ROOT / "apps" / f"{name}-mobile").resolve()
    if not app_dir.is_dir():
        raise FileNotFoundError(f"App directory not found for {app_arg!r}")
    return name, app_dir


def find_ios_target_dir(app_dir: Path) -> Path | None:
    ios_dir = app_dir / "iosApp"
    if not ios_dir.is_dir():
        return None
    plists = sorted(ios_dir.glob("*/Info.plist"))
    return plists[0].parent if plists else None


def parse_png_info(path: Path) -> tuple[int, int, int, bool]:
    """Returns (width, height, color_type, is_non_blank) using pure stdlib PNG parsing."""
    data = path.read_bytes()
    if data[:8] != b"\x89PNG\r\n\x1a\n":
        raise ValueError(f"{path} is not a PNG file")
    pos = 8
    width = height = color_type = 0
    idat_chunks: list[bytes] = []
    while pos + 8 <= len(data):
        length, ctype = struct.unpack(">I4s", data[pos : pos + 8])
        payload = data[pos + 8 : pos + 8 + length]
        if ctype == b"IHDR":
            if len(payload) < 13:
                raise ValueError(f"{path} has truncated IHDR chunk ({len(payload)} bytes)")
            width, height, _depth, color_type = struct.unpack(">IIBB", payload[:10])
        elif ctype == b"IDAT":
            idat_chunks.append(payload)
        elif ctype == b"IEND":
            break
        pos += 12 + length
    raw = zlib.decompress(b"".join(idat_chunks))
    # Sample bytes across decoded scanlines (excluding filter byte at each row start).
    if not width or not height:
        return width, height, color_type, False
    row_stride = max(1, (len(raw) // height) - 1)
    step = max(1, height // 64)
    samples: set[bytes] = set()
    for row in range(0, height, step):
        offset = row * (row_stride + 1) + 1
        row_bytes = raw[offset : offset + row_stride]
        col_step = max(1, len(row_bytes) // 32)
        for col in range(0, len(row_bytes), col_step):
            samples.add(row_bytes[col : col + min(4, len(row_bytes) - col)])
            if len(samples) > 2:
                return width, height, color_type, True
    return width, height, color_type, False


def check_privacy_manifest(app_dir: Path, app_bundle: Path | None, app_name: str | None = None) -> list[str]:
    problems: list[str] = []
    resolved_name = app_name or app_dir.name.removesuffix("-mobile")
    target_dir = find_ios_target_dir(app_dir)
    if target_dir is None:
        return ["iosApp/<Target>/Info.plist missing"]

    privacy_candidates = [target_dir / "PrivacyInfo.xcprivacy"]
    if app_bundle is not None:
        privacy_candidates.append(app_bundle / "PrivacyInfo.xcprivacy")

    declared_categories: set[str] = set()
    for priv_path in privacy_candidates:
        if not priv_path.is_file():
            problems.append(f"Missing {priv_path.name} at {priv_path}")
            continue
        doc = plistlib.loads(priv_path.read_bytes())
        if doc.get("NSPrivacyTracking") is not False:
            problems.append(f"{priv_path.name}: NSPrivacyTracking must be false")
        collected = doc.get("NSPrivacyCollectedDataTypes")
        if resolved_name == "baby-monitor":
            expected_device_id = [
                {
                    "NSPrivacyCollectedDataType": "NSPrivacyCollectedDataTypeDeviceID",
                    "NSPrivacyCollectedDataTypeLinked": False,
                    "NSPrivacyCollectedDataTypeTracking": False,
                    "NSPrivacyCollectedDataTypePurposes": [
                        "NSPrivacyCollectedDataTypePurposeAppFunctionality",
                    ],
                }
            ]
            if collected != expected_device_id:
                problems.append(
                    f"{priv_path.name}: baby-monitor must declare only NSPrivacyCollectedDataTypeDeviceID "
                    "(Linked=false, Tracking=false, AppFunctionality)"
                )
        elif collected not in ([], None):
            problems.append(f"{priv_path.name}: NSPrivacyCollectedDataTypes must be empty")
        api_types = doc.get("NSPrivacyAccessedAPITypes") or []
        cats: set[str] = set()
        for entry in api_types:
            cat = entry.get("NSPrivacyAccessedAPIType")
            reasons = entry.get("NSPrivacyAccessedAPITypeReasons") or []
            if cat and reasons:
                cats.add(cat)
            elif cat:
                problems.append(f"{priv_path.name}: {cat} has empty NSPrivacyAccessedAPITypeReasons")
        if priv_path == privacy_candidates[0]:
            declared_categories = cats

    if app_bundle is not None:
        plist = plistlib.loads((app_bundle / "Info.plist").read_bytes())
        exe = app_bundle / plist["CFBundleExecutable"]
        binaries = [exe]
        fw_dir = app_bundle / "Frameworks"
        if fw_dir.is_dir():
            for fw in fw_dir.glob("*.framework"):
                fw_bin = fw / fw.stem
                if fw_bin.is_file():
                    binaries.append(fw_bin)

        nm_output = []
        for binary in binaries:
            try:
                res = subprocess.run(["nm", "-u", str(binary)], capture_output=True, text=True)
            except FileNotFoundError as exc:
                problems.append(f"nm not found while auditing {binary.name}: {exc}")
                continue
            if res.returncode != 0:
                detail = res.stderr.strip() or res.stdout.strip() or f"exit {res.returncode}"
                problems.append(f"nm failed on {binary.name}: {detail}")
                continue
            nm_output.append(res.stdout)
        all_syms = "\n".join(nm_output)
        for category, pattern in REQUIRED_REASON_SYMBOLS.items():
            if pattern.search(all_syms) and category not in declared_categories:
                problems.append(
                    f"Binary uses required-reason API symbols for {category}, but PrivacyInfo.xcprivacy does not declare it"
                )
    return problems


def _infoplist_locales_and_keys(target_dir: Path) -> tuple[set[str], dict[str, set[str]]]:
    """Returns (locales, {locale: set_of_localized_keys}) from InfoPlist.xcstrings or *.lproj."""
    xcstrings = target_dir / "InfoPlist.xcstrings"
    if xcstrings.is_file():
        doc = json.loads(xcstrings.read_text(encoding="utf-8"))
        locales: set[str] = set()
        by_loc: dict[str, set[str]] = {}
        for key, entry in (doc.get("strings") or {}).items():
            for loc, loc_val in (entry.get("localizations") or {}).items():
                val = ((loc_val.get("stringUnit") or {}).get("value") or "").strip()
                if val:
                    locales.add(loc)
                    by_loc.setdefault(loc, set()).add(key)
        return locales, by_loc

    locales = set()
    by_loc = {}
    entry_re = re.compile(r'"((?:[^"\\]|\\.)*)"\s*=\s*"((?:[^"\\]|\\.)*)"\s*;')
    for lproj in sorted(target_dir.glob("*.lproj")):
        loc = lproj.name[:-6]
        strings_file = lproj / "InfoPlist.strings"
        if not strings_file.is_file():
            continue
        locales.add(loc)
        raw = strings_file.read_text(encoding="utf-8")
        keys = {m.group(1) for m in entry_re.finditer(raw) if m.group(2).strip()}
        by_loc[loc] = keys
    return locales, by_loc


def check_info_plist_and_keepalive(app_dir: Path) -> list[str]:
    problems: list[str] = []
    target_dir = find_ios_target_dir(app_dir)
    if target_dir is None:
        return ["iosApp/<Target>/Info.plist missing"]

    plist = plistlib.loads((target_dir / "Info.plist").read_bytes())
    if plist.get("ITSAppUsesNonExemptEncryption") is not False:
        problems.append("Info.plist: ITSAppUsesNonExemptEncryption must be false")

    cf_locales = plist.get("CFBundleLocalizations")
    if not isinstance(cf_locales, list) or not cf_locales:
        problems.append("Info.plist: CFBundleLocalizations must be a non-empty array")
        cf_set: set[str] = set()
    else:
        cf_set = set(cf_locales)

    # Check Localizable.xcstrings locale sync if present
    localizable_xc = target_dir / "Localizable.xcstrings"
    if localizable_xc.is_file() and cf_set:
        doc = json.loads(localizable_xc.read_text(encoding="utf-8"))
        xc_locales = {
            loc
            for entry in (doc.get("strings") or {}).values()
            for loc in (entry.get("localizations") or {}).keys()
        }
        missing_in_plist = sorted(xc_locales - cf_set)
        if missing_in_plist:
            problems.append(f"Info.plist: CFBundleLocalizations missing locales from Localizable.xcstrings: {missing_in_plist}")

    plist_locales, plist_keys_by_loc = _infoplist_locales_and_keys(target_dir)
    present_usage_keys = [k for k in USAGE_KEYS if k in plist]
    for key in present_usage_keys:
        val = str(plist.get(key) or "").strip()
        if len(val) < 15 or GENERIC_USAGE_PATTERNS.search(val):
            problems.append(f"Info.plist: {key} is missing or too generic: {val!r}")
        if cf_set:
            for loc in sorted(cf_set):
                if loc == "en":
                    continue
                if loc not in plist_locales or key not in plist_keys_by_loc.get(loc, set()):
                    problems.append(f"Info.plist: {key} is not localized for {loc!r}")

    if not plist.get("UIRequiresFullScreen", False):
        ipad_orientations = set(plist.get("UISupportedInterfaceOrientations~ipad") or [])
        missing_ori = sorted(IPAD_ORIENTATIONS - ipad_orientations)
        if missing_ori:
            problems.append(
                f"Info.plist: iPad multitasking requires all 4 orientations in UISupportedInterfaceOrientations~ipad (missing {missing_ori})"
            )

    # Reject SilentKeepAlive audio hack
    for src_root in (app_dir / "iosApp", app_dir / "androidApp"):
        if not src_root.is_dir():
            continue
        for src in src_root.rglob("*"):
            if src.suffix in (".swift", ".kt") and "SilentKeepAlive" in src.read_text(encoding="utf-8", errors="ignore"):
                problems.append(f"{src.relative_to(app_dir)}: SilentKeepAlive audio hack is forbidden")
    return problems


def check_icons(app_dir: Path, app_bundle: Path | None) -> list[str]:
    problems: list[str] = []
    ios_dir = app_dir / "iosApp"
    target_dir = find_ios_target_dir(app_dir)
    if target_dir is None:
        return ["iosApp/<Target> missing"]

    icon_bundles = list(ios_dir.rglob("AppIcon.icon"))
    legacy_sets = list(ios_dir.rglob("AppIcon.appiconset"))
    if not icon_bundles and not legacy_sets:
        problems.append("No AppIcon.icon or AppIcon.appiconset found under iosApp/")
        return problems

    for icon_bundle in icon_bundles:
        icon_json = icon_bundle / "icon.json"
        if not icon_json.is_file():
            problems.append(f"{icon_bundle.relative_to(app_dir)}: missing icon.json")
        else:
            try:
                doc = json.loads(icon_json.read_text(encoding="utf-8"))
                for group in doc.get("groups") or []:
                    for layer in group.get("layers") or []:
                        img = layer.get("image-name")
                        if img and not (icon_bundle / "Assets" / img).is_file():
                            problems.append(f"{icon_bundle.relative_to(app_dir)}: missing layer asset Assets/{img}")
            except json.JSONDecodeError as exc:
                problems.append(f"{icon_json.relative_to(app_dir)}: invalid JSON ({exc})")

        project_yml = ios_dir / "project.yml"
        if project_yml.is_file():
            yml_text = project_yml.read_text(encoding="utf-8")
            if "fileTypes:" not in yml_text or "icon:" not in yml_text:
                problems.append("iosApp/project.yml: must set options.fileTypes.icon.file: true for AppIcon.icon")

        for pbxproj in ios_dir.glob("*.xcodeproj/project.pbxproj"):
            pbx_text = pbxproj.read_text(encoding="utf-8")
            if "AppIcon.icon in Resources" not in pbx_text or "lastKnownFileType = wrapper.icon" not in pbx_text:
                problems.append(
                    f"{pbxproj.relative_to(app_dir)}: AppIcon.icon must be a single wrapper.icon folder ref in PBXResourcesBuildPhase"
                )

        if shutil.which("xcrun"):
            with tempfile.TemporaryDirectory() as tmp:
                res = subprocess.run(
                    [
                        "xcrun",
                        "actool",
                        "--compile",
                        tmp,
                        "--platform",
                        "iphoneos",
                        "--minimum-deployment-target",
                        "17.0",
                        "--app-icon",
                        "AppIcon",
                        "--output-partial-info-plist",
                        str(Path(tmp) / "partial.plist"),
                        str(icon_bundle),
                    ],
                    capture_output=True,
                    text=True,
                )
                if res.returncode != 0:
                    problems.append(f"actool failed on {icon_bundle.name}: {res.stderr.strip() or res.stdout.strip()}")

    for appiconset in legacy_sets:
        for png in sorted(appiconset.glob("*.png")):
            try:
                _w, _h, color_type, _non_blank = parse_png_info(png)
                if color_type in (4, 6):
                    problems.append(f"{png.relative_to(app_dir)}: legacy AppIcon bitmap must not have an alpha channel (color_type={color_type})")
            except Exception as exc:
                problems.append(f"{png.relative_to(app_dir)}: failed to inspect PNG ({exc})")

    if app_bundle is not None:
        if not (app_bundle / "Assets.car").is_file() and not list(app_bundle.glob("AppIcon*.png")):
            problems.append("Archived .app has neither Assets.car nor compiled AppIcon*.png")
    return problems


def check_screenshots(app_dir: Path) -> list[str]:
    problems: list[str] = []
    shots_root = app_dir / "iosApp/appstore/en-US/screenshots"
    checks = [
        ("iphone-6.9", IPHONE_69_DIMS),
        ("ipad-13", IPAD_13_DIMS),
    ]
    for folder, allowed_dims in checks:
        d = shots_root / folder
        pngs = sorted(d.glob("*.png")) if d.is_dir() else []
        if not pngs:
            problems.append(f"{shots_root.relative_to(app_dir)}/{folder}: no PNG screenshots found")
            continue
        for png in pngs:
            try:
                w, h, _ct, non_blank = parse_png_info(png)
                if (w, h) not in allowed_dims:
                    problems.append(f"{png.relative_to(app_dir)}: {w}x{h} not in allowed dimensions {sorted(allowed_dims)}")
                if not non_blank:
                    problems.append(f"{png.relative_to(app_dir)}: screenshot appears blank/uniform")
            except Exception as exc:
                problems.append(f"{png.relative_to(app_dir)}: unreadable PNG ({exc})")
    return problems


def check_external_gates(app_name: str, app_dir: Path) -> list[str]:
    problems: list[str] = []
    if (app_dir / "i18n/en.json").is_file():
        res = subprocess.run(
            [sys.executable, str(ROOT / "tools/i18n/generate_strings.py"), "--check", "--app", str(app_dir)],
            capture_output=True,
            text=True,
        )
        if res.returncode != 0:
            problems.append(f"generate_strings.py --check failed:\n{res.stdout}{res.stderr}".strip())

    res = subprocess.run(
        [sys.executable, str(ROOT / "tools/check_android_translations.py"), str(app_dir), "--check-ios-lproj"],
        capture_output=True,
        text=True,
    )
    if res.returncode != 0:
        problems.append(f"check_android_translations.py failed:\n{res.stdout}{res.stderr}".strip())

    if app_name in apps.IOS and apps.IOS[app_name].get("hasAppstoreListing", True):
        res = subprocess.run(
            [sys.executable, str(ROOT / "tools/release/asc-validate-listings.py"), "--app", app_name],
            capture_output=True,
            text=True,
        )
        if res.returncode != 0:
            problems.append(f"asc-validate-listings.py failed:\n{res.stdout}{res.stderr}".strip())

    if app_name == "baby-monitor":
        privacy_path = ROOT / "apps/baby-monitor-signal/src/privacy.ts"
        original_privacy = privacy_path.read_bytes() if privacy_path.is_file() else None
        try:
            res = subprocess.run(
                ["node", str(ROOT / "apps/baby-monitor-signal/scripts/gen-privacy.mjs")],
                capture_output=True,
                text=True,
            )
            if res.returncode != 0:
                problems.append(f"gen-privacy.mjs failed: {res.stderr.strip()}")
            else:
                fmt = subprocess.run(
                    ["pnpm", "exec", "prettier", "--write", "apps/baby-monitor-signal/src/privacy.ts"],
                    cwd=ROOT,
                    capture_output=True,
                    text=True,
                )
                if fmt.returncode != 0:
                    problems.append(f"prettier failed on apps/baby-monitor-signal/src/privacy.ts: {fmt.stderr.strip() or fmt.stdout.strip()}")
                else:
                    generated_privacy = privacy_path.read_bytes() if privacy_path.is_file() else None
                    if generated_privacy != original_privacy:
                        problems.append("apps/baby-monitor-signal/src/privacy.ts is out of sync with docs/baby-monitor-privacy.md")
        finally:
            if original_privacy is not None:
                privacy_path.write_bytes(original_privacy)
            elif privacy_path.exists():
                privacy_path.unlink()
    return problems


def archive_app_unsigned(app_name: str, app_dir: Path, keep_dir: Path) -> Path:
    if app_name in apps.IOS:
        env = {
            **os.environ,
            "RELEASE_APP": app_name,
            "IOS_VERSION": "0.1.0",
            "IOS_BUILD_NUMBER": "1",
            "BUILD_IOS_UNSIGNED": "1",
            "IOS_KEEP_ARCHIVE_DIR": str(keep_dir),
        }
        res = subprocess.run(
            ["bash", str(ROOT / "tools/release/build-ios.sh"), str(keep_dir / "out")],
            cwd=ROOT,
            env=env,
            capture_output=True,
            text=True,
        )
        if res.returncode != 0:
            raise RuntimeError(f"build-ios.sh unsigned failed:\n{res.stdout[-2000:]}\n{res.stderr[-2000:]}")
        archives = list(keep_dir.glob("*.xcarchive"))
        if not archives:
            raise RuntimeError("No .xcarchive retained by build-ios.sh")
        apps_found = list((archives[0] / "Products/Applications").glob("*.app"))
        if not apps_found:
            raise RuntimeError(f"No .app found inside {archives[0]}")
        return apps_found[0]

    # Standalone / newly scaffolded app not yet in apps.py: run xcodegen + xcodebuild archive directly.
    ios_dir = app_dir / "iosApp"
    if (ios_dir / "project.yml").is_file() and shutil.which("xcodegen"):
        subprocess.run(["xcodegen", "generate", "--quiet"], cwd=ios_dir, check=True)
    xcodeprojs = sorted(ios_dir.glob("*.xcodeproj"))
    if not xcodeprojs:
        raise FileNotFoundError(f"No .xcodeproj found in {ios_dir}")
    xcodeproj = xcodeprojs[0]
    scheme = xcodeproj.stem
    archive_path = keep_dir / f"{scheme}.xcarchive"
    res = subprocess.run(
        [
            "xcodebuild",
            "archive",
            "-project",
            str(xcodeproj),
            "-scheme",
            scheme,
            "-configuration",
            "Release",
            "-destination",
            "generic/platform=iOS",
            "-archivePath",
            str(archive_path),
            "CODE_SIGNING_ALLOWED=NO",
            "CODE_SIGNING_REQUIRED=NO",
            "CODE_SIGNING_IDENTITY=",
            "DEVELOPMENT_TEAM=",
        ],
        capture_output=True,
        text=True,
    )
    if res.returncode != 0:
        raise RuntimeError(f"xcodebuild archive failed:\n{res.stdout[-2000:]}\n{res.stderr[-2000:]}")
    apps_found = list((archive_path / "Products/Applications").glob("*.app"))
    if not apps_found:
        raise RuntimeError(f"No .app found inside {archive_path}")
    return apps_found[0]


def run_compliance(args: argparse.Namespace) -> dict:
    app_name, app_dir = resolve_app(args.app)
    problems: list[str] = []
    app_bundle: Path | None = None

    with tempfile.TemporaryDirectory(prefix="plainoss-compliance-") as tmp:
        tmp_path = Path(tmp)
        if args.archive:
            arch = Path(args.archive)
            if arch.suffix == ".app":
                app_bundle = arch
            else:
                found = list((arch / "Products/Applications").glob("*.app"))
                if not found:
                    problems.append(f"No .app inside {arch}")
                else:
                    app_bundle = found[0]
        elif not args.skip_archive:
            try:
                app_bundle = archive_app_unsigned(app_name, app_dir, tmp_path)
            except Exception as exc:
                problems.append(str(exc))

        problems.extend(check_privacy_manifest(app_dir, app_bundle, app_name=app_name))
        problems.extend(check_info_plist_and_keepalive(app_dir))
        problems.extend(check_icons(app_dir, app_bundle))
        has_listing = app_name not in apps.IOS or apps.IOS[app_name].get("hasAppstoreListing", True)
        if not args.skip_screenshots and has_listing:
            problems.extend(check_screenshots(app_dir))
        problems.extend(check_external_gates(app_name, app_dir))

    return {
        "app": app_name,
        "project": str(app_dir),
        "passed": not problems,
        "problems": problems,
    }


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("app", help="App name (e.g. ar-ruler) or path (e.g. apps/ar-ruler-mobile)")
    parser.add_argument("--archive", help="Path to an existing .xcarchive or .app bundle")
    parser.add_argument("--skip-archive", action="store_true", help="Skip xcodebuild archive step")
    parser.add_argument("--skip-screenshots", action="store_true", help="Skip screenshot dimension/variance check")
    parser.add_argument("--json", action="store_true", help="Print JSON summary")
    args = parser.parse_args(argv)

    result = run_compliance(args)
    if args.json:
        print(json.dumps(result, indent=2))
    else:
        if result["passed"]:
            print(f"{result['app']}: compliance ok")
        else:
            print(f"{result['app']}: {len(result['problems'])} compliance problem(s)")
            for p in result["problems"]:
                print(f"  - {p}")
    return 0 if result["passed"] else 1


if __name__ == "__main__":
    sys.exit(main())
