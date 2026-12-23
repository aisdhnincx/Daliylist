<#
    只读诊断：判断「提醒不准时」究竟卡在哪一层。
    不修改 App 代码、不改手机设置，只读取状态并给出结论。

    用法（PowerShell 5.1 / 7 均可）：
        .\tests\diagnose_reminder.ps1
        .\tests\diagnose_reminder.ps1 -Serial <设备序列号>
        .\tests\diagnose_reminder.ps1 -Adb "C:\AndroidSDK\platform-tools\adb.exe"

    判读方法：先在 App 里打开「今日 → 提醒检查与后台测试」看一次，
    再跑本脚本；两次结果对照即可定位。
#>
param(
    [string]$Serial = "",
    [string]$Adb = ""
)

$ErrorActionPreference = "Stop"
$pkg = "app.daliylist"

function Find-Adb {
    if ($Adb) { if (Test-Path $Adb) { return $Adb } else { throw "指定的 adb 不存在: $Adb" } }
    foreach ($root in @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT, "E:\AndroidSDK")) {
        if ([string]::IsNullOrWhiteSpace($root)) { continue }
        $candidate = Join-Path $root "platform-tools\adb.exe"
        if (Test-Path $candidate) { return $candidate }
    }
    $cmd = Get-Command adb -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    throw "找不到 adb。请用 -Adb 指定 platform-tools\adb.exe 的路径。"
}

$script:adb = Find-Adb
$script:dev = @()

function Sh([string]$command) {
    $previous = $ErrorActionPreference
    $ErrorActionPreference = "SilentlyContinue"
    try { $out = & $script:adb @script:dev shell $command 2>&1 } finally { $ErrorActionPreference = $previous }
    return (($out | ForEach-Object { "$_" }) -join "`n")
}

function Say([string]$text) { Write-Host $text }
function Title([string]$text) { Write-Host ""; Write-Host "== $text ==" -ForegroundColor Cyan }
function Ok([string]$text) { Write-Host "  [正常] $text" -ForegroundColor Green }
function Bad([string]$text) { Write-Host "  [问题] $text" -ForegroundColor Red }
function Info([string]$text) { Write-Host "  $text" }

# ---------- 选设备 ----------
$devices = (& $script:adb devices) | Select-String -Pattern "\sdevice$"
if (-not $Serial) {
    if ($devices.Count -eq 0) { throw "没有已连接的设备。请开启 USB 调试并允许本机调试授权。" }
    if ($devices.Count -gt 1) { throw "连接了多台设备，请用 -Serial 指定。可用：" + (($devices | ForEach-Object { ($_.ToString() -split "\s+")[0] }) -join ", ") }
    $Serial = ($devices[0].ToString() -split "\s+")[0]
}
$script:dev = @("-s", $Serial)

Say "诊断目标：$Serial"
Say ("adb: " + $script:adb)

# ---------- 0. 设备信息 ----------
Title "0. 设备与系统"
$model   = (Sh "getprop ro.product.model").Trim()
$brand   = (Sh "getprop ro.product.brand").Trim()
$maker   = (Sh "getprop ro.product.manufacturer").Trim()
$release = (Sh "getprop ro.build.version.release").Trim()
$sdk     = (Sh "getprop ro.build.version.sdk").Trim()
$miui    = (Sh "getprop ro.miui.ui.version.name").Trim()
$coloros = (Sh "getprop ro.build.version.opporom").Trim()
$emui    = (Sh "getprop ro.build.version.emui").Trim()
$vivo    = (Sh "getprop ro.vivo.os.version").Trim()
$finger  = (Sh "getprop ro.build.fingerprint").Trim()

Info "型号: $maker $brand $model"
Info "Android $release (API $sdk)"
$romName = "原生 / 未知"
if ($miui)        { $romName = "MIUI / HyperOS $miui" }
elseif ($coloros) { $romName = "ColorOS $coloros" }
elseif ($emui)    { $romName = "EMUI / HarmonyOS $emui" }
elseif ($vivo)    { $romName = "OriginOS / Funtouch $vivo" }
elseif ($finger -match "oneplus") { $romName = "OxygenOS / ColorOS（一加）" }
elseif ($finger -match "realme")  { $romName = "realme UI（ColorOS 系）" }
elseif ($finger -match "samsung") { $romName = "One UI" }
Info "ROM: $romName"

if (-not ((Sh "pm list packages $pkg") -match [regex]::Escape($pkg))) { throw "设备上没有安装 $pkg，无法诊断。" }

# ---------- 1. 版本 ----------
Title "1. 已安装版本"
$pkgdump = Sh "dumpsys package $pkg"
$verName = ([regex]::Match($pkgdump, "versionName=(\S+)")).Groups[1].Value
$verCode = ([regex]::Match($pkgdump, "versionCode=(\d+)")).Groups[1].Value
Info "versionName=$verName versionCode=$verCode"
if ($verName -ne "1.3.0") { Info "注意：工作区源码是 1.3.0，手机上是 $verName，比对时留意。" }
$stoppedFlag = ([regex]::Match($pkgdump, "stopped=(true|false)")).Groups[1].Value
if ($stoppedFlag -eq "true") {
    Bad "应用处于「已强制停止」状态：系统已取消它的全部闹钟，收不到任何提醒，直到手动打开一次。"
    Info "常见触发：一键清理、从最近任务划掉、部分 ROM 的省电清理。"
} elseif ($stoppedFlag -eq "false") {
    Ok "应用未被强制停止（$stoppedFlag）"
}

