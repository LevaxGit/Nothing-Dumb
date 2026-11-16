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

    /**
     * Dot-matrix icon for a built-in app, drawn in code (32px, white on
     * transparent, red accents like the rest of the UI).
     */
    public static Bitmap localIcon(String pkg) {
        try {
            Bitmap b = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
            fill.setColor(0xFFFFFFFF);
            fill.setStyle(Paint.Style.FILL);
            Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
            stroke.setColor(0xFFFFFFFF);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(2f);

            switch (pkg) {
                case LocalApps.CALCULATOR:
                    c.drawRoundRect(4, 2, 28, 30, 4, 4, stroke);
                    c.drawRect(9, 6, 23, 11, fill);          // display
                    c.drawRect(9, 15, 13, 19, fill);          // keys 2x2
                    c.drawRect(19, 15, 23, 19, fill);
                    c.drawRect(9, 22, 13, 26, fill);
                    c.drawRect(19, 22, 23, 26, fill);
                    break;
                case LocalApps.NOTES: {
                    c.drawRoundRect(6, 3, 26, 29, 3, 3, stroke);
                    Paint dash = new Paint(Paint.ANTI_ALIAS_FLAG);
                    dash.setColor(0xFFFFFFFF);
                    dash.setStrokeWidth(2f);
                    dash.setPathEffect(new android.graphics.DashPathEffect(
                            new float[]{2.5f, 2f}, 0));
                    c.drawLine(10, 12, 22, 12, dash);
                    c.drawLine(10, 18, 22, 18, dash);
                    c.drawLine(10, 24, 17, 24, dash);
                    break;
                }
                case LocalApps.SNAKE: {
                    // little snake path + red food dot
                    int[][] cells = {
                            {5, 6}, {10, 6}, {10, 11}, {15, 11}, {15, 16},
                            {20, 16}, {20, 21}, {25, 21}};
                    for (int[] cell : cells) {
                        c.drawRect(cell[0] - 2, cell[1] - 2,
                                cell[0] + 2, cell[1] + 2, fill);
                    }
                    Paint red = new Paint(Paint.ANTI_ALIAS_FLAG);
                    red.setColor(Ui.RED);
                    red.setStyle(Paint.Style.FILL);
                    c.drawCircle(6, 25, 2.5f, red);
                    break;
                }
                case LocalApps.MUSIC: {
                    // double eighth-note
                    stroke.setStrokeWidth(2.5f);
                    c.drawLine(12, 6, 12, 23, stroke);
                    c.drawLine(20, 6, 20, 21, stroke);
                    stroke.setStrokeWidth(3.5f);
                    c.drawLine(12, 6, 20, 8, stroke);   // beam
                    c.drawCircle(9.5f, 25, 3.5f, fill);
                    c.drawCircle(17.5f, 23, 3.5f, fill);
                    break;
                }
                case LocalApps.CONTACTS: {
                    c.drawCircle(16, 11, 5.5f, stroke);
                    // shoulders
                    c.drawArc(new android.graphics.RectF(6, 17, 26, 37),
                            180, 180, false, stroke);
                    break;
                }
                case LocalApps.CALLLOG: {
                    // handset curve + red missed-call dot
                    stroke.setStrokeWidth(2.5f);
                    c.drawArc(new android.graphics.RectF(6, 6, 26, 24),
                            30, 120, false, stroke);
                    c.drawCircle(7.5f, 19.5f, 3f, fill);
                    c.drawCircle(24.5f, 19.5f, 3f, fill);
                    Paint red = new Paint(Paint.ANTI_ALIAS_FLAG);
                    red.setColor(Ui.RED);
                    red.setStyle(Paint.Style.FILL);
                    c.drawCircle(24, 26, 3.5f, red);
                    break;
                }
            }
            return b;
        } catch (Exception e) {
            return null;
        }
    }
}
