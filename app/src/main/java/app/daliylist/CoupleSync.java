package app.daliylist;

import android.app.job.*;
import android.content.*;

public final class CoupleSync extends JobService {
    private static final int JOB=817;
    static void schedule(Context context){
        JobScheduler jobs=context.getSystemService(JobScheduler.class);
        if(jobs.getPendingJob(JOB)==null){
            jobs.schedule(new JobInfo.Builder(JOB,new ComponentName(context,CoupleSync.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(15*60*1000L).setPersisted(true).build());
        }
    }
    static void cancel(Context context){
        context.getSystemService(JobScheduler.class).cancel(JOB);
    }
    @Override public boolean onStartJob(JobParameters params){
        Couple.worker.execute(()->{
            try {new Couple(getApplicationContext()).pull();}
            catch(Exception error){android.util.Log.w("CoupleSync","后台同步未完成，等待下次联网同步");}
            finally {jobFinished(params,false);}
        });
        return true;
    }
    @Override public boolean onStopJob(JobParameters params){return true;}
}
