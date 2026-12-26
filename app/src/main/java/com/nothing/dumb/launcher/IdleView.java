package com.nothing.dumb.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * S30 idle screen: status row, big NDot clock, date, dot motif,
 * bottom softkey bar. Screen 1 of the UI plan.
 */
public class IdleView extends View {

    public interface Callbacks {
        void onOpenMenu();

        void onOpenNotif();
    }

    private static final float TAP_SLOP = 14f;
    private Callbacks callbacks;
    private float downX, downY;
    private boolean dragged;

    private static final int BAR_H = 26; // softkey bar height

    private int batteryLevel = 80;
    private boolean charging = false;
    private boolean blink = false;      // charge-fill blink phase
    private int signalLevel = 0;        // 0..4, from the modem
    private boolean serviceOk = true;   // false = airplane mode / no service
    private boolean unseen = false;     // unread notifications dot
    private boolean bannerShowing = false;
    private String bannerText = null;
    private int screenTimeMin = -1;     // -1 = hidden; app-usage minutes today
    private final SimpleDateFormat timeFmt = new SimpleDateFormat("HH:mm", Locale.US);
    private final SimpleDateFormat dateFmt = new SimpleDateFormat("EEEE dd.MM", Locale.US);
    private final Handler handler = new Handler(Looper.getMainLooper());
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

    public void setCallbacks(Callbacks cb) {
        callbacks = cb;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int H = getHeight();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downY = e.getY();
                dragged = false;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (Math.abs(e.getX() - downX) > TAP_SLOP
                        || Math.abs(e.getY() - downY) > TAP_SLOP) {
                    dragged = true;
                }
                return true;
            case MotionEvent.ACTION_UP: {
                float x = e.getX();
                float y = e.getY();
                float dx = x - downX;
                float dy = y - downY;
                if (Math.abs(dy) > 36 && Math.abs(dy) > Math.abs(dx)) {
                    if (callbacks != null) {
                        if (dy > 0) callbacks.onOpenNotif();
                        else callbacks.onOpenMenu();
                    }
                    return true;
                }
                if (dragged || Math.abs(dx) > TAP_SLOP
                        || Math.abs(dy) > TAP_SLOP) {
                    return true;
                }
                if (callbacks == null) return true;
                if (y >= H - BAR_H) {
                    // Left softkey = notifications; center softkey = app menu.
                    // Right softkey area (former back chevron) is inert on home.
                    if (x < 50) callbacks.onOpenNotif();
                    else if (x < getWidth() - 44) callbacks.onOpenMenu();
                } else if (y < 22 || (bannerShowing && bannerText != null)) {
                    callbacks.onOpenNotif();
                } else {
                    callbacks.onOpenMenu();
                }
                return true;
            }
        }
        return super.onTouchEvent(e);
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

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        handler.post(tick);
    }

    @Override
    protected void onDetachedFromWindow() {
        handler.removeCallbacks(tick);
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

        // ---- decorative dot row
        float dotY = 196;
        for (int i = 0; i < 5; i++) {
            Paint pp = (i == 2) ? fg : dim;
            c.drawCircle(W / 2f - 24 + i * 12, dotY, (i == 2) ? 3 : 2, pp);
        }

        // ---- softkey bar
        Ui.dottedLine(c, 6, H - BAR_H, W - 6, H - BAR_H, Ui.DIM);
        Ui.drawHamburger(c, 7, H - BAR_H + 6, fg);
        Paint sk = Ui.text(11, Ui.FG, Ui.NDOT);
        sk.setTextAlign(Paint.Align.CENTER);
        c.drawText("SELECT", W / 2f, H - 9, sk);
    }
}
