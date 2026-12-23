"""After SegmentTest, verify an actual daily reminder after process death and deep idle."""
import argparse
import re
import subprocess
import time
from datetime import datetime, timedelta

parser=argparse.ArgumentParser()
parser.add_argument("--adb",required=True)
parser.add_argument("--serial",required=True)
args=parser.parse_args()
def adb(*cmd,check=True):
    p=subprocess.run([args.adb,"-s",args.serial,*cmd],capture_output=True,encoding="utf-8",errors="replace",check=check)
    return p.stdout.strip()

pkg="app.daliylist"
original=int(adb("shell","date","+%s"))
start=time.monotonic()
automatic=adb("shell","settings","get","global","auto_time")
zone=datetime.strptime(adb("shell","date","+%z"),"%z").tzinfo
scheduled=(datetime.fromtimestamp(original,zone)+timedelta(days=3)).replace(hour=9,minute=0,second=0,microsecond=0)
try:
    adb("shell","settings","put","global","auto_time","0")
    adb("shell","am","force-stop",pkg)
    adb("shell","cmd","alarm","set-time",str(int(scheduled.timestamp()-60)*1000))
    adb("shell","input","keyevent","KEYCODE_WAKEUP")
    adb("shell","wm","dismiss-keyguard")
    adb("shell","am","start","-W","-n",pkg+"/.MainActivity")
    alarms=adb("shell","dumpsys","alarm")
    assert pkg+"/.Reminder" in alarms, "No task alarm registered"
    adb("shell","input","keyevent","KEYCODE_APP_SWITCH")
    time.sleep(1.7)
    dims=re.search(r"(\d+)x(\d+)",adb("shell","wm","size"))
    w,h=map(int,dims.groups())
    adb("shell","input","swipe",str(w//2),str(h//2),str(w//2),"30","180")
    adb("shell","input","keyevent","KEYCODE_HOME")
    time.sleep(1.5)
    adb("shell","am","stop-app","--user","0",pkg)
    time.sleep(1)
    assert not adb("shell","pidof",pkg,check=False),"Package still running"
    recent=adb("shell","dumpsys","activity","recents")
    removed=not any(pkg in line and "Recent #" in line for line in recent.splitlines())
    adb("shell","dumpsys","battery","unplug")
    adb("shell","input","keyevent","KEYCODE_SLEEP")
    idle=adb("shell","dumpsys","deviceidle","force-idle")
    print(idle,flush=True)
    print("Process absent; recent task removed:",removed,flush=True)
    for _ in range(48):
        keys=adb("shell","cmd","notification","list").splitlines()
        for k in keys:
            if k.split("|")[1:3]!=[pkg,"1"]:continue
            detail=adb("shell","cmd","notification","get","'"+k+"'")
            if "Water1500" in detail and "Part 1" in detail:
                when=re.search(r"when=(\d{13})",detail)
                if when and int(when[1])>=int(scheduled.timestamp())*1000:
                    print("PASS: real 09:00 water reminder after process death and idle, delay",
                          int(when[1])//1000-int(scheduled.timestamp()),"seconds",flush=True)
                    raise SystemExit(0)
        time.sleep(2)
    raise AssertionError("No fresh 09:00 water notification")
finally:
    adb("shell","dumpsys","deviceidle","unforce",check=False)
    adb("shell","dumpsys","battery","reset",check=False)
    adb("shell","input","keyevent","KEYCODE_WAKEUP",check=False)
    adb("shell","cmd","alarm","set-time",str(int((original+time.monotonic()-start)*1000)),check=False)
    adb("shell","settings","put","global","auto_time",automatic,check=False)
