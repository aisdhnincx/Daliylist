package app.daliylist;

import android.app.*;
import android.content.*;
import android.graphics.Color;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.webkit.*;
import android.widget.Toast;
import org.json.*;
import java.io.*;
import java.time.*;
import java.util.*;

public class MainActivity extends Activity {
    private WebView web;
    private Couple couple;
    String taskSnapshot(){return new Bridge().snapshot();}
    void eval(String script){js(script);}
    private Store db;
    private final Handler timer=new Handler(Looper.getMainLooper());
    private String initialTab;
    private final Runnable midnight=new Runnable(){
        public void run(){ refresh(); armMidnight(); }
    };
    private void armMidnight(){
        timer.removeCallbacks(midnight);
        ZonedDateTime now=ZonedDateTime.now();
        timer.postDelayed(midnight,Duration.between(now,now.toLocalDate().plusDays(1).atStartOfDay(now.getZone())).toMillis()+100);
    }
    public void onCreate(Bundle state){
        super.onCreate(state);
        initialTab=getIntent().getStringExtra("tab");
        db=new Store(this); Reminder.channel(this);
        web=new WebView(this);
        web.setBackgroundColor(Color.rgb(248,248,243));
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        android.widget.FrameLayout frame=new android.widget.FrameLayout(this);
        frame.setBackgroundColor(Color.rgb(248,248,243));
        frame.addView(web);
        if(Build.VERSION.SDK_INT>=35){
            frame.setOnApplyWindowInsetsListener((v,i)->{
                android.graphics.Insets bars=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
                v.setPadding(bars.left,bars.top,bars.right,bars.bottom); return WindowInsets.CONSUMED;
            });
        }
        setContentView(frame);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setAllowFileAccess(false); web.getSettings().setAllowContentAccess(false);
        web.getSettings().setBlockNetworkLoads(true);
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient(){
            public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest r){return true;}
            public void onPageFinished(WebView view,String url){ applyTab(); }
        });
        couple=new Couple(this);web.addJavascriptInterface(couple,"Lovers");
        web.addJavascriptInterface(new Bridge(),"App");
        web.loadUrl("file:///android_asset/index.html");
    }
    private void applyTab(){
        if(Arrays.asList("wish","today","big","habit","couple","history").contains(initialTab)) js("navigate("+JSONObject.quote(initialTab)+")");
        initialTab=null;
    }
    protected void onNewIntent(Intent i){super.onNewIntent(i);initialTab=i.getStringExtra("tab");applyTab();}
    private void js(String script){web.evaluateJavascript(script,null);}
    private void refresh(){Reminder.refresh(this);js("if(window.render){render();scheduleCoupleSync();}");}
    protected void onResume(){super.onResume();refresh();armMidnight();}
    protected void onPause(){timer.removeCallbacks(midnight);super.onPause();}
    protected void onDestroy(){web.removeJavascriptInterface("Lovers");web.removeJavascriptInterface("App");web.destroy();db.close();super.onDestroy();}
    public void onBackPressed(){web.evaluateJavascript("window.back && back()",v->{if(!"true".equals(v)) finish();});}
    public void onRequestPermissionsResult(int r,String[] p,int[] g){super.onRequestPermissionsResult(r,p,g);refresh();}
    private void permission(){
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=android.content.pm.PackageManager.PERMISSION_GRANTED
            && (!getPreferences(0).getBoolean("asked",false)||shouldShowRequestPermissionRationale("android.permission.POST_NOTIFICATIONS"))){
            getPreferences(0).edit().putBoolean("asked",true).apply();
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},3);
        }else{
            startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName()));
        }
    }
    private final class Bridge {
        @JavascriptInterface public String snapshot(){
            try{
                LocalDate d=LocalDate.now(); JSONArray a=new JSONArray();
                JSONArray plans=new JSONArray();
                List<Store.Task> tasks=db.all(d);
                tasks.addAll(Plans.read(MainActivity.this,d));
                for(Store.Task t:tasks){
                    JSONArray parts=new JSONArray();
                    java.math.BigDecimal total=java.math.BigDecimal.ZERO,finished=java.math.BigDecimal.ZERO;
                    for(Part part:t.parts){
                        parts.put(part.json());
                        java.math.BigDecimal amount=new java.math.BigDecimal(part.amount);
                        total=total.add(amount);
                        if(part.done) finished=finished.add(amount);
                    }
                    int percent=total.signum()==0?0:finished.movePointRight(2).divideToIntegralValue(total).intValue();
                    JSONObject item=new JSONObject().put("parts",parts).put("unit",t.unit).put("total",total.toPlainString())
                        .put("finished",finished.toPlainString()).put("percent",percent).put("id",t.id).put("title",t.title).put("kind",t.kind).put("start",t.start.toString())
                        .put("end",t.end.toString()).put("done",t.done).put("achieved",t.achieved).put("count",t.count).put("period",t.period).put("times",t.times).put("active",t.active(d));
                    if(t.planId==null) a.put(item);
                    else plans.put(item.put("id",t.planId).put("joint",t.joint).put("mine",t.mine).put("revision",t.revision));
                }
                return new JSONObject().put("day",d.toString()).put("tasks",a).put("plans",plans).put("exact",Reminder.exact(MainActivity.this)).put("enabled",Reminder.enabled(MainActivity.this)).toString();
            }catch(JSONException e){throw new IllegalStateException(e);}
        }
        @JavascriptInterface public String alarmState(){
            SharedPreferences log=getSharedPreferences("alarm_state",0);
            try{return Couple.obj("next",log.getLong("next",0),"last",log.getLong("last",0),"probe",log.getString("probeStatus","尚未测试"),"exact",Reminder.exact(MainActivity.this),
                "enabled",Reminder.enabled(MainActivity.this),"channel",getSystemService(NotificationManager.class).getNotificationChannel(Reminder.CHANNEL).getImportance()).toString();}
            catch(JSONException e){throw new IllegalStateException(e);}
        }
        @JavascriptInterface public void alarmTest(){runOnUiThread(()->{
            if(!Reminder.enabled(MainActivity.this)){permission();return;}
            getSharedPreferences("alarm_state",0).edit().putLong("probe",System.currentTimeMillis()+60000).putString("probeStatus","等待系统触发，请退到后台或锁屏").commit();
            Reminder.refresh(MainActivity.this);js("alarmPanel()");
        });}
        @JavascriptInterface public void appSettings(){runOnUiThread(()->startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:"+getPackageName()))));}
        @JavascriptInterface public void channelSettings(){runOnUiThread(()->startActivity(new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName()).putExtra(Settings.EXTRA_CHANNEL_ID,Reminder.CHANNEL)));}
        @JavascriptInterface public void permissions(){runOnUiThread(()->permission());}
        @JavascriptInterface public void precise(){
            if(Build.VERSION.SDK_INT>=31) runOnUiThread(()->{
                try { startActivity(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,android.net.Uri.parse("package:"+getPackageName()))); }
                catch(ActivityNotFoundException e){Toast.makeText(MainActivity.this,"请在系统设置中允许闹钟和提醒",Toast.LENGTH_LONG).show();}
            });
        }
        @JavascriptInterface public void save(long id,String title,String kind,String from,String through,int period,String times,String unit,String points,boolean privateTask){
            runOnUiThread(()->{
                try{
                    String clean=title.trim();
                    if(clean.isEmpty()||clean.length()>120||!Arrays.asList("daily","habit","wish","life","big","wishParts").contains(kind)) throw new IllegalArgumentException("请填写 1 至 120 字的名称");
                    LocalDate s=LocalDate.parse(from),e=Rules.end(kind,s,LocalDate.parse(through));
                    if(period<0 || (period>0 && (!kind.equals("daily") || s.plusDays(period).isAfter(e))))
                        throw new IllegalArgumentException("结束日期须覆盖首次执行日");
                    List<String> normalized=new ArrayList<>();
                    if(!Part.segmented(kind)) for(LocalTime time:Rules.times(times,period)) normalized.add(time.toString());
                    synchronized(couple){long saved=db.save(id,clean,kind,s,e,period,String.join(",",normalized),unit.trim(),Part.parse(points,kind,s,e));if(!couple.uid().isEmpty())couple.privacy(String.valueOf(saved),privateTask);}
                    cancelNotification(id);js("closeEditor()");refresh();
                    if(Build.VERSION.SDK_INT>=33&&!getPreferences(0).getBoolean("asked",false)&&!Reminder.enabled(MainActivity.this)) permission();
                } catch(IllegalArgumentException|DateTimeException|JSONException e){Toast.makeText(MainActivity.this,e.getMessage(),Toast.LENGTH_LONG).show();}
            });
        }
        @JavascriptInterface public void setPart(long task,long part,String day,boolean checked){
            runOnUiThread(()->{
                LocalDate now=LocalDate.now();
                if(day.equals(now.toString())) for(Store.Task t:db.all(now)){
                    if(t.id!=task || now.isBefore(t.start)) continue;
                    boolean daily=t.kind.equals("life");
                    if(daily && now.isAfter(t.end)) break;
                    for(Part p:t.parts) if(p.id==part){
                        db.markPart(part,daily?day:"*",checked);
                        cancelNotification(task); break;
                    }
                    break;
                }
                refresh();
            });
        }
        @JavascriptInterface public void toggle(long id,String day){
            runOnUiThread(()->{
                LocalDate now=LocalDate.now();
                if(now.toString().equals(day)) for(Store.Task t:db.all(now)) if(t.id==id){
                    if(Part.segmented(t.kind)) break;
                    if(t.wish()) db.achieve(id,!t.achieved);
                    else if(t.active(now)) db.markDone(id,now,!t.done);
                    cancelNotification(id);break;
                }
                refresh();
            });
        }
        @JavascriptInterface public void remove(long id){
            runOnUiThread(()->new AlertDialog.Builder(MainActivity.this).setTitle("删除这项清单？")
                .setMessage("相关打卡记录也会删除。").setNegativeButton("取消",null)
                .setPositiveButton("删除",(dlg,w)->{db.remove(id);cancelNotification(id);js("closeEditor()");refresh();}).show());
        }
    }
    private void cancelNotification(long id){getSystemService(NotificationManager.class).cancel(Long.toString(id),1);}
}
