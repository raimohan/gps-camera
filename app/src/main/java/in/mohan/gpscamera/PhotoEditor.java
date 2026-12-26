package in.mohan.gpscamera;

import static in.mohan.gpscamera.Design.*;

import android.app.*;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import in.mohan.gpscamera.Design.Icon;
import java.util.*;

final class PhotoEditor extends LinearLayout {
  final GalleryActivity host;
  final Album.Item source;
  final PhotoCanvas canvas;
  final LinearLayout controls;
  final TextView save, reset;
  final Icon undo, redo, compare;
  final LinearLayout[] tabs = new LinearLayout[4];
  final ArrayDeque<PhotoEdits> past = new ArrayDeque<>(), future = new ArrayDeque<>();
  final PhotoEdits initial;
  private PhotoEdits before;
  PhotoEdits state;
  int page, selected;
  boolean saving;
  final boolean hasPosition;

  private int d(int n) {
    return Design.dp(host, n);
  }

  private LinearLayout row() {
    LinearLayout l = new LinearLayout(host);
    l.setGravity(Gravity.CENTER);
    return l;
  }

  private void weight(LinearLayout r, View v) {
    r.addView(v, new LayoutParams(0, -1, 1));
  }

  private Icon icon(String id, String description, Runnable fn) {
    Icon i = new Icon(host, id, description);
    click(i, fn);
    return i;
  }

  PhotoEditor(
      GalleryActivity a, Album.Item item, Bitmap b, boolean gps, PhotoEdits restored, int index) {
    super(a);
    host = a;
    source = item;
    hasPosition = gps;
    initial =
        new PhotoEdits(
            gps
                && !item.imported
                && a.getSharedPreferences("gps-camera", 0).getBoolean("metadata", true));
    state = restored != null ? restored : new PhotoEdits(initial);
    page = index;
    setOrientation(VERTICAL);
    setBackgroundColor(Color.BLACK);
    LinearLayout head = row();
    head.setPadding(d(4), 0, d(14), 0);
    head.addView(icon("close", "Cancel editing", this::cancel), d(46), -1);
    TextView heading = label(a, "Edit photo", 18, WHITE, true);
    heading.setGravity(Gravity.CENTER_VERTICAL);
    heading.setPadding(d(7), 0, 0, 0);
    weight(head, heading);
    save = label(a, "Save copy", 14, Color.BLACK, true);
    save.setBackground(round(GOLD, d(22)));
    save.setPadding(d(16), 0, d(16), 0);
    click(save, this::save);
    head.addView(save, -2, d(38));
    addView(head, -1, d(58));
    canvas = new PhotoCanvas(a, b);
    canvas.setContentDescription("Editing preview");
    canvas.beforeCrop = this::begin;
    canvas.afterCrop = this::commit;
    addView(canvas, new LayoutParams(-1, 0, 1));
    LinearLayout actions = row();
    actions.setPadding(d(10), 0, d(10), 0);
    undo = icon("undo", "Undo", () -> history(past, future));
    redo = icon("redo", "Redo", () -> history(future, past));
    undo.size = 21;
    redo.size = 21;
    actions.addView(undo, d(43), -1);
    actions.addView(redo, d(43), -1);
    reset = label(a, "Reset", 13, GOLD, true);
    click(reset, () -> edit(() -> state = new PhotoEdits(initial)));
    actions.addView(reset, d(61), -1);
    weight(actions, new View(a));
    TextView hold = label(a, "Hold for original", 12, MUTED, false);
    compare = new Icon(a, "compare", "Hold for original");
    compare.size = 20;
    LinearLayout press = row();
    press.addView(hold, -2, -1);
    press.addView(compare, d(37), -1);
    press.setOnTouchListener(
        (v, e) -> {
          boolean show =
              e.getActionMasked() != MotionEvent.ACTION_UP
                  && e.getActionMasked() != MotionEvent.ACTION_CANCEL;
          canvas.compare(show);
          hold.setTextColor(show ? GOLD : MUTED);
          compare.set("compare", show ? GOLD : WHITE);
          return true;
        });
    actions.addView(press, -2, -1);
    addView(actions, -1, d(44));
    controls = new LinearLayout(a);
    controls.setOrientation(VERTICAL);
    controls.setGravity(Gravity.CENTER);
    controls.setBackgroundColor(0xff121315);
    addView(controls, -1, d(107));
    LinearLayout nav = row();
    nav.setBackgroundColor(0xff121315);
    nav.setPadding(d(5), 0, d(5), d(7));
    for (int i = 0; i < 4; i++) {
      final int n = i;
      tabs[i] =
          a.tool(
              new String[] {"tune", "crop", "filter", "pin"}[i],
              new String[] {"Adjust", "Crop", "Filters", "Location"}[i],
              () -> {
                if (!saving) {
                  page = n;
                  rebuild();
                }
              });
      weight(nav, tabs[i]);
    }
    addView(nav, -1, d(71));
    rebuild();
  }

