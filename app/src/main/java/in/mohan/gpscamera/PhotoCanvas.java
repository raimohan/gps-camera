package in.mohan.gpscamera;

import static in.mohan.gpscamera.Design.*;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.view.*;
import android.view.animation.DecelerateInterpolator;
import java.util.function.IntConsumer;

/** Interactive preview. Bitmaps only change on loading and export, never for a slider tick. */
final class PhotoCanvas extends View {
  final Bitmap photo;
  private final Paint paint =
      new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG | Paint.ANTI_ALIAS_FLAG);
  private final Paint lines = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final RectF frame = new RectF(), bounds = new RectF();
  private final GestureDetector taps;
  private final ScaleGestureDetector pinch;
  private final float density;
  private final PhotoEdits original = new PhotoEdits(false);
  PhotoEdits edits = original;
  boolean editing, cropping, compare;
  Runnable tap = () -> {}, beforeCrop = () -> {}, afterCrop = () -> {};
  IntConsumer swipe = i -> {};
  private float zoom = 1, panX, panY;
  private float fitW, fitH, initialX, initialY;
  private boolean multi, zooming;
  private int selected;
  private RectF start;
  private ValueAnimator motion;

  PhotoCanvas(Context c, Bitmap bitmap) {
    super(c);
    photo = bitmap;
    density = c.getResources().getDisplayMetrics().density;
    setContentDescription("Photo. Double tap to zoom. Swipe to change photos.");
    setClickable(true);
    pinch =
        new ScaleGestureDetector(
            c,
            new ScaleGestureDetector.SimpleOnScaleGestureListener() {
              public boolean onScaleBegin(ScaleGestureDetector g) {
                multi = true;
                return true;
              }

              public boolean onScale(ScaleGestureDetector g) {
                scaleAt(zoom * g.getScaleFactor(), g.getFocusX(), g.getFocusY());
                return true;
              }
            });
    pinch.setQuickScaleEnabled(false);
    taps =
        new GestureDetector(
            c,
            new GestureDetector.SimpleOnGestureListener() {
              public boolean onDown(MotionEvent e) {
                return true;
              }

              @Override
              public void onLongPress(MotionEvent e) {
                if (!editing && !multi && !zooming && isLongClickable() && isAttachedToWindow()) {
                  multi = true; // Consume this gesture, including the following finger lift.
                  performLongClick();
                }
              }

              public boolean onSingleTapConfirmed(MotionEvent e) {
                if (!multi && !editing && isAttachedToWindow()) performClick();
                return true;
              }

              public boolean onDoubleTap(MotionEvent e) {
                zooming = true;
                float x = e.getX(), y = e.getY();
                float to = zoom > 1.1f ? 1 : 2.6f;
                if (motion != null) motion.cancel();
                motion = ValueAnimator.ofFloat(zoom, to);
                motion.setDuration(210);
                motion.setInterpolator(new DecelerateInterpolator());
                motion.addUpdateListener(a -> scaleAt((float) a.getAnimatedValue(), x, y));
                motion.start();
                return true;
              }

              public boolean onScroll(MotionEvent down, MotionEvent move, float dx, float dy) {
                if (zoom > 1 && !multi && !zooming) {
                  panX -= dx;
                  panY -= dy;
                  clampPan();
                  invalidate();
                }
                return true;
              }
            });
  }

  @Override
  public boolean performClick() {
    super.performClick();
    tap.run();
    return true;
  }

  @Override
  protected void onDetachedFromWindow() {
    if (motion != null) motion.cancel();
    super.onDetachedFromWindow();
  }

  private static float clamp(float a, float low, float high) {
    return Math.max(low, Math.min(a, high));
  }

  private void clampPan() {
    float lx = Math.max(0, (fitW * zoom - getWidth()) / 2),
        ly = Math.max(0, (fitH * zoom - getHeight()) / 2);
    panX = clamp(panX, -lx, lx);
    panY = clamp(panY, -ly, ly);
  }

  void resetZoom() {
    if (motion != null) motion.cancel();
    panX = panY = 0;
    zoom = 1;
    invalidate();
  }

  private void scaleAt(float level, float x, float y) {
    float next = clamp(level, 1, 7), factor = next / zoom;
    panX = (x - getWidth() / 2f) * (1 - factor) + panX * factor;
    panY = (y - getHeight() / 2f) * (1 - factor) + panY * factor;
    zoom = next;
    clampPan();
    invalidate();
  }

  void show(PhotoEdits value, boolean cropMode) {
    edits = value;
    editing = true;
    cropping = cropMode;
    paint.setColorFilter(value.filter());
    resetZoom();
  }

  void compare(boolean enabled) {
    compare = enabled;
    invalidate();
  }

  @Override
  protected void onDraw(Canvas canvas) {
    PhotoEdits p = compare ? original : edits;
    float pad = editing ? density * (cropping ? 19 : 8) : 0;
    float iw = p.width(photo), ih = p.height(photo);
    if (!cropping) {
      iw *= p.right - p.left;
      ih *= p.bottom - p.top;
    }
    float fit = Math.min((getWidth() - pad * 2) / iw, (getHeight() - pad * 2) / ih);
    if (fit <= 0) return;
    fitW = iw * fit;
    fitH = ih * fit;
    clampPan();
    float cx = getWidth() * .5f + panX, cy = getHeight() * .5f + panY;
    frame.set(
        cx - fitW * zoom / 2, cy - fitH * zoom / 2, cx + fitW * zoom / 2, cy + fitH * zoom / 2);
    ColorFilter old = paint.getColorFilter();
    if (compare) paint.setColorFilter(null);
    p.draw(canvas, photo, frame, cropping, paint);
    paint.setColorFilter(old);
    if (!cropping || compare) return;
    bounds.set(
        frame.left + frame.width() * p.left,
        frame.top + frame.height() * p.top,
        frame.left + frame.width() * p.right,
        frame.top + frame.height() * p.bottom);
    canvas.save();
    canvas.clipOutRect(bounds);
    canvas.drawColor(0xb3000000);
    canvas.restore();
    lines.setStyle(Paint.Style.STROKE);
    lines.setColor(0x8cffffff);
    lines.setStrokeWidth(.65f * density);
    for (int i = 1; i <= 2; i++) {
      float x = bounds.left + bounds.width() * i / 3f, y = bounds.top + bounds.height() * i / 3f;
      canvas.drawLine(x, bounds.top, x, bounds.bottom, lines);
      canvas.drawLine(bounds.left, y, bounds.right, y, lines);
    }
    lines.setStrokeWidth(1.2f * density);
    lines.setColor(Color.WHITE);
    canvas.drawRect(bounds, lines);
    lines.setColor(selected != 0 ? GOLD : WHITE);
    lines.setStrokeCap(Paint.Cap.SQUARE);
    lines.setStrokeWidth(3.1f * density);
    float length = Math.min(17 * density, Math.min(bounds.width(), bounds.height()) / 4);
    for (int i = 0; i < 4; i++) {
      int h = i % 2 == 0 ? 1 : -1, v = i < 2 ? 1 : -1;
      float x = h == 1 ? bounds.left : bounds.right, y = v == 1 ? bounds.top : bounds.bottom;
      canvas.drawLine(x, y, x + h * length, y, lines);
      canvas.drawLine(x, y, x, y + v * length, lines);
    }
  }

  @Override
  public boolean onTouchEvent(MotionEvent e) {
    int a = e.getActionMasked();
    if (editing) {
      if (cropping && !compare) return cropTouch(e);
      return true;
    }
    if (a == MotionEvent.ACTION_DOWN) {
      if (motion != null) motion.cancel();
      multi = false;
      zooming = false;
      initialX = e.getX();
      initialY = e.getY();
    }
    if (e.getPointerCount() > 1) multi = true;
    pinch.onTouchEvent(e);
    taps.onTouchEvent(e);
    if (a == MotionEvent.ACTION_UP && zoom <= 1 && !multi && !zooming) {
      float dx = e.getX() - initialX, dy = e.getY() - initialY;
      if (Math.abs(dx) > density * 50 && Math.abs(dx) > Math.abs(dy) * 1.3f)
        swipe.accept(dx < 0 ? 1 : -1);
    }
    return true;
  }

  private boolean cropTouch(MotionEvent event) {
    if (frame.width() <= 0 || frame.height() <= 0) return true;
    float x = event.getX(), y = event.getY();
    switch (event.getActionMasked()) {
      case MotionEvent.ACTION_DOWN:
        float reach = 26 * density;
        if (x < bounds.left - reach
            || x > bounds.right + reach
            || y < bounds.top - reach
            || y > bounds.bottom + reach) return true;
        initialX = x;
        initialY = y;
        start = edits.crop();
        selected =
            (x < bounds.centerX() && x - bounds.left < reach)
                ? 1
                : x >= bounds.centerX() && bounds.right - x < reach ? 2 : 0;
        selected |=
            (y < bounds.centerY() && y - bounds.top < reach)
                ? 4
                : y >= bounds.centerY() && bounds.bottom - y < reach ? 8 : 0;
        if (selected == 0) selected = 16;
        beforeCrop.run();
        invalidate();
        break;
      case MotionEvent.ACTION_MOVE:
        if (selected == 0 || event.getPointerCount() != 1) break;
        float dx = (x - initialX) / frame.width(), dy = (y - initialY) / frame.height();
        RectF r = new RectF(start);
        float minW = Math.min(.22f, density * 50 / frame.width()),
            minH = Math.min(.22f, density * 50 / frame.height());
        if (selected == 16) {
          r.offset(
              clamp(dx, -start.left, 1 - start.right), clamp(dy, -start.top, 1 - start.bottom));
        } else if (edits.ratio == 0) {
          if ((selected & 1) != 0) r.left = clamp(start.left + dx, 0, r.right - minW);
          if ((selected & 2) != 0) r.right = clamp(start.right + dx, r.left + minW, 1);
          if ((selected & 4) != 0) r.top = clamp(start.top + dy, 0, r.bottom - minH);
          if ((selected & 8) != 0) r.bottom = clamp(start.bottom + dy, r.top + minH, 1);
        } else {
          int sx = (selected & 1) != 0 ? -1 : (selected & 2) != 0 ? 1 : 0;
          int sy = (selected & 4) != 0 ? -1 : (selected & 8) != 0 ? 1 : 0;
          float ax = sx == 1 ? start.left : sx == -1 ? start.right : start.centerX(),
              ay = sy == 1 ? start.top : sy == -1 ? start.bottom : start.centerY();
          float relative = edits.ratio * frame.height() / frame.width();
          float h =
              Math.abs(dx * sx) > Math.abs(dy * sy * relative)
                  ? (start.width() + dx * sx) / relative
                  : start.height() + dy * sy;
          float limitX = sx == 1 ? 1 - ax : sx == -1 ? ax : 2 * Math.min(ax, 1 - ax);
          float limitY = sy == 1 ? 1 - ay : sy == -1 ? ay : 2 * Math.min(ay, 1 - ay);
          h =
              Math.min(
                  Math.max(h, Math.max(minH, minW / relative)),
                  Math.min(limitX / relative, limitY));
          float w = h * relative, cx = ax + sx * w / 2, cy = ay + sy * h / 2;
          r.set(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2);
        }
        edits.set(r);
        invalidate();
        break;
      case MotionEvent.ACTION_CANCEL:
      case MotionEvent.ACTION_UP:
        if (selected != 0) {
          if (event.getActionMasked() == MotionEvent.ACTION_CANCEL) edits.set(start);
          selected = 0;
          invalidate();
          afterCrop.run();
        }
        break;
    }
    return true;
  }
}
