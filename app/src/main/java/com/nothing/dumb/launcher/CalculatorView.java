package com.nothing.dumb.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.View;

import java.math.BigDecimal;
import java.util.Locale;

/**
 * Built-in calculator, keypad-native:
 *   digits 0-9 type · # = decimal point · * = ×
 *   ↑ + · ↓ − · ← ÷ · → × · center = equals (hold = clear all)
 *   ☰ = backspace · back = exit
 */
public class CalculatorView extends View implements LocalApps.Local {

    private Runnable onClose;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final LocalMenu menu = new LocalMenu();

    private double acc = 0;
    private char op = 0;          // 0 = none, else '+','-','*','/'
    private String entry = "";    // what the user is typing
    private boolean err = false;
    private boolean justEvaluated = false;
    private boolean centerHoldDone = false;
    // last completed calculation, shown as history on the display card
    private String doneA = "";
    private String doneB = "";
    private char doneOp = 0;

    public CalculatorView(Context c) {
        this(c, null);
    }

    public CalculatorView(Context c, AttributeSet a) {
        super(c, a);
        menu.attach(this);
        menu.setCallback(new LocalMenu.Callback() {
            @Override
            public void onSelect(int index, String item) {
                if (item.equals("Backspace")) {
                    backspace();
                } else if (item.equals("Clear all")) {
                    clearAll();
                } else if (item.equals("Exit")) {
                    if (onClose != null) onClose.run();
                }
            }
        });
    }

    @Override
    public void setOnClose(Runnable r) {
        onClose = r;
    }

    @Override
    public void open() {
        clearAll();
        setVisibility(VISIBLE);
        invalidate();
    }

    @Override
    public void close() {
        setVisibility(GONE);
    }

    private void clearAll() {
        acc = 0;
        op = 0;
        entry = "";
        err = false;
        justEvaluated = false;
        doneA = "";
        doneB = "";
        doneOp = 0;
        invalidate();
    }

    private static double val(String s) {
        try {
            return Double.parseDouble(s);
        } catch (Exception e) {
            return 0;
        }
    }

    /** Formats without trailing zeros; avoids binary-float noise. */
    private static String fmt(double v) {
        if (Double.isInfinite(v) || Double.isNaN(v)) return "ERR";
        try {
            String s = BigDecimal.valueOf(v).stripTrailingZeros().toPlainString();
            if (s.length() > 13) s = String.format(Locale.US, "%.2f", v);
            return s;
        } catch (Exception e) {
            return String.format(Locale.US, "%.2f", v);
        }
    }

    /** Applies the pending operation; sets err on divide-by-zero/overflow. */
    private double apply(double a, double b) {
        switch (op) {
            case '+': return a + b;
            case '-': return a - b;
            case '*': return a * b;
            case '/':
                if (b == 0) {
                    err = true;
                    return 0;
                }
                return a / b;
        }
        return b;
    }

    private void pressDigit(int d) {
        if (err) clearAll();
        if (justEvaluated) {
            entry = "";
            justEvaluated = false;
            doneA = "";
            doneB = "";
            doneOp = 0;
        }
        if (entry.length() >= 13) return;
        entry = entry + d;
        invalidate();
    }

    private void pressOp(char newOp) {
        if (err) return;
        if (!entry.isEmpty()) {
            acc = apply(acc, val(entry));
            if (err) {
                entry = "";
                op = 0;
                invalidate();
                return;
            }
            entry = "";
        } else if (op == 0) {
            acc = 0;
        }
        op = newOp;
        justEvaluated = false;
        doneA = "";
        doneB = "";
        doneOp = 0;
        invalidate();
    }

    private void equals() {
        if (err || op == 0 || entry.isEmpty()) return;
        String a = fmt(acc);
        String b = entry;
        char o = op;
        acc = apply(acc, val(entry));
        if (err) {
            entry = "";
            op = 0;
            acc = 0;
            doneA = "";
            doneB = "";
            doneOp = 0;
        } else {
            doneA = a;
            doneB = b;
            doneOp = o;
            entry = fmt(acc);
            op = 0;
            justEvaluated = true;
        }
        invalidate();
    }

    private void backspace() {
        if (err) {
            clearAll();
            return;
        }
        if (justEvaluated) {
            justEvaluated = false;
            doneA = "";
            doneB = "";
            doneOp = 0;
            op = 0;
        }
        if (!entry.isEmpty()) {
            entry = entry.substring(0, entry.length() - 1);
            invalidate();
        }
    }