# ---------- 2. 通知 ----------
Title "2. 通知权限"
$notif = Sh "cmd appops get $pkg POST_NOTIFICATION"
$notifOk = ($notif -match "allow")
if ($notifOk) {
    Ok "通知权限已授予"
} else {
    Bad "通知权限可能未授予：$($notif.Trim())"
    Info "修复：设置 → 应用 → daliylist → 通知 → 允许"
}
$notifDump = Sh "dumpsys notification"
$channelInfo = (@($notifDump -split "`n") | Select-String -Pattern "mId='evening'")
if ($channelInfo) {
    $imp = ([regex]::Match($channelInfo[0].ToString(), "mImportance=(\d+)")).Groups[1].Value
    Info "通知渠道 evening 重要性=$imp（0 表示被关闭，3 为默认）"
    if ($imp -eq "0") { Bad "通知渠道「清单提醒」被关闭 —— 设置 → 应用 → 通知 → 清单提醒" }
}

# ---------- 3. 精确闹钟（关键） ----------
Title "3. 精确闹钟权限（最关键）"
$exactOk = $true
if ([int]$sdk -ge 31) {
    $appop = (Sh "cmd appops get $pkg SCHEDULE_EXACT_ALARM").Trim()
    Info "appops: $appop"
    if ($appop -match "allow") {
        Ok "精确闹钟已允许（走 setAlarmClock）"
    } else {
        $exactOk = $false
        Bad "精确闹钟未允许 —— 闹钟降级为不精确，窗口可达 1 小时，Doze 下更晚。"
        Info "修复 A：设置 → 应用 → daliylist → 闹钟和提醒 → 允许"
        Info "修复 B：App 今日页顶部横幅「按设定时间提醒 · 允许精确闹钟 ›」"
        Info "修复 C：adb shell cmd appops set $pkg SCHEDULE_EXACT_ALARM allow"
    }
} else {
    Info "API < 31，精确闹钟无需单独授权"
}

# ---------- 4. 电池优化 / Doze ----------
Title "4. 电池优化与 Doze"
$idle = Sh "dumpsys deviceidle"
$state = ([regex]::Match($idle, "mState=(\w+)")).Groups[1].Value
Info "Doze 状态: $state （ACTIVE 正常，IDLE/IDLE_MAINTENANCE 为深度休眠）"
$white = Sh "dumpsys deviceidle whitelist"
$whiteOk = ($white -match [regex]::Escape($pkg))
if ($whiteOk) {
    Ok "应用已在 Doze 白名单中"
} else {
    Bad "应用不在 Doze 白名单（电池优化未豁免）"
    Info "修复：设置 → 应用 → daliylist → 电池 → 无限制 / 不受限制"
}
$powerLine = (@((Sh "dumpsys power") -split "`n") | Select-String -Pattern "mWakefulness" | Select-Object -First 1)
if ($powerLine) { Info ($powerLine.ToString().Trim()) }

# ---------- 5. 闹钟登记 ----------
Title "5. 系统里的闹钟登记"
$alarmDump = Sh "dumpsys alarm"
$lines = @($alarmDump -split "`n")
$blocks = New-Object System.Collections.ArrayList
$seen = @{}
for ($i = 0; $i -lt $lines.Count; $i++) {
    # 只认登记项：行首缩进后紧跟 tag=，历史统计里是 "type=... tag=..."
    if ($lines[$i] -notmatch "^\s+tag=") { continue }
    if ($lines[$i] -notmatch [regex]::Escape("$pkg/.Reminder")) { continue }
    $from = [Math]::Max(0, $i - 1)
    $to = $i
    while (($to + 1) -lt $lines.Count -and ($to - $from) -lt 16) {
        $next = $lines[$to + 1]
        if ($next -match "^\s*(RTC|RTC_WAKEUP|ELAPSED|ELAPSED_WAKEUP) #\d+:") { break }
        if ($next -match "Alarm Stats|Top Alarms|PendingIntent history|Recent") { break }
        $to++
    }
    $chunk = (($lines[$from..$to] -join "`n")).TrimEnd()
    $alarmId = ([regex]::Match($chunk, "Alarm\{([0-9a-f]+)")).Groups[1].Value
    if ($chunk -match "operation=" -and $alarmId -and -not $seen.ContainsKey($alarmId)) {
        $seen[$alarmId] = $true
        $null = $blocks.Add($chunk)
    }
}
$blocks = @($blocks | Select-Object -Unique)

