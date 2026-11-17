package com.nothing.dumb.launcher;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.View;
import android.widget.Toast;

import java.util.Calendar;
import java.util.Locale;

/**
 * Built-in clock app, four tabs switched with left/right:
 *   CLOCK    - big dot-matrix time + date
 *   ALARM    - one alarm, time typed with digits (HHMM), center = on/off
 *   STOPWATCH- center = start/stop, 0 key = reset
 *   TIMER    - digits = seconds, center = start/pause, 0 = reset
 * The alarm fires through AlarmManager even when the launcher is idle.
 */
public class ClockView extends View implements LocalApps.Local {

    private static final String[] TABS = {"CLOCK", "ALARM", "STOPWATCH", "TIMER"};
    private static final int TAB_CLOCK = 0, TAB_ALARM = 1,
            TAB_STOPWATCH = 2, TAB_TIMER = 3;

    private static final String KEY_ALARM_MIN = "alarm_minute";
    private static final String KEY_ALARM_ON = "alarm_on";

    private int tab = TAB_CLOCK;

    // alarm typing: up to 4 digits, HHMM
    private final StringBuilder alarmType = new StringBuilder();

    // stopwatch
    private boolean swRunning = false;
    private long swStart = 0L, swElapsed = 0L;

    // timer
    private final StringBuilder timerType = new StringBuilder();
    private boolean timerRunning = false;
    private long timerStart = 0L, timerRemainMs = 0L;
    private boolean timerSet = false;

    private Runnable onClose;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private ToneGenerator tone;

