"""Run against a fresh, disposable emulator with the APK installed and notification permission granted."""
import argparse
import re
import subprocess
import time
import xml.etree.ElementTree as ET

parser = argparse.ArgumentParser()
parser.add_argument("--adb", default="adb")
args = parser.parse_args()
pkg = "app.daliylist"

def adb(*parts):
    return subprocess.check_output([args.adb, "-e", *parts], encoding="utf-8", errors="replace")

def nodes():
    adb("shell", "uiautomator", "dump", "/sdcard/daliylist-test.xml")
    return ET.fromstring(adb("shell", "cat", "/sdcard/daliylist-test.xml")).iter("node")

def find(test):
    for attempt in range(3):
        current = list(nodes())
        for node in current:
            if test(node.attrib):
                return node.attrib
    raise AssertionError([n.get("text") for n in current])

def tap(node):
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", node["bounds"]))
    adb("shell", "input", "tap", str((x1+x2)//2), str((y1+y2)//2))
    time.sleep(.4)

def label(s):
    return find(lambda n: n["text"] == s or n["content-desc"] == s)

def has(s):
    return find(lambda n: s in n["text"] or s in n["content-desc"])

def create(title):
    tap(label("＋ 添加"))
    tap(find(lambda n: n["class"] == "android.widget.EditText"))
    adb("shell", "input", "text", title)
    adb("shell", "input", "keyevent", "4")
    time.sleep(.4)
    tap(label("保存清单"))
    label(title)

if __name__ == '__main__':
    adb("shell", "am", "force-stop", pkg)
    adb("shell", "am", "start", "-W", "-n", pkg+"/.MainActivity")
    create("Words20")
    tap(has("标记完成 Words20"))
    label("今天的清单已全部完成。")
    tap(has("今日已完成 · 1"))
    tap(has("撤销完成 Words20"))
    label("待完成 · 1")
    tap(has("↻ 习惯"))
    create("ReadDaily")
    has("0 / 21 天")
    tap(has("☀ 今日"))
    label("待完成 · 2")
    tap(has("✧ 愿望"))
    create("ReadBook")
    tap(has("标记完成 ReadBook"))
    has("已实现 · 1")
    adb("shell", "am", "force-stop", pkg)
    adb("shell", "am", "start", "-W", "-n", pkg+"/.MainActivity")
    label("待完成 · 2")
    print("PASS: daily completion and undo, 21-day habit, wish completion, relaunch persistence")