$isAlarmClock = $false
$window = ""
if ($blocks.Count -eq 0) {
    Bad "系统里没有任何 $pkg/.Reminder 的闹钟登记"
    Info "说明 refresh() 没跑到，或者闹钟已被系统/厂商清理。"
    Info "请打开一次 App 后再跑本脚本对比；若仍为空，是登记环节的问题。"
} else {
    foreach ($block in $blocks) {
        Say "  ---"
        foreach ($line in ($block -split "`n")) { Say ("  " + $line.Trim()) }
        if ($block -match "showIntent=") { $isAlarmClock = $true }
        $w = [regex]::Match($block, "window=\+([0-9]+)h")
        if ($w.Success) { $window = $w.Groups[1].Value + " 小时" }
        $rel = [regex]::Match($block, "whenElapsed=\+([0-9]+h[0-9]+m)")
        if ($rel.Success) { Info ("距现在：" + $rel.Groups[1].Value) }
    }
    if ($isAlarmClock -and -not $window) {
        Ok "登记的是 setAlarmClock 精确闹钟（带 showIntent）"
    } else {
        $msg = "登记的是不精确闹钟"
        if ($window) { $msg += "，窗口 $window" }
        Bad $msg
    }
    $parts = $alarmDump -split "Next wake from idle"
    $wakeSection = ""
    if ($parts.Count -gt 1) {
        $wakeSection = $parts[1]
        if ($wakeSection.Length -gt 6000) { $wakeSection = $wakeSection.Substring(0, 6000) }
    }
    if ($wakeSection -match [regex]::Escape($pkg)) {
        Ok "该闹钟在「Next wake from idle」中，可在 Doze 期间唤醒设备"
    } else {
        Bad "该闹钟不在「Next wake from idle」中 —— Doze 期间会被推迟"
    }
}

# ---------- 6. 应用自身的记录 ----------
Title "6. App 内部记录"
$as = Sh "run-as $pkg cat /data/data/$pkg/shared_prefs/alarm_state.xml"
if ($as -match "next") {
    Info ($as.Trim())
} else {
    Info "APK 未标记 debuggable，读不到内部记录（正常现象）。"
    Info "请看 App：今日 → 提醒检查与后台测试，里面有下次登记 / 上次触发 / 后台测试结论。"
}

# ---------- 结论 ----------
Title "结论"
$verdicts = @()
if (-not $exactOk) { $verdicts += "精确闹钟未允许 —— 首要原因，先修这个" }
if ($blocks.Count -eq 0) { $verdicts += "系统无闹钟登记 —— 打开 App 后复测确认" }
if ($exactOk -and $blocks.Count -gt 0 -and -not $isAlarmClock) { $verdicts += "权限正常却登记成不精确闹钟 —— 代码分支问题，需查 Reminder.exact()" }
if (-not $whiteOk) { $verdicts += "未加入电池优化白名单 —— 国产 ROM 上会导致后台被冻结" }
if (-not $notifOk) { $verdicts += "通知权限有问题" }
if ($stoppedFlag -eq "true") { $verdicts += "应用被强制停止过 —— 闹钟已被取消，这是收不到提醒的直接原因" }
if ($verdicts.Count -eq 0) {
    Ok "系统层面全部正常。若仍不准时，看第 7 节的厂商策略。"
} else {
    $n = 1
    foreach ($v in $verdicts) { Say ("  $n. $v"); $n++ }
}

# ---------- 7. 厂商策略 ----------
Title "7. 厂商后台策略（系统层面正常时才需要看）"
$paths = @{
    "MIUI"     = "手机管家 → 应用管理 → 权限 → 自启动（开）；设置 → 应用 → daliylist → 省电策略 → 无限制"
    "ColorOS"  = "设置 → 电池 → 应用耗电管理 → daliylist → 允许后台运行；自启动管理打开"
    "EMUI"     = "设置 → 电池 → 应用启动管理 → daliylist → 手动管理 → 三项全开"
    "OriginOS" = "i管家 → 应用管理 → 自启动（开）；设置 → 电池 → 后台耗电管理 → 允许"
    "OneUI"    = "设置 → 电池 → 后台使用限制 → 从「休眠应用」移除 daliylist"
    "默认"     = "在设置里搜索「自启动 / 后台运行 / 耗电管理」，为 daliylist 放行"
}
$key = "默认"
if ($romName -match "MIUI|HyperOS")                { $key = "MIUI" }
elseif ($romName -match "ColorOS|OxygenOS|realme") { $key = "ColorOS" }
elseif ($romName -match "EMUI|HarmonyOS")          { $key = "EMUI" }
elseif ($romName -match "OriginOS|Funtouch")       { $key = "OriginOS" }
elseif ($romName -match "One UI")                  { $key = "OneUI" }
Info ("你的 ROM：$romName")
Info ("建议路径：" + $paths[$key])
Info "另：关机重启后若收不到，多半是「自启动」被禁，BOOT_COMPLETED 没送达。"
Info "   该广播的声明在 app/src/main/AndroidManifest.xml:10。"

Say ""
Say "提示：本脚本只读，不改任何设置。"
