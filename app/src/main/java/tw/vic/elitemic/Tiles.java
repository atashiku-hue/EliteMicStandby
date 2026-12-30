package tw.vic.elitemic;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Icon;

final class Tiles {
    static Icon icon(Glyph.Kind kind) {
        Bitmap bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888);
        Glyph glyph = new Glyph(kind, 0xFFFFFFFF);
        glyph.setBounds(6, 6, 90, 90);
        glyph.draw(new Canvas(bitmap));
        return Icon.createWithBitmap(bitmap);
    }
    private Tiles() { }
}