  private void begin() {
    before = new PhotoEdits(state);
  }

  private void commit() {
    if (before != null && !state.same(before)) {
      if (past.size() >= 60) past.removeFirst();
      past.addLast(before);
      future.clear();
    }
    before = null;
    buttons();
  }

  private void edit(Runnable apply) {
    if (saving) return;
    begin();
    apply.run();
    commit();
    rebuild();
  }

  private void history(ArrayDeque<PhotoEdits> from, ArrayDeque<PhotoEdits> to) {
    if (from.isEmpty() || saving) return;
    to.addLast(new PhotoEdits(state));
    state = from.removeLast();
    rebuild();
  }

  private void buttons() {
    undo.setEnabled(!past.isEmpty());
    redo.setEnabled(!future.isEmpty());
    undo.set("undo", past.isEmpty() ? 0xff525255 : WHITE);
    redo.set("redo", future.isEmpty() ? 0xff525255 : WHITE);
    reset.setEnabled(!initial.same(state));
    reset.setTextColor(initial.same(state) ? 0xff747478 : GOLD);
  }

  private void rebuild() {
    buttons();
    canvas.show(state, page == 1);
    controls.removeAllViews();
    for (int i = 0; i < 4; i++) {
      int color = i == page ? GOLD : MUTED;
      Icon ic = (Icon) tabs[i].getChildAt(0);
      ic.set(ic.key, color);
      ((TextView) tabs[i].getChildAt(1)).setTextColor(color);
    }
    if (page == 0) adjust();
    else if (page == 1) crop();
    else if (page == 2) looks();
    else location();
  }

  private void adjust() {
    LinearLayout top = row();
    top.setPadding(d(15), 0, d(12), 0);
    TextView value = label(host, "", 14, GOLD, true);
    SeekBar bar = new SeekBar(host);
    bar.setMax(200);
    bar.setProgress(100 + state.value(selected));
    bar.setProgressTintList(ColorStateList.valueOf(GOLD));
    bar.setThumbTintList(ColorStateList.valueOf(GOLD));
    bar.setProgressBackgroundTintList(ColorStateList.valueOf(0xff505154));
    String[] names = {"Brightness", "Contrast", "Saturation", "Warmth"};
    bar.setContentDescription(names[selected]);
    weight(top, bar);
    top.addView(value, d(46), -1);
    value.setText(String.format(Locale.US, "%+d", state.value(selected)));
    bar.setOnSeekBarChangeListener(
        new SeekBar.OnSeekBarChangeListener() {
          public void onStartTrackingTouch(SeekBar s) {
            begin();
          }

          public void onStopTrackingTouch(SeekBar s) {
            commit();
          }

          public void onProgressChanged(SeekBar s, int progress, boolean user) {
            if (!user || saving) return;
            boolean singleStep = before == null;
            if (singleStep) begin();
            state.value(selected, progress - 100);
            value.setText(String.format(Locale.US, "%+d", progress - 100));
            canvas.show(state, false);
            if (singleStep) commit();
          }
        });
    click(value, () -> edit(() -> state.value(selected, 0)));
    controls.addView(top, -1, d(50));
    LinearLayout labels = row();
    labels.setPadding(d(4), 0, d(4), 0);
    for (int i = 0; i < names.length; i++) {
      int n = i;
      TextView t = label(host, names[i], 12, n == selected ? GOLD : WHITE, true);
      click(
          t,
          () -> {
            selected = n;
            rebuild();
          });
      weight(labels, t);
    }
    controls.addView(labels, -1, d(45));
  }

