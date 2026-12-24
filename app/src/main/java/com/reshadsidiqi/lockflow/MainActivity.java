package com.reshadsidiqi.lockflow;

import android.app.Activity;
import android.content.*;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.*;
import java.util.*;

public class MainActivity extends Activity {
  static boolean authed;

  static void style(Button b) {
    float d = b.getResources().getDisplayMetrics().density;
    GradientDrawable shape = new GradientDrawable();
    shape.setColor(0xFF14B8A6);
    shape.setCornerRadius(14 * d);
    b.setBackground(new InsetDrawable(shape, 0, (int) (4 * d), 0, (int) (4 * d)));
    b.setTextColor(0xFF0F1B33);
    b.setPadding(0, (int) (14 * d), 0, (int) (14 * d));
  }

  @Override protected void onCreate(Bundle state) {
    super.onCreate(state);
    LinearLayout box = new LinearLayout(this);
    box.setOrientation(LinearLayout.VERTICAL);
    box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
    box.setPadding(32, 32, 32, 32);
    Button enable = new Button(this);
    enable.setText("فعال‌سازی سرویس قفل (دسترسی‌پذیری)");
    enable.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
    TextView hint = new TextView(this);
    hint.setText("برنامه‌هایی را که می‌خواهید قفل شوند انتخاب کنید. نسخه " + BuildConfig.VERSION_NAME);
    final ListView list = new ListView(this);
    style(enable);
    box.addView(enable);
    Button change = new Button(this);
    change.setText("تغییر رمز");
    change.setOnClickListener(v -> startActivity(new Intent(this, LockActivity.class).putExtra("change", true)));
    style(change);
    box.addView(change);
    Button auto = new Button(this);
    auto.setText("اتوماسیون");
    style(auto);
    box.addView(auto);
    box.addView(hint);
    box.addView(list, -1, -1);
    setContentView(box);

    Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
    TreeMap<String, String> apps = new TreeMap<>();
    for (ResolveInfo r : getPackageManager().queryIntentActivities(launcher, 0)) {
      String pkg = r.activityInfo.packageName;
      if (!pkg.equals(getPackageName())) apps.put(r.loadLabel(getPackageManager()) + "\n" + pkg, pkg);
    }
    auto.setOnClickListener(v -> Automation.show(this, apps));
    final List<String> packages = new ArrayList<>(apps.values());
    list.setChoiceMode(ListView.CHOICE_MODE_MULTIPLE);
    final int icon = (int) (40 * getResources().getDisplayMetrics().density);
    list.setAdapter(new ArrayAdapter<String>(this, android.R.layout.simple_list_item_multiple_choice, new ArrayList<>(apps.keySet())) {
      @Override public View getView(int pos, View old, android.view.ViewGroup parent) {
        CheckedTextView row = (CheckedTextView) super.getView(pos, old, parent);
        row.setText(getItem(pos).split("\n")[0]);
        row.setCompoundDrawablePadding(icon / 3);
        try {
          Drawable image = getPackageManager().getApplicationIcon(packages.get(pos));
          image.setBounds(0, 0, icon, icon);
          row.setCompoundDrawablesRelative(image, null, null, null);
        } catch (Exception e) { row.setCompoundDrawablesRelative(null, null, null, null); }
        return row;
      }
    });
    Set<String> locked = LockService.prefs(this).getStringSet("apps", new HashSet<String>());
    for (int i = 0; i < packages.size(); i++) list.setItemChecked(i, locked.contains(packages.get(i)));
    list.setOnItemClickListener((a, v, pos, id) -> {
      Set<String> set = new HashSet<>();
      for (int i = 0; i < packages.size(); i++) if (list.isItemChecked(i)) set.add(packages.get(i));
      LockService.prefs(this).edit().putStringSet("apps", set).apply();
    });

    if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
    LockService.checkUpdate(this);
  }

  @Override protected void onStart() {
    super.onStart();
    if (!authed) startActivity(new Intent(this, LockActivity.class));
  }

  @Override protected void onStop() {
    super.onStop();
    if (!isChangingConfigurations()) authed = false;
  }
}
