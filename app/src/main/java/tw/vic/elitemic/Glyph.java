package tw.vic.elitemic;

import android.graphics.*;
import android.graphics.drawable.Drawable;

/** Line icons drawn on a 24 by 24 grid. */
final class Glyph extends Drawable {
    enum Kind { BUDS, MIC, SETTINGS, CANCEL, OPEN, OFF, NEXT, BACK, EQ, BELL, ALERT }
    private final Kind kind;
    private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int color;

    Glyph(Kind kind, int color) {
        this.kind = kind;
        this.color = color;
        pen.setStrokeCap(Paint.Cap.ROUND);
        pen.setStrokeJoin(Paint.Join.ROUND);
    }
    void setColor(int value) { color = value; invalidateSelf(); }

    @Override public void draw(Canvas canvas) {
        Rect area = getBounds();
        canvas.save();
        canvas.translate(area.left, area.top);
        canvas.scale(area.width() / 24f, area.height() / 24f);
        pen.setColor(color);
        stroke(1.9f);
        switch (kind) {
            case BUDS:
                canvas.drawCircle(7, 9, 3.6f, pen); canvas.drawLine(8.4f, 12.4f, 8.4f, 19, pen);
                canvas.drawCircle(17, 9, 3.6f, pen); canvas.drawLine(15.6f, 12.4f, 15.6f, 19, pen);
                break;
            case MIC:
                canvas.drawRoundRect(9, 3, 15, 14, 3, 3, pen);
                canvas.drawArc(5.5f, 5, 18.5f, 18, 20, 140, false, pen);
                canvas.drawLine(12, 18, 12, 21, pen);
                break;
            case SETTINGS:
            case EQ:
                float[] knob = kind == Kind.EQ ? new float[]{8, 15, 11} : new float[]{15, 8, 13};
                for (int i = 0; i < 3; i++) {
                    float at = 6 + i * 6;
                    if (kind == Kind.EQ) { canvas.drawLine(at, 4, at, 20, pen); dot(canvas, at, knob[i], 2.6f); }
                    else { canvas.drawLine(4, at, 20, at, pen); dot(canvas, knob[i], at, 2.6f); }
                }
                break;
            case CANCEL: // Sound stopped at a wall.
                canvas.drawLine(14, 4, 14, 20, pen);
                canvas.drawArc(-1, 7, 9, 17, -45, 90, false, pen);
                canvas.drawArc(-4, 4, 12, 20, -42, 84, false, pen);
                dot(canvas, 19, 12, 1.9f);
                break;
            case OPEN: // Sound passing through on both sides.
                dot(canvas, 12, 12, 2.2f);
                canvas.drawArc(6, 6, 18, 18, -40, 80, false, pen);
                canvas.drawArc(6, 6, 18, 18, 140, 80, false, pen);
                canvas.drawArc(2, 2, 22, 22, -40, 80, false, pen);
                canvas.drawArc(2, 2, 22, 22, 140, 80, false, pen);
                break;
            case OFF:
                canvas.drawCircle(12, 12, 8, pen);
                canvas.drawLine(6.4f, 17.6f, 17.6f, 6.4f, pen);
                break;
            case NEXT:
                canvas.drawLine(9.5f, 6, 15.5f, 12, pen); canvas.drawLine(15.5f, 12, 9.5f, 18, pen);
                break;
            case BACK:
                canvas.drawLine(5, 12, 20, 12, pen); canvas.drawLine(5, 12, 11, 6, pen); canvas.drawLine(5, 12, 11, 18, pen);
                break;
            case BELL:
                canvas.drawArc(6, 4, 18, 18, 180, 180, false, pen);
                canvas.drawLine(6, 11, 5, 17, pen); canvas.drawLine(18, 11, 19, 17, pen); canvas.drawLine(5, 17, 19, 17, pen);
                dot(canvas, 12, 20.2f, 1.4f);
                break;
            case ALERT:
                canvas.drawCircle(12, 12, 8.5f, pen);
                canvas.drawLine(12, 7.5f, 12, 12.8f, pen);
                dot(canvas, 12, 16.2f, 1.2f);
                break;
        }
        canvas.restore();
    }
    private void stroke(float width) { pen.setStyle(Paint.Style.STROKE); pen.setStrokeWidth(width); }
    private void dot(Canvas canvas, float x, float y, float radius) {
        pen.setStyle(Paint.Style.FILL);
        canvas.drawCircle(x, y, radius, pen);
        stroke(1.9f);
    }
    @Override public int getIntrinsicWidth() { return -1; }
    @Override public void setAlpha(int alpha) { }
    @Override public void setColorFilter(ColorFilter filter) { }
    @SuppressWarnings("deprecation") @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