  private void crop() {
    LinearLayout actions = row();
    LinearLayout rot = host.tool("rotate", "Rotate", () -> edit(state::rotate));
    LinearLayout flip = host.tool("flip", "Mirror", () -> edit(state::flip));
    actions.addView(rot, d(83), -1);
    actions.addView(flip, d(83), -1);
    TextView hint = label(host, "Drag a corner to crop", 12, MUTED, false);
    weight(actions, hint);
    controls.addView(actions, -1, d(57));
    LinearLayout ratios = row();
    float[] aspects = {0, 1, .75f, 4f / 3, 9f / 16, 16f / 9};
    for (int i = 0; i < aspects.length; i++) {
      float f = aspects[i];
      TextView t =
          label(
              host,
              new String[] {"Free", "1:1", "3:4", "4:3", "9:16", "16:9"}[i],
              13,
              Math.abs(state.ratio - f) < .001 ? GOLD : WHITE,
              true);
      click(t, () -> edit(() -> state.preset(canvas.photo, f)));
      weight(ratios, t);
    }
    controls.addView(ratios, -1, d(44));
  }

  private void looks() {
    LinearLayout list = row();
    list.setPadding(d(8), 0, d(8), 0);
    HorizontalScrollView scroll = new HorizontalScrollView(host);
    scroll.setHorizontalScrollBarEnabled(false);
    for (int i = 0; i < PhotoEdits.LOOKS.length; i++) {
      int n = i;
      LinearLayout choice = row();
      choice.setOrientation(VERTICAL);
      ImageView img = new ImageView(host);
      img.setScaleType(ImageView.ScaleType.CENTER_CROP);
      img.setImageBitmap(canvas.photo);
      img.setBackground(round(PANEL, d(8)));
      img.setClipToOutline(true);
      PhotoEdits test = new PhotoEdits(false);
      test.look = i;
      img.setColorFilter(test.filter());
      choice.addView(img, d(61), d(58));
      choice.addView(
          label(host, PhotoEdits.LOOKS[i], 12, state.look == i ? GOLD : WHITE, true), -1, d(26));
      click(choice, () -> edit(() -> state.look = n));
      list.addView(choice, d(70), d(94));
    }
    scroll.addView(list, -2, -2);
    controls.addView(scroll, -1, d(95));
    scroll.post(
        () -> scroll.scrollTo(Math.max(0, state.look * d(70) - scroll.getWidth() / 2 + d(35)), 0));
  }

  private void location() {
    LinearLayout r = row();
    r.setPadding(d(18), 0, d(18), 0);
    TextView name =
        label(
            host,
            hasPosition ? "Keep GPS in file details" : "No embedded GPS data",
            15,
            WHITE,
            true);
    name.setGravity(Gravity.CENTER_VERTICAL);
    weight(r, name);
    if (hasPosition) {
      Switch toggle = new Switch(host);
      toggle.setChecked(state.keepGps);
      toggle.setContentDescription("Keep GPS in file details");
      toggle.setThumbTintList(ColorStateList.valueOf(state.keepGps ? GOLD : MUTED));
      toggle.setOnCheckedChangeListener((v, on) -> edit(() -> state.keepGps = on));
      r.addView(toggle, -2, -2);
      r.setOnClickListener(v -> toggle.toggle());
    }
    controls.addView(r, -1, d(40));
    TextView hint =
        label(
            host,
            "Visible stamps remain part of the picture. Crop them out to hide them.",
            13,
            MUTED,
            false);
    hint.setPadding(d(18), 0, d(18), 0);
    hint.setGravity(Gravity.CENTER_VERTICAL);
    controls.addView(hint, -1, d(54));
  }

  void cancel() {
    if (saving) return;
    if (initial.same(state)) {
      host.cancelEdit();
      return;
    }
    new AlertDialog.Builder(host)
        .setTitle("Discard your edits?")
        .setMessage("The original photo will stay unchanged.")
        .setNegativeButton("Keep editing", null)
        .setPositiveButton("Discard", (d, w) -> host.cancelEdit())
        .show();
  }

  private void save() {
    if (saving) return;
    saving = true;
    save.setText("Saving…");
    save.setEnabled(false);
    canvas.compare(false);
    host.export(this, new PhotoEdits(state));
  }

  void failed() {
    saving = false;
    save.setText("Save copy");
    save.setEnabled(true);
  }

  @Override
  public boolean onInterceptTouchEvent(MotionEvent e) {
    return saving || super.onInterceptTouchEvent(e);
  }
}
