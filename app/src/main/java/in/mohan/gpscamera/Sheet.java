package in.mohan.gpscamera;

import static in.mohan.gpscamera.Design.*;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;
import in.mohan.gpscamera.Design.Icon;
import java.util.function.*;

final class Sheet {
  private final Activity context;
  private final Dialog dialog;
  private final LinearLayout root, list;
  private final ScrollView scroller;
  private View selected;
  private final SharedPreferences prefs;

  private int dp(float f) {
    return Design.dp(context, f);
  }

  Sheet(Activity c, String title, SharedPreferences p) {
    context = c;
    prefs = p;
    dialog = new Dialog(c, android.R.style.Theme_Material_NoActionBar);
    Window window = dialog.getWindow();
    window.setBackgroundDrawable(new ColorDrawable(0));
    window.setDimAmount(.4f);
    window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
    window.setGravity(Gravity.BOTTOM);
    window.setNavigationBarColor(PANEL);
    window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    window.setWindowAnimations(android.R.style.Animation_Dialog);
    root = new LinearLayout(c);
    root.setOrientation(LinearLayout.VERTICAL);
    GradientDrawable shape = round(PANEL, 0);
    float r = dp(24);
    shape.setCornerRadii(new float[] {r, r, r, r, 0, 0, 0, 0});
    root.setBackground(shape);
    root.setPadding(0, dp(9), 0, dp(16));
    View handle = new View(c);
    handle.setBackground(round(0xff55565a, dp(2)));
    LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(dp(36), dp(4));
    hp.gravity = Gravity.CENTER_HORIZONTAL;
    root.addView(handle, hp);
    LinearLayout row = new LinearLayout(c);
    row.setGravity(Gravity.CENTER_VERTICAL);
    row.setPadding(dp(21), 0, dp(8), 0);
    TextView heading = label(c, title, 20, WHITE, true);
    heading.setGravity(Gravity.CENTER_VERTICAL);
    row.addView(heading, new LinearLayout.LayoutParams(0, dp(60), 1));
    Icon x = new Icon(c, "close", "Close");
    x.size = 19;
    click(x, dialog::dismiss);
    row.addView(x, dp(48), dp(48));
    root.addView(row, -1, -2);
    list = new LinearLayout(c);
    list.setOrientation(LinearLayout.VERTICAL);
    scroller = new ScrollView(c);
    scroller.setVerticalScrollBarEnabled(false);
    scroller.addView(list, -1, -2);
    root.addView(scroller, new LinearLayout.LayoutParams(-1, -2));
    root.setOnApplyWindowInsetsListener(
        (v, insets) -> {
          int navigation = insets.getSystemWindowInsetBottom();
          if (android.os.Build.VERSION.SDK_INT >= 30)
            navigation =
                Math.max(navigation, insets.getInsets(WindowInsets.Type.navigationBars()).bottom);
          v.setPadding(0, dp(9), 0, dp(16) + navigation);
          return insets;
        });
    dialog.setContentView(root);
    dialog.setCanceledOnTouchOutside(true);
    handle.setOnTouchListener(
        new View.OnTouchListener() {
          float y;

          public boolean onTouch(View v, MotionEvent e) {
            if (e.getAction() == 0) y = e.getRawY();
            if (e.getRawY() - y > dp(40)) dialog.dismiss();
            return true;
          }
        });
  }

