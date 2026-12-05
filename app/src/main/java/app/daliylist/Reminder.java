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
    static void refresh(Context c) {
        channel(c);
        ZonedDateTime now=ZonedDateTime.now();
        LocalDate day=now.toLocalDate();
        NotificationManager nm=c.getSystemService(NotificationManager.class);
        ZonedDateTime next=null;
        boolean allowed=enabled(c);
        try(Store db=new Store(c)) {
            for(Store.Task t:db.all(day)) {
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
                notify(c,t,t.wish()?"wish":"today",title,t.title,now); db.sent(t.id,day,due.toString());
            }
        }
        AlarmManager am=c.getSystemService(AlarmManager.class);
        PendingIntent alarm=PendingIntent.getBroadcast(c,0,new Intent(c,Reminder.class),PendingIntent.FLAG_IMMUTABLE);
        if(next==null) am.cancel(alarm);
        else if(exact(c)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,next.toInstant().toEpochMilli(),alarm);
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,next.toInstant().toEpochMilli(),alarm);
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
            for(Part item:due) db.sent(task.id,day,partSlot(item));
        }
        return next;
    }
    private static String partSlot(Part p){return "part/"+p.id+"/"+p.time;}
    private static void notify(Context c,Store.Task task,String tab,String title,String text,ZonedDateTime now){
        Intent open=new Intent(c,MainActivity.class).putExtra("tab",tab).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent tap=PendingIntent.getActivity(c,tab.hashCode(),open,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        Notification n=new Notification.Builder(c,CHANNEL).setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(title).setContentText(text).setContentIntent(tap).setAutoCancel(true)
            .setTimeoutAfter(Math.max(1,Duration.between(now,now.toLocalDate().plusDays(1).atStartOfDay(now.getZone())).toMillis())).build();
        c.getSystemService(NotificationManager.class).notify(Long.toString(task.id),1,n);
    }
    static boolean exact(Context c) {
        return android.os.Build.VERSION.SDK_INT<31 || c.getSystemService(AlarmManager.class).canScheduleExactAlarms();
    }
    public void onReceive(Context c,Intent i) { refresh(c); }
}
