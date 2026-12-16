package ru.chumakov.nutric;

import android.app.job.*;
import android.content.*;
import java.util.concurrent.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/** A persisted job waits for connectivity. SQLite remains the durable queue. */
public final class SyncJob extends JobService {
    private static final int ID=640;
    private static final ExecutorService worker=Executors.newSingleThreadExecutor();
    private Future<?> running;

    static boolean active(SharedPreferences prefs,long owner) {
        return owner>0 && prefs.getLong("owner",0)==owner && prefs.contains("syncKey"+owner);
    }

    static void schedule(Context context,long owner) {
        if (!active(context.getSharedPreferences("nutric",0),owner)) return;
        JobScheduler scheduler=context.getSystemService(JobScheduler.class);
        scheduler.schedule(new JobInfo.Builder(ID,new ComponentName(context,SyncJob.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true)
                .setBackoffCriteria(30000,JobInfo.BACKOFF_POLICY_EXPONENTIAL).build());
    }

    static void cancel(Context context) {
        context.getSystemService(JobScheduler.class).cancel(ID);
    }

    static synchronized boolean runSync(Context context,long owner) {
        SharedPreferences prefs=context.getSharedPreferences("nutric",0);
        if (!active(prefs,owner)) return false;
        String key=prefs.getString("syncKey"+owner,"");
        String base=prefs.getString("syncBase"+owner,"");
        boolean retry=true;
        String message;
        try (Store store=new Store(context)) {
            retry=DiarySync.exchange(store.getWritableDatabase(),owner,base,key)>0;
            String fingerprint=android.util.Base64.encodeToString(Store.digest(key),android.util.Base64.NO_WRAP);
            prefs.edit().putLong("paired"+fingerprint,owner).putString("binding"+owner,fingerprint).apply();
            message="Последний обмен "+LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd.MM в HH:mm"));
        } catch (DiarySync.Rejected e) {
            retry=e.status>=500;
            message=switch(e.status) {
                case 401 -> "Сервер отклонил код. Отключите обмен и проверьте код.";
                case 404 -> "Запустите сервер с параметром --sync.";
                case 413 -> "Слишком много данных для одного обмена.";
                default -> "Сервер вернул ошибку "+e.status;
            };
        } catch (Exception e) {
            message="Нет связи с сервером. Изменения сохранены, Nutric повторит попытку.";
        }
        if (!key.equals(prefs.getString("syncKey"+owner,""))) return false;
        prefs.edit().putString("syncState"+owner,message).apply();
        return retry;
    }

    @Override public boolean onStartJob(JobParameters args) {
        long owner=getSharedPreferences("nutric",0).getLong("owner",0);
        running=worker.submit(()->{
            boolean retry=runSync(getApplicationContext(),owner);
            if (!Thread.currentThread().isInterrupted()) jobFinished(args,retry);
        });
        return true;
    }

    @Override public boolean onStopJob(JobParameters args) {
        if (running!=null) running.cancel(true);
        return true;
    }
}