    @Override
    public boolean onKey(int keyCode, KeyEvent event) {
        // options menu takes over every key while open
        if (menu.isOpen()) return menu.onKey(keyCode);
        switch (keyCode) {
            case KeyEvent.KEYCODE_0:
            case KeyEvent.KEYCODE_1:
            case KeyEvent.KEYCODE_2:
            case KeyEvent.KEYCODE_3:
            case KeyEvent.KEYCODE_4:
            case KeyEvent.KEYCODE_5:
            case KeyEvent.KEYCODE_6:
            case KeyEvent.KEYCODE_7:
            case KeyEvent.KEYCODE_8:
            case KeyEvent.KEYCODE_9:
                if (event.getRepeatCount() == 0) {
                    pressDigit(keyCode - KeyEvent.KEYCODE_0);
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                pressOp('+');
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                pressOp('-');
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                pressOp('/');
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                pressOp('*');
                return true;
            case KeyEvent.KEYCODE_POUND:
                if (!err && entry.length() < 13 && !entry.contains(".")) {
                    if (justEvaluated) {
                        entry = "";
                        justEvaluated = false;
                        doneA = "";
                        doneB = "";
                        doneOp = 0;
                    }
                    entry = entry.isEmpty() ? "0." : entry + ".";
                    invalidate();
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (event.getRepeatCount() == 0) {
                    centerHoldDone = false;
                } else if (!centerHoldDone) {
                    clearAll();       // hold center = clear everything
                    centerHoldDone = true;
                }
                return true;
            case KeyEvent.KEYCODE_MENU:
                if (event.getRepeatCount() == 0) {
                    menu.open(java.util.Arrays.asList(
                            "Backspace", "Clear all", "Exit"));
                    invalidate();
                }
                return true;
            case KeyEvent.KEYCODE_STAR:
                if (event.getRepeatCount() <= 1) backspace(); // * = backspace
                return true;
            case KeyEvent.KEYCODE_BACK:
                if (event.getRepeatCount() == 0 && onClose != null) onClose.run();
                return true;
        }
        return false;
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (menu.isOpen()) return menu.onKeyUp(keyCode);
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                || keyCode == KeyEvent.KEYCODE_ENTER) {
            if (!centerHoldDone) equals();  // short press = equals
            return true;
        }
        return false;
    }

    private static String opSymbol(char o) {
        switch (o) {
            case '*': return "\u00D7"; // ×
            case '/': return "\u00F7"; // ÷
            case '-': return "\u2212"; // −
            default: return "+";
        }
    }

    /** Trims characters from the left until the text fits maxW. */
    private static String fitTail(Paint p, String s, float maxW) {
        String out = s;
        while (out.length() > 1 && p.measureText(out) > maxW) {
            out = out.substring(1);
        }
        return out;
    }

    @Override
    protected void onDraw(Canvas c) {
        int W = getWidth();
        int H = getHeight();
        c.drawBitmap(Ui.background(W, H), 0, 0, null);

        Paint th = Ui.text(14, Ui.FG, Ui.NDOT);
        th.setTextAlign(Paint.Align.CENTER);
        c.drawText("CALCULATOR", W / 2f, 20, th);
        Ui.dottedLine(c, 6, 26, W - 6, 26, Ui.DIM);

        // ---- inverted white display card, like the classic Nokia calculator
        int cardTop = 32;
        int cardBottom = H - 78;
        int cardLeft = 8;
        int cardRight = W - 8;
        c.drawRoundRect(new android.graphics.RectF(cardLeft, cardTop, cardRight, cardBottom),
                10, 10, Ui.fill(0xFFFFFFFF));

        // Build the two history lines and the main display line.
        String topLine = "";
        String midLine = "";
        String sign = "";
        String main;
        if (err) {
            main = "ERR";
        } else if (justEvaluated && doneOp != 0) {
            topLine = doneA;
            midLine = opSymbol(doneOp) + " " + doneB;
            sign = "=";
            main = entry.isEmpty() ? "0" : entry;
        } else if (op != 0) {
            topLine = fmt(acc);
            midLine = opSymbol(op);
            main = entry.isEmpty() ? "0" : entry;
        } else {
            main = entry.isEmpty() ? "0" : entry;
        }

        int divY = cardBottom - 52;
        int pad = 16;
        float textRight = cardRight - pad;

        Paint hist = Ui.text(18, 0xFF000000, Ui.NDOT);
        hist.setTextAlign(Paint.Align.RIGHT);
        if (!midLine.isEmpty()) {
            c.drawText(fitTail(hist, midLine, textRight - cardLeft - pad),
                    textRight, divY - 10, hist);
        }
        if (!topLine.isEmpty()) {
            c.drawText(fitTail(hist, topLine, textRight - cardLeft - pad),
                    textRight, divY - 32, hist);
        }

        Paint divider = Ui.fill(0xFF2A2A2A);
        divider.setStrokeWidth(1.2f);
        c.drawLine(cardLeft + 8, divY, cardRight - 8, divY, divider);

        int ink = err ? Ui.RED : 0xFF000000;
        if (!sign.isEmpty()) {
            Paint sp = Ui.text(30, ink, Ui.NDOT);
            sp.setTextAlign(Paint.Align.LEFT);
            c.drawText(sign, cardLeft + pad, cardBottom - 14, sp);
        }

        Paint mp = Ui.text(38, ink, Ui.NDOT);
        mp.setTextAlign(Paint.Align.RIGHT);
        float avail = textRight - (cardLeft + pad + (sign.isEmpty() ? 0 : 26));
        while (mp.getTextSize() > 18 && mp.measureText(main) > avail) {
            mp.setTextSize(mp.getTextSize() - 2);
        }
        String m = fitTail(mp, main, avail);
        c.drawText(m, textRight, cardBottom - 14, mp);

        // key legend between the card and the softkey bar
        Paint hp = Ui.text(13, 0xFFE0E0E0, null);
        hp.setTextAlign(Paint.Align.CENTER);
        c.drawText("\u2191 +   \u2193 \u2212   \u2190 \u00F7   \u2192 \u00D7",
                W / 2f, cardBottom + 20, hp);
        c.drawText("* back   # .   OK = hold clear",
                W / 2f, cardBottom + 40, hp);

        // softkey bar
        Ui.dottedLine(c, 6, H - 26, W - 6, H - 26, Ui.DIM);
        Ui.drawHamburger(c, 7, H - 20, Ui.fill(Ui.FG));
        Paint sk = Ui.text(12, Ui.FG, Ui.NDOT);
        sk.setTextAlign(Paint.Align.CENTER);
        c.drawText("EQUALS", W / 2f, H - 9, sk);
        Ui.drawChevronLeft(c, W - 10, H - 13, Ui.fill(Ui.FG));
        menu.draw(c, W, H);
    }
}
