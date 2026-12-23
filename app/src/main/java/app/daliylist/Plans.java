package app.daliylist;

import android.content.*;
import java.time.*;
import java.util.*;
import org.json.*;

final class Plans {
    static List<Store.Task> read(Context context, LocalDate day) {
        SharedPreferences prefs=context.getSharedPreferences("couple",0);
        List<Store.Task> result=new ArrayList<>();
        if(!prefs.contains("uid")) return result;
        try {
            JSONArray rows=new JSONObject(prefs.getString("state","{}")).optJSONArray("plans");
            if(rows==null) return result;
            for(int i=0;i<rows.length();i++) {
                try {
                    Store.Task t=parse(rows.getJSONObject(i),day);
                    t.sent=prefs.getStringSet(sentKey(t,day),Collections.emptySet());
                    result.add(t);
                } catch(JSONException|DateTimeException|IllegalArgumentException invalid) {
                    android.util.Log.w("Plans","清单格式错误，已跳过该项");
                }
            }
        } catch(JSONException invalid) {
            android.util.Log.w("Plans","等待重新同步情侣清单");
        }
        return result;
    }

    static String sentKey(Store.Task t,LocalDate day) {
        return "sent:"+day+":"+t.planId;
    }

    static Store.Task parse(JSONObject row,LocalDate day) throws JSONException {
        Store.Task t=new Store.Task();
        t.planId=UUID.fromString(row.getString("id")).toString();
        t.revision=row.optInt("revision",0);
        t.joint=row.getBoolean("joint");
        t.mine=row.getBoolean("mine");
        t.kind=row.getString("kind");
        t.title=row.getString("title");
        t.start=LocalDate.parse(row.getString("start"));
        t.end=LocalDate.parse(row.getString("end"));
        t.period=row.getInt("period");
        t.unit=row.getString("unit");
        t.times=row.optString("times");
        JSONObject marks=row.getJSONObject("marks");
        boolean cumulative=t.wish() || t.kind.equals("big") || t.kind.equals("wishParts");
        LocalDate scope=day.isAfter(t.end)?t.end:day;
        String prefix=(cumulative?"*":scope.toString())+"/";
        boolean complete=marks.optBoolean(prefix+"0");
        if(Part.segmented(t.kind)) {
            JSONArray parts=row.getJSONArray("parts");
            for(int i=0;i<parts.length();i++) parts.getJSONObject(i).put("id",i+1);
            t.parts=Part.parse(parts.toString(),t.kind,t.start,t.end);
            complete=true;
            for(Part p:t.parts) {
                p.done=marks.optBoolean(prefix+p.id);
                complete &= p.done;
            }
        } else {
            Rules.times(t.times,t.period);
        }
        t.count=marks.length();
        // After a recurring plan ends, keep fully checked plans in the completed list.
        if(!cumulative && day.isAfter(t.end)){
            long days=java.time.temporal.ChronoUnit.DAYS.between(t.start,t.end);
            long occurrences=t.period==0?days+1:days/t.period;
            complete=occurrences>0 && marks.length()==occurrences*Math.max(1,t.parts.size());
            if(complete) for(Part part:t.parts) part.done=true;
        }
        t.done=complete;
        t.achieved=cumulative && complete;
        return t;
    }

    // Assignments made in 1.3 have a single completion flag and no schedule.
    static void addLegacyReminders(Context context,LocalDate day,List<Store.Task> tasks){
        SharedPreferences prefs=context.getSharedPreferences("couple",0);
        if(!prefs.contains("uid")) return;
        try{
            JSONArray items=new JSONObject(prefs.getString("state","{}")).optJSONArray("items");
            if(items==null)return;
            for(int i=0;i<items.length();i++){
                JSONObject row=items.getJSONObject(i);
                if(row.optLong("target")>0 || !row.optBoolean("mine") || row.optBoolean("done"))continue;
                Store.Task task=new Store.Task();
                task.planId=row.getString("id");
                task.mine=true;
                task.kind="daily";
                task.start=day;
                task.end=day.plusDays(1);
                task.title=row.getString("title");
                task.times="22:00";
                task.sent=prefs.getStringSet(sentKey(task,day),Collections.emptySet());
                tasks.add(task);
            }
        }catch(JSONException ignored){}
    }
}
