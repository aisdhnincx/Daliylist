package app.daliylist;

import android.app.*;
import android.content.*;
import java.time.*;
import java.util.*;
import org.json.*;

final class Deadlines {
    static final int KEEP_DAYS=7;
    private final Context context;
    private final LocalDate day;
    private final ZoneId zone;
    private final boolean allowed;
    private final SharedPreferences sent;
    private final SharedPreferences.Editor changes;
    private final Set<String> previous;
    private ZonedDateTime next;

    Deadlines(Context context,ZonedDateTime now,boolean allowed){
        this.context=context;
        this.day=now.toLocalDate();
        this.zone=now.getZone();
        this.allowed=allowed;
        sent=context.getSharedPreferences("ended",0);
        changes=sent.edit();
        previous=new HashSet<>(sent.getAll().keySet());
    }
    boolean track(String id,String title,LocalDate end){
        boolean ended=day.isAfter(end);
        LocalDate boundary=end.plusDays(ended?KEEP_DAYS+1:1);
        if(!boundary.isAfter(day))return true;
        // A date at the far end of the date picker can exceed AlarmManager's millisecond range.
        if(boundary.getYear()<=9999){
            ZonedDateTime at=boundary.atStartOfDay(zone);
            if(next==null || at.isBefore(next))next=at;
        }
        if(!ended)return false;
        previous.remove(id);
        if(allowed && !end.toString().equals(sent.getString(id,""))){
            Intent intent=new Intent(context,MainActivity.class).putExtra("tab","history")
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
            PendingIntent open=PendingIntent.getActivity(context,913,intent,
                PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
            Notification message=new Notification.Builder(context,Reminder.CHANNEL)
                .setSmallIcon(android.R.drawable.ic_popup_reminder)
                .setContentTitle("清单已结束 · "+title)
                .setContentText("已移入历史记录，将于 "+boundary+" 自动删除")
                .setContentIntent(open).setAutoCancel(true).setTimeoutAfter(86400000L).build();
            context.getSystemService(NotificationManager.class).notify(id,4,message);
            changes.putString(id,end.toString());
        }
        return true;
    }
    ZonedDateTime finish(){
        for(String id:previous){
            context.getSystemService(NotificationManager.class).cancel(id,4);
            changes.remove(id);
        }
        changes.apply();
        return next;
    }

    // Run on the same worker as login and sync so an older snapshot cannot replace fresh data.
    static void pruneCache(Context context){
        SharedPreferences prefs=context.getSharedPreferences("couple",0);
        if(!prefs.contains("state"))return;
        String cutoff=LocalDate.now().minusDays(KEEP_DAYS).toString();
        try{
            JSONObject state=new JSONObject(prefs.getString("state","{}"));
            boolean changed=false;
            for(String field:Arrays.asList("plans","items","partnerTasks")){
                JSONArray rows=state.optJSONArray(field);
                if(rows==null)continue;
                for(int i=rows.length()-1;i>=0;i--){
                    String end=rows.getJSONObject(i).optString("end","");
                    if(!end.isEmpty() && end.compareTo(cutoff)<0){
                        rows.remove(i);
                        changed=true;
                    }
                }
            }
            if(changed){
                JSONArray goals=new JSONArray(), items=state.getJSONArray("items");
                for(int i=0;i<items.length();i++){
                    JSONObject item=items.getJSONObject(i);
                    if(item.optLong("target")>0)goals.put(item);
                }
                prefs.edit().putString("state",state.toString()).putString("goals",goals.toString()).commit();
            }
        }catch(JSONException ignored){}
    }
}
