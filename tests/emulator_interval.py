"""Run on a disposable emulator, daytime, with v1 smoke fixtures upgraded to v2."""
from datetime import datetime, timedelta
import time
from emulator_smoke import adb, pkg, nodes, label, has, tap

def visible(text):
    return next((node.attrib for node in nodes() if text in (node.get("text"),node.get("content-desc"))),None)

def scroll_form():
    adb("shell","input","swipe","500","2020","500","800","380")
    time.sleep(.4)

def lower(text):
    scroll_form()
    for _ in range(4):
        node=visible(text)
        if node: return node
        scroll_form()
    raise AssertionError(text)

def launch():
    adb("shell","am","start","-W","-n",pkg+"/.MainActivity")

def notification(title):
    keys=adb("shell","cmd","notification","list").splitlines()
    for key in keys:
        if key.split("|")[1:3]!=[pkg,"1"]: continue
        detail=adb("shell","cmd","notification","get","'"+key+"'")
        if "android.text=String ("+title+")" in detail: return detail
    return ""

original=int(adb("shell","date","+%s").strip())
started=time.monotonic()
auto=adb("shell","settings","get","global","auto_time").strip()
day=datetime.strptime(adb("shell","date","+%Y-%m-%d,%z").strip(),"%Y-%m-%d,%z")
def clock(days,hour,minute=0,second=0):
    stamp=(day+timedelta(days=days)).replace(hour=hour,minute=minute,second=second)
    adb("shell","cmd","alarm","set-time",str(int(stamp.timestamp()*1000)))
    time.sleep(.7)

title="IntervalExercise"
try:
    adb("shell","settings","put","global","auto_time","0")
    clock(0,8)
    adb("shell","am","force-stop",pkg)
    launch()
    label("Words20")
    has("22:00")
    tap(has("✧ 愿望"))
    has("已实现 · 1")
    tap(has("☀ 今日"))
    tap(label("＋ 添加"))
    name=next(n.attrib for n in nodes() if n.get("class")=="android.widget.EditText")
    tap(name)
    adb("shell","input","text",title)
    adb("shell","input","keyevent","4")
    tap(label("每天"))
    tap(label("按天间隔"))
    has("首次 "+(day+timedelta(days=3)).strftime("%Y-%m-%d"))
    # Keep the fixed 09:00 slot, replace 22:00 by two editable times.
    tap(lower("移除提醒时间"))
    lower("最晚提醒 09:00 · 最多 3 个时间")
    tap(lower("＋ 添加提醒时间"))
    lower("最晚提醒 12:00 · 最多 3 个时间")
    tap(lower("＋ 添加提醒时间"))
    lower("最晚提醒 18:00 · 最多 3 个时间")
    assert lower("＋ 添加提醒时间")["enabled"]=="false"
    tap(lower("保存清单"))
    assert visible(title) is None
    tap(label("管理清单"))
    label(title)
    has("09:00 / 12:00 / 18:00")
    tap(has("☀ 今日"))
    adb("shell","input","keyevent","KEYCODE_HOME")
    clock(2,10)
    launch()
    assert visible(title) is None
    adb("shell","input","keyevent","KEYCODE_HOME")
    clock(3,8,59,56)
    for _ in range(35):
        if "已加入今日清单" in notification(title): break
        time.sleep(2)
    else: raise AssertionError("09:00 arrival was not delivered")
    launch()
    label(title)
    adb("shell","input","keyevent","KEYCODE_HOME")
    clock(3,12,1)
    assert "今日清单还有一项待完成" in notification(title)
    launch()
    tap(has("标记完成 "+title))
    adb("shell","input","keyevent","KEYCODE_HOME")
    clock(3,18,1)
    assert not notification(title)
    clock(6,10)
    launch()
    label(title)
    has("标记完成 "+title)
    print("PASS: upgrade, saved interval, 3-slot limit, custom latest, non-due day, 09:00 arrival, next slot, completion suppression and next recurrence")
finally:
    adb("shell","cmd","alarm","set-time",str(int((original+time.monotonic()-started)*1000)))
    adb("shell","settings","put","global","auto_time",auto)