  void show() {
    int max = context.getWindow().getDecorView().getHeight();
    int w = Math.min(context.getWindow().getDecorView().getWidth(), dp(580));
    root.measure(
        View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
    int height = Math.min(root.getMeasuredHeight() + dp(14), (int) (max * .82f));
    dialog.getWindow().setLayout(w, height);
    dialog.show();
    dialog.getWindow().setLayout(w, height);
    if (selected != null)
      scroller.post(
          () -> scroller.scrollTo(0, Math.max(0, selected.getTop() - scroller.getHeight() / 2)));
  }

  void dismiss() {
    dialog.dismiss();
  }

  void note(String s) {
    TextView v = label(context, s, 13, MUTED, false);
    v.setGravity(Gravity.START);
    v.setLineSpacing(dp(3), 1);
    v.setPadding(dp(21), dp(7), dp(21), dp(12));
    list.addView(v, -1, -2);
  }

  void section(String s) {
    TextView v = label(context, s, 12, GOLD, true);
    v.setGravity(Gravity.START);
    v.setLetterSpacing(.07f);
    v.setPadding(dp(21), dp(15), dp(21), dp(6));
    list.addView(v, -1, -2);
  }

  private LinearLayout item(String title, String detail, boolean checked) {
    LinearLayout row = new LinearLayout(context);
    row.setGravity(Gravity.CENTER_VERTICAL);
    row.setPadding(dp(21), dp(9), dp(20), dp(9));
    row.setMinimumHeight(dp(53));
    LinearLayout block = new LinearLayout(context);
    block.setOrientation(LinearLayout.VERTICAL);
    block.setGravity(Gravity.CENTER_VERTICAL);
    TextView primary = label(context, title, 16, checked ? GOLD : WHITE, false);
    primary.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
    block.addView(primary, -1, -2);
    if (detail != null && !detail.isEmpty()) {
      TextView second = label(context, detail, 13, MUTED, false);
      second.setGravity(Gravity.START);
      second.setPadding(0, dp(5), dp(8), 0);
      block.addView(second, -1, -2);
    }
    row.addView(block, new LinearLayout.LayoutParams(0, -2, 1));
    row.setBackground(
        new RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x28ffffff),
            new ColorDrawable(checked ? 0x0fffd044 : 0),
            new ColorDrawable(Color.WHITE)));
    list.addView(row, -1, -2);
    return row;
  }

  void choice(String title, String detail, boolean check, Runnable action) {
    LinearLayout row = item(title, detail, check);
    if (check) {
      selected = row;
      Icon icon = new Icon(context, "check", "Selected");
      icon.color = GOLD;
      row.addView(icon, dp(24), dp(24));
    }
    row.setOnClickListener(
        v -> {
          dialog.dismiss();
          v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
          action.run();
        });
  }

  void action(String key, String title, int color, Runnable callback) {
    LinearLayout row = item(title, null, false);
    ((TextView) ((ViewGroup) row.getChildAt(0)).getChildAt(0)).setTextColor(color);
    Icon icon = new Icon(context, key, title);
    icon.color = color;
    icon.size = 21;
    icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    row.addView(icon, dp(24), dp(24));
    row.setOnClickListener(
        v -> {
          dialog.dismiss();
          callback.run();
        });
  }

  void link(String title, String detail, Runnable action) {
    LinearLayout row = item(title, detail, false);
    Icon icon = new Icon(context, "arrow", "Open");
    icon.color = MUTED;
    icon.size = 19;
    row.addView(icon, dp(24), dp(24));
    row.setOnClickListener(
        v -> {
          dialog.dismiss();
          action.run();
        });
  }

  void toggle(String title, String detail, String key, boolean def, Runnable apply) {
    LinearLayout row = item(title, detail, false);
    Switch sw = new Switch(context);
    sw.setChecked(prefs.getBoolean(key, def));
    sw.setShowText(false);
    sw.setClickable(false);
    sw.setFocusable(false);
    sw.setEnabled(true);
    sw.setContentDescription(title);
    sw.setThumbTintList(
        new android.content.res.ColorStateList(
            new int[][] {new int[] {android.R.attr.state_checked}, new int[] {}},
            new int[] {GOLD, 0xffc5c6cb}));
    sw.setTrackTintList(
        new android.content.res.ColorStateList(
            new int[][] {new int[] {android.R.attr.state_checked}, new int[] {}},
            new int[] {0x70ffce41, 0xff4b4b51}));
    row.addView(sw, -2, -2);
    row.setOnClickListener(
        v -> {
          sw.toggle();
          v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        });
    sw.setOnCheckedChangeListener(
        (v, on) -> {
          prefs.edit().putBoolean(key, on).apply();
          if (apply != null) apply.run();
        });
  }

  void slider(int steps, int position, IntFunction<String> label, IntConsumer move) {
    TextView value = Design.label(context, label.apply(position), 23, GOLD, true);
    list.addView(value, -1, dp(44));
    SeekBar s = new SeekBar(context);
    s.setMax(steps);
    s.setProgress(position);
    s.setPadding(dp(28), 0, dp(28), 0);
    s.setProgressTintList(android.content.res.ColorStateList.valueOf(GOLD));
    s.setThumbTintList(android.content.res.ColorStateList.valueOf(GOLD));
    s.setOnSeekBarChangeListener(
        new SeekBar.OnSeekBarChangeListener() {
          public void onProgressChanged(SeekBar bar, int v, boolean fromUser) {
            if (fromUser) {
              value.setText(label.apply(v));
              move.accept(v);
            }
          }

          public void onStartTrackingTouch(SeekBar b) {}

          public void onStopTrackingTouch(SeekBar b) {
            b.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
          }
        });
    list.addView(s, -1, dp(54));
  }

  void custom(String initial, Consumer<String> save) {
    editText(
        initial,
        "Place, project or photographer",
        "Save label",
        "Leave blank to use the place name",
        save);
  }

  void add(View v, int height) {
    list.addView(v, -1, dp(height));
  }

  void onClose(Runnable r) {
    dialog.setOnDismissListener(d -> r.run());
  }

  void editText(String initial, String hint, String button, String detail, Consumer<String> save) {
    EditText text = new EditText(context);
    text.setSingleLine();
    text.setHint(hint);
    text.setHintTextColor(MUTED);
    text.setTextColor(WHITE);
    text.setText(initial);
    text.setSelection(initial.length());
    text.setFilters(new android.text.InputFilter[] {new android.text.InputFilter.LengthFilter(52)});
    LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(56));
    params.setMargins(dp(16), 0, dp(16), dp(18));
    list.addView(text, params);
    choice(button, detail, false, () -> save.accept(text.getText().toString().trim()));
  }
}
