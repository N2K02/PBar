#!/usr/bin/env python3
"""Install the current stable APK, update it in place to this commit's R8 release build, and use it.

Everything runs on a throwaway emulator. Both APKs carry the same throwaway test key, so the
update keeps the app's data like a real one. The check fails when the app crashes, stops
responding, closes, or does not show a page that the settings file names.
"""
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from reliability import capture_layout, cold_start_baseline, quickstep_wait_node, app_card_title_node, owned_palette_ready
from neutral_screenshot import assert_neutral_dark, platform_roles, assert_system_selected, assert_actual_progress_role, platform_max_overlay_opacity, two_system_palettes

CONFIG = json.loads(Path(sys.argv[1]).read_text())
OLD_APK, NEW_APK = sys.argv[2], sys.argv[3]
OUT = Path(sys.argv[4])
HELPERS = sys.argv[5:]
OUT.mkdir(parents=True, exist_ok=True)
PACKAGE = CONFIG["package"]


def adb(*args, check=True, binary=False, timeout=120):
    result = subprocess.run(["adb", *args], capture_output=True, timeout=timeout)
    if check and result.returncode:
        raise SystemExit(f"adb {' '.join(args)} failed: {result.stdout[-800:]!r} {result.stderr[-800:]!r}")
    return result.stdout if binary else result.stdout.decode(errors="replace")


def shell(command, check=True, **kw):
    return adb("shell", command, check=check, **kw)


def running():
    return bool(shell(f"pidof {PACKAGE}", check=False).strip())


def assert_healthy(step):
    crashes = adb("logcat", "-b", "crash", "-d", check=False)
    system = adb("logcat", "-b", "system", "-d", check=False)
    if PACKAGE in crashes or f"ANR in {PACKAGE}" in system:
        print(crashes[-6000:])
        raise SystemExit(f"{step}: the app crashed or stopped responding")
    if not running():
        raise SystemExit(f"{step}: the app is not running")
    print(f"ok: {step}")


def screenshot(name):
    (OUT / f"{name}.png").write_bytes(adb("exec-out", "screencap", "-p", binary=True))

def owned_screenshot(name):
    # Actual prior signed screenshots 01-start had an unrelated Quickstep ANR
    # scrim covering PBar. Never treat dimmed pixels as palette evidence; only
    # recover the exact known launcher dialog and re-check tested app health.
    for _ in range(5):
        assert_healthy("before owned palette screenshot")
        visible=nodes()
        dialog=quickstep_wait_node(visible)
        if dialog is not None:
            x1,y1,x2,y2=map(int,re.findall(r"\d+",dialog.get("bounds")))
            shell(f"input tap {(x1+x2)//2} {(y1+y2)//2}")
            time.sleep(3)
            launch(3)
            continue
        if any((n.get("text") or "").endswith("isn't responding") for n in visible):
            raise AssertionError("Unexpected ANR dialog, cannot prove owned screenshot")
        activity=shell("dumpsys activity activities")
        if owned_palette_ready(visible,activity,PACKAGE):
            screenshot(name)
            return
        time.sleep(2)
    screenshot(name+"-not-owned")
    raise AssertionError("Actual PBar palette screen never became unobscured")


def nodes():
    for _ in range(4):
        shell("rm -f /sdcard/ui.xml; uiautomator dump /sdcard/ui.xml", check=False)
        text = shell("cat /sdcard/ui.xml", check=False)
        try:
            return list(ET.fromstring(text[text.index("<"):]).iter("node"))
        except (ValueError, ET.ParseError):
            time.sleep(2)
    return []


def find(label):
    matches = [n for n in nodes() if any((value or "").split("\n", 1)[0] == label for value in (n.get("text"), n.get("content-desc")))]
    # The bottom bar and the header can share a word; the last match is the one in the bar.
    return matches[-1] if matches else None


