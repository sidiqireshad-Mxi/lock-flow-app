package com.reshadsidiqi.lockflow;

import android.accessibilityservice.AccessibilityService;
import android.app.*;
import android.content.*;
import android.graphics.PixelFormat;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;
import java.text.SimpleDateFormat;
import android.os.Build;
import android.provider.Settings;
import android.view.accessibility.AccessibilityEvent;
import java.io.InputStream;
import java.net.*;
import java.util.*;
import org.json.JSONObject;

public class LockService extends AccessibilityService {
  static String unlocked;
  private static View cover;
  private static WindowManager windows;
  private String last;
  private final BroadcastReceiver screenOff = new BroadcastReceiver() {
    public void onReceive(Context c, Intent i) {
      String a = i.getAction();
      if (Intent.ACTION_SCREEN_OFF.equals(a)) { unlocked = null; last = null; }
      else if (Intent.ACTION_POWER_CONNECTED.equals(a)) Automation.run(c, "plug", "");
      else if (Intent.ACTION_POWER_DISCONNECTED.equals(a)) Automation.run(c, "unplug", "");
      else if (Intent.ACTION_BATTERY_LOW.equals(a)) Automation.run(c, "low", "");
      else Automation.run(c, "time", new SimpleDateFormat("HH:mm", Locale.US).format(new Date()));
    }
  };

  static SharedPreferences prefs(Context c) { return c.getSharedPreferences("lockflow", MODE_PRIVATE); }

  @Override protected void onServiceConnected() {
    IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_OFF);
    f.addAction(Intent.ACTION_POWER_CONNECTED);
    f.addAction(Intent.ACTION_POWER_DISCONNECTED);
    f.addAction(Intent.ACTION_BATTERY_LOW);
    f.addAction(Intent.ACTION_TIME_TICK);
    registerReceiver(screenOff, f);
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
    if (!p.equals(last)) { last = p; Automation.run(this, "app", p); }
    if (p.equals(unlocked)) return;
    unlocked = null;
    if (prefs(this).getStringSet("apps", new HashSet<String>()).contains(p)) {
      showCover();
      startActivity(new Intent(this, LockActivity.class).putExtra("pkg", p)
          .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
    }
  }

  /** Hides the locked app at once, while the lock screen is still starting. */
  private void showCover() {
    if (cover != null) return;
    windows = (WindowManager) getSystemService(WINDOW_SERVICE);
    cover = new View(this);
    cover.setBackgroundColor(0xFF0F1B33);
    windows.addView(cover, new WindowManager.LayoutParams(-1, -1,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.OPAQUE));
    new Handler(Looper.getMainLooper()).postDelayed(LockService::hideCover, 1500);
  }

  static void hideCover() {
    if (cover == null) return;
    try { windows.removeView(cover); } catch (Exception ignored) { }
    cover = null;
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
