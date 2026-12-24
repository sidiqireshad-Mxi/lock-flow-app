package com.reshadsidiqi.lockflow;

import android.app.*;
import android.content.*;
import android.media.AudioManager;
import android.os.Build;
import androidx.appcompat.app.AlertDialog;
import java.util.*;

/** Rules are stored one per line: trigger|triggerArg|action|actionArg|label */
class Automation {
  private static final String[] TRIGGERS = {"وصل شدن شارژر", "جدا شدن شارژر", "کم شدن باتری", "ساعت مشخص", "باز شدن یک برنامه"};
  private static final String[] T = {"plug", "unplug", "low", "time", "app"};
  private static final String[] ACTIONS = {"قطع صدای رسانه", "صدای رسانه تا آخر", "حالت لرزش", "نمایش اعلان", "باز کردن یک برنامه"};
  private static final String[] A = {"mute", "loud", "vibrate", "notify", "open"};

  static List<String> rules(Context c) {
    List<String> list = new ArrayList<>();
    for (String r : LockService.prefs(c).getString("rules", "").split("\n")) if (!r.isEmpty()) list.add(r);
    return list;
  }

  private static void save(Context c, List<String> list) {
    LockService.prefs(c).edit().putString("rules", android.text.TextUtils.join("\n", list)).apply();
  }

  static void show(Activity a, TreeMap<String, String> apps) {
    List<String> list = rules(a);
    String[] labels = new String[list.size()];
    for (int i = 0; i < labels.length; i++) labels[i] = list.get(i).split("\\|", 5)[4];
    AlertDialog.Builder b = new AlertDialog.Builder(a)
        .setTitle(labels.length == 0 ? "هنوز قانونی ندارید" : "برای حذف، قانون را لمس کنید")
        .setPositiveButton("قانون جدید", (d, w) -> add(a, apps))
        .setNegativeButton("بستن", null);
    if (labels.length > 0) b.setItems(labels, (d, i) -> new AlertDialog.Builder(a)
        .setMessage("این قانون حذف شود؟\n" + labels[i])
        .setPositiveButton("حذف", (x, y) -> { list.remove(i); save(a, list); show(a, apps); })
        .setNegativeButton("خیر", null).show());
    b.show();
  }

  private interface Picked { void done(String arg, String label); }

  private static void pickApp(Activity a, TreeMap<String, String> apps, Picked p) {
    String[] names = new String[apps.size()];
    int n = 0;
    for (String k : apps.keySet()) names[n++] = k.split("\n")[0];
    List<String> packages = new ArrayList<>(apps.values());
    new AlertDialog.Builder(a).setTitle("کدام برنامه؟")
        .setItems(names, (d, i) -> p.done(packages.get(i), names[i])).show();
  }

  private static void add(Activity a, TreeMap<String, String> apps) {
    new AlertDialog.Builder(a).setTitle("وقتی…").setItems(TRIGGERS, (d, t) -> {
      Picked next = (targ, tl) -> new AlertDialog.Builder(a).setTitle("آنگاه…").setItems(ACTIONS, (d2, i) -> {
        Picked end = (aarg, al) -> {
          List<String> list = rules(a);
          list.add(T[t] + "|" + targ + "|" + A[i] + "|" + aarg + "|" + TRIGGERS[t] + " " + tl + " ← " + ACTIONS[i] + " " + al);
          save(a, list);
          show(a, apps);
        };
        if (A[i].equals("open")) pickApp(a, apps, end); else end.done("", "");
      }).show();
      if (T[t].equals("app")) pickApp(a, apps, next);
      else if (T[t].equals("time")) new TimePickerDialog(a, (v, h, m) -> {
        String s = String.format(Locale.US, "%02d:%02d", h, m);
        next.done(s, s);
      }, 8, 0, true).show();
      else next.done("", "");
    }).show();
  }

  static void run(Context c, String trigger, String arg) {
    for (String line : rules(c)) {
      String[] r = line.split("\\|", 5);
      if (!r[0].equals(trigger) || !r[1].equals(arg)) continue;
      try {
        AudioManager audio = c.getSystemService(AudioManager.class);
        if (r[2].equals("mute")) audio.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0);
        else if (r[2].equals("loud")) audio.setStreamVolume(AudioManager.STREAM_MUSIC, audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC), 0);
        else if (r[2].equals("vibrate")) audio.setRingerMode(AudioManager.RINGER_MODE_VIBRATE);
        else if (r[2].equals("open")) {
          Intent i = c.getPackageManager().getLaunchIntentForPackage(r[3]);
          if (i != null) c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } else {
          NotificationManager n = c.getSystemService(NotificationManager.class);
          Notification.Builder b;
          if (Build.VERSION.SDK_INT >= 26) {
            n.createNotificationChannel(new NotificationChannel("auto", "اتوماسیون", NotificationManager.IMPORTANCE_DEFAULT));
            b = new Notification.Builder(c, "auto");
          } else b = new Notification.Builder(c);
          n.notify(line.hashCode(), b.setSmallIcon(android.R.drawable.ic_dialog_info)
              .setContentTitle("Lock Flow").setContentText(r[4]).build());
        }
      } catch (Exception ignored) { }
    }
  }
}
