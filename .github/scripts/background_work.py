#!/usr/bin/env python3
"""Processor time of PBar during a song, with the screen on and off: current stable against this build.

The same with a player that tells its place four times a second, which also counts how often the
bar is drawn. Then the bar has to follow a jump and disappear with a pause.

A probe app plays a silent three-minute song while a notification arrives every second, as on a
busy phone. Afterwards the song changes with the screen off, and Home must show the new one.
"""
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from reliability import assert_quit, record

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


def play(song, extra=""):
    shell(f"am start -W --activity-clear-task -n dev.n2k02.probe/.ProbeActivity --es song '{song}' {extra}")


def frames():
    return int(re.search(r"Total frames rendered: (\d+)", shell(f"dumpsys gfxinfo {PACKAGE}")).group(1))


def chatty(name):
    """Processor time and draws a second during a song whose player keeps telling where it is."""
    play("Chatty song", "--ez chatty true")
    time.sleep(10)
    before, drawn, start = ticks(), frames(), time.monotonic()
    time.sleep(SECONDS)
    seconds = time.monotonic() - start
    result = (ticks() - before) * 10 / seconds, (frames() - drawn) / seconds
    if not overlay():
        raise SystemExit(f"::error::{name}: the bar is not on the screen during the chatty song")
    print(f"{name}, chatty player: {result[0]:.1f} ms a second, drawn {result[1]:.1f} times a second", flush=True)
    return result


def stored(key):
    text = shell(f"cat /data/data/{PACKAGE}/shared_prefs/pbar.xml")
    found = re.search(rf'name="{key}"(?: value="([^"]*)"|>([^<]*)<)', text)
    return found and (found.group(1) or found.group(2))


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
    shell("input keyevent WAKEUP; wm dismiss-keyguard")
    return on, off, *chatty(name)


adb("root", check=False)
time.sleep(3)
adb("wait-for-device")
old = run("current stable", OLD)
new = run("this build", NEW)

play("Chatty song", "--ez chatty true --ei at 90000")
time.sleep(3)
place = int(stored("signal_raw_position") or 0)
if place < 90_000 or not overlay():
    raise SystemExit(f"::error::The bar did not follow a jump to 1:30: {place}")
play("Short clip", "--ei length 30000 --ei hop 200")
time.sleep(7)
place = int(stored("signal_raw_position") or 0)
if not 3_000 <= place <= 6_000:
    raise SystemExit(f"::error::A jump of 0.2 s in a clip of 30 s, which is 7 pixels, was not shown: {place}")
print("ok: a small jump in a short clip is shown")
# A player can remain STATE_PLAYING at its endpoint. Once no pixel can move,
# the overlay must stop self-scheduling, but a new seek must resume drawing.
play("Endpoint", "--ei length 10000 --ei at 9900")
time.sleep(5)
at_end = frames()
time.sleep(5)
endpoint_draws = frames() - at_end
if endpoint_draws > 5:
    raise SystemExit(f"::error::Completed media keeps drawing: {endpoint_draws} draws in 5 seconds")
play("Endpoint", "--ei length 10000 --ei at 1000")
time.sleep(2)
after_seek = frames()
time.sleep(2)
if frames() <= after_seek or not overlay():
    raise SystemExit("::error::A seek away from completion did not restart drawing")
print(f"Endpoint draws in 5 seconds: {endpoint_draws}; seek restarts visible progress")
play("Chatty song", "--ei at 95000 --ez paused true")
time.sleep(3)
if overlay() or stored("has_signal") != "false":
    raise SystemExit("::error::The bar stayed after a pause")
print("ok: the bar follows a jump and goes with a pause")
shell("input keyevent HOME; input keyevent SLEEP")
time.sleep(2)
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
if new[0] > max(old[0] * 1.2, 20):
    raise SystemExit("::error::More work with the screen on than the current stable")
# The bar has 1080 pixels for three minutes, so six draws a second show every step.
if new[3] > 10:
    raise SystemExit("::error::The bar is drawn more often than it can move")
if new[2] > 25:
    raise SystemExit("::error::A player that repeats itself keeps PBar busy")
# Actual Quit from the active media page; leave the OS-owned listener binding alone.
record(sys.argv[4], "background-work", {
    "stable": dict(zip(("screen_on_cpu_ms_s", "screen_off_cpu_ms_s", "chatty_cpu_ms_s", "chatty_draws_s"), old)),
    "candidate": dict(zip(("screen_on_cpu_ms_s", "screen_off_cpu_ms_s", "chatty_cpu_ms_s", "chatty_draws_s"), new)),
    "measurement_seconds": SECONDS, "note": "Emulator process CPU proxy, not battery drain"
})
shell("uiautomator dump /sdcard/quit-ui.xml")
root = ET.fromstring(shell("cat /sdcard/quit-ui.xml"))
buttons = [node for node in root.iter("node") if "Quit" in (node.get("text"), node.get("content-desc"))]
if not buttons:
    raise AssertionError("Quit control missing")
x1, y1, x2, y2 = map(int, re.findall(r"\d+", buttons[-1].get("bounds")))
shell(f"input tap {(x1+x2)//2} {(y1+y2)//2}")
assert_quit(shell, PACKAGE, ("PBarForegroundService", "PBarPowerRecoveryJobService"), extra=lambda: not overlay() and stored("quit_requested") == "true" and stored("overlay_enabled") == "false")
# A new signal from the external probe must not restart a Quit app.
play("After Quit")
time.sleep(4)
assert_quit(shell, PACKAGE, ("PBarForegroundService", "PBarPowerRecoveryJobService"), extra=lambda: not overlay() and stored("quit_requested") == "true" and stored("overlay_enabled") == "false")
print("Background work check passed")
