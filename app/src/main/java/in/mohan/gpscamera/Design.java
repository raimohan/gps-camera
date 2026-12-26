package in.mohan.gpscamera;

import android.animation.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.view.animation.*;
import android.widget.*;
import java.util.*;

final class Design {
  static final int WHITE = 0xfff8f8fa,
      GOLD = Mark.GOLD,
      MUTED = 0xffadaeb3,
      RED = 0xffff444d,
      PANEL = 0xff18191c;

  static int dp(Context c, float value) {
    return Math.round(value * c.getResources().getDisplayMetrics().density);
  }

  static GradientDrawable round(int color, float radius) {
    GradientDrawable g = new GradientDrawable();
    g.setCornerRadius(radius);
    g.setColor(color);
    return g;
  }

  static TextView label(Context c, String text, float size, int color, boolean medium) {
    TextView t = new TextView(c);
    t.setText(text);
    t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, size);
    t.setTextColor(color);
    t.setGravity(Gravity.CENTER);
    t.setIncludeFontPadding(false);
    if (medium) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    return t;
  }

  static void click(View v, Runnable action) {
    v.setClickable(true);
    v.setFocusable(true);
    v.setOnClickListener(
        a -> {
          a.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
          action.run();
        });
    v.setOnTouchListener(
        (a, e) -> {
          if (e.getActionMasked() == MotionEvent.ACTION_DOWN)
            a.animate().scaleX(.9f).scaleY(.9f).alpha(.72f).setDuration(70).start();
          if (e.getActionMasked() == MotionEvent.ACTION_UP
              || e.getActionMasked() == MotionEvent.ACTION_CANCEL)
            a.animate()
                .scaleX(1f)
                .scaleY(1f)
                .alpha(1)
                .setDuration(145)
                .setInterpolator(new DecelerateInterpolator())
                .start();
          return false;
        });
  }

  static final class Icon extends View {
    String key;
    int color = WHITE;
    final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Path path = new Path();
    float size = 23;

    Icon(Context c, String k, String description) {
      super(c);
      key = k;
      setContentDescription(description);
    }

    void set(String k, int tint) {
      key = k;
      color = tint;
      invalidate();
    }

    void line(Canvas c, float x, float y, float xx, float yy) {
      c.drawLine(x, y, xx, yy, p);
    }

    void trace(Canvas c, float... a) {
      path.reset();
      path.moveTo(a[0], a[1]);
      for (int n = 2; n < a.length; n += 2) path.lineTo(a[n], a[n + 1]);
      c.drawPath(path, p);
    }

    void dot(Canvas c, float x, float y, float r) {
      p.setStyle(Paint.Style.FILL);
      c.drawCircle(x, y, r, p);
      p.setStyle(Paint.Style.STROKE);
    }

    @Override
    protected void onDraw(Canvas c) {
      float s = dp(getContext(), size) / 24f;
      c.translate(getWidth() / 2f - 12 * s, getHeight() / 2f - 12 * s);
      c.scale(s, s);
      p.setColor(color);
      p.setStrokeWidth(1.8f);
      p.setStrokeCap(Paint.Cap.ROUND);
      p.setStrokeJoin(Paint.Join.ROUND);
      p.setStyle(Paint.Style.STROKE);
      switch (key) {
        case "flash":
        case "auto":
        case "torch":
          p.setStyle(key.equals("torch") ? Paint.Style.FILL : Paint.Style.STROKE);
          trace(c, 13.7f, 1.8f, 4.6f, 13.2f, 11, 13.2f, 10, 22, 19.4f, 9.6f, 13, 9.6f, 13.7f, 1.8f);
          if (key.equals("auto")) {
            p.setStrokeWidth(1.5f);
            trace(c, 16, 21.5f, 18.6f, 16, 21.2f, 21.5f);
            line(c, 17, 20, 20, 20);
          }
          break;
        case "flashOff":
          trace(c, 8, 9, 4.6f, 13.2f, 11, 13.2f, 10, 22, 14.5f, 16.6f);
          trace(c, 10.8f, 5.7f, 13.7f, 1.8f, 13, 9.6f, 19.4f, 9.6f, 17.6f, 12);
          line(c, 3, 3, 21, 21);
          break;
        case "timer":
          c.drawCircle(12, 13.6f, 8.1f, p);
          line(c, 9.7f, 1.8f, 14.3f, 1.8f);
          line(c, 18.4f, 6.9f, 20, 5.3f);
          line(c, 12, 13.6f, 12, 8.5f);
          dot(c, 12, 13.6f, 1.3f);
          break;
        case "gps":
        case "off":
          c.drawCircle(12, 12, 7.9f, p);
          line(c, 12, 1.5f, 12, 4);
          line(c, 12, 20, 12, 22.5f);
          line(c, 1.5f, 12, 4, 12);
          line(c, 20, 12, 22.5f, 12);
          if (key.equals("off")) line(c, 3, 3, 21, 21);
          else dot(c, 12, 12, 3.5f);
          break;
        case "tune":
          for (int i = 0; i < 3; i++) {
            int y = 5 + 7 * i, x = i == 1 ? 15 : 9;
            line(c, 2.4f, y, x - 2.3f, y);
            line(c, x + 2.3f, y, 21.6f, y);
            c.drawCircle(x, y, 2.2f, p);
          }
          break;
        case "switch":
          c.drawArc(2.5f, 2.5f, 21.5f, 21.5f, 199, 132, false, p);
          trace(c, 20.5f, 2.8f, 20.5f, 7.8f, 15.5f, 7.8f);
          c.drawArc(2.5f, 2.5f, 21.5f, 21.5f, 19, 132, false, p);
          trace(c, 3.5f, 21.2f, 3.5f, 16.2f, 8.5f, 16.2f);
          dot(c, 12, 12, 2.7f);
          break;
        case "album":
          c.drawRoundRect(2.5f, 3.5f, 21.5f, 20.5f, 4, 4, p);
          dot(c, 8, 9, 1.8f);
          trace(c, 4, 18, 9, 13.5f, 12, 16, 17, 10.5f, 21, 14.5f);
          break;
        case "mic":
        case "mute":
          if (key.equals("mic")) {
            c.drawRoundRect(8.7f, 1.7f, 15.3f, 14.3f, 3.3f, 3.3f, p);
            c.drawArc(5, 4, 19, 18, 0, 180, false, p);
          } else {
            c.drawArc(5, 4, 19, 18, 62, 118, false, p);
            c.drawArc(5, 4, 19, 18, 0, 18, false, p);
            c.drawArc(8.7f, 1.7f, 15.3f, 8.3f, 180, 180, false, p);
            line(c, 15.3f, 5, 15.3f, 10);
            line(c, 3, 3, 21, 21);
          }
          line(c, 12, 18, 12, 22);
          break;
        case "pause":
          p.setStrokeWidth(3);
          line(c, 8, 5, 8, 19);
          line(c, 16, 5, 16, 19);
          break;
        case "play":
          p.setStyle(Paint.Style.FILL);
          trace(c, 6, 3, 20, 12, 6, 21, 6, 3);
          break;
        case "close":
          line(c, 5, 5, 19, 19);
          line(c, 19, 5, 5, 19);
          break;
        case "check":
          trace(c, 4, 12, 9.5f, 17.5f, 20, 6.5f);
          break;
        case "arrow":
          trace(c, 9, 6, 15, 12, 9, 18);
          break;
        case "share":
          c.drawCircle(6, 12, 3, p);
          c.drawCircle(18, 5, 3, p);
          c.drawCircle(18, 19, 3, p);
          line(c, 8.8f, 10.5f, 15.3f, 6.6f);
          line(c, 8.8f, 13.6f, 15.3f, 17.4f);
          break;
        case "pin":
          path.reset();
          path.moveTo(12, 22);
          path.cubicTo(10, 20, 4, 14, 4, 10);
          path.arcTo(4, 2, 20, 18, 180, 180, false);
          path.cubicTo(20, 14, 14, 20, 12, 22);
          c.drawPath(path, p);
          c.drawCircle(12, 10, 3, p);
          break;
        case "back":
          trace(c, 14.5f, 4, 6.5f, 12, 14.5f, 20);
          break;
        case "grid":
          for (int i = 0; i < 4; i++) {
            int x = 3 + 10 * (i % 2), y = 3 + 10 * (i / 2);
            c.drawRoundRect(x, y, x + 7.4f, y + 7.4f, 1.5f, 1.5f, p);
          }
          break;
        case "edit":
          trace(c, 3, 21, 4.1f, 16, 16.9f, 3.2f, 20.8f, 7.1f, 8, 19.9f, 3, 21);
          line(c, 14.1f, 6.1f, 18, 10);
          break;
        case "info":
          c.drawCircle(12, 12, 9.2f, p);
          dot(c, 12, 7.4f, 1.1f);
          line(c, 12, 11, 12, 16.4f);
          break;
        case "crop":
          trace(c, 6, 2, 6, 18, 22, 18);
          trace(c, 2, 6, 18, 6, 18, 22);
          break;
        case "rotate":
          c.drawArc(3, 3, 21, 21, -143, 292, false, p);
          trace(c, 15.6f, 8.5f, 20.9f, 7.9f, 20.1f, 2.6f);
          c.drawRoundRect(9, 9, 15, 15, 1, 1, p);
          break;
        case "flip":
          line(c, 12, 2, 12, 22);
          trace(c, 8, 6, 2, 18, 8, 18, 8, 6);
          trace(c, 16, 6, 22, 18, 16, 18, 16, 6);
          break;
        case "undo":
        case "redo":
          if (key.equals("redo")) c.scale(-1, 1, 12, 12);
          trace(c, 8, 5, 3, 10, 8, 15);
          path.reset();
          path.moveTo(3, 10);
          path.lineTo(12, 10);
          path.quadTo(21, 10, 21, 19);
          c.drawPath(path, p);
          break;
        case "filter":
          c.drawCircle(12, 8, 5.5f, p);
          c.drawCircle(7.6f, 15.5f, 5.5f, p);
          c.drawCircle(16.4f, 15.5f, 5.5f, p);
          break;
        case "compare":
          c.drawRoundRect(3, 5, 21, 19, 2, 2, p);
          line(c, 12, 2, 12, 22);
          break;
        case "plus":
          line(c, 4, 12, 20, 12);
          line(c, 12, 4, 12, 20);
          break;
        case "bin":
          line(c, 3, 6, 21, 6);
          trace(c, 5, 6, 6, 21, 18, 21, 19, 6);
          trace(c, 9, 6, 9, 2, 15, 2, 15, 6);
          line(c, 10, 10, 10, 17);
          line(c, 14, 10, 14, 17);
          break;
      }
    }
  }

  static class Shutter extends View {
    final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    float video = 0, stop = 0;
    ValueAnimator anim;
    int last = -1;

    Shutter(Context c) {
      super(c);
      setContentDescription("Take photo");
    }

    void show(boolean movie, boolean recording) {
      int next = recording ? 2 : movie ? 1 : 0;
      if (next == last) return;
      last = next;
      setContentDescription(recording ? "Stop recording" : movie ? "Record video" : "Take photo");
      if (anim != null) anim.cancel();
      float a = video, b = stop;
      anim = ValueAnimator.ofFloat(0f, 1f);
      anim.setDuration(195);
      anim.addUpdateListener(
          x -> {
            float f = (float) x.getAnimatedValue();
            video = a + ((movie ? 1 : 0) - a) * f;
            stop = b + ((recording ? 1 : 0) - b) * f;
            invalidate();
          });
      anim.start();
    }

    @Override
    protected void onDraw(Canvas c) {
      float d = Math.min(getWidth(), getHeight()) / 82f;
      c.translate(getWidth() * .5f, getHeight() * .5f);
      c.scale(d, d);
      p.setStyle(Paint.Style.STROKE);
      p.setStrokeWidth(3.4f);
      p.setColor(Color.WHITE);
      c.drawCircle(0, 0, 37.5f, p);
      p.setStyle(Paint.Style.FILL);
      p.setColor((int) new ArgbEvaluator().evaluate(video, 0xfffdfdfd, RED));
      float radius = 32.5f - 18 * stop, round = radius - 10 * stop;
      c.drawRoundRect(-radius, -radius, radius, radius, round, round, p);
    }
  }

  static class Guide extends View {
    boolean grid, level;
    float roll;
    final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);

    Guide(Context c) {
      super(c);
    }

    @Override
    protected void onDraw(Canvas c) {
      float w = getWidth(), h = getHeight();
      if (grid) {
        ink.setColor(0x85ffffff);
        ink.setStrokeWidth(Math.max(1, w / 900));
        for (int i = 1; i < 3; i++) {
          c.drawLine(w * i / 3, 0, w * i / 3, h, ink);
          c.drawLine(0, h * i / 3, w, h * i / 3, ink);
        }
      }
      if (level && !Float.isNaN(roll) && Math.abs(roll) < 35) {
        c.translate(w / 2, h / 2);
        ink.setStrokeWidth(dp(getContext(), 2f));
        ink.setStrokeCap(Paint.Cap.ROUND);
        ink.setColor(Math.abs(roll) < 1.5 ? GOLD : 0xb0ffffff);
        c.drawLine(-w * .14f, 0, -w * .08f, 0, ink);
        c.drawLine(w * .08f, 0, w * .14f, 0, ink);
        c.rotate(roll);
        c.drawLine(-w * .066f, 0, w * .066f, 0, ink);
      }
    }
  }

  static class Impression extends View {
    Mark mark;
    private int rotation;

    Impression(Context c) {
      super(c);
    }

    void orientation(int degrees) {
      rotation = degrees;
      invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
      if (mark == null) return;
      boolean side = rotation % 180 != 0;
      float w = side ? getHeight() : getWidth(), h = side ? getWidth() : getHeight();
      int save = c.save();
      c.translate(getWidth() / 2f, getHeight() / 2f);
      c.rotate(-rotation);
      c.translate(-w / 2, -h / 2);
      mark.draw(c, w, h);
      c.restoreToCount(save);
    }
  }
}