def wait_for(label, scroll=False):
    for attempt in range(8):
        node = find(label)
        if node is not None:
            return node
        dialog = quickstep_wait_node(nodes())
        if dialog is not None:
            assert_healthy("dialog about Quickstep, not PBar")
            x1, y1, x2, y2 = map(int, re.findall(r"\d+", dialog.get("bounds")))
            shell(f"input tap {(x1 + x2) // 2} {(y1 + y2) // 2}")
            time.sleep(3)
            launch(3)
        elif scroll and attempt >= 1:
            width, height = map(int, re.findall(r"(\d+)x(\d+)", shell("wm size"))[-1])
            shell(f"input swipe {width // 2} {height * 7 // 10} {width // 2} {height * 4 // 10} 300")
        time.sleep(1.5)
    screenshot("missing")
    seen = sorted({n.get("text") for n in nodes() if n.get("text")})
    raise SystemExit(f"'{label}' is not on the screen. Visible: {seen}")


def screen_text():
    return " | ".join(n.get("text") for n in nodes() if n.get("text"))


def wait_for_text(contains, absent, step):
    text = ""
    for _ in range(8):
        text = screen_text()
        if all(c in text for c in contains) and not any(a in text for a in absent):
            return
        time.sleep(1)
    raise SystemExit(f"{step}: expected {contains}, not {absent}. Visible: {text}")


def tap(label):
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", wait_for(label, scroll=True).get("bounds")))
    shell(f"input tap {(x1 + x2) // 2} {(y1 + y2) // 2}")
    time.sleep(2)


def tap_app_card(label):
    for _ in range(8):
        node = app_card_title_node(nodes(), PACKAGE, label)
        if node is not None:
            x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds")))
            shell(f"input tap {(x1 + x2) // 2} {(y1 + y2) // 2}")
            time.sleep(2)
            return
        width, height = map(int, re.findall(r"(\d+)x(\d+)", shell("wm size"))[-1])
        shell(f"input swipe {width // 2} {height * 7 // 10} {width // 2} {height * 3 // 10} 350")
        time.sleep(1.5)
    screenshot("missing-app-card")
    raise SystemExit(f"Actual installed app card {label!r} is not visible/selectable")

def launch(settle=8):
    shell(f"am start -W -n {PACKAGE}/.MainActivity")
    time.sleep(settle)


def install(apk, *flags):
    adb("install", "--no-streaming", *flags, apk, timeout=300)


adb("wait-for-device")
# A slow emulator can report its own launcher as not responding and cover the app with a dialog.
# Faults of the tested app are read from the logs, so hiding dialogs hides none of them.
shell("settings put global hide_error_dialogs 1")
shell("settings put global window_animation_scale 0; settings put global transition_animation_scale 0")
adb("logcat", "-c", check=False)

if OLD_APK != "-":
    install(OLD_APK)
    for command in CONFIG.get("setup", []):
        shell(command, check=False)
    launch()
    assert_healthy("current stable starts")
    screenshot("00-stable")
    install(NEW_APK, "-r")
else:
    install(NEW_APK)
permissions=shell(f"dumpsys package {PACKAGE}")
assert "android.permission.POST_NOTIFICATIONS" not in permissions,"Manual updater added an unwanted notification permission"
assert "moe.shizuku.manager.permission.API_V23" not in permissions,"Manual updater added an unwanted Shizuku permission"
for helper in HELPERS:
    install(helper, "-g")
for command in CONFIG.get("setup", []):
    shell(command, check=False)

adb("logcat", "-c", check=False)
shell("cmd uimode night no")
launch()
assert_healthy("release build starts after the update")
owned_screenshot("01-start")
assert_system_selected(OUT / "01-start.png",platform_roles(PACKAGE))
def palette_capture(index):
    launch(3); tap("Home")
    name=f"01-palette-{index}"
    owned_screenshot(name)
    return OUT/(name+".png")
two_system_palettes(PACKAGE,palette_capture)
launch(3)

# Fresh test install has no per-app/global override. Demo uses the fallback
# shared system role and must render a real horizontal overlay at the top edge.
tap("Settings"); tap("Appearance"); tap("Test progress for 10 seconds")
owned_screenshot("01b-system-progress-light")
assert_actual_progress_role(OUT / "01b-system-progress-light.png",platform_roles(PACKAGE), platform_max_overlay_opacity())
tap("Home")
time.sleep(10) # demo expires before normal notification regression fixtures

