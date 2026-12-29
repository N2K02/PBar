#!/usr/bin/env python3
"""Processor time of PBar during a song, with the screen on and off: current stable against this build.

A probe app plays a silent three-minute song while a notification arrives every second, as on a
busy phone. Afterwards the song changes with the screen off, and Home must show the new one.
"""
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

OLD, NEW, PROBE = sys.argv[1:4]
PACKAGE = "com.n2k02.pbar"
LISTENER = f"{PACKAGE}/{PACKAGE}.ProgressNotificationListener"
SECONDS = 40


def adb(*args, check=True):
    done = subprocess.run(["adb", *args], capture_output=True, text=True, errors="replace", timeout=180)
    if check and done.returncode:
        raise SystemExit(f"::error::adb {' '.join(args)}: {done.stdout[-400:]} {done.stderr[-400:]}")
    return done.stdout


def shell(command, check=True):
    return adb("shell", command, check=check)


def play(song):
    shell(f"am start -W -n dev.n2k02.probe/.ProbeActivity --es song '{song}'")


def ticks():
    pid = shell(f"pidof {PACKAGE}").split()[0]
    fields = shell(f"cat /proc/{pid}/stat").rsplit(")", 1)[1].split()
    return int(fields[11]) + int(fields[12])


def measure():
    """Milliseconds of processor time a second while a notification arrives every second."""
    time.sleep(5)
    before, start = ticks(), time.monotonic()
    while time.monotonic() - start < SECONDS:
        shell(f"cmd notification post work 'Message {time.monotonic()}'")
        time.sleep(1)
    return (ticks() - before) * 10 / (time.monotonic() - start)


def shown():
    shell("uiautomator dump /sdcard/work.xml", check=False)
    text = shell("cat /sdcard/work.xml", check=False)
    try:
        return " | ".join(n.get("text") for n in ET.fromstring(text[text.index("<"):]).iter("node") if n.get("text"))
    except (ValueError, ET.ParseError):
        return ""


def overlay():
    """True while the bar's own window is on the screen."""
    windows = shell("dumpsys window windows")
    blocks = re.split(r"\n  Window #", windows)
    return any("APPLICATION_OVERLAY" in b and PACKAGE in b.split("\n")[0] for b in blocks)


def run(name, apk):
    adb("uninstall", PACKAGE, check=False)
    adb("install", "--no-streaming", apk)
    shell(f"appops set {PACKAGE} SYSTEM_ALERT_WINDOW allow")
    shell(f"cmd notification allow_listener {LISTENER}")
    shell("input keyevent WAKEUP; wm dismiss-keyguard")
    shell(f"monkey -p {PACKAGE} -c android.intent.category.LAUNCHER 1")
    time.sleep(6)
    play("Day song")
    shell("input keyevent HOME")
    on = measure()
    if not overlay():
        raise SystemExit(f"::error::{name}: the bar is not on the screen during the song")
    play("Day song")
    shell("input keyevent HOME; input keyevent SLEEP")
    off = measure()
    print(f"{name}: {on:.1f} ms a second with the screen on, {off:.1f} ms with it off", flush=True)
    return on, off


old = run("current stable", OLD)
new = run("this build", NEW)
play("Night song")
time.sleep(2)
shell("input keyevent WAKEUP; wm dismiss-keyguard")
time.sleep(2)
if not overlay():
    raise SystemExit("::error::The bar did not come back with the screen")
shell(f"monkey -p {PACKAGE} -c android.intent.category.LAUNCHER 1")
time.sleep(6)
text = shown()
if "Night song" not in text or "Probe artist" not in text:
    raise SystemExit(f"::error::Home does not show the song that started with the screen off: {text}")
print("ok: a song that started with the screen off is shown when it comes back")
if PACKAGE in adb("logcat", "-b", "crash", "-d", check=False):
    raise SystemExit("::error::PBar crashed")
# Android counts in steps of 10 ms, too coarse to compare the few milliseconds of screen-off work.
if new[1] > 3:
    raise SystemExit("::error::PBar keeps working with the screen off")
if new[0] > old[0] * 0.9:
    raise SystemExit("::error::No saving with the screen on")
print("Background work check passed")
