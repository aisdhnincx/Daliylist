package app.daliylist.segmenttest;

import android.app.*;
import android.content.*;
import android.os.*;
import android.service.notification.StatusBarNotification;
import android.view.*;
import android.webkit.WebView;
import java.time.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.io.*;
import org.json.JSONObject;

public class SegmentTest extends Instrumentation {
    private WebView web;
    public void onCreate(Bundle args){super.onCreate(args);start();}
    private WebView find(View v){
        if(v instanceof WebView)return (WebView)v;
        if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++){
            WebView w=find(((ViewGroup)v).getChildAt(i)); if(w!=null)return w;
        }
        return null;
    }
    private String js(String script) throws Exception{
        CountDownLatch latch=new CountDownLatch(1);
        AtomicReference<String> result=new AtomicReference<>();
        runOnMainSync(()->web.evaluateJavascript(script,v->{result.set(v);latch.countDown();}));
        if(!latch.await(8,TimeUnit.SECONDS))throw new AssertionError("JS timeout");
        return result.get();
    }
    private void check(String expression) throws Exception{
        for(int i=0;i<35;i++){if("true".equals(js(expression)))return;Thread.sleep(120);}
        throw new AssertionError(expression+" / "+js("document.body.innerText.slice(-1100)"));
    }
    private void shell(String cmd) throws IOException{
        try(InputStream in=new ParcelFileDescriptor.AutoCloseInputStream(getUiAutomation().executeShellCommand(cmd))){
            byte[] buf=new byte[256];while(in.read(buf)!=-1){}
        }
    }
    private void clock(LocalDate day,int hour) throws Exception{
        shell("cmd alarm set-time "+day.atTime(hour,0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli());
        for(int i=0;i<20;i++){if(LocalDate.now().equals(day)&&LocalTime.now().getHour()==hour)return;Thread.sleep(100);}
        throw new AssertionError("emulator clock");
    }
    private boolean notified(String title){
        for(StatusBarNotification n:getTargetContext().getSystemService(NotificationManager.class).getActiveNotifications())
            if(title.equals(n.getNotification().extras.getString("android.title")))return true;
        return false;
    }
    private void create(String tab,String kind,String title,int count) throws Exception{
        js("navigate('"+tab+"');document.querySelector('[data-add]').click();$('kind').value='"+kind+"';$('kind').dispatchEvent(new Event('change'));$('name').value='"+title+"';$('unit').value='ml';$('end').value=offset(data.day,3);dates(true);");
        for(int i=1;i<count;i++)js("$('addPart').click()");
        js("Array.from($('partsEditor').children).forEach((r,i)=>{r.querySelector('[data-field=amount]').value="+(count==5?"300":"i===0?100:400")+";r.querySelector('[data-field=title]').value='Part '+(i+1);r.querySelector('[data-field=time]').value=i===0?'09:00':'20:00';});syncPoints();");
        if(!kind.equals("life")){
            js("var testPoint=$('partsEditor').lastElementChild;var mode=testPoint.querySelector('[data-field=mode]');var pd=testPoint.querySelector('[data-field=date]');mode.value='off';syncPoints()");
            check("readParts()[1].time==='' && readParts()[1].date===''");
            js("mode.value='once';pd.value=offset(data.day,4);syncPoints()");
            check("!$('form').checkValidity()");
            js("pd.value=data.day;syncPoints()");
            check("readParts()[0].time==='09:00' && readParts()[0].date==='' && !$('partsEditor').firstElementChild.querySelector('[data-field=time]').disabled");

        }
        check("$('form').checkValidity()");
        js("$('form').requestSubmit()");
        check("!$('editor').open && data.tasks.some(t=>t.title==='"+title+"')");
    }
    public void onStart(){
        Bundle result=new Bundle();
        long original=System.currentTimeMillis(), started=SystemClock.elapsedRealtime();
        String automatic=android.provider.Settings.Global.getString(getTargetContext().getContentResolver(),"auto_time");
        try{
            LocalDate day=LocalDate.now();
            shell("settings put global auto_time 0");clock(day,8);
            Intent intent=getTargetContext().getPackageManager().getLaunchIntentForPackage("app.daliylist");
            Activity activity=startActivitySync(intent);
            runOnMainSync(()->web=find(activity.getWindow().getDecorView()));
            check("typeof render==='function' && !!data");
            create("habit","life","Water1500",5);
            create("big","big","LongProject",2);
            create("wish","wishParts","LongWish",2);
            js("window.taskBy=n=>data.tasks.find(t=>t.title===n);window.openParts=n=>{let t=taskBy(n);let b=document.querySelector('[data-expand=\\\"'+t.id+'\\\"]');if(b.getAttribute('aria-expanded')==='false')b.click();};window.hit=(n,i)=>{openParts(n);document.querySelector('[data-part=\\\"'+taskBy(n).parts[i].id+'\\\"]').click()};");
            js("navigate('habit');hit('Water1500',1)");
            check("taskBy('Water1500').percent===20 && taskBy('Water1500').finished==='300'");
            js("hit('Water1500',1)");check("taskBy('Water1500').percent===0");
            clock(day,10);
            for(int i=0;i<35&&!notified("Water1500");i++)Thread.sleep(200);
            if(!notified("Water1500")||!notified("LongProject")||!notified("LongWish"))throw new AssertionError("point reminders");
            for(int i=0;i<5;i++){
                js("hit('Water1500',"+i+")");check("taskBy('Water1500').percent==="+((i+1)*20));
            }
            check("taskBy('Water1500').done");
            js("navigate('big');hit('LongProject',1)");check("taskBy('LongProject').percent===80");
            js("navigate('wish');hit('LongWish',1)");check("taskBy('LongWish').percent===80");
            clock(day.plusDays(1),8);js("navigate('habit')");
            check("taskBy('Water1500').percent===0 && !taskBy('Water1500').done");
            check("taskBy('LongProject').percent===80 && taskBy('LongWish').percent===80");
            if(notified("LongProject")||notified("LongWish"))throw new AssertionError("stale notification");
            clock(day.plusDays(1),10);
            for(int i=0;i<35&&(!notified("LongProject")||!notified("LongWish"));i++)Thread.sleep(200);
            if(!notified("LongProject")||!notified("LongWish"))throw new AssertionError("undated daily reminder did not repeat");
            js("navigate('big');hit('LongProject',0)");check("taskBy('LongProject').achieved && taskBy('LongProject').percent===100");
            js("navigate('wish');hit('LongWish',0)");check("taskBy('LongWish').achieved && taskBy('LongWish').percent===100");
            clock(day.plusDays(2),10);Thread.sleep(500);
            if(notified("LongProject")||notified("LongWish"))throw new AssertionError("completed reminders");
            js("navigate('couple')");
            check("document.querySelector('.cloudForm input[type=email]')!==null");
            js("document.querySelector('[name=mode]').value='signup'");
            check("document.querySelector('[name=mode]').value==='signup'");
            android.content.SharedPreferences prefs=getTargetContext().getSharedPreferences("couple",0);
            LocalDate monthEnd=java.time.YearMonth.from(day).plusMonths(1).atEndOfMonth();
            JSONObject goal=new JSONObject().put("id","monthly-test").put("title","Test Savings").put("target",10000).put("saved",600).put("monthly",1000).put("monthSaved",600);
            prefs.edit().putString("month",java.time.YearMonth.from(monthEnd).toString()).putString("goals",new org.json.JSONArray().put(goal).toString()).commit();
            long targetMillis=monthEnd.atTime(21,1).atZone(ZoneId.of("Asia/Shanghai")).toInstant().toEpochMilli();
            shell("cmd alarm set-time "+targetMillis);
            for(int i=0;i<35&&!notified("共同存钱 · 月末提醒");i++)Thread.sleep(200);
            if(!notified("共同存钱 · 月末提醒"))throw new AssertionError("monthly goal reminder");
            prefs.edit().remove("goals").remove("month").remove("notified:monthly-test").commit();
            result.putString("result","PASS: couple registration screen and month-end savings reminder, time-only reminders on consecutive days, suppression after completion, actual forms, five daily parts, optional dates, range validation, weighted progress, undo, system reminders, daily reset and persistent project/wish completion");
        }catch(Throwable e){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));}
        finally{
            try{shell("cmd alarm set-time "+(original+SystemClock.elapsedRealtime()-started));shell("settings put global auto_time "+automatic);}catch(Exception ignored){}
        }
        finish(result.getString("result").startsWith("PASS")?-1:0,result);
    }
}
