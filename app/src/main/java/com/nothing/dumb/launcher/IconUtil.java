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
 * The whole icon is converted (all layers), so pack icons keep their
 * background shape instead of turning into floating glyphs.
 */
public final class IconUtil {

    private IconUtil() {}

    public static Bitmap render(Drawable d, int size, boolean monochrome) {
        if (d == null) return null;
        try {
            // Step 1: draw the drawable into a plain source bitmap.
            // Drawables paint with their OWN paints, so a color filter on
            // a canvas-level paint is ignored by d.draw() — the mono
            // conversion has to happen when we blit the bitmap (step 2).
            Bitmap src = Bitmap.createBitmap(size, size,
                    Bitmap.Config.ARGB_8888);
            Canvas srcCanvas = new Canvas(src);

            if (d instanceof android.graphics.drawable.AdaptiveIconDrawable) {
                android.graphics.drawable.AdaptiveIconDrawable ai =
                        (android.graphics.drawable.AdaptiveIconDrawable) d;
                if (monochrome) {
                    // whole icon (background + foreground) converted to a
                    // solid silhouette, like the previous build: drawing
                    // only the foreground came out transparent/weird
                    drawLetterboxed(srcCanvas, d, size, 0);
                } else {
                    // circular crop, like a launcher would mask it
                    android.graphics.Path circle = new android.graphics.Path();
                    circle.addCircle(size / 2f, size / 2f, size / 2f,
                            android.graphics.Path.Direction.CW);
                    srcCanvas.save();
                    srcCanvas.clipPath(circle);
                    drawLetterboxed(srcCanvas, ai.getBackground(), size, 0);
                    drawLetterboxed(srcCanvas, ai.getForeground(), size, 0);
                    srcCanvas.restore();
                }
            } else {
                drawLetterboxed(srcCanvas, d, size, 0);
            }

            // Step 2: blit through the color filter — bitmap draws DO
            // respect the paint's ColorMatrixColorFilter.
            Bitmap out = Bitmap.createBitmap(size, size,
                    Bitmap.Config.ARGB_8888);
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
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Draws a drawable inside the given square without stretching:
     * non-square shapes are scaled to fit and centered. Adaptive icon
     * layers are designed to bleed past the visible area, so they are
     * scaled down by 72/108 to match what a real launcher shows.
     */
    private static void drawLetterboxed(Canvas c, Drawable d, int size,
            int inset) {
        int iw = d.getIntrinsicWidth();
        int ih = d.getIntrinsicHeight();
        float scale;
        if (iw > 0 && ih > 0) {
            scale = Math.min(size / (float) iw, size / (float) ih);
        } else {
            scale = 1f;
        }
        int w = Math.round(iw * scale);
        int h = Math.round(ih * scale);
        if (w <= 0 || w > size || h <= 0 || h > size) {
            w = h = size;
        }
        int x0 = (size - w) / 2 + inset;
        int y0 = (size - h) / 2 + inset;
        int x1 = (size + w) / 2 - inset;
        int y1 = (size + h) / 2 - inset;
        if (x1 <= x0 || y1 <= y0) {   // degenerate: fall back to full bounds
            x0 = inset;
            y0 = inset;
            x1 = size - inset;
            y1 = size - inset;
        }
        d.setBounds(x0, y0, x1, y1);
        d.draw(c);
    }

    /**
     * Dot-matrix icon for a built-in app, drawn in code (32px, white on
     * transparent, red accents like the rest of the UI).
     */
    public static Bitmap localIcon(String pkg) {
        Bitmap glyph = GlyphIcons.forLocal(pkg);
        if (glyph != null) return glyph;   // Nothing glyph set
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
                case LocalApps.TASKS: {
                    // checklist: three boxes + lines, first box checked red
                    stroke.setStrokeWidth(1.8f);
                    for (int i = 0; i < 3; i++) {
                        int y = 4 + i * 9;
                        c.drawRect(5, y, 12, y + 7, stroke);
                        c.drawRect(16, y + 2.5f, 27, y + 4.5f, fill);
                    }
                    Paint red = new Paint(Paint.ANTI_ALIAS_FLAG);
                    red.setColor(Ui.RED);
                    red.setStyle(Paint.Style.STROKE);
                    red.setStrokeWidth(1.6f);
                    red.setStrokeCap(Paint.Cap.ROUND);
                    red.setStrokeJoin(Paint.Join.ROUND);
                    android.graphics.Path check = new android.graphics.Path();
                    check.moveTo(6.5f, 7.5f);
                    check.lineTo(8.2f, 9.3f);
                    check.lineTo(10.8f, 5.8f);
                    c.drawPath(check, red);
                    break;
                }
                case LocalApps.WEATHER: {
                    // sun peeking behind a cloud
                    c.drawCircle(11, 11, 5f, stroke);
                    for (int i = 0; i < 4; i++) {
                        double a = Math.toRadians(i * 90 + 45);
                        float ca = (float) Math.cos(a);
                        float sa = (float) Math.sin(a);
                        c.drawLine(11 + ca * 7f, 11 + sa * 7f,
                                11 + ca * 9.5f, 11 + sa * 9.5f, stroke);
                    }
                    c.drawRoundRect(11, 17, 29, 27, 4, 4, fill);
                    c.drawCircle(15, 17, 4.5f, fill);
                    c.drawCircle(21, 15, 5.5f, fill);
                    c.drawCircle(25, 18, 3.7f, fill);
                    break;
                }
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
                    // beamed pair of eighth notes: two slanted heads,
                    // two thin stems, one beam across the top
                    c.save();
                    c.rotate(-22, 9, 24);
                    c.drawOval(new android.graphics.RectF(4.7f, 20.8f, 13.3f, 27.2f), fill);
                    c.restore();
                    c.save();
                    c.rotate(-22, 21, 22);
                    c.drawOval(new android.graphics.RectF(16.7f, 18.8f, 25.3f, 25.2f), fill);
                    c.restore();
                    c.drawRect(12.4f, 9f, 14.4f, 24f, fill);      // left stem
                    c.drawRect(24.4f, 6.5f, 26.4f, 22f, fill);    // right stem
                    android.graphics.Path beam = new android.graphics.Path();
                    beam.moveTo(12.4f, 8.2f);
                    beam.lineTo(26.4f, 5.6f);
                    beam.lineTo(26.4f, 9.4f);
                    beam.lineTo(12.4f, 12.0f);
                    beam.close();
                    c.drawPath(beam, fill);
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
                    // classic telephone handset: a curved grip with an
                    // ear piece and a mouth piece, plus a red call dot
                    stroke.setStrokeWidth(3.8f);
                    stroke.setStrokeCap(Paint.Cap.ROUND);
                    c.drawArc(new android.graphics.RectF(10, 10, 44, 44),
                            180, 90, false, stroke);
                    c.drawRoundRect(new android.graphics.RectF(22.5f, 7.8f, 31, 15.5f),
                            2, 2, fill);                           // ear piece
                    c.drawRoundRect(new android.graphics.RectF(7.8f, 22.5f, 15.5f, 31),
                            2, 2, fill);                           // mouth piece
                    Paint red = new Paint(Paint.ANTI_ALIAS_FLAG);
                    red.setColor(Ui.RED);
                    red.setStyle(Paint.Style.FILL);
                    c.drawCircle(24, 24, 2.6f, red);
                    break;
                }
                case LocalApps.OTHER: {
                    // S30 folder: tabbed folder outline, dotted contents
                    c.drawRoundRect(3, 8, 29, 27, 3, 3, stroke);
                    c.drawLine(3, 14, 29, 14, stroke);   // tab line
                    c.drawLine(8, 8, 8, 14, stroke);
                    // dots inside = "stuff in here"
                    fill.setAlpha(255);
                    c.drawCircle(11, 20, 1.6f, fill);
                    c.drawCircle(16, 20, 1.6f, fill);
                    c.drawCircle(21, 20, 1.6f, fill);
                    break;
                }
                case LocalApps.PHOTOS: {
                    // framed photo with a mountain + sun
                    c.drawRect(5, 7, 27, 25, stroke);
                    c.drawLine(9, 20, 14, 14, stroke);   // mountain side
                    c.drawLine(14, 14, 18, 20, stroke);  // mountain other side
                    c.drawCircle(21, 12, 2f, fill);      // sun
                    break;
                }
                case LocalApps.VIDEO: {
                    // film frame with play triangle
                    c.drawRect(6, 8, 26, 24, stroke);
                    for (int sy = 10; sy <= 22; sy += 6) {  // sprocket holes
                        c.drawRect(8, sy, 10, sy + 2, fill);
                        c.drawRect(22, sy, 24, sy + 2, fill);
                    }
                    android.graphics.Path tri = new android.graphics.Path();
                    tri.moveTo(14, 12);
                    tri.lineTo(20, 16);
                    tri.lineTo(14, 20);
                    tri.close();
                    c.drawPath(tri, fill);
                    break;
                }
                case LocalApps.CLOCK: {
                    // analog clock face with hands
                    c.drawCircle(16, 16, 10, stroke);
                    c.drawLine(16, 16, 16, 9, stroke);   // minute hand
                    c.drawLine(16, 16, 21, 18, stroke);  // hour hand
                    c.drawCircle(16, 16, 1.5f, fill);
                    break;
                }
            }
            return b;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Dot-matrix line icon for a firmware shortcut tile (camera, gallery,
     * calendar; "video" reuses the built-in Video icon). Same 32px white
     * style with a red accent as {@link #localIcon}. Returns null for an
     * unknown kind so the caller can fall back to the app's own icon.
     */
    public static Bitmap systemIcon(String kind) {
        if (kind == null) return null;
        Bitmap glyph = GlyphIcons.forKind(kind);
        if (glyph != null) return glyph;   // Nothing glyph set
        if ("video".equals(kind)) return localIcon(LocalApps.VIDEO);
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
            Paint red = new Paint(Paint.ANTI_ALIAS_FLAG);
            red.setColor(Ui.RED);
            red.setStyle(Paint.Style.FILL);

            switch (kind) {
                case "camera":
                    c.drawRoundRect(3, 9, 29, 27, 4, 4, stroke);   // body
                    c.drawRect(11, 5, 21, 9, fill);                // viewfinder bump
                    c.drawCircle(16, 18, 5.5f, stroke);            // lens
                    c.drawCircle(25, 13.5f, 1.6f, red);            // flash dot
                    break;
                case "gallery":
                    // back photo peeks out top-right, front photo has a
                    // mountain and a sun (different from the single-frame
                    // Photos icon)
                    android.graphics.Path back = new android.graphics.Path();
                    back.moveTo(9, 4);
                    back.lineTo(28, 4);
                    back.lineTo(28, 22);
                    c.drawPath(back, stroke);                    // corner joined
                    c.drawRect(4, 10, 24, 28, stroke);
                    android.graphics.Path peak = new android.graphics.Path();
                    peak.moveTo(7, 25);
                    peak.lineTo(12, 18);
                    peak.lineTo(17, 25);
                    c.drawPath(peak, stroke);
                    c.drawCircle(19, 15, 1.8f, fill);
                    break;
                case "calendar": {
                    c.drawRoundRect(4, 6, 28, 29, 3, 3, stroke);
                    c.drawLine(4, 12, 28, 12, stroke);              // header
                    c.drawLine(10, 3, 10, 8, stroke);               // rings
                    c.drawLine(22, 3, 22, 8, stroke);
                    float[] xs = {10, 16, 22};
                    float[] ys = {17, 21.5f, 26};
                    for (int yi = 0; yi < ys.length; yi++) {        // 3x3 dots
                        for (int xi = 0; xi < xs.length; xi++) {
                            boolean today = (xi == 1 && yi == 1);
                            c.drawCircle(xs[xi], ys[yi], 1.5f,
                                    today ? red : fill);
                        }
                    }
                    break;
                }
                default:
                    return null;
            }
            return b;
        } catch (Exception e) {
            return null;
        }
    }
}
