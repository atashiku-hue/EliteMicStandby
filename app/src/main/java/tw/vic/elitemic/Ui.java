package tw.vic.elitemic;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.*;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;

/** Colours and building blocks shared by all pages. Mint always means the headset, orange always means the phone. */
final class Ui {
    final Context context;
    final boolean dark;
    final int page, card, raised, line, text, quiet, mint, onMint, mintSoft, orange, orangeSoft;
    private final float density;
    static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    Ui(Context context) {
        this.context = context;
        density = context.getResources().getDisplayMetrics().density;
        dark = (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        page = dark ? 0xFF0E1316 : 0xFFEDF2F0;
        card = dark ? 0xFF182125 : 0xFFFFFFFF;
        raised = dark ? 0xFF243137 : 0xFFE4ECE9;
        line = dark ? 0xFF2C3A40 : 0xFFD5E0DC;
        text = dark ? 0xFFEFF5F3 : 0xFF10201C;
        quiet = dark ? 0xFF9DB0AB : 0xFF526560;
        mint = dark ? 0xFF5FE0BF : 0xFF0A7F67;
        onMint = dark ? 0xFF04231B : 0xFFFFFFFF;
        mintSoft = dark ? 0xFF17362F : 0xFFD6F0E8;
        orange = dark ? 0xFFFFA06B : 0xFFB8470F;
        orangeSoft = dark ? 0xFF3B261B : 0xFFFBE4D7;
    }
    int dp(float value) { return Math.round(value * density); }

    TextView text(CharSequence value, float size, int color) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setLineSpacing(0, 1.12f);
        return view;
    }
    TextView strong(CharSequence value, float size) {
        TextView view = text(value, size, text);
        view.setTypeface(MEDIUM);
        return view;
    }
    LinearLayout column() {
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        return box;
    }
    LinearLayout row() {
        LinearLayout box = new LinearLayout(context);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setBaselineAligned(false);
        return box;
    }
    static LinearLayout.LayoutParams fill() { return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT); }
    static LinearLayout.LayoutParams share() { return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1); }
    static LinearLayout.LayoutParams wrap() { return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT); }
    LinearLayout.LayoutParams size(float width, float height) { return new LinearLayout.LayoutParams(dp(width), dp(height)); }
    LinearLayout.LayoutParams below(float gap) {
        LinearLayout.LayoutParams params = fill();
        params.topMargin = dp(gap);
        return params;
    }
    GradientDrawable shape(int color, float radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }
    Drawable pressable(Drawable base) {
        return new RippleDrawable(ColorStateList.valueOf(dark ? 0x33FFFFFF : 0x22000000), base, null);
    }
    LinearLayout card(ViewGroup parent) {
        LinearLayout box = column();
        box.setBackground(shape(card, 20));
        box.setPadding(dp(18), dp(16), dp(18), dp(16));
        parent.addView(box, below(12));
        return box;
    }
    TextView heading(ViewGroup parent, CharSequence value) {
        TextView view = strong(value, 17);
        parent.addView(view, fill());
        return view;
    }
    Button button(CharSequence value, boolean primary) {
        Button view = new Button(context, null, 0);
        view.setText(value);
        view.setTextSize(16);
        view.setTypeface(MEDIUM);
        view.setAllCaps(false);
        view.setGravity(Gravity.CENTER);
        view.setClickable(true);
        view.setFocusable(true);
        view.setMinHeight(dp(52));
        view.setPadding(dp(16), dp(8), dp(16), dp(8));
        view.setTextColor(primary ? onMint : text);
        view.setBackground(pressable(shape(primary ? mint : raised, 16)));
        return view;
    }
    ImageView icon(Glyph.Kind kind, int color) {
        ImageView view = new ImageView(context);
        view.setImageDrawable(new Glyph(kind, color));
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return view;
    }
    /** A title with a second line and something on the right: a switch, a value or an arrow. */
    final class Line {
        final LinearLayout view = row();
        final TextView title, note;
        final TextView value;
        Switch toggle;
        Line(CharSequence name) {
            view.setMinimumHeight(dp(56));
            view.setPadding(0, dp(8), 0, dp(8));
            LinearLayout words = column();
            title = text(name, 16, text);
            note = text("", 13, quiet);
            note.setVisibility(View.GONE);
            words.addView(title);
            words.addView(note);
            view.addView(words, share());
            value = text("", 15, quiet);
            value.setGravity(Gravity.END);
            value.setMaxWidth(dp(150));
            value.setPadding(dp(12), 0, 0, 0);
            view.addView(value);
        }
        Line note(CharSequence value) {
            note.setText(value);
            note.setVisibility(value == null || value.length() == 0 ? View.GONE : View.VISIBLE);
            return this;
        }
        private boolean showing;
        Line toggle(CompoundButton.OnCheckedChangeListener changed) {
            toggle = new Switch(context);
            int[][] states = {{android.R.attr.state_checked}, {}};
            toggle.setThumbTintList(new ColorStateList(states, new int[]{dark ? 0xFFFFFFFF : mint, dark ? 0xFFB4C2BE : 0xFFFFFFFF}));
            toggle.setTrackTintList(new ColorStateList(states, new int[]{mint, dark ? 0xFF55666B : 0xFF9FB0AB}));
            toggle.setContentDescription(title.getText());
            toggle.setMinimumHeight(dp(48));
            view.addView(toggle);
            view.setOnClickListener(v -> toggle.performClick());
            toggle.setOnCheckedChangeListener((button, on) -> { if (!showing) changed.onCheckedChanged(button, on); });
            return this;
        }
        /** Shows a value without treating it as the person's choice. */
        void show(boolean on) {
            showing = true;
            toggle.setChecked(on);
            showing = false;
        }
        Line opens(Runnable action) {
            ImageView arrow = icon(Glyph.Kind.NEXT, quiet);
            view.addView(arrow, size(22, 22));
            view.setBackground(pressable(new ColorDrawable(0)));
            view.setOnClickListener(v -> action.run());
            return this;
        }
        void enabled(boolean on) {
            view.setEnabled(on);
            view.setClickable(on);
            view.setAlpha(on ? 1 : .55f);
            if (toggle != null) toggle.setEnabled(on);
        }
    }
    Line line(ViewGroup parent, CharSequence name) {
        if (parent.getChildCount() > 1) {
            View rule = new View(context);
            rule.setBackgroundColor(line);
            parent.addView(rule, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(.7f))));
        }
        Line made = new Line(name);
        parent.addView(made.view, fill());
        return made;
    }
    @SuppressWarnings("deprecation") // The replacement only exists for apps that draw behind the bars.
    void paintBars(Activity activity) {
        activity.getWindow().setStatusBarColor(page);
        activity.getWindow().setNavigationBarColor(card);
        int light = dark ? 0 : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        activity.getWindow().getDecorView().setSystemUiVisibility(light);
    }
}
