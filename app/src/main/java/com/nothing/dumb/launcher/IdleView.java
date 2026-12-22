package com.nothing.dumb.launcher;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.media.audiofx.Visualizer;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.View;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * S30 idle screen: status row, big NDot clock, date, dot motif,
 * bottom softkey bar. Screen 1 of the UI plan.
 */
public class IdleView extends View {

    private static final int BAR_H = 26; // softkey bar height
    private static final int VIS_BARS = 19;
    private static final long VIS_FRAME_MS = 50;

    private int batteryLevel = 80;
    private boolean charging = false;
    private boolean blink = false;      // charge-fill blink phase
    private int signalLevel = 0;        // 0..4, from the modem
    private boolean serviceOk = true;   // false = airplane mode / no service
    private boolean unseen = false;     // unread notifications dot
    private boolean bannerShowing = false;
    private String bannerText = null;
    private int screenTimeMin = -1;     // -1 = hidden; app-usage minutes today
    private Visualizer visualizer;
    private final float[] visLevels = new float[VIS_BARS];
    private final float[] visTargets = new float[VIS_BARS];
    private final SimpleDateFormat timeFmt = new SimpleDateFormat("HH:mm", Locale.US);
    private final SimpleDateFormat dateFmt = new SimpleDateFormat("EEEE dd.MM", Locale.US);
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable visTick = new Runnable() {
        @Override
        public void run() {
            if (visualizer == null) return;
            boolean changed = false;
            boolean shown = isShown();
            if (shown) {
                synchronized (visTargets) {
                    for (int i = 0; i < VIS_BARS; i++) {
                        float target = visTargets[i];
                        float cur = visLevels[i];
                        float next = (target > cur)
                                ? cur + (target - cur) * 0.55f
                                : cur * 0.78f;
                        if (next < 0.01f) next = 0f;
                        if (Math.abs(next - cur) > 0.002f) changed = true;
                        visLevels[i] = next;
                    }
                }
                if (changed) invalidate();
            }
            handler.postDelayed(this, shown ? VIS_FRAME_MS : 200);
        }
    };
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (charging) blink = !blink;
            invalidate();
            // fast blink while charging, slow clock refresh otherwise
            handler.postDelayed(this, charging ? 500 : 5000);
        }
    };
    private final Runnable hideBanner = new Runnable() {
        @Override
        public void run() {
            bannerShowing = false;
            invalidate();
        }
    };

    public IdleView(Context c) {
        this(c, null);
    }

    public IdleView(Context c, AttributeSet a) {
        super(c, a);
    }

    public void setBattery(int level, boolean chg) {
        boolean changed = (level >= 0 && level != batteryLevel) || chg != charging;
        if (chg != charging) {
            charging = chg;
            blink = false;
            // restart the tick so the blink starts right away
            handler.removeCallbacks(tick);
            handler.post(tick);
        }
        if (level >= 0) batteryLevel = level;
        if (changed && isShown()) invalidate();
    }

    /** 0..4 signal bars from the modem. */
    public void setSignal(int level) {
        level = Math.max(0, Math.min(4, level));
        if (level != signalLevel) {
            signalLevel = level;
            if (isShown()) invalidate();
        }
    }

    /** false = airplane mode / no service. */
    public void setServiceOk(boolean ok) {
        if (ok != serviceOk) {
            serviceOk = ok;
            if (isShown()) invalidate();
        }
    }

    /** App-usage minutes today; -1 hides the line. */
    public void setScreenTime(int minutes) {
        if (minutes != screenTimeMin) {
            screenTimeMin = minutes;
            if (isShown()) invalidate();
        }
    }

    /** Red dot next to the clock while there are unseen notifications. */
    public void setUnseen(boolean b) {
        if (b != unseen) {
            unseen = b;
            if (isShown()) invalidate();
        }
    }

    /** Shows the notification dot banner for 3 seconds. */
    public void showBanner(String text) {
        bannerText = (text == null || text.isEmpty()) ? "NOTIFICATION" : text;
        bannerShowing = true;
        handler.removeCallbacks(hideBanner);
        handler.postDelayed(hideBanner, 3000);
        if (isShown()) invalidate();
    }

    /** Starts/stops the visualizer to match visibility and RECORD_AUDIO. */
    public void syncVisualizerPermission() {
        boolean allowed = getContext().checkSelfPermission(
                Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        if (allowed && isShown()) startVisualizer();
        else stopVisualizer();
        if (isShown()) invalidate();
    }

    /** Called when the activity goes to the background. */
    public void pauseVisualizer() {
        stopVisualizer();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE) syncVisualizerPermission();
        else stopVisualizer();
    }

    private void startVisualizer() {
        if (visualizer != null) return;
        Visualizer v = null;
        try {
            v = new Visualizer(0);
            int[] range = Visualizer.getCaptureSizeRange();
            int size = 1024;
            if (range != null && range.length >= 2) {
                size = Math.max(range[0], Math.min(range[1], size));
            }
            v.setCaptureSize(size);
            v.setDataCaptureListener(new Visualizer.OnDataCaptureListener() {
                @Override
                public void onWaveFormDataCapture(Visualizer visualizer,
                        byte[] waveform, int samplingRate) {
                }

                @Override
                public void onFftDataCapture(Visualizer vis, byte[] fft,
                        int samplingRate) {
                    if (visualizer == null) return;
                    updateVisBands(fft, samplingRate / 1000);
                }
            }, Visualizer.getMaxCaptureRate(), false, true);
            v.setEnabled(true);
            visualizer = v;
            handler.removeCallbacks(visTick);
            handler.post(visTick);
        } catch (Exception e) {
            if (v != null) {
                try {
                    v.release();
                } catch (Exception ignored) {
                }
            }
            visualizer = null;
        }
    }

    private void stopVisualizer() {
        handler.removeCallbacks(visTick);
        Visualizer v = visualizer;
        visualizer = null;
        synchronized (visTargets) {
            for (int i = 0; i < VIS_BARS; i++) visTargets[i] = 0f;
        }
        for (int i = 0; i < VIS_BARS; i++) visLevels[i] = 0f;
        if (v != null) {
            try {
                v.setEnabled(false);
            } catch (Exception ignored) {
            }
            try {
                v.setDataCaptureListener(null, 0, false, false);
            } catch (Exception ignored) {
            }
            try {
                v.release();
            } catch (Exception ignored) {
            }
        }
    }

    /** Maps FFT bins (log-spaced 60 Hz..10 kHz) into 19 visualizer bars. */
    private void updateVisBands(byte[] fft, int samplingRate) {
        if (fft == null || fft.length < 8 || samplingRate <= 0) return;
        int n = fft.length;
        int half = n / 2;
        float ratio = 10000f / 60f;
        synchronized (visTargets) {
            for (int b = 0; b < VIS_BARS; b++) {
                float f0 = 60f * (float) Math.pow(ratio, b / (float) VIS_BARS);
                float f1 = 60f * (float) Math.pow(ratio, (b + 1) / (float) VIS_BARS);
                int k0 = Math.max(1, Math.round(f0 * n / samplingRate));
                int k1 = Math.min(half,
                        Math.max(k0 + 1, Math.round(f1 * n / samplingRate)));
                float sum = 0f;
                int count = 0;
                for (int k = k0; k < k1 && k < half; k++) {
                    int re = fft[2 * k];
                    int im = fft[2 * k + 1];
                    sum += (float) Math.sqrt(re * re + im * im);
                    count++;
                }
                float avg = (count > 0) ? sum / count : 0f;
                float level = (avg < 1.5f) ? 0f
                        : (float) Math.sqrt(avg / 40f);
                visTargets[b] = Math.min(1f, level);
            }
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        handler.post(tick);
        syncVisualizerPermission();
    }

    @Override
    protected void onDetachedFromWindow() {
        handler.removeCallbacks(tick);
        stopVisualizer();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas c) {
        int W = getWidth();
        int H = getHeight();
        c.drawBitmap(Ui.background(W, H), 0, 0, null);
        Date now = new Date();

        // ---- status row (y 0..20)
        Paint fg = Ui.fill(Ui.FG);
        Paint dim = Ui.fill(Ui.DIM);

        // signal bars (real level 0..4 from the modem)
        float bx = 8;
        float base = 17;
        float[] heights = {5, 8, 11, 14};
        for (int i = 0; i < 4; i++) {
            Paint pp = (serviceOk && i < signalLevel) ? fg : dim;
            c.drawRect(bx, base - heights[i], bx + 3, base, pp);
            bx += 6;
        }

        // small time, top center
        Paint small = Ui.text(10, Ui.FG, null);
        small.setTextAlign(Paint.Align.CENTER);
        c.drawText(timeFmt.format(now), W / 2f, 14, small);

        // unseen notifications dot, next to the clock
        if (unseen) {
            c.drawCircle(W / 2f + 24, 10, 2.5f, Ui.fill(Ui.RED));
        }

        // notification dot banner (3 s)
        if (bannerShowing && bannerText != null) {
            c.drawRect(2, 22, W - 2, 44, Ui.fill(Ui.BG));
            Ui.dottedRect(c, new RectF(2, 22, W - 2, 44), Ui.FG);
            c.drawCircle(12, 33, 2.5f, Ui.fill(Ui.RED));
            Paint bp = Ui.text(10, Ui.FG, null);
            bp.setTextAlign(Paint.Align.LEFT);
            String t = bannerText;
            while (t.length() > 1 && bp.measureText(t) > W - 40) {
                t = t.substring(0, t.length() - 1);
            }
            if (!t.equals(bannerText)) t += "…";
            c.drawText(t, 20, 36, bp);
        }

        // battery, top right: percentage + glyph (blinks while charging,
        // red when low)
        float bw = 18, bh = 10;
        float bxx = W - 10 - bw, byy = 5;
        Paint bpct = Ui.text(10, Ui.DIM, null);
        bpct.setTextAlign(Paint.Align.RIGHT);
        c.drawText(batteryLevel + "%", bxx - 4, byy + 8, bpct);
        Paint outline = Ui.fill(Ui.FG);
        outline.setStyle(Paint.Style.STROKE);
        outline.setStrokeWidth(1.5f);
        c.drawRect(bxx, byy, bxx + bw, byy + bh, outline);
        outline.setStyle(Paint.Style.FILL);
        c.drawRect(bxx + bw + 1, byy + 3, bxx + bw + 3, byy + bh - 3, fg); // nub
        Paint fillP = fg;
        if (charging && !blink) fillP = dim;
        else if (batteryLevel <= 15 && !charging) fillP = Ui.fill(Ui.RED);
        float frac = batteryLevel / 100f;
        c.drawRect(bxx + 1.5f, byy + 1.5f, bxx + 1.5f + (bw - 3) * frac,
                byy + bh - 1.5f, fillP);

        // ---- big NDot clock
        Paint clock = Ui.text(46, Ui.FG, Ui.NDOT);
        clock.setTextAlign(Paint.Align.CENTER);
        c.drawText(timeFmt.format(now), W / 2f, 128, clock);

        // date, dim
        Paint date = Ui.text(12, Ui.DIM, Ui.NDOT);
        date.setTextAlign(Paint.Align.CENTER);
        c.drawText(dateFmt.format(now).toUpperCase(Locale.US), W / 2f, 152, date);

        // screen-time line ("USED 2H 5M"), enabled in settings
        if (screenTimeMin >= 0) {
            String st;
            if (screenTimeMin >= 60) {
                st = "USED " + (screenTimeMin / 60) + "H " + (screenTimeMin % 60) + "M";
            } else {
                st = "USED " + screenTimeMin + "M";
            }
            Paint stp = Ui.text(10, Ui.DIM, Ui.NDOT);
            stp.setTextAlign(Paint.Align.CENTER);
            c.drawText(st, W / 2f, 172, stp);
        }

        // ---- audio visualizer (or the 5-dot motif until permission is granted)
        if (visualizer != null) {
            drawVisualizer(c, W);
        } else {
            float dotY = 196;
            for (int i = 0; i < 5; i++) {
                Paint pp = (i == 2) ? fg : dim;
                c.drawCircle(W / 2f - 24 + i * 12, dotY, (i == 2) ? 3 : 2, pp);
            }
        }

        // ---- softkey bar
        Ui.dottedLine(c, 6, H - BAR_H, W - 6, H - BAR_H, Ui.DIM);
        Ui.drawHamburger(c, 7, H - BAR_H + 6, fg);
        Paint sk = Ui.text(11, Ui.FG, Ui.NDOT);
        sk.setTextAlign(Paint.Align.CENTER);
        c.drawText("SELECT", W / 2f, H - 9, sk);
        Ui.drawChevronLeft(c, W - 10, H - BAR_H / 2f, fg);
    }

    private void drawVisualizer(Canvas c, int W) {
        float barW = 4f;
        float gap = 5f;
        float total = VIS_BARS * barW + (VIS_BARS - 1) * gap;
        float x0 = (W - total) / 2f;
        float bottom = 236f;
        float maxH = 40f;
        Paint active = Ui.fill(Ui.FG);
        Paint idle = Ui.fill(Ui.DIM);
        for (int i = 0; i < VIS_BARS; i++) {
            float lv = Math.max(0f, Math.min(1f, visLevels[i]));
            float h = 2f + lv * (maxH - 2f);
            float x = x0 + i * (barW + gap);
            c.drawRect(x, bottom - h, x + barW, bottom,
                    lv > 0.025f ? active : idle);
        }
    }
}
