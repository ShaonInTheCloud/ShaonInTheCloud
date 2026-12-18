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

PAID = "safenest_paid_commitment"
SERVER_ANCHOR = 1_798_000_000_000
WINDOW_MS = 90_000

def uptime_ms():
    return int(float(shell("cat /proc/uptime").split()[0]) * 1000)

def seed_cutoff():
    # A synthetic previously consented term, on a fresh isolated debug app.
    # No account, payment, VPN consent, device owner, or network call.
    boot = int(shell("settings get global boot_count"))
    elapsed = uptime_ms()
    require(boot >= 0 and elapsed > 0, "Invalid emulator boot clock")
    ends = SERVER_ANCHOR + WINDOW_MS
    fields = {
        "id": ("string", "qa-only-window"),
        "user": ("string", "qa-only-user"),
        "plan": ("string", "qa-only-plan"),
        "starts": ("long", SERVER_ANCHOR - 1000),
        "ends": ("long", ends),
        "server_anchor": ("long", SERVER_ANCHOR),
        "elapsed_anchor": ("long", elapsed),
        "high_water": ("long", SERVER_ANCHOR),
        "boot": ("int", boot),
        "committed": ("boolean", "true"),
    }
    doc = ET.Element("map")
    for key, (kind, value) in fields.items():
        entry = ET.SubElement(doc, kind, name=key)
        if kind == "string":
            entry.text = str(value)
        else:
            entry.set("value", str(value))
    shell(f"run-as {PKG} sh -c 'cat > shared_prefs/{PAID}.xml'",
          ET.tostring(doc, encoding="unicode"))
    return elapsed + WINDOW_MS, ends

def assess_cutoff(expected_ends):
    doc = ET.fromstring(shell(f"run-as {PKG} cat shared_prefs/{PAID}.xml"))
    end = doc.find("./long[@name='ends']")
    state = doc.find("./boolean[@name='committed']")
    require(end is not None and end.get("value") == str(expected_ends),
            "Consented cutoff changed or was lost on update")
    require(state is not None and state.get("value") in ("true", "false"),
            "Missing committed state")
    return state.get("value") == "true"

def await_cutoff(deadline, expected_ends):
    remaining = deadline - uptime_ms()
    require(remaining > 8000, "Upgrade took too long to check the still-active term")
    require(assess_cutoff(expected_ends), "Commitment cleared before expiration")
    time_limit = time.monotonic() + (remaining + 18000) / 1000
    while time.monotonic() < time_limit:
        before_check = uptime_ms()
        active = assess_cutoff(expected_ends)
        after_check = uptime_ms()
        if not active:
            require(after_check >= deadline - 1000 and before_check <= deadline + 15000,
                    "Commitment cleared outside the expected cutoff interval")
            print("PASS: synthetic commitment kept its cutoff through upgrade and cleared after expiry.")
            return
        time.sleep(2)
    raise RuntimeError("Expired commitment did not clear during foreground monitoring")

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
    deadline, ends = seed_cutoff()
    require(assess_cutoff(ends), "Baseline synthetic term was not committed")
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
    await_cutoff(deadline, ends)

if __name__ == "__main__":
    try:
        main()
    except subprocess.CalledProcessError as error:
        print((error.stdout or "")[-1500:], file=sys.stderr)
        print((error.stderr or "")[-1500:], file=sys.stderr)
        raise
