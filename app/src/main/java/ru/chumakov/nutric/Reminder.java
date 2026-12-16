package ru.chumakov.nutric;

import android.app.*;
import android.content.*;
import java.time.ZonedDateTime;

public final class Reminder extends BroadcastReceiver {
    private static final String CHANNEL = "diary";
    private static final String FIRE = "ru.chumakov.nutric.REMIND";
    private static final int ID = 52;

    static boolean allowed(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        NotificationChannel channel = nm.getNotificationChannel(CHANNEL);
        return nm.areNotificationsEnabled() && (channel == null || channel.getImportance()!=0);
    }

    static void schedule(Context c) {
        AlarmManager alarms = c.getSystemService(AlarmManager.class);
        PendingIntent tick = PendingIntent.getBroadcast(c,ID,new Intent(c,Reminder.class).setAction(FIRE),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        alarms.cancel(tick);
        int minutes = c.getSharedPreferences("nutric",0).getInt("remind",-1);
        if (minutes<0 || !allowed(c)) return;
        ZonedDateTime now = ZonedDateTime.now();
        ZonedDateTime next = now.withHour(minutes/60).withMinute(minutes%60).withSecond(0).withNano(0);
        if (!next.isAfter(now)) next = next.plusDays(1);
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,next.toInstant().toEpochMilli(),tick);
    }

    static void send(Context c) {
        NotificationManager manager = c.getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL,"Дневник питания",NotificationManager.IMPORTANCE_DEFAULT));
        if (!allowed(c)) return;
        PendingIntent open = PendingIntent.getActivity(c,ID,
                new Intent(c,MainActivity.class).setAction(FIRE).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        manager.notify(ID,new Notification.Builder(c,CHANNEL)
                .setSmallIcon(R.drawable.ic_reminder).setContentTitle("Дневник питания")
                .setContentText("Добавьте порцию или проверьте итог за день.")
                .setContentIntent(open).setAutoCancel(true).build());
    }

    @Override public void onReceive(Context c, Intent intent) {
        if (FIRE.equals(intent.getAction()) && c.getSharedPreferences("nutric",0).getInt("remind",-1)>=0)
            send(c);
        schedule(c);
    }
}
