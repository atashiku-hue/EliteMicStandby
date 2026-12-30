package tw.vic.elitemic;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

final class BatteryBar extends View {
    private final Ui ui;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Integer level;
    private boolean low;

    BatteryBar(Context context, Ui ui) {
        super(context);
        this.ui = ui;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO); // The number above says the same.
    }
    void show(Integer level, boolean low) {
        this.level = level;
        this.low = low;
        invalidate();
    }
    @Override protected void onDraw(Canvas canvas) {
        float round = getHeight() / 2f;
        paint.setColor(ui.raised);
        canvas.drawRoundRect(0, 0, getWidth(), getHeight(), round, round, paint);
        if (level == null) return;
        paint.setColor(low ? ui.orange : ui.mint);
        canvas.drawRoundRect(0, 0, Math.max(getHeight(), getWidth() * level / 100f), getHeight(), round, round, paint);
    }
}
