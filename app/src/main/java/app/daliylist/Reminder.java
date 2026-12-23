package app.daliylist;

import android.app.*;
import android.content.*;
import java.time.*;
import java.util.*;

public class Reminder extends BroadcastReceiver {
    static final String CHANNEL="evening";
    static void channel(Context c) {
        c.getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel(CHANNEL,"清单提醒",NotificationManager.IMPORTANCE_DEFAULT));
    }
    static boolean enabled(Context c) {
        NotificationManager nm=c.getSystemService(NotificationManager.class);
        return nm.areNotificationsEnabled() && nm.getNotificationChannel(CHANNEL).getImportance()!=NotificationManager.IMPORTANCE_NONE;
    }
    static void refresh(Context c){refresh(c,false);}
    private static void refresh(Context c,boolean alarmDelivery) {
        channel(c);
        ZonedDateTime now=ZonedDateTime.now();
        LocalDate day=now.toLocalDate();
        NotificationManager nm=c.getSystemService(NotificationManager.class);
        ZonedDateTime next=null;
        boolean allowed=enabled(c);
        Deadlines deadlines=new Deadlines(c,now,allowed);
        try(Store db=new Store(c)) {
            db.removeExpired(day.minusDays(Deadlines.KEEP_DAYS));
            List<Store.Task> tasks=db.all(day);
            tasks.addAll(Plans.read(c,day));
            tasks.removeIf(t->deadlines.track(t.tag(),t.title,t.end));
            Plans.addLegacyReminders(c,day,tasks);
            for(Store.Task t:tasks) {
                if(t.planId!=null && !t.mine && !t.joint) continue;
                if(t.achieved) continue;
                if(Part.segmented(t.kind)) {
                    ZonedDateTime upcoming=parts(c,db,t,now,allowed);
                    if(upcoming!=null && (next==null || upcoming.isBefore(next))) next=upcoming;
                    continue;
                }
                LocalDate date=Rules.occurrence(t.kind,t.start,t.end,t.period,day);
                if(date==null) continue;
                java.util.List<LocalTime> times=Rules.times(t.times,t.period);
                LocalTime due=null;
                if(date.equals(day)) {
                    if(!t.done) for(LocalTime time:times) {
                        ZonedDateTime at=day.atTime(time).atZone(now.getZone());
                        if(at.isAfter(now)) {
                            if(next==null || at.isBefore(next)) next=at;
                        } else due=time;
                    }
                    date=Rules.occurrence(t.kind,t.start,t.end,t.period,day.plusDays(1));
                }
                if(date!=null) {
                    ZonedDateTime at=date.atTime(times.get(0)).atZone(now.getZone());
                    if(next==null || at.isBefore(next)) next=at;
                }
                if(!allowed || due==null || t.sent.contains(due.toString())) continue;
                String stage=Rules.stage(t.start,t.end,day);
                String title=t.wish()?"愿望 · "+stage+"提醒":(Rules.arrival(t.period,due)?"已加入今日清单":"今日清单还有一项待完成");
                notify(c,t,t.wish()?"wish":"today",title,t.title,now); sent(c,db,t,day,due.toString());
            }
        }
        ZonedDateTime monthly=monthEnd(c,now,allowed,deadlines);
        if(monthly!=null&&(next==null||monthly.isBefore(next)))next=monthly;
        ZonedDateTime boundary=deadlines.finish();
        if(boundary!=null&&(next==null||boundary.isBefore(next)))next=boundary;
        Context app=c.getApplicationContext();
        Couple.worker.execute(()->Deadlines.pruneCache(app));
        SharedPreferences log=c.getSharedPreferences("alarm_state",0);
        long probe=log.getLong("probe",0);
        if(probe>0){
            if(probe<=now.toInstant().toEpochMilli()){
                boolean delivered=alarmDelivery && allowed && now.toInstant().toEpochMilli()-probe<600000;
                if(delivered){
                    Notification n=new Notification.Builder(c,CHANNEL).setSmallIcon(android.R.drawable.ic_popup_reminder)
                        .setContentTitle("后台提醒测试成功").setContentText("daliylist 的系统定时提醒已触发").setAutoCancel(true).build();
                    c.getSystemService(NotificationManager.class).notify("probe",3,n);
                }
                log.edit().remove("probe").putString("probeStatus",delivered?"已由系统闹钟触发":"未确认送达，请检查权限与后台限制").apply();
            }else{
                ZonedDateTime at=Instant.ofEpochMilli(probe).atZone(now.getZone());
                if(next==null||at.isBefore(next))next=at;
            }
        }
        AlarmManager am=c.getSystemService(AlarmManager.class);
        PendingIntent alarm=PendingIntent.getBroadcast(c,0,new Intent(c,Reminder.class),PendingIntent.FLAG_IMMUTABLE);
        if(next==null) am.cancel(alarm);
        else if(exact(c)){
            PendingIntent show=PendingIntent.getActivity(c,73,new Intent(c,MainActivity.class).putExtra("tab","today"),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
            am.setAlarmClock(new AlarmManager.AlarmClockInfo(next.toInstant().toEpochMilli(),show),alarm);
        }
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,next.toInstant().toEpochMilli(),alarm);
        log.edit().putLong("next",next==null?0:next.toInstant().toEpochMilli()).apply();
    }
    private static ZonedDateTime parts(Context c,Store db,Store.Task task,ZonedDateTime now,boolean allowed) {
        LocalDate day=now.toLocalDate();
        boolean daily=task.kind.equals("life");
        ZonedDateTime next=null;
        List<Part> due=new ArrayList<>();
        for(Part part:task.parts){
            if(part.time.isEmpty() || (!daily && part.done)) continue;
            boolean repeats=part.date.isEmpty();
            LocalDate date=repeats?(day.isBefore(task.start)?task.start:day):LocalDate.parse(part.date);
            if(date.isAfter(task.end) || date.isBefore(day)) continue;
            ZonedDateTime at=date.atTime(LocalTime.parse(part.time)).atZone(now.getZone());
            if(date.equals(day) && (part.done || !at.isAfter(now))){
                if(allowed && !part.done && !task.sent.contains(partSlot(part))) due.add(part);
                if(!repeats || !day.isBefore(task.end)) continue;
                at=day.plusDays(1).atTime(LocalTime.parse(part.time)).atZone(now.getZone());
            }
            if(next==null || at.isBefore(next)) next=at;
        }
        if(!due.isEmpty()){
            Part p=due.get(0);
            String body=(p.title.isEmpty()?"分段任务":p.title)+" · "+p.amount+" "+task.unit;
            if(due.size()>1) body+=" 等 "+due.size()+" 段待完成";
            notify(c,task,daily?"habit":task.kind.equals("big")?"big":"wish",task.title,body,now);
            for(Part item:due) sent(c,db,task,day,partSlot(item));
        }
        return next;
    }
    private static ZonedDateTime monthEnd(Context c,ZonedDateTime now,boolean allowed,Deadlines deadlines){
        SharedPreferences prefs=c.getSharedPreferences("couple",0);
        ZonedDateTime local=now.withZoneSameInstant(ZoneId.of("Asia/Shanghai"));
        YearMonth month=YearMonth.from(local);
        ZonedDateTime at=month.atEndOfMonth().atTime(21,0).atZone(local.getZone());
        ZonedDateTime next=null;
        try{
            org.json.JSONArray goals=new org.json.JSONArray(prefs.getString("goals","[]"));
            for(int i=0;i<goals.length();i++){
                org.json.JSONObject g=goals.getJSONObject(i);
                String end=g.optString("end","");
                if(!end.isEmpty() && deadlines.track(g.getString("id"),g.getString("title"),LocalDate.parse(end))){
                    c.getSystemService(NotificationManager.class).cancel("notified:"+g.getString("id"),2);
                    continue;
                }
                if(g.getLong("saved")>=g.getLong("target"))continue;
                String key="notified:"+g.getString("id");
                boolean met=month.toString().equals(prefs.getString("month",""))&&g.getLong("monthSaved")>=g.getLong("monthly");
                if(!met && !now.isBefore(at) && allowed && !month.toString().equals(prefs.getString(key,""))){
                    Intent open=new Intent(c,MainActivity.class).putExtra("tab","couple");
                    PendingIntent tap=PendingIntent.getActivity(c,712,open,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
                    Notification n=new Notification.Builder(c,CHANNEL).setSmallIcon(android.R.drawable.ic_popup_reminder)
                        .setContentTitle("共同存钱 · 月末提醒").setContentText(g.getString("title")).setContentIntent(tap).setAutoCancel(true).build();
                    c.getSystemService(NotificationManager.class).notify(key,2,n);
                    prefs.edit().putString(key,month.toString()).apply();
                }
                ZonedDateTime candidate=(!met&&now.isBefore(at))?at:month.plusMonths(1).atEndOfMonth().atTime(21,0).atZone(local.getZone());
                if(next==null||candidate.isBefore(next))next=candidate;
            }
        }catch(org.json.JSONException|DateTimeException ignored){}
        return next;
    }
    private static void sent(Context c,Store db,Store.Task task,LocalDate day,String slot){
        if(task.planId==null){
            db.sent(task.id,day,slot);
            return;
        }
        SharedPreferences prefs=c.getSharedPreferences("couple",0);
        String key=Plans.sentKey(task,day);
        Set<String> slots=new HashSet<>(prefs.getStringSet(key,Collections.emptySet()));
        slots.add(slot);
        prefs.edit().putStringSet(key,slots).apply();
    }
    private static String partSlot(Part p){return "part/"+p.id+"/"+p.time;}
    private static void notify(Context c,Store.Task task,String tab,String title,String text,ZonedDateTime now){
        if(task.planId!=null){
            title=(task.joint?"共同清单 · ":"伴侣任务 · ")+title;
            tab="couple";
        }
        Intent open=new Intent(c,MainActivity.class).putExtra("tab",tab).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent tap=PendingIntent.getActivity(c,tab.hashCode(),open,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        Notification n=new Notification.Builder(c,CHANNEL).setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(title).setContentText(text).setContentIntent(tap).setAutoCancel(true)
            .setTimeoutAfter(Math.max(1,Duration.between(now,now.toLocalDate().plusDays(1).atStartOfDay(now.getZone())).toMillis())).build();
        c.getSystemService(NotificationManager.class).notify(task.tag(),1,n);
    }
    static boolean exact(Context c) {
        return android.os.Build.VERSION.SDK_INT<31 || c.getSystemService(AlarmManager.class).canScheduleExactAlarms();
    }
    public void onReceive(Context c,Intent i) {
        if(i.getAction()==null)c.getSharedPreferences("alarm_state",0).edit().putLong("last",System.currentTimeMillis()).apply();
        refresh(c,i.getAction()==null);
    }
}
