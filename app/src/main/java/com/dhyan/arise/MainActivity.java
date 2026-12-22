package com.dhyan.arise;

import android.Manifest;
import android.app.AlarmManager;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import java.util.Calendar;

public class MainActivity extends AppCompatActivity {

    public static final String CHANNEL_ID = "arise_quests";
    public static final String PREFS_NAME = "ArisePrefs";
    private WebView webView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        createNotificationChannel();
        requestNotificationPermission();

        webView = new WebView(this);
        setContentView(webView);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(true);

        webView.setWebViewClient(new WebViewClient());
        webView.addJavascriptInterface(new AriseBridge(this), "AndroidBridge");
        webView.loadUrl("file:///android_asset/index.html");
    }

    private void createNotificationChannel() {
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                "ARISE Daily Quests",
                NotificationManager.IMPORTANCE_HIGH
        );
        channel.setDescription("Daily calisthenics reminders and streak warnings");
        channel.enableVibration(true);
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) nm.createNotificationChannel(channel);
    }

    private void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this,
                        new String[]{Manifest.permission.POST_NOTIFICATIONS}, 101);
            }
        }
    }

    public static void scheduleEscalatingReminders(Context context, int baseHour, int baseMinute, int streak) {
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;

        int[] offsets = {0, 4, 8, 11};
        String[] titles = {
                "⚔️ [SYSTEM] Daily Quest Ready",
                "😐 The Cat is Watching...",
                "😢 Your " + streak + "-Day Streak is Scared",
                "💀 Wow. Letting It Die?"
        };
        String[] bodies = {
                "5 minutes keeps your streak. 20 keeps your rank. Don't make the cat wait.",
                "Still haven't moved? Even a wall push-up takes less effort than ignoring this.",
                "The cat mascot is crying in the corner. Do 5 minutes before it's too late.",
                "Last call. Miss tonight and you lose XP, streak, and dignity."
        };

        for (int i = 0; i < offsets.length; i++) {
            int hour = (baseHour + offsets[i]) % 24;
            Calendar cal = Calendar.getInstance();
            cal.set(Calendar.HOUR_OF_DAY, hour);
            cal.set(Calendar.MINUTE, baseMinute);
            cal.set(Calendar.SECOND, 0);
            if (cal.getTimeInMillis() <= System.currentTimeMillis()) {
                cal.add(Calendar.DAY_OF_YEAR, 1);
            }

            Intent intent = new Intent(context, ReminderReceiver.class);
            intent.putExtra("title", titles[i]);
            intent.putExtra("body", bodies[i]);
            intent.putExtra("notifId", 1000 + i);
            intent.putExtra("hour", hour);
            intent.putExtra("minute", baseMinute);

            PendingIntent pi = PendingIntent.getBroadcast(
                    context,
                    1000 + i,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
            );

            am.setInexactRepeating(
                    AlarmManager.RTC_WAKEUP,
                    cal.getTimeInMillis(),
                    AlarmManager.INTERVAL_DAY,
                    pi
            );
        }
    }

    public static void cancelTodayReminders(Context context) {
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        for (int i = 0; i < 4; i++) {
            Intent intent = new Intent(context, ReminderReceiver.class);
            PendingIntent pi = PendingIntent.getBroadcast(
                    context,
                    1000 + i,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
            );
            am.cancel(pi);
        }
    }

    public static class AriseBridge {
        private final Context context;

        AriseBridge(Context context) {
            this.context = context;
        }

        @JavascriptInterface
        public void setReminders(int hour, int minute, int streak) {
            SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
            prefs.edit()
                    .putInt("remHour", hour)
                    .putInt("remMinute", minute)
                    .putInt("streak", streak)
                    .putBoolean("remEnabled", true)
                    .apply();
            scheduleEscalatingReminders(context, hour, minute, streak);
        }

        @JavascriptInterface
        public void markQuestDoneToday(String dateStr) {
            SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
            prefs.edit().putString("lastDoneDate", dateStr).apply();
        }

        @JavascriptInterface
        public void disableReminders() {
            SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
            prefs.edit().putBoolean("remEnabled", false).apply();
            cancelTodayReminders(context);
        }

        @JavascriptInterface
        public void startCamera(String slot, String type, String name, int target) {
            Intent intent = new Intent(context, CameraActivity.class);
            intent.putExtra("slot", slot);
            intent.putExtra("type", type);
            intent.putExtra("name", name);
            intent.putExtra("target", target);
            MainActivity activity = (MainActivity) context;
            activity.runOnUiThread(() -> activity.startActivityForResult(intent, 200));
        }

        @JavascriptInterface
        public void vibrate(int ms) {
            Vibrator v = (Vibrator) context.getSystemService(Context.VIBRATOR_SERVICE);
            if (v != null && v.hasVibrator()) {
                v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE));
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != 200 || resultCode != RESULT_OK || data == null) return;
        String slot = data.getStringExtra("slot");
        int count = data.getIntExtra("count", 0);
        if (slot == null || !slot.matches("[a-z_]+")) return;
        webView.evaluateJavascript("onCameraResult('" + slot + "'," + count + ")", null);
    }

    @Override
    public void onBackPressed() {
        if (webView.canGoBack()) webView.goBack();
        else super.onBackPressed();
    }
}
