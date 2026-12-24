package com.reshadsidiqi.lockflow;

import android.content.*;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.InputType;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.FragmentActivity;
import java.security.MessageDigest;
import java.security.SecureRandom;

public class LockActivity extends FragmentActivity {
  private String first;
  private int wrong;
  private long blockedUntil;
  private boolean done;
  private Runnable autoFinger;
  private boolean setup, usePattern;
  private TextView title;

  @Override protected void onCreate(Bundle state) {
    super.onCreate(state);
    final SharedPreferences p = LockService.prefs(this);
    setup = !p.contains("pin") || getIntent().getBooleanExtra("change", false);
    LinearLayout box = new LinearLayout(this);
    box.setOrientation(LinearLayout.VERTICAL);
    box.setGravity(Gravity.CENTER);
    box.setPadding(64, 64, 64, 64);
    box.setBackgroundColor(0xFF0F1B33);
    box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
    title = new TextView(this);
    title.setTextSize(22);
    title.setTextColor(-1);
    title.setGravity(Gravity.CENTER);
    usePattern = p.getBoolean("pattern", false);
    title.setText(prompt());
    final EditText pin = new EditText(this);
    pin.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
    pin.setTextColor(-1);
    pin.setGravity(Gravity.CENTER);
    Button ok = new Button(this);
    ok.setText("تأیید");
    MainActivity.style(ok);
    final PatternView pattern = new PatternView(this, this::submit);
    box.addView(title);
    box.addView(pin, -1, -2);
    box.addView(ok, -1, -2);
    int size = (int) (280 * getResources().getDisplayMetrics().density);
    box.addView(pattern, size, size);
    ok.setOnClickListener(v -> {
      String typed = pin.getText().toString();
      pin.setText("");
      submit(typed);
    });
    final Button mode = new Button(this);
    MainActivity.style(mode);
    final Runnable refresh = () -> {
      pin.setVisibility(usePattern ? View.GONE : View.VISIBLE);
      ok.setVisibility(usePattern ? View.GONE : View.VISIBLE);
      pattern.setVisibility(usePattern ? View.VISIBLE : View.GONE);
      mode.setText(usePattern ? "استفاده از رمز عددی" : "استفاده از الگو");
    };
    mode.setOnClickListener(v -> {
      usePattern = !usePattern;
      first = null;
      title.setText(prompt());
      refresh.run();
    });
    if (setup) box.addView(mode, -1, -2);
    refresh.run();

    if (!setup && BiometricManager.from(this).canAuthenticate() == BiometricManager.BIOMETRIC_SUCCESS) {
      final BiometricPrompt prompt = new BiometricPrompt(this, ContextCompat.getMainExecutor(this),
          new BiometricPrompt.AuthenticationCallback() {
            @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult r) { success(); }
          });
      final BiometricPrompt.PromptInfo info = new BiometricPrompt.PromptInfo.Builder()
          .setTitle("Lock Flow").setNegativeButtonText("انصراف").build();
      Button finger = new Button(this);
      finger.setText("اثر انگشت");
      MainActivity.style(finger);
      finger.setOnClickListener(v -> prompt.authenticate(info));
      box.addView(finger, -1, -2);
      if (state == null) autoFinger = () -> prompt.authenticate(info);
    }
    setContentView(box);
  }

  @Override public void onWindowFocusChanged(boolean focus) {
    super.onWindowFocusChanged(focus);
    if (focus) LockService.hideCover();
    if (focus && autoFinger != null) {
      getWindow().getDecorView().postDelayed(autoFinger, 150);
      autoFinger = null;
    }
  }

  private String prompt() {
    if (usePattern) return setup ? "الگو بکشید (حداقل ۴ نقطه)" : "الگو را بکشید";
    return setup ? "یک رمز عددی بسازید (حداقل ۴ رقم)" : "رمز را وارد کنید";
  }

  private void submit(String s) {
    SharedPreferences p = LockService.prefs(this);
    if (setup) {
      if (s.length() < 4) { title.setText(prompt()); return; }
      if (first == null) { first = s; title.setText("دوباره تکرار کنید"); }
      else if (first.equals(s)) {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        String t = Base64.encodeToString(salt, Base64.NO_WRAP);
        p.edit().putString("salt", t).putString("pin", hash(t + s)).putBoolean("pattern", usePattern).apply();
        success();
      } else { first = null; title.setText("یکسان نبود. " + prompt()); }
      return;
    }
    if (SystemClock.elapsedRealtime() < blockedUntil) { title.setText("۳۰ ثانیه صبر کنید"); return; }
    if (hash(p.getString("salt", "") + s).equals(p.getString("pin", ""))) success();
    else {
      title.setText("اشتباه است، دوباره امتحان کنید");
      if (++wrong % 5 == 0) blockedUntil = SystemClock.elapsedRealtime() + 30000;
    }
  }

  private static String hash(String s) {
    try {
      return Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(s.getBytes("UTF-8")), Base64.NO_WRAP);
    } catch (Exception e) { throw new RuntimeException(e); }
  }

  private void success() {
    done = true;
    String pkg = getIntent().getStringExtra("pkg");
    if (pkg == null) MainActivity.authed = true; else LockService.unlocked = pkg;
    finish();
  }

  @Override public void onBackPressed() {
    startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    finish();
  }

  @Override protected void onStop() {
    super.onStop();
    if (!done && !isChangingConfigurations()) finish();
  }
}
