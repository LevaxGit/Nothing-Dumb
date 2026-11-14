package com.nothing.dumb.launcher;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;

/**
 * Icon rendering for the grid.
 *
 * monochrome=true: the icon becomes a white silhouette whose alpha is the
 * luminance of the original pixels — colored areas become solid white,
 * transparent areas stay transparent, and internal detail (shading, lines)
 * survives as alpha detail. This is how real mono icon packs are built.
 */
public final class IconUtil {

    private IconUtil() {
    }

    public static Bitmap render(Drawable d, int size, boolean monochrome) {
        if (d == null) return null;
        try {
            Bitmap src = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas srcCanvas = new Canvas(src);
            d.setBounds(0, 0, size, size);
            d.draw(srcCanvas);

            Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas outCanvas = new Canvas(out);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

            if (monochrome) {
                ColorMatrix m = new ColorMatrix(new float[]{
                        0, 0, 0, 0, 255,                        // R = white
                        0, 0, 0, 0, 255,                        // G = white
                        0, 0, 0, 0, 255,                        // B = white
                        0.213f, 0.715f, 0.072f, 0, 0            // A = luminance
                });
                p.setColorFilter(new ColorMatrixColorFilter(m));
            }
            outCanvas.drawBitmap(src, 0, 0, p);

            src.recycle();
            return out;
        } catch (Exception e) {
            return null;
        }
    }
}
