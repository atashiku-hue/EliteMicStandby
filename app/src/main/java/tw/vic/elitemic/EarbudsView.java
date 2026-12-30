package tw.vic.elitemic;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/** Our own drawing of a pair of in-ear buds. The rings show what the outside world sounds like now. */
final class EarbudsView extends View {
    private final Ui ui;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int mode;
    private boolean connected;

    EarbudsView(Context context, Ui ui) {
        super(context);
        this.ui = ui;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
    void show(int mode, boolean connected) {
        if (this.mode == mode && this.connected == connected) return;
        this.mode = mode;
        this.connected = connected;
        invalidate();
    }
    @Override protected void onDraw(Canvas canvas) {
        float unit = Math.min(getHeight() / 180f, getWidth() / 390f);
        canvas.save();
        canvas.translate(getWidth() / 2f, getHeight() / 2f);
        canvas.scale(unit, unit);
        for (int side = -1; side <= 1; side += 2) {
            canvas.save();
            canvas.scale(side, 1);
            canvas.translate(94, 2);
            bud(canvas);
            canvas.restore();
        }
        canvas.restore();
    }
    private void bud(Canvas canvas) {
        int light = ui.dark ? 0xFF50646B : 0xFFFFFFFF, deep = ui.dark ? 0xFF1D2A2F : 0xFFBCCBC6, edge = ui.dark ? 0xFF6B8088 : 0xFFA6B8B2;
        if (!connected) { light = ui.raised; deep = ui.raised; edge = ui.line; }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(4);
        paint.setShader(null);
        if (connected && mode == JabraState.MODE_ANC) {
            // Close rings: a quiet shell around the ear.
            paint.setColor(ui.mint);
            canvas.drawArc(-52, -56, 58, 54, -70, 150, false, paint);
            paint.setAlpha(90);
            canvas.drawArc(-62, -66, 68, 64, -62, 134, false, paint);
        } else if (connected && mode == JabraState.MODE_HEARTHROUGH) {
            // Open rings that travel outwards.
            paint.setColor(ui.mint);
            for (int i = 0; i < 3; i++) {
                paint.setAlpha(255 - i * 85);
                float r = 56 + i * 14;
                canvas.drawArc(3 - r, -1 - r, 3 + r, -1 + r, -28, 56, false, paint);
            }
        }
        paint.setAlpha(255);
        paint.setStyle(Paint.Style.FILL);
        // Ear tip, on the side facing the other bud.
        canvas.save();
        canvas.rotate(-24);
        paint.setColor(deep);
        canvas.drawRoundRect(-54, -17, -18, 17, 12, 12, paint);
        paint.setShader(new LinearGradient(-70, -26, -40, 26, light, deep, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(-72, -26, -42, 26, 15, 15, paint);
        paint.setShader(null);
        canvas.restore();
        // Body.
        paint.setShader(new RadialGradient(14, -26, 86, light, deep, Shader.TileMode.CLAMP));
        canvas.save();
        canvas.rotate(14);
        canvas.drawRoundRect(-38, -44, 40, 44, 38, 40, paint);
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.6f);
        paint.setColor(edge);
        canvas.drawRoundRect(-38, -44, 40, 44, 38, 40, paint);
        canvas.drawRoundRect(-22, -29, 27, 29, 24, 27, paint);
        canvas.restore();
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(connected ? ui.mint : ui.line);
        canvas.drawCircle(3, 34, 3.2f, paint);
    }
}
