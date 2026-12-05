"""Follow emulator_smoke.py on the same disposable emulator. Changes only its clock."""
from emulator_smoke import adb, pkg, label, tap, has
from datetime import datetime
import time

original = int(adb("shell", "date", "+%s").strip())
started = time.monotonic()
auto = adb("shell","settings","get","global","auto_time").strip()
day, zone = adb("shell","date","+%Y-%m-%d,%z").strip().split(",")
def epoch(clock):
    return str(int(datetime.strptime(day+" "+clock+" "+zone,"%Y-%m-%d %H:%M:%S %z").timestamp()*1000))

try:
    adb("shell","settings","put","global","auto_time","0")
    adb("shell","cmd","alarm","set-time",epoch("21:50:00"))
    adb("shell","am","start","-W","-n",pkg+"/.MainActivity")
    tap(has("标记完成 Words20"))
    label("待完成 · 1")
    tap(has("✧ 愿望"))
    tap(has("已实现 · 1"))
    tap(has("撤销完成 ReadBook"))
    tap(has("☀ 今日"))
    adb("shell","input","keyevent","KEYCODE_HOME")
    adb("shell","cmd","alarm","set-time",epoch("21:59:58"))
    for attempt in range(30):
        time.sleep(3)
        keys = adb("shell","cmd","notification","list")
        active = [k for k in keys.splitlines() if k.split("|")[1:3] == [pkg, "1"]]
        if len(active) == 2:
            details = [adb("shell","cmd","notification","get", "'"+k+"'") for k in active]
            merged = "\n".join(details)
            assert "ReadDaily" in merged and "ReadBook" in merged and "Words20" not in merged, merged
            assert "早期、中期、晚期" in merged, merged
            print("PASS: background evening alarm, completed daily suppressed, habit reminded, coincident wish stages merged")
            break
    else:
        raise AssertionError("Active notifications: "+keys)
finally:
    adb("shell","cmd","alarm","set-time",str(int((original+time.monotonic()-started)*1000)))
    adb("shell","settings","put","global","auto_time",auto)
