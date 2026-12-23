package app.daliylist;

import android.content.*;
import android.webkit.JavascriptInterface;
import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

final class Couple {
    private static final String CLIENT_ID="daliylist-dev-d4gbiijck55370c39";
    static final String HOST="https://"+CLIENT_ID+".api.tcloudbasegateway.com";
    private static final String KEY="eyJhbGciOiJSUzI1NiIsImtpZCI6IjE1ZmRkMWI4LThjYTAtNDJmNS05YmEyLWRkODg3MWViZjZhOCJ9.eyJpc3MiOiJodHRwczovL2RhbGl5bGlzdC1kZXYtZDRnYmlpamNrNTUzNzBjMzkuYXAtc2hhbmdoYWkudGNiLWFwaS50ZW5jZW50Y2xvdWRhcGkuY29tIiwic3ViIjoiYW5vbiIsImF1ZCI6ImRhbGl5bGlzdC1kZXYtZDRnYmlpamNrNTUzNzBjMzkiLCJleHAiOjQxMDAxMjMzMDYsImlhdCI6MTc5NjQ0MDEwNiwibm9uY2UiOiJHVlhZYVc2a1JtcXAyT2o4dUt6N0h3IiwiYXRfaGFzaCI6IkdWWFlhVzZrUm1xcDJPajh1S3o3SHciLCJuYW1lIjoiQW5vbnltb3VzIiwic2NvcGUiOiJhbm9ueW1vdXMiLCJwcm9qZWN0X2lkIjoiZGFsaXlsaXN0LWRldi1kNGdiaWlqY2s1NTM3MGMzOSIsIm1ldGEiOnsicGxhdGZvcm0iOiJQdWJsaXNoYWJsZUtleSJ9LCJyb2xlIjoiYW5vbiIsImlzX2Fub255bW91cyI6dHJ1ZSwiYXBwX21ldGFkYXRhIjp7InByb3ZpZGVyIjoiYW5vbnltb3VzIiwicHJvdmlkZXJzIjpbImFub255bW91cyJdfSwidXNlcl9tZXRhZGF0YSI6eyJuYW1lIjoiQW5vbnltb3VzIn0sInVzZXJfdHlwZSI6IiIsImNsaWVudF90eXBlIjoiY2xpZW50X3VzZXIiLCJpc19zeXN0ZW1fYWRtaW4iOmZhbHNlfQ.YWGTzXYaC0uitnXsfTNLu1NzjL08OVQxZFAsNZp9lEMdRKX824K4EZYP18LfIqCh2qXelqdaewOntZdiDWBiTTjwESQZZq44gjy0Pvaygue1g08hu4ODxAse3RovT9DxO4E-osNGXZBImKmhx9OSES3yeFoPdAnlIfXquGce_2TYgLNBsDM02H-qadt-Q_ECRk3V5CqzFxDNPjO3DHKvQ4Qr8tnnEIU2ef7opZdJVWnzsr-20batPspGKIIlNnK62G8WA-4diS3PDKfeAeIQxjs6VfyrOa60eBXtwUxZZHPcDZBXeWpSeKF3L_9AYx9eq92x9gO6JKyASwwXd11Kjw";
    final MainActivity activity;
    final Context context;
    final SharedPreferences prefs;
    static final ExecutorService worker=Executors.newSingleThreadExecutor();
    private String verification="", address="", purpose="", challenge="",captchaPass="";
    Couple(Context a){
        activity=a instanceof MainActivity?(MainActivity)a:null;
        context=a.getApplicationContext();
        prefs=context.getSharedPreferences("couple",0);
        if(activity!=null && !uid().isEmpty()) CoupleSync.schedule(context);
        if(!prefs.contains("device"))prefs.edit().putString("device",UUID.randomUUID().toString()).commit();
    }
    static JSONObject obj(Object... fields)throws JSONException{
        JSONObject j=new JSONObject();for(int i=0;i<fields.length;i+=2)j.put((String)fields[i],fields[i+1]);return j;
    }
    JSONObject post(String path,String bearer,JSONObject body)throws Exception{
        HttpURLConnection c=(HttpURLConnection)new URL(HOST+path).openConnection();
        try{
            c.setRequestMethod(path.equals("/auth/v1/user/password")?"PATCH":"POST");c.setInstanceFollowRedirects(false);c.setConnectTimeout(10000);c.setReadTimeout(15000);
            if(bearer!=null)c.setRequestProperty("Authorization","Bearer "+bearer);
            c.setRequestProperty("Content-Type","application/json");
            if(!captchaPass.isEmpty()) c.setRequestProperty("x-captcha-token",captchaPass);
            c.setRequestProperty("x-device-id",prefs.getString("device",""));c.setDoOutput(true);
            try(OutputStream out=c.getOutputStream()){out.write(body.toString().getBytes(StandardCharsets.UTF_8));}
            int status=c.getResponseCode();InputStream stream=status<300?c.getInputStream():c.getErrorStream();
            StringBuilder b=new StringBuilder();
            if(stream!=null)try(BufferedReader in=new BufferedReader(new InputStreamReader(stream,StandardCharsets.UTF_8))){String line;while((line=in.readLine())!=null)b.append(line);}
            JSONObject result;
            try{
                result=b.length()==0?new JSONObject():new JSONObject(b.toString());
            }catch(JSONException invalid){
                if(status>=200 && status<300)throw new IOException("服务返回异常，请刷新清单后重试");
                result=new JSONObject();
            }
            if(status<200||status>=300)throw new HttpError(status,result);
            return result;
        }finally{c.disconnect();}
    }
    private static final class HttpError extends IOException {
        final int status;
        final String code;
        HttpError(int status, JSONObject body){
            super(body.optString("error_description",body.optString("message",body.optString("error","请求失败 "+status))));
            this.status=status;
            code=body.optString("error",body.optString("code","")).toLowerCase(Locale.ROOT);
        }
        boolean refreshRejected(){
            if(status!=400 && status!=401 && status!=403)return false;
            return Arrays.asList("invalid_grant","invalid_refresh_token","refresh_token_expired",
                    "refresh_token_revoked","refresh_token_not_found","expired_refresh_token").contains(code)
                || getMessage().toLowerCase(Locale.ROOT).contains("token hash not match");
        }
    }
    private void session(JSONObject token,String email,boolean renewal)throws Exception{
        String user=token.isNull("sub")?"":token.getString("sub");
        if(user.isEmpty() && renewal) user=uid();
        String refresh=token.isNull("refresh_token")?"":token.getString("refresh_token");
        if(refresh.isEmpty() && renewal) refresh=prefs.getString("refresh","");
        String access=token.isNull("access_token")?"":token.getString("access_token");
        if(user.isEmpty() || access.isEmpty() || refresh.isEmpty() || (renewal && !uid().equals(user)))
            throw new IOException("登录信息不完整，请重试");
        long expires=System.currentTimeMillis()+1000L*token.optLong("expires_in",3600);
        SharedPreferences.Editor edit=prefs.edit().remove("expired");
        if(!renewal && !user.equals(uid())) edit.remove("state").remove("goals");
        if(!edit.putString("email",email).putString("uid",user).putString("access",access)
                .putString("refresh",refresh).putLong("expires",expires).commit())
            throw new IOException("登录信息保存失败");
        if(!renewal) CoupleSync.schedule(context);
    }
    private void clearSession(boolean expired){
        cancelRemoved(new JSONObject());
        prefs.edit().putBoolean("expired",expired).remove("email").remove("uid").remove("access").remove("refresh").remove("expires")
            .remove("goals").remove("state").remove("month").commit();
        CoupleSync.cancel(context);
        verification="";
        refreshAlarms();
    }
    private JSONObject renew(String refresh)throws Exception{
        String path="/auth/v1/token?client_id="+CLIENT_ID;
        JSONObject body=obj("client_id",CLIENT_ID,"grant_type","refresh_token","refresh_token",refresh);
        // Refresh authenticates with the user's rotating token, independently of the public key.
        try{return post(path,null,body);}
        catch(HttpError error){
            if(error.refreshRejected() || (error.status!=401 && error.status!=403))throw error;
            return post(path,KEY,body);
        }
    }
    private String access(boolean force)throws Exception{
        if(force || prefs.getLong("expires",0)<System.currentTimeMillis()+60000){
            String refresh=prefs.getString("refresh","");
            if(refresh.isEmpty()){
                clearSession(true);
                throw new IOException("登录已失效，请重新登录");
            }
            try{
                session(renew(refresh),account(),true);
            }catch(HttpError error){
                if(!error.refreshRejected() && !(error.status==401 && error.code.equals("unauthenticated")))throw error;
                clearSession(true);
                throw new IOException("登录凭证已失效，请重新登录");
            }
        }
        return prefs.getString("access","");
    }
    String uid(){return prefs.getString("uid","");}
    private JSONObject authorized(String path,JSONObject body)throws Exception{
        String token=access(false);
        try{return post(path,token,body);}
        catch(HttpError error){
            if(error.status!=401 && !Arrays.asList("invalid_token","access_token_invalid","jwt_expired","pgrst301").contains(error.code)) throw error;
            return post(path,access(true),body);
        }
    }
    private JSONObject rpc(String op,JSONObject payload)throws Exception{
        String function=Arrays.asList("view","sync","mark","edit","delete").contains(op)?"daliylist_plans":"daliylist_space";
        if(op.equals("create") || op.equals("goal"))function="daliylist_submit";
        return authorized("/v1/rdb/rest/rpc/"+function,obj("action",op,"payload",payload));
    }
    private void refreshAlarms(){
        new android.os.Handler(android.os.Looper.getMainLooper()).post(()->Reminder.refresh(context));
    }
    private void cancelRemoved(JSONObject next){
        android.app.NotificationManager nm=context.getSystemService(android.app.NotificationManager.class);
        try{
            JSONObject old=new JSONObject(cached());
            for(String field:Arrays.asList("plans","items")){
                JSONArray before=old.optJSONArray(field),after=next.optJSONArray(field);
                if(before==null) continue;
                Map<String,JSONObject> current=new HashMap<>();
                if(after!=null) for(int i=0;i<after.length();i++){
                    JSONObject row=after.getJSONObject(i);
                    current.put(row.getString("id"),row);
                }
                for(int i=0;i<before.length();i++){
                    JSONObject row=before.getJSONObject(i);
                    String id=row.getString("id");
                    JSONObject updated=current.get(id);
                    boolean changed=updated==null || row.optInt("revision")!=updated.optInt("revision")
                        || !row.optString("title").equals(updated.optString("title"))
                        || row.optLong("target")!=updated.optLong("target") || row.optLong("monthly")!=updated.optLong("monthly");
                    if(changed || updated.optBoolean("done") || !row.optString("marks").equals(updated.optString("marks"))) nm.cancel(id,1);
                    if(changed){
                        nm.cancel("notified:"+id,2);
                        prefs.edit().remove("sent:"+LocalDate.now()+":"+id).remove("notified:"+id).apply();
                    }
                    if(updated==null || updated.optLong("saved")>=updated.optLong("target")
                            || updated.optLong("monthSaved")>=updated.optLong("monthly")) nm.cancel("notified:"+id,2);
                }
            }
        }catch(JSONException ignored){}
    }
    @JavascriptInterface public String cached(){return prefs.getString("state","{}");}
    void pull()throws Exception{
        if(!uid().isEmpty()) saveState(rpc("view",obj()));
    }
    private JSONObject saveState(JSONObject state)throws Exception{
        cancelRemoved(state);
        JSONArray items=state.getJSONArray("items"), goals=new JSONArray();
        for(int i=0;i<items.length();i++)if(items.getJSONObject(i).optLong("target")>0)goals.put(items.getJSONObject(i));
        SharedPreferences.Editor edit=prefs.edit();
        String today="sent:"+LocalDate.now()+":";
        for(String key:prefs.getAll().keySet()) if(key.startsWith("sent:") && !key.startsWith(today)) edit.remove(key);
        edit.putString("state",state.toString()).putString("goals",goals.toString())
            .putString("month",YearMonth.now(ZoneId.of("Asia/Shanghai")).toString()).commit();
        refreshAlarms();
        return state;
    }
    JSONObject sync()throws Exception{
        JSONArray publicTasks=new JSONArray();
        String owner=uid();
        synchronized(this){
        Set<String> hidden=prefs.getStringSet("private:"+owner,Collections.emptySet());
        if(prefs.getBoolean("share:"+owner,false)){
            JSONArray tasks=new JSONObject(activity.taskSnapshot()).getJSONArray("tasks");
            for(int i=0;i<tasks.length();i++){
                JSONObject t=tasks.getJSONObject(i);
                if(!hidden.contains(t.getString("id")) && !LocalDate.now().isAfter(LocalDate.parse(t.getString("end"))))publicTasks.put(t);
            }
        }
        }
        return saveState(rpc("sync",obj("device",prefs.getString("device",""),"items",publicTasks)));
    }
    @JavascriptInterface public String account(){return prefs.getString("email","");}
    @JavascriptInterface public boolean expired(){return prefs.getBoolean("expired",false);}
    @JavascriptInterface public boolean sharing(){return prefs.getBoolean("share:"+uid(),false);}
    @JavascriptInterface public boolean hidden(String id){return prefs.getStringSet("private:"+uid(),Collections.emptySet()).contains(id);}
    synchronized void privacy(String id,boolean hide){
        Set<String> ids=new HashSet<>(prefs.getStringSet("private:"+uid(),Collections.emptySet()));
        if(hide)ids.add(id);else ids.remove(id);
        prefs.edit().putStringSet("private:"+uid(),ids).commit();
    }
    private JSONObject execute(String op,JSONObject body)throws Exception{
        if(op.equals("send") || op.equals("password")){
            verification="";address=body.getString("email").trim();purpose=body.getBoolean("signup")?"signup":"signin";
            captchaPass="";
            if(!body.optString("picture").isEmpty()&&!challenge.isEmpty()){
                captchaPass=post("/auth/v1/captcha/data/verify",KEY,obj("token",challenge,"key",body.getString("picture"))).getString("captcha_token");
            }
            try{
                if(op.equals("password")){
                    session(post("/auth/v1/signin",KEY,obj("username",address,"password",body.getString("password"))),address,false);
                }else verification=post("/auth/v1/verification",KEY,obj("email",address,"target",purpose.equals("signup")?"ANY":"USER")).getString("verification_id");
            }catch(IOException error){
                String code=error instanceof HttpError?((HttpError)error).code:"";
                if(code.equals("invalid_username_or_password")) throw new IOException("邮箱或密码错误");
                if(code.equals("password_not_set")) throw new IOException("请用验证码登录后设置密码");
                if(!code.contains("captcha") && !error.getMessage().toLowerCase(Locale.ROOT).contains("captcha"))throw error;
                JSONObject image=post("/auth/v1/captcha/data",KEY,obj());
                challenge=image.getString("token");return obj("image",image.getString("data"),"message","请填写图中字符，再提交");
            }finally{captchaPass="";}
            challenge="";
            if(op.equals("password"))return sync();
            return obj("message","验证码已发送，请检查邮箱");
        }
        if(op.equals("verify")){
            if(verification.isEmpty()||!address.equals(body.optString("email").trim())||!purpose.equals(body.optBoolean("signup")?"signup":"signin"))throw new IOException("请先为这个邮箱发送验证码");
            String proof=post("/auth/v1/verification/verify",KEY,obj("verification_id",verification,"verification_code",body.getString("code"))).getString("verification_token");
            JSONObject p=obj("verification_token",proof);if(purpose.equals("signup"))p.put("email",address);
            if(purpose.equals("signup") && !body.optString("password").isEmpty())p.put("password",body.getString("password"));
            session(post("/auth/v1/"+purpose,KEY,p),address,false);verification="";return sync();
        }
        if(op.equals("logout")){
            clearSession(false);return obj();
        }
        if(uid().isEmpty())throw new IOException("请先登录");
        if(op.equals("reauth")){
            authorized("/auth/v1/user/reauthenticate",obj("verify_opt","email_code"));
            return obj("message","已发送验证码，请在 5 分钟内完成设置");
        }
        if(op.equals("setPassword")){
            JSONObject update=obj("verify_code",body.getString("code"),"new_password",body.getString("password"));
            if(!body.optString("old").isEmpty()) update.put("old_password",body.getString("old"));
            authorized("/auth/v1/user/password",update);
            return obj("message","密码已设置，下次可直接用邮箱和密码登录");
        }
        if(op.equals("privacy")){
            privacy(body.getString("id"),body.getBoolean("hidden"));
        }else if(op.equals("sharing"))prefs.edit().putBoolean("share:"+uid(),body.getBoolean("on")).commit();
        else if(op.equals("invite"))return rpc(op,body);
        else if(Arrays.asList("create","goal","edit","delete").contains(op))return saveState(rpc(op,body));
        else if(op.equals("unlink")){
            rpc(op,body);
            return saveState(obj("paired",false,"items",new JSONArray(),"plans",new JSONArray(),"partnerTasks",new JSONArray()));
        }else if(Arrays.asList("join","assign","deposit","finish","mark").contains(op))rpc(op,body);
        else if(!op.equals("sync"))throw new IOException("未知操作");
        return sync();
    }
    @JavascriptInterface public void run(int seq,String op,String payload){
        worker.submit(()->{JSONObject result;try{result=execute(op,new JSONObject(payload));}
            catch(Exception ex){
                String message=ex.getMessage();
                if(ex instanceof SocketTimeoutException)message="连接超时，请检查网络后重试";
                else if(ex instanceof UnknownHostException || ex instanceof ConnectException)message="网络不可用，请联网后重试";
                if(message==null || message.trim().isEmpty())message="连接失败，请重试";
                result=new JSONObject();
                try{result.put("error",message);}catch(JSONException ignored){}
            }
            String script="coupleResult("+seq+","+JSONObject.quote(result.toString())+")";
            activity.runOnUiThread(()->{if(!activity.isDestroyed())activity.eval(script);});
        });
    }
}

