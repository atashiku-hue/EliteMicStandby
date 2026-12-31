package tw.vic.elitemic;

import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

/** One block that says what is happening and what the person should do now. Every state has its own colour and words. */
final class StateBar extends LinearLayout {
    /** WAIT: nothing to do. HOLD: do not speak yet. TAP: do what it says. HEADSET, PHONE: speak now, and who is listening. */
    enum Kind { WAIT, HOLD, TAP, HEADSET, PHONE, DONE, PROBLEM }
    private final Ui ui;
    private final TextView big, small;
    private final ProgressBar time;
    private Kind kind;

    StateBar(Ui ui, boolean compact) {
        super(ui.context);
        this.ui = ui;
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER);
        setMinimumHeight(ui.dp(compact ? 84 : 128));
        setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12));
        big = ui.strong("", compact ? 26 : 32);
        big.setGravity(Gravity.CENTER);
        small = ui.text("", 15, ui.quiet);
        small.setGravity(Gravity.CENTER);
        time = new ProgressBar(ui.context, null, android.R.attr.progressBarStyleHorizontal);
        time.setMax(1000);
        time.setVisibility(GONE);
        addView(big, Ui.fill());
        addView(small, ui.below(2));
        addView(time, ui.below(8));
        setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
    }
    Kind kind() { return kind; }
    String words() { return big.getText() + "／" + small.getText(); }

    void show(Kind next, CharSequence headline, CharSequence note) {
        int back, front;
        switch (next) {
            case HOLD: back = ui.dark ? 0xFF4A3A10 : 0xFFFFEDB8; front = ui.dark ? 0xFFFFD66E : 0xFF6E4B00; break;
            case TAP: back = ui.text; front = ui.page; break;
            case HEADSET: back = ui.mint; front = ui.onMint; break;
            case PHONE: back = ui.orange; front = ui.dark ? 0xFF2A1206 : 0xFFFFFFFF; break;
            case PROBLEM: back = ui.orangeSoft; front = ui.orange; break;
            case DONE: back = ui.card; front = ui.mint; break;
            default: back = ui.raised; front = ui.quiet;
        }
        if (next != kind) {
            GradientDrawable shape = ui.shape(back, 20);
            if (next == Kind.DONE) shape.setStroke(ui.dp(2), ui.mint);
            setBackground(shape);
            big.setTextColor(front);
            small.setTextColor(front);
            time.setProgressTintList(android.content.res.ColorStateList.valueOf(front));
            if (next == Kind.HEADSET || next == Kind.PHONE) performHapticFeedback(HapticFeedbackConstants.CONFIRM);
            time.setVisibility(GONE);
            kind = next;
        }
        if (!headline.toString().contentEquals(big.getText())) big.setText(headline);
        if (!note.toString().contentEquals(small.getText())) small.setText(note);
        small.setVisibility(note.length() == 0 ? View.GONE : View.VISIBLE);
    }
    /** How much of the step is over, from 0 to 1. */
    void progress(double part) {
        time.setVisibility(VISIBLE);
        time.setProgress((int) Math.round(1000 * Math.max(0, Math.min(1, part))));
    }
}
