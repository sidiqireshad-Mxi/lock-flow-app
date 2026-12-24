package com.reshadsidiqi.lockflow;

import android.content.Context;
import android.graphics.*;
import android.view.MotionEvent;
import android.view.View;

/** 3x3 unlock pattern. Reports the touched dots as a string such as "0124". */
class PatternView extends View {
  interface Done { void on(String pattern); }
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final StringBuilder path = new StringBuilder();
  private final Done done;
  private float x, y;

  PatternView(Context c, Done done) { super(c); this.done = done; }

  private float center(int i) { return (i + 0.5f) * getWidth() / 3f; }

  @Override protected void onDraw(Canvas canvas) {
    paint.setColor(0xFF14B8A6);
    paint.setStrokeWidth(getWidth() / 60f);
    for (int k = 0; k < path.length(); k++) {
      int d = path.charAt(k) - '0';
      float toX = x, toY = y;
      if (k + 1 < path.length()) {
        int n = path.charAt(k + 1) - '0';
        toX = center(n % 3);
        toY = center(n / 3);
      }
      canvas.drawLine(center(d % 3), center(d / 3), toX, toY, paint);
    }
    for (int d = 0; d < 9; d++) {
      boolean on = path.indexOf(String.valueOf(d)) >= 0;
      paint.setColor(on ? 0xFF14B8A6 : 0xFF8392B0);
      canvas.drawCircle(center(d % 3), center(d / 3), getWidth() / (on ? 24f : 36f), paint);
    }
  }

  @Override public boolean onTouchEvent(MotionEvent e) {
    x = e.getX();
    y = e.getY();
    if (e.getAction() == MotionEvent.ACTION_DOWN) path.setLength(0);
    for (int d = 0; d < 9; d++) {
      if (path.indexOf(String.valueOf(d)) < 0
          && Math.hypot(x - center(d % 3), y - center(d / 3)) < getWidth() / 9f) path.append(d);
    }
    if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL) {
      String result = path.toString();
      path.setLength(0);
      if (e.getAction() == MotionEvent.ACTION_UP && !result.isEmpty()) done.on(result);
    }
    invalidate();
    return true;
  }
}
