package com.reshadsidiqi.lockflow;

import android.accessibilityservice.AccessibilityService;
import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.view.accessibility.AccessibilityEvent;
import java.io.InputStream;
import java.net.*;
import java.util.*;
import org.json.JSONObject;

public class LockService extends AccessibilityService {
  static String unlocked;
  private final BroadcastReceiver screenOff = new BroadcastReceiver() {
    public void onReceive(Context c, Intent i) { unlocked = null; }
  };

  static SharedPreferences prefs(Context c) { return c.getSharedPreferences("lockflow", MODE_PRIVATE); }

  @Override protected void onServiceConnected() {
    registerReceiver(screenOff, new IntentFilter(Intent.ACTION_SCREEN_OFF));
  }

  @Override public boolean onUnbind(Intent i) {
    try { unregisterReceiver(screenOff); } catch (Exception ignored) { }
    return false;
  }

  @Override public void onAccessibilityEvent(AccessibilityEvent e) {
    if (e.getPackageName() == null) return;
    String p = e.getPackageName().toString();
    String keyboard = Settings.Secure.getString(getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
    if (p.equals(getPackageName()) || p.equals("com.android.systemui") || p.equals("android")
        || (keyboard != null && keyboard.startsWith(p + "/"))) return;
    if (System.currentTimeMillis() - prefs(this).getLong("checked", 0) > 43200000L) checkUpdate(this);
    if (p.equals(unlocked)) return;
    unlocked = null;
    if (prefs(this).getStringSet("apps", new HashSet<String>()).contains(p)) {
      startActivity(new Intent(this, LockActivity.class).putExtra("pkg", p)
          .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
    }
  }

  @Override public void onInterrupt() { }

  static void checkUpdate(Context context) {
    final Context c = context.getApplicationContext();
    prefs(c).edit().putLong("checked", System.currentTimeMillis()).apply();
    new Thread(() -> {
      try {
        HttpURLConnection h = (HttpURLConnection) new URL(
            "https://api.github.com/repos/sidiqireshad-Mxi/lock-flow-app/releases/latest").openConnection();
        h.setConnectTimeout(10000);
        h.setReadTimeout(10000);
        JSONObject o;
        try (InputStream in = h.getInputStream(); Scanner s = new Scanner(in, "UTF-8")) {
          o = new JSONObject(s.useDelimiter("\\A").next());
        }
        if (Integer.parseInt(o.getString("tag_name").substring(1)) <= BuildConfig.VERSION_CODE) return;
        NotificationManager n = c.getSystemService(NotificationManager.class);
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
          n.createNotificationChannel(new NotificationChannel("update", "آپدیت", NotificationManager.IMPORTANCE_DEFAULT));
          b = new Notification.Builder(c, "update");
        } else b = new Notification.Builder(c);
        Intent open = new Intent(Intent.ACTION_VIEW, Uri.parse(o.getString("html_url")));
        n.notify(1, b.setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("نسخه جدید Lock Flow آماده است")
            .setContentText("برای دانلود لمس کنید")
            .setContentIntent(PendingIntent.getActivity(c, 0, open, PendingIntent.FLAG_IMMUTABLE))
            .setAutoCancel(true).build());
      } catch (Exception ignored) { }
    }).start();
  }
}
