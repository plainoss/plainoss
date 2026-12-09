#!/usr/bin/env python3
"""Verify a signed Android AAB for RELEASE_APP and the native packaging of its generated APK."""

import argparse
import base64
import hashlib
import json
import os
from pathlib import Path
import re
import struct
import subprocess
import tempfile
import xml.etree.ElementTree as ET
import zipfile

import apps


def run(*args):
    try:
        return subprocess.check_output(args, text=True, stderr=subprocess.STDOUT).strip()
    except subprocess.CalledProcessError as error:
        raise RuntimeError(error.output.strip()) from None


def native_alignment(data, name):
    """Inspect ELF64 program headers without relying on host-specific binutils."""
    if data[:4] != b"\x7fELF" or data[4] != 2 or data[5] != 1:
        raise ValueError(f"Unsupported ELF format: {name}")
    offset = struct.unpack_from("<Q", data, 32)[0]
    size, count = struct.unpack_from("<HH", data, 54)
    loads = []
    relros = []
    for index in range(count):
        kind, flags, file_offset, address, _, _, memory_size, alignment = struct.unpack_from(
            "<IIQQQQQQ", data, offset + index * size
        )
        if kind == 1:
            if alignment < 16384 or (address - file_offset) % 16384:
                raise ValueError(f"ELF LOAD is not 16 KB aligned: {name}")
            loads.append((address, address + memory_size, flags))
        if kind == 0x6474E552:
            relros.append((address, address + memory_size))
    if not loads:
        raise ValueError(f"ELF has no LOAD segments: {name}")
    for start, end in relros:
        # Modern linkers may pad RELRO past its LOAD. Only reject rounding that
        # would protect bytes belonging to writable content outside RELRO.
        protected_start = start // 16384 * 16384
        protected_end = (end + 16383) // 16384 * 16384
        for a, b, flags in loads:
            if flags & 2 and ((max(a, protected_start) < min(b, start)) or
                              (max(a, end) < min(b, protected_end))):
                raise ValueError(f"ELF RELRO overlaps writable content at 16 KB: {name}")


def _build_tools_key(name: str):
    head, _, suffix = name.partition("-")
    nums = tuple(int(part) for part in head.split(".") if part.isdigit())
    return (nums, suffix == "", name)


def find_zipalign(android_home: Path) -> Path:
    build_tools = android_home / "build-tools"
    candidates = []
    if build_tools.is_dir():
        for entry in build_tools.iterdir():
            binary = entry / "zipalign"
            if entry.is_dir() and binary.is_file():
                candidates.append((_build_tools_key(entry.name), binary))
    if not candidates:
        raise FileNotFoundError(f"No zipalign found under {build_tools}")
    candidates.sort(key=lambda item: item[0])
    return candidates[-1][1]


def check_manifest(manifest, app, version_code, version_name):
    android = "{http://schemas.android.com/apk/res/android}"
    expected = [(manifest, "package", app["applicationId"]),
                (manifest, android + "versionCode", str(version_code)),
                (manifest, android + "versionName", version_name),
                (manifest.find("uses-sdk"), android + "targetSdkVersion", app.get("targetSdk", "36")),
                (manifest.find("uses-sdk"), android + "minSdkVersion", app["minSdk"])]
    for element, attribute, value in expected:
        if element is None or element.get(attribute) != value:
            raise ValueError(f"Unexpected manifest value for {attribute}")
    if manifest.find("application").get(android + "debuggable") == "true":
        raise ValueError("Release bundle is debuggable")
    if app["requiresArCore"]:
        features = {item.get(android + "name"): item.get(android + "required", "true") for item in manifest.findall("uses-feature")}
        if features.get("android.hardware.camera.ar") != "true" or features.get("android.hardware.camera") != "true":
            raise ValueError("Release must require an ARCore-supported camera device")
        metadata = {item.get(android + "name"): item.get(android + "value") for item in manifest.find("application").findall("meta-data")}
        if metadata.get("com.google.ar.core") != "required":
            raise ValueError("Release must require Google Play Services for AR")
    if app["permissions"] is not None:
        # androidx adds an app-private signature permission for its own receivers.
        permissions = sorted(name for item in manifest.findall("uses-permission")
                             if not (name := item.get(android + "name")).startswith(app["applicationId"] + "."))
        if permissions != sorted(app["permissions"]):
            raise ValueError(f"Unexpected permissions {permissions}; the listing promises only {app['permissions']}")


