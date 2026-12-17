"""Synthetic settings retention check for a disposable Android 16 CI emulator only."""
import hashlib
import os
from pathlib import Path
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

PKG = "com.safenest.app"
ADB = ["adb", "-s", "emulator-5554"]
FIXTURES = {
    "safenest_app": ("language", "bn", False),
    "safenest_recovery": ("support_plan", "Synthetic QA marker only", False),
    "safenest_rules": ("domains_personal", "safenest-migration.invalid", True),
}

def run(*args, data=None, limit=30):
    return subprocess.run(args, input=data, text=True, capture_output=True,
                          check=True, timeout=limit).stdout.strip()

def adb(*args, data=None, limit=30):
    return run(*ADB, *args, data=data, limit=limit)

def shell(command, data=None):
    return adb("shell", "-T", command, data=data)

def require(condition, message):
    if not condition:
        raise RuntimeError(message)

def inspect(apk, expected):
    tools = Path(os.environ["ANDROID_HOME"]) / "build-tools/36.0.0"
    badging = run(str(tools / "aapt"), "dump", "badging", str(apk))
    meta = re.search(r"^package: name='([^']+)' versionCode='([^']+)'", badging, re.M)
    require(meta is not None and meta.groups() == (PKG, str(expected)), "Wrong package or version")
    cert = re.findall(r"^Signer #[0-9]+ certificate SHA-256 digest: ([0-9a-f]{64})$",
                      run(str(tools / "apksigner"), "verify", "--print-certs", str(apk)), re.M | re.I)
    require(len(cert) == 1, "Expected exactly one verified signer")
    print(f"debug code {expected}, signer {cert[0]}, sha256 {hashlib.sha256(apk.read_bytes()).hexdigest()}", flush=True)
    return cert[0]

def assess_fixtures():
    for store, (key, value, is_set) in FIXTURES.items():
        doc = ET.fromstring(shell(f"run-as {PKG} cat shared_prefs/{store}.xml"))
        entry = doc.find(f"./{'set' if is_set else 'string'}[@name='{key}']")
        actual = ([n.text for n in entry.findall("string")] if is_set else entry.text) if entry is not None else None
        require(actual == ([value] if is_set else value), f"Setting not preserved: {store}/{key}")

def seed():
    shell(f"am force-stop {PKG}")
    shell(f"run-as {PKG} mkdir -p shared_prefs")
    for store, (key, value, is_set) in FIXTURES.items():
        root = ET.Element("map")
        if is_set:
            ET.SubElement(ET.SubElement(root, "set", name=key), "string").text = value
        else:
            ET.SubElement(root, "string", name=key).text = value
        shell(f"run-as {PKG} sh -c 'cat > shared_prefs/{store}.xml'", ET.tostring(root, encoding="unicode"))

def main():
    require(len(sys.argv) == 3, "Usage: qa-direct-debug-upgrade.py BASELINE CANDIDATE")
    require(os.environ.get("GITHUB_ACTIONS") == "true", "Only run on isolated CI")
    require(shell("getprop ro.kernel.qemu") == "1", "Expected an Android emulator")
    require(shell("getprop ro.build.version.sdk") == "36", "Expected Android 16")
    require(not shell(f"pm path {PKG} || true"), "Baseline requires a clean CI emulator")
    before, after = map(Path, sys.argv[1:])
    require(inspect(before, 49) == inspect(after, 50), "Not a same-signer update")
    shell("svc wifi disable")
    shell("svc data disable")
    require("Success" in adb("install", str(before), limit=60), "Baseline install did not succeed")
    seed()
    assess_fixtures()
    require("Success" in adb("install", "-r", str(after), limit=60), "In-place update did not succeed")
    require(re.search(r"\bversionCode=50\b", shell(f"dumpsys package {PKG}")) is not None,
            "Candidate version not installed")
    activity = shell(f"am start -W -n {PKG}/com.safenest.app.MainActivity")
    require("Status: ok" in activity and "Error" not in activity, "Candidate did not launch")
    for _ in range(8):
        dump = shell("uiautomator dump /sdcard/safenest-upgrade.xml >/dev/null && cat /sdcard/safenest-upgrade.xml")
        if "পুনরুদ্ধার" in dump and "অগ্রগতি" in dump:
            break
        time.sleep(2)
    else:
        raise RuntimeError("Cold launch did not display Bangla navigation")
    assess_fixtures()
    print("PASS: Bangla navigation rendered; support note and personal rule retained on disk. Debug only.")

if __name__ == "__main__":
    try:
        main()
    except subprocess.CalledProcessError as error:
        print((error.stdout or "")[-1500:], file=sys.stderr)
        print((error.stderr or "")[-1500:], file=sys.stderr)
        raise