    /** Fires the alarm; registered in the manifest so it survives the
     *  launcher process being killed. */
    public static class AlarmReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            try {
                ToneGenerator tg = new ToneGenerator(
                        AudioManager.STREAM_ALARM, 100);
                // three rising beeps
                tg.startTone(ToneGenerator.TONE_PROP_BEEP2, 3000);
            } catch (Exception ignored) {
            }
            Toast.makeText(context, "\u23F0 ALARM", Toast.LENGTH_LONG).show();
        }
    }

    public ClockView(Context c) {
        this(c, null);
    }

    public ClockView(Context c, AttributeSet a) {
        super(c, a);
    }

    @Override
    public void setOnClose(Runnable r) {
        onClose = r;
    }

    @Override
    public void open() {
        setVisibility(VISIBLE);
        handler.post(tick);
        invalidate();
    }

    @Override
    public void close() {
        handler.removeCallbacks(tick);
        setVisibility(GONE);
    }

    /** 1 s heartbeat: clock time, stopwatch, timer countdown. */
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (swRunning) invalidate();
            if (timerRunning) {
                long left = timerRemainMs
                        - (System.currentTimeMillis() - timerStart);
                if (left <= 0) {
                    timerRunning = false;
                    timerSet = false;
                    timerType.setLength(0);
                    beep();
                    Toast.makeText(getContext(), "TIME'S UP",
                            Toast.LENGTH_LONG).show();
                }
                invalidate();
            }
            handler.postDelayed(this, 250);
        }
    };

    private void beep() {
        try {
            if (tone == null) {
                tone = new ToneGenerator(AudioManager.STREAM_MUSIC, 100);
            }
            tone.startTone(ToneGenerator.TONE_PROP_BEEP2, 800);
        } catch (Exception ignored) {
        }
    }

    private static int alarmMinute(Context c) {
        return c.getSharedPreferences("nothing_dumb", Context.MODE_PRIVATE)
                .getInt(KEY_ALARM_MIN, -1);
    }

    private static boolean alarmOn(Context c) {
        return c.getSharedPreferences("nothing_dumb", Context.MODE_PRIVATE)
                .getBoolean(KEY_ALARM_ON, false);
    }

    private static void saveAlarm(Context c, int minute, boolean on) {
        c.getSharedPreferences("nothing_dumb", Context.MODE_PRIVATE)
                .edit().putInt(KEY_ALARM_MIN, minute)
                .putBoolean(KEY_ALARM_ON, on).apply();
    }

    /** Arms or disarms the alarm through AlarmManager. */
    private void applyAlarm() {
        try {
            AlarmManager am = (AlarmManager)
                    getContext().getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            PendingIntent pi = PendingIntent.getBroadcast(getContext(), 7,
                    new Intent(getContext(), AlarmReceiver.class),
                    PendingIntent.FLAG_UPDATE_CURRENT
                            | PendingIntent.FLAG_IMMUTABLE);
            am.cancel(pi);
            int min = alarmMinute(getContext());
            if (alarmOn(getContext()) && min >= 0) {
                Calendar cal = Calendar.getInstance();
                cal.set(Calendar.HOUR_OF_DAY, min / 60);
                cal.set(Calendar.MINUTE, min % 60);
                cal.set(Calendar.SECOND, 0);
                if (cal.getTimeInMillis()
                        <= System.currentTimeMillis()) {
                    cal.add(Calendar.DAY_OF_YEAR, 1);
                }
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,
                        cal.getTimeInMillis(), pi);
            }
        } catch (Exception e) {
            Toast.makeText(getContext(), "ALARM ERROR",
                    Toast.LENGTH_SHORT).show();
        }
    }

    // ---------------------------------------------------------------- keys

    @Override
    public boolean onKey(int keyCode, KeyEvent event) {
        if (event.getRepeatCount() > 0) return true;
        switch (keyCode) {
            case KeyEvent.KEYCODE_BACK:
                if (onClose != null) onClose.run();
                return true;
            case KeyEvent.KEYCODE_MENU:
                if (onClose != null) onClose.run();
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                tab = (tab + TABS.length - 1) % TABS.length;
                invalidate();
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                tab = (tab + 1) % TABS.length;
                invalidate();
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                onCenter();
                return true;
            case KeyEvent.KEYCODE_STAR:
                if (tab == TAB_ALARM) alarmType.setLength(0);
                if (tab == TAB_TIMER) timerType.setLength(0);
                invalidate();
                return true;
        }
        if (keyCode >= KeyEvent.KEYCODE_0
                && keyCode <= KeyEvent.KEYCODE_9) {
            int d = keyCode - KeyEvent.KEYCODE_0;
            if (tab == TAB_ALARM && alarmType.length() < 4) {
                alarmType.append(d);
                if (alarmType.length() == 4) {
                    int min = typedMinute(alarmType);
                    saveAlarm(getContext(), min, true);
                    applyAlarm();
                    alarmType.setLength(0);
                    Toast.makeText(getContext(), "ALARM SET",
                            Toast.LENGTH_SHORT).show();
                }
            } else if (tab == TAB_TIMER && !timerRunning
                    && timerType.length() < 4) {
                timerType.append(d);
            }
            invalidate();
            return true;
        }
        if (tab == TAB_STOPWATCH && keyCode == KeyEvent.KEYCODE_0) {
            swRunning = false;
            swElapsed = 0;
            swStart = 0;
            invalidate();
            return true;
        }
        if (tab == TAB_TIMER && keyCode == KeyEvent.KEYCODE_0) {
            timerRunning = false;
            timerSet = false;
            timerType.setLength(0);
            timerRemainMs = 0;
            invalidate();
            return true;
        }
        return false;
    }

    private void onCenter() {
        if (tab == TAB_ALARM) {
            int min = alarmMinute(getContext());
            if (min < 0) {
                Toast.makeText(getContext(),
                        "Type time first (HHMM)", Toast.LENGTH_SHORT).show();
                return;
            }
            boolean on = !alarmOn(getContext());
            saveAlarm(getContext(), min, on);
            applyAlarm();
            Toast.makeText(getContext(), on ? "ALARM ON" : "ALARM OFF",
                    Toast.LENGTH_SHORT).show();
        } else if (tab == TAB_STOPWATCH) {
            if (swRunning) {
                swElapsed += System.currentTimeMillis() - swStart;
                swRunning = false;
            } else {
                swStart = System.currentTimeMillis();
                swRunning = true;
            }
        } else if (tab == TAB_TIMER) {
            if (timerRunning) {
                timerRemainMs -= System.currentTimeMillis() - timerStart;
                timerRunning = false;
            } else if (timerRemainMs > 0) {
                timerStart = System.currentTimeMillis();
                timerRunning = true;
            } else if (timerType.length() > 0) {
                long secs = typedSeconds(timerType);
                if (secs > 0) {
                    timerRemainMs = secs * 1000;
                    timerSet = true;
                    timerType.setLength(0);
                    timerStart = System.currentTimeMillis();
                    timerRunning = true;
                }
            } else {
                Toast.makeText(getContext(),
                        "Type seconds first", Toast.LENGTH_SHORT).show();
            }
        }
        invalidate();
    }

    /** 4 typed digits HHMM -> minute of day (validated). */
    private static int typedMinute(StringBuilder sb) {
        int h = Integer.parseInt(sb.substring(0, 2));
        int m = Integer.parseInt(sb.substring(2));
        if (h > 23) h = 23;
        if (m > 59) m = 59;
        return h * 60 + m;
    }

    /** Typed digits = seconds (up to 9999). */
    private static long typedSeconds(StringBuilder sb) {
        try {
            return Math.min(9999, Long.parseLong(sb.toString()));
        } catch (Exception e) {
            return 0;
        }
    }

    // ---------------------------------------------------------------- draw

    @Override
    protected void onDraw(Canvas c) {
        int W = getWidth();
        int H = getHeight();
        c.drawBitmap(Ui.background(W, H), 0, 0, null);

        // tab strip
        for (int i = 0; i < TABS.length; i++) {
            Paint tp = Ui.text(9, i == tab ? Ui.FG : Ui.DIM, Ui.NDOT);
            tp.setTextAlign(Paint.Align.CENTER);
            c.drawText(TABS[i],
                    W * (i + 0.5f) / TABS.length, 16, tp);
            if (i == tab) {
                Ui.dottedLine(c, W * i / (float) TABS.length + 4, 22,
                        W * (i + 1) / (float) TABS.length - 4, 22, Ui.RED);
            }
        }
        Ui.dottedLine(c, 6, 28, W - 6, 28, Ui.DIM);

        if (tab == TAB_CLOCK) {
            drawClock(c, W);
        } else if (tab == TAB_ALARM) {
            drawAlarm(c, W);
        } else if (tab == TAB_STOPWATCH) {
            drawStopwatch(c, W);
        } else {
            drawTimer(c, W);
        }

        Ui.softkeyBar(c, W, H, "", "");
    }

    private void drawClock(Canvas c, int W) {
        Calendar now = Calendar.getInstance();
        int h = now.get(Calendar.HOUR_OF_DAY);
        int m = now.get(Calendar.MINUTE);
        Paint big = Ui.text(52, Ui.FG, Ui.NDOT);
        big.setTextAlign(Paint.Align.CENTER);
        c.drawText(String.format(Locale.US, "%02d:%02d", h, m),
                W / 2f, 130, big);
        Paint sub = Ui.text(14, Ui.DIM, Ui.NDOT);
        sub.setTextAlign(Paint.Align.CENTER);
        String date = String.format(Locale.US, "%02d.%02d.%04d",
                now.get(Calendar.DAY_OF_MONTH),
                now.get(Calendar.MONTH) + 1,
                now.get(Calendar.YEAR));
        c.drawText(date, W / 2f, 160, sub);
        // a few decorative dots, S30 style
        for (int i = 0; i < 5; i++) {
            c.drawCircle(W / 2f + (i - 2) * 12, 190, 1.5f, Ui.fill(Ui.DIM));
        }
    }

    private void drawAlarm(Canvas c, int W) {
        Paint p = Ui.text(14, Ui.FG, Ui.NDOT);
        p.setTextAlign(Paint.Align.CENTER);
        int min = alarmMinute(getContext());
        boolean on = alarmOn(getContext());
        if (min < 0) {
            c.drawText("NO ALARM", W / 2f, 110, p);
        } else {
            String t = String.format(Locale.US, "%02d:%02d", min / 60, min % 60);
            Paint big = Ui.text(34, on ? Ui.FG : Ui.DIM, Ui.NDOT);
            big.setTextAlign(Paint.Align.CENTER);
            c.drawText(t, W / 2f, 120, big);
            Paint st = Ui.text(12, on ? Ui.RED : Ui.DIM, null);
            st.setTextAlign(Paint.Align.CENTER);
            c.drawText(on ? "ON" : "OFF", W / 2f, 145, st);
        }
        if (alarmType.length() > 0) {
            Paint tp = Ui.text(16, Ui.RED, Ui.NDOT);
            tp.setTextAlign(Paint.Align.CENTER);
            c.drawText(alarmType.toString(), W / 2f, 200, tp);
        }
        Paint hint = Ui.text(9, Ui.DIM, null);
        hint.setTextAlign(Paint.Align.CENTER);
        c.drawText("type HHMM, center = on/off", W / 2f, 240, hint);
    }

    private void drawStopwatch(Canvas c, int W) {
        long ms = swElapsed
                + (swRunning ? System.currentTimeMillis() - swStart : 0);
        int s = (int) (ms / 1000);
        String t = String.format(Locale.US, "%02d:%02d.%d",
                s / 60, s % 60, (int) (ms % 1000) / 100);
        Paint big = Ui.text(30, Ui.FG, Ui.NDOT);
        big.setTextAlign(Paint.Align.CENTER);
        c.drawText(t, W / 2f, 130, big);
        Paint hint = Ui.text(9, Ui.DIM, null);
        hint.setTextAlign(Paint.Align.CENTER);
        c.drawText("center = start/stop, 0 = reset",
                W / 2f, 240, hint);
    }

    private void drawTimer(Canvas c, int W) {
        Paint big = Ui.text(30, Ui.FG, Ui.NDOT);
        big.setTextAlign(Paint.Align.CENTER);
        if (timerSet || timerRunning) {
            long left = timerRemainMs
                    - (timerRunning
                    ? System.currentTimeMillis() - timerStart : 0);
            if (left < 0) left = 0;
            int s = (int) (left / 1000);
            c.drawText(String.format(Locale.US, "%02d:%02d", s / 60, s % 60),
                    W / 2f, 130, big);
        } else {
            big.setColor(Ui.DIM);
            c.drawText("00:00", W / 2f, 130, big);
            if (timerType.length() > 0) {
                Paint tp = Ui.text(16, Ui.RED, Ui.NDOT);
                tp.setTextAlign(Paint.Align.CENTER);
                c.drawText(timerType + "s", W / 2f, 160, tp);
            }
        }
        Paint hint = Ui.text(9, Ui.DIM, null);
        hint.setTextAlign(Paint.Align.CENTER);
        c.drawText("type seconds, center = start/pause",
                W / 2f, 240, hint);
    }
}
