package com.dhyan.arise;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) {
            SharedPreferences prefs = context.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE);
            if (prefs.getBoolean("remEnabled", false)) {
                int hour = prefs.getInt("remHour", 8);
                int minute = prefs.getInt("remMinute", 0);
                int streak = prefs.getInt("streak", 0);
                MainActivity.scheduleEscalatingReminders(context, hour, minute, streak);
            }
        }
    }
}