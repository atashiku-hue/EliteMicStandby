package tw.vic.elitemic;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.*;
import android.view.MotionEvent;
import android.view.View;

/** The curve of the earbuds' own equalizer. In the large form each point can be dragged. */
final class EqView extends View {
    interface Changed { void gains(int[] gains); }
    private final Ui ui;
    private final Changed changed;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private JabraState.Equalizer eq;
    private int[] gains = new int[0];
    private int held = -1;

    /** Without a listener this is only a small preview. */
    EqView(Context context, Ui ui, Changed changed) {
        super(context);
        this.ui = ui;
        this.changed = changed;
        if (changed == null) setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
    void show(JabraState.Equalizer value) {
        if (held >= 0) return; // Do not move a point under the finger.
        eq = value;
        gains = value == null ? new int[0] : value.gain.clone();
        describe();
        invalidate();
    }
    private void describe() {
        if (eq == null || changed == null) return;
        StringBuilder words = new StringBuilder("等化器");
        for (int i = 0; i < gains.length; i++) words.append("，").append(eq.label(i)).append(" 赫茲 ").append(decibel(gains[i])).append(" 分貝");
        setContentDescription(words);
    }
    static String decibel(int gain) { return gain == 0 ? "0" : String.format(java.util.Locale.ROOT, "%+.1f", gain / 60.0); }
    private float top() { return changed == null ? ui.dp(5) : ui.dp(34); }
    private float bottom() { return getHeight() - (changed == null ? ui.dp(5) : ui.dp(34)); }
    private float x(int band) {
        float edge = changed == null ? ui.dp(5) : ui.dp(26);
        return edge + (getWidth() - 2 * edge) * band / Math.max(1, gains.length - 1);
    }
    private float y(int band) {
        float middle = (top() + bottom()) / 2;
        return middle - (bottom() - top()) / 2 * gains[band] / eq.max[band];
    }
    @Override protected void onDraw(Canvas canvas) {
        if (eq == null || gains.length < 2) return;
        float middle = (top() + bottom()) / 2;
        paint.setShader(null);
        if (changed != null) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(ui.dp(1));
            paint.setColor(ui.line);
            for (int i = 0; i < gains.length; i++) canvas.drawLine(x(i), top(), x(i), bottom(), paint);
            canvas.drawLine(0, middle, getWidth(), middle, paint);
        }
        Path curve = new Path();
        curve.moveTo(x(0), y(0));
        for (int i = 1; i < gains.length; i++) {
            float half = (x(i) - x(i - 1)) / 2;
            curve.cubicTo(x(i - 1) + half, y(i - 1), x(i) - half, y(i), x(i), y(i));
        }
        Path area = new Path(curve);
        area.lineTo(x(gains.length - 1), middle);
        area.lineTo(x(0), middle);
        area.close();
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(ui.mint);
        paint.setAlpha(changed == null ? 40 : 48);
        canvas.drawPath(area, paint);
        paint.setAlpha(255);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(ui.dp(changed == null ? 2.2f : 3));
        paint.setStrokeCap(Paint.Cap.ROUND);
        canvas.drawPath(curve, paint);
        if (changed == null) return;
        paint.setTextAlign(Paint.Align.CENTER);
        for (int i = 0; i < gains.length; i++) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(ui.card);
            canvas.drawCircle(x(i), y(i), ui.dp(i == held ? 15 : 12), paint);
            paint.setColor(ui.mint);
            canvas.drawCircle(x(i), y(i), ui.dp(i == held ? 11 : 8), paint);
            paint.setTextSize(ui.dp(13));
            paint.setColor(i == held ? ui.mint : ui.quiet);
            canvas.drawText(decibel(gains[i]), x(i), ui.dp(18), paint);
            paint.setColor(ui.quiet);
            canvas.drawText(eq.label(i), x(i), getHeight() - ui.dp(8), paint);
        }
    }
    @SuppressLint("ClickableViewAccessibility") // The presets below offer the same choices as buttons.
    @Override public boolean onTouchEvent(MotionEvent event) {
        if (changed == null || eq == null || !isEnabled()) return false;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                held = 0;
                for (int i = 1; i < gains.length; i++) if (Math.abs(event.getX() - x(i)) < Math.abs(event.getX() - x(held))) held = i;
                getParent().requestDisallowInterceptTouchEvent(true);
                move(event.getY());
                return true;
            case MotionEvent.ACTION_MOVE:
                move(event.getY());
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                held = -1;
                describe();
                invalidate();
                changed.gains(gains.clone());
                return true;
            default:
                return false;
        }
    }
    private void move(float y) {
        float middle = (top() + bottom()) / 2;
        float share = Math.max(-1, Math.min(1, (middle - y) / ((bottom() - top()) / 2)));
        gains[held] = Math.max(-eq.max[held], Math.min(eq.max[held], Math.round(share * eq.max[held] / 30) * 30)); // Half a decibel.
        invalidate();
    }
}