def verify(args):
    app = apps.current()
    bundle = args.bundle.resolve()
    output = args.output.resolve()
    output.mkdir(parents=True, exist_ok=True)
    java_home = Path(os.environ["JAVA_HOME"])
    java = str(java_home / "bin/java")
    jarsigner = str(java_home / "bin/jarsigner")
    keytool = str(java_home / "bin/keytool")
    tool = str(args.bundletool.resolve())
    signature = run(jarsigner, "-J-Duser.language=en", "-verify", str(bundle))
    if "jar verified." not in signature or "unsigned entries" in signature.lower():
        raise ValueError("AAB signature could not be verified")
    cert = run(keytool, "-printcert", "-jarfile", str(bundle), "-rfc")
    encoded = re.search(r"-----BEGIN CERTIFICATE-----\s*(.*?)\s*-----END CERTIFICATE-----", cert, re.S)
    if not encoded:
        raise ValueError("AAB signing certificate missing")
    fingerprint = hashlib.sha256(base64.b64decode(encoded[1])).hexdigest()
    expected_cert = args.certificate_sha256.replace(":", "").lower()
    if fingerprint != expected_cert:
        raise ValueError("AAB was signed with an unexpected certificate")

    run(java, "-jar", tool, "validate", f"--bundle={bundle}")
    manifest = ET.fromstring(run(java, "-jar", tool, "dump", "manifest", f"--bundle={bundle}"))
    check_manifest(manifest, app, args.version_code, args.version_name)
    native = []
    with zipfile.ZipFile(bundle) as archive:
        for name in archive.namelist():
            if re.search(r"/lib/(arm64-v8a|x86_64)/[^/]+\.so$", name):
                native_alignment(archive.read(name), name)
                native.append(name)
    config = run(java, "-jar", tool, "dump", "config", f"--bundle={bundle}")
    if native and "PAGE_ALIGNMENT_16K" not in config:
        raise ValueError("Bundle does not request 16 KB APK page alignment")
    with tempfile.TemporaryDirectory() as temp:
        apks = Path(temp) / "release.apks"
        store_password = Path(temp) / "store-password"
        key_password = Path(temp) / "key-password"
        for path, variable in [(store_password, "ANDROID_KEYSTORE_PASSWORD"), (key_password, "ANDROID_KEY_PASSWORD")]:
            path.touch(mode=0o600)
            path.write_text(os.environ[variable])
        run(java, "-jar", tool, "build-apks", f"--bundle={bundle}", f"--output={apks}",
            "--mode=universal", f"--ks={os.environ['ANDROID_KEYSTORE_PATH']}",
            f"--ks-key-alias={os.environ['ANDROID_KEY_ALIAS']}",
            f"--ks-pass=file:{store_password}", f"--key-pass=file:{key_password}")
        with zipfile.ZipFile(apks) as archive:
            archive.extract("universal.apk", temp)
        zipalign = find_zipalign(Path(os.environ["ANDROID_HOME"]))
        packaging = run(str(zipalign), "-c", "-P", "16", "-v", "4", str(Path(temp) / "universal.apk"))
    checksum = hashlib.sha256(bundle.read_bytes()).hexdigest()
    result = {
        "applicationId": app["applicationId"], "versionCode": args.version_code,
        "versionName": args.version_name, "commit": args.commit,
        "sha256": checksum, "uploadCertificateSha256": fingerprint,
        "nativeLibraries": native, "pageSizeBytes": 16384,
    }
    (output / "release.json").write_text(json.dumps(result, indent=2) + "\n")
    (output / "SHA256SUMS").write_text(f"{checksum}  {bundle.name}\n")
    (output / "verification.txt").write_text(signature + "\n" + packaging + "\n")
    print(json.dumps(result, indent=2))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--bundle", type=Path, required=True)
    parser.add_argument("--bundletool", type=Path, required=True)
    parser.add_argument("--certificate-sha256", required=True)
    parser.add_argument("--version-code", type=int, required=True)
    parser.add_argument("--version-name", required=True)
    parser.add_argument("--commit", required=True)
    parser.add_argument("--output", type=Path, required=True)
    verify(parser.parse_args())