for number, path in enumerate(CONFIG["pages"], start=2):
    for command in path.get("shell", []):
        shell(command)
        time.sleep(1)
    if path.get("launch"):
        launch(2)
    for label in path.get("tap", []):
        tap(label)
    for label in path.get("expect", []):
        wait_for(label, scroll=True)
    if "contains" in path or "absent" in path:
        wait_for_text(path.get("contains", []), path.get("absent", []), path["name"])
    screenshot(f"{number:02d}-{re.sub('[^a-z0-9]+', '-', path['name'].lower())}")
    assert_healthy(path["name"])
    for _ in range(path.get("back", 0)):
        shell("input keyevent BACK")
        time.sleep(1.5)

assert "Native progress session active" in adb("logcat", "-d", "-s", "PBar"), "Real notification did not use native ETA session"

shell("settings put system accelerometer_rotation 0; settings put system user_rotation 1")
time.sleep(5)
assert_healthy("rotation")
screenshot("90-landscape")
shell("settings put system user_rotation 0")
shell("cmd uimode night yes")
time.sleep(4)
assert_healthy("dark theme")
screenshot("91-dark")
shell("input keyevent HOME")
time.sleep(2)
launch()
assert_healthy("return to the app")
shell("settings put system font_scale 1.3")
try:
    time.sleep(4)
    tap("Home")
    owned_screenshot("92-dark-large-home")
    capture_layout(adb, shell, PACKAGE, OUT, "92-dark-large-home", ["Home","Settings","Quit"], ("Home", "PBar"))
    tap("Settings")
    owned_screenshot("93-dark-large-settings")
    capture_layout(adb, shell, PACKAGE, OUT, "93-dark-large-settings", ["Home","Settings","Quit"], ("Settings", "PBar"))
    wait_for("General", scroll=True)
    wait_for("App", scroll=True)
    tap("Appearance")
    wait_for("Live preview", scroll=True)
    owned_screenshot("94-dark-large-appearance")
    tap("Test progress for 10 seconds")
    owned_screenshot("94b-system-progress-dark")
    assert_actual_progress_role(OUT / "94b-system-progress-dark.png",platform_roles(PACKAGE), platform_max_overlay_opacity())
    time.sleep(10)
    shell("input keyevent BACK")
    time.sleep(1.5)
    tap("Apps")
    wait_for("Find apps automatically", scroll=True)
    owned_screenshot("95-dark-large-apps")
    tap("Search apps")
    shell("input text Probe")
    time.sleep(2)
    shell("input keyevent BACK")  # dismiss search keyboard while staying in Apps
    time.sleep(1.5)
    wait_for("Home")  # bottom navigation is visible again after dismissing IME
    wait_for("Search apps", scroll=True)
    tap_app_card("Probe")  # synthetic helper; the typed value is not an app card.
    wait_for("Track progress", scroll=True)
    wait_for("Customize app", scroll=True)
    owned_screenshot("95b-dark-large-customize-app")
    shell("input keyevent BACK")
    time.sleep(1.5)
    shell("input keyevent BACK")
    time.sleep(1.5)
    tap("Permissions")
    wait_for("Notification access", scroll=True)
    owned_screenshot("96-dark-large-permissions")
    shell("input keyevent BACK")
    time.sleep(1.5)
    tap("About & updates")
    wait_for("Experimental updates", scroll=True)
    owned_screenshot("97-dark-neutral-updates")
    roles = platform_roles(PACKAGE)
    for page in ("92-dark-large-home", "93-dark-large-settings", "94-dark-large-appearance",
                 "95-dark-large-apps", "95b-dark-large-customize-app", "96-dark-large-permissions"):
        assert_neutral_dark(OUT / (page + ".png"), platform=roles, require_selected=page in ("92-dark-large-home","93-dark-large-settings"))
    assert_neutral_dark(OUT / "97-dark-neutral-updates.png", require_group=False, platform=roles)
    tap("Home")
finally:
    shell("settings put system font_scale 1.0")
    time.sleep(3)
cold_start_baseline(shell, PACKAGE, OUT)
assert_healthy("cold startup baseline")
print("Release smoke test passed")
