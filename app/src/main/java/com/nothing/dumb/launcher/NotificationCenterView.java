package com.nothing.dumb.launcher;

import android.bluetooth.BluetoothAdapter;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RectF;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.net.wifi.WifiManager;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Screen 8: notification center (shade), like the reference mockup.
 * Top: 5 quick tiles (Wi-Fi, BT, Sound, Torch, Settings gear).
 * Then: "Clear All" + count. Then: notification cards with dashed
 * separators, focused card = gray highlight.
 *
 * Tile language: ON = filled white tile w/ black glyph, OFF = dotted
 * outline tile w/ white glyph, focus = solid red border.
 */
public class NotificationCenterView extends View {

    public interface Callbacks {
        void onDismiss();

        void onLaunchApp(String pkg);

        void onOpenSettings();
    }

    private static final int TILE_W = 40, TILE_H = 40, TILE_GAP = 5;
    private static final int TILE_Y = 34;
    private static final int CLEAR_Y = 92;
    private static final int LIST_TOP = 116;
    private static final int CARD_H = 52;
    private static final int BAR_H = 26;
    private static final int CARD_FOCUS_BG = 0xFF2E2E2E;

    private final AudioManager audio;
    private final WifiManager wifi;
    private final BluetoothAdapter bt;
    private final CameraManager camera;
    private final String flashId;

    private Callbacks callbacks;
    private List<NotifStore.Item> items = Collections.emptyList();
    private int section = 0; // 0 = tiles, 1 = clear-all, 2 = cards
    private int tileSel = 0;
    private int cardSel = 0, cardScroll = 0;
    private boolean wifiOn, btOn, torchOn;
    private int ringer = AudioManager.RINGER_MODE_NORMAL;

    // touch state
    private float downX, downY;
    private int touchStartScroll = 0;
    private boolean dragged = false;

    private final SimpleDateFormat cardTime = new SimpleDateFormat("HH:mm", Locale.US);

    public NotificationCenterView(Context c) {
        this(c, null);
    }

    public NotificationCenterView(Context c, AttributeSet a) {
        super(c, a);
        audio = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        wifi = (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        bt = BluetoothAdapter.getDefaultAdapter();
        camera = (CameraManager) c.getSystemService(Context.CAMERA_SERVICE);
        String id = null;
        if (camera != null) {
            try {
                for (String cid : camera.getCameraIdList()) {
                    Boolean flash = camera.getCameraCharacteristics(cid)
                            .get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                    if (flash != null && flash) {
                        id = cid;
                        break;
                    }
                }
            } catch (CameraAccessException ignored) {
            }
        }
        flashId = id;
    }

    public void setCallbacks(Callbacks cb) {
        callbacks = cb;
    }

    public void open() {
        refreshStates();
        section = 0;
        tileSel = 0;
        cardSel = 0;
        cardScroll = 0;
        items = NotifStore.all();
        setVisibility(VISIBLE);
        invalidate();
    }

    public void close() {
        setVisibility(GONE);
    }

    /** Re-read the store (called when notifications change while open). */
    public void refresh() {
        if (!isShown()) return;
        items = NotifStore.all();
        if (cardSel >= items.size()) cardSel = Math.max(0, items.size() - 1);
        adjustScroll();
        invalidate();
    }

    private void refreshStates() {
        if (wifi != null) {
            int s = wifi.getWifiState();
            wifiOn = (s == WifiManager.WIFI_STATE_ENABLED || s == WifiManager.WIFI_STATE_ENABLING);
        }
        if (bt != null) {
            int s = bt.getState();
            btOn = (s == BluetoothAdapter.STATE_ON || s == BluetoothAdapter.STATE_TURNING_ON);
        }
        ringer = audio.getRingerMode();
    }

    private void toast(String s) {
        Toast.makeText(getContext(), s, Toast.LENGTH_SHORT).show();
    }

    private void act(int tile) {
        switch (tile) {
            case 0:
                if (wifi != null) {
                    wifi.setWifiEnabled(!wifiOn);
                    wifiOn = !wifiOn;
                } else {
                    toast("No wifi");
                }
                break;
            case 1:
                if (bt != null) {
                    if (btOn) bt.disable();
                    else bt.enable();
                    btOn = !btOn;
                } else {
                    toast("No bluetooth");
                }
                break;
            case 2:
                int next = (ringer == AudioManager.RINGER_MODE_NORMAL)
                        ? AudioManager.RINGER_MODE_VIBRATE
                        : AudioManager.RINGER_MODE_NORMAL;
                try {
                    audio.setRingerMode(next);
                    ringer = next;
                } catch (SecurityException e) {
                    toast("Sound blocked");
                }
                break;
            case 3:
                try {
                    camera.setTorchMode(flashId, !torchOn);
                    torchOn = !torchOn;
                } catch (Exception e) {
                    toast("No flash");
                }
                break;
            case 4:
                if (callbacks != null) callbacks.onOpenSettings();
                break;
        }
        invalidate();
    }

    private boolean isOnTile(int tile) {
        switch (tile) {
            case 0: return wifiOn;
            case 1: return btOn;
            case 2: return ringer == AudioManager.RINGER_MODE_NORMAL;
            case 3: return torchOn;
        }
        return false;
    }

    private void adjustScroll() {
        int vis = visibleCards();
        if (cardSel < cardScroll) cardScroll = cardSel;
        if (cardSel >= cardScroll + vis) cardScroll = cardSel - vis + 1;
        if (cardScroll < 0) cardScroll = 0;
    }

    private int visibleCards() {
        return Math.max(1, (getHeight() - BAR_H - LIST_TOP) / CARD_H);
    }

    /** Returns true if the key was consumed. */
    public boolean onKey(int keyCode) {        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (section == 0 && tileSel > 0) {
                    tileSel--;
                    invalidate();
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (section == 0 && tileSel < 4) {
                    tileSel++;
                    invalidate();
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                if (section == 1) {
                    section = 0;
                } else if (section == 2) {
                    if (cardSel > 0) {
                        cardSel--;
                        adjustScroll();
                    } else {
                        section = 1;
                    }
                }
                invalidate();
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (section == 0) {
                    section = 1;
                } else if (section == 1) {
                    if (!items.isEmpty()) section = 2;
                } else if (cardSel < items.size() - 1) {
                    cardSel++;
                    adjustScroll();
                }
                invalidate();
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (section == 0) {
                    act(tileSel);
                } else if (section == 1) {
                    NotifStore.clearAll();
                    refresh();
                } else if (cardSel < items.size() && callbacks != null) {
                    callbacks.onLaunchApp(items.get(cardSel).pkg);
                }
                return true;
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_MENU:
                if (callbacks != null) callbacks.onDismiss();
                return true;
        }
        return false;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int W = getWidth();
        int H = getHeight();
        int vis = visibleCards();
        int maxScroll = Math.max(0, items.size() - vis);
        int sx = (W - (5 * TILE_W + 4 * TILE_GAP)) / 2;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downY = e.getY();
                touchStartScroll = cardScroll;
                dragged = false;
                return true;
            case MotionEvent.ACTION_MOVE: {
                float dx = e.getX() - downX;
                float dy = e.getY() - downY;
                if (Math.abs(dx) > 14 || Math.abs(dy) > 14) dragged = true;
                if (downY >= LIST_TOP && downY < H - BAR_H
                        && Math.abs(dy) > Math.abs(dx) && !items.isEmpty()) {
                    int delta = (int) ((downY - e.getY()) / CARD_H);
                    int ns = Math.max(0, Math.min(maxScroll,
                            touchStartScroll + delta));
                    if (ns != cardScroll) {
                        cardScroll = ns;
                        section = 2;
                        if (cardSel < cardScroll) cardSel = cardScroll;
                        else if (cardSel >= cardScroll + vis) {
                            cardSel = Math.min(items.size() - 1,
                                    cardScroll + vis - 1);
                        }
                        invalidate();
                    }
                }
                return true;
            }
            case MotionEvent.ACTION_UP: {
                if (dragged) return true;
                float x = e.getX();
                float y = e.getY();
                if (y >= H - BAR_H) {
                    if (x > W - 44 && callbacks != null) callbacks.onDismiss();
                    return true;
                }
                if (y >= TILE_Y && y <= TILE_Y + TILE_H) {
                    for (int i = 0; i < 5; i++) {
                        int x0 = sx + i * (TILE_W + TILE_GAP);
                        if (x >= x0 && x <= x0 + TILE_W) {
                            section = 0;
                            tileSel = i;
                            act(i);
                            return true;
                        }
                    }
                    return true;
                }
                if (y >= TILE_Y + TILE_H && y < LIST_TOP) {
                    section = 1;
                    NotifStore.clearAll();
                    refresh();
                    invalidate();
                    return true;
                }
                if (y >= LIST_TOP && y < H - BAR_H && !items.isEmpty()) {
                    int row = (int) ((y - LIST_TOP) / CARD_H);
                    int idx = cardScroll + row;
                    if (idx >= 0 && idx < items.size()) {
                        section = 2;
                        cardSel = idx;
                        invalidate();
                        if (callbacks != null) {
                            callbacks.onLaunchApp(items.get(idx).pkg);
                        }
                    }
                }
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                return true;
        }
        return super.onTouchEvent(e);
    }

    private String ellipsize(Paint p, String s, float maxWidth) {
        if (p.measureText(s) <= maxWidth) return s;
        while (s.length() > 1 && p.measureText(s + "…") > maxWidth) {
            s = s.substring(0, s.length() - 1);
        }
        return s + "…";
    }

    private static void drawGlyph(Canvas c, String key, float cx, float cy,
            int color) {
        Bitmap b = GlyphIcons.get(key);
        if (b == null) return;
        float size = 30f;
        RectF dst = new RectF(cx - size / 2f, cy - size / 2f,
                cx + size / 2f, cy + size / 2f);
        Paint p = Ui.fill(color);
        p.setColorFilter(new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN));
        c.drawBitmap(b, null, dst, p);
    }

    private void drawGear(Canvas c, float cx, float cy, Paint p) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2.5f);
        c.drawCircle(cx, cy, 6, p);
        for (int a = 0; a < 8; a++) {
            double ang = Math.toRadians(a * 45);
            c.drawLine(cx + (float) (Math.cos(ang) * 6), cy + (float) (Math.sin(ang) * 6),
                    cx + (float) (Math.cos(ang) * 9.5), cy + (float) (Math.sin(ang) * 9.5), p);
        }
        p.setStyle(Paint.Style.FILL);
    }

    private void drawWifiGlyph(Canvas c, float cx, float cy, Paint p) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2.2f);
        p.setStrokeCap(Paint.Cap.ROUND);
        float baseY = cy + 7f;
        c.drawArc(new RectF(cx - 6, baseY - 6, cx + 6, baseY + 6),
                225, 90, false, p);
        c.drawArc(new RectF(cx - 11, baseY - 11, cx + 11, baseY + 11),
                225, 90, false, p);
        p.setStyle(Paint.Style.FILL);
        c.drawCircle(cx, baseY + 1.5f, 1.8f, p);
    }

    private void drawBluetoothGlyph(Canvas c, float cx, float cy, Paint p) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2.2f);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        Path rune = new Path();
        rune.moveTo(cx - 4.5f, cy - 4.5f);
        rune.lineTo(cx + 4.5f, cy + 4.5f);
        rune.lineTo(cx, cy + 9f);
        rune.lineTo(cx, cy - 9f);
        rune.lineTo(cx + 4.5f, cy - 4.5f);
        rune.lineTo(cx - 4.5f, cy + 4.5f);
        c.drawPath(rune, p);
    }

    private void drawSoundGlyph(Canvas c, float cx, float cy, Paint p) {
        // speaker body
        p.setStyle(Paint.Style.FILL);
        c.drawRect(cx - 9.5f, cy - 3.5f, cx - 4.5f, cy + 3.5f, p);
        Path cone = new Path();
        cone.moveTo(cx - 5.5f, cy - 3.5f);
        cone.lineTo(cx + 1f, cy - 8.5f);
        cone.lineTo(cx + 1f, cy + 8.5f);
        cone.lineTo(cx - 5.5f, cy + 3.5f);
        cone.close();
        c.drawPath(cone, p);
        // sound waves
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2.2f);
        p.setStrokeCap(Paint.Cap.ROUND);
        c.drawArc(new RectF(cx + 1f - 5.5f, cy - 5.5f, cx + 1f + 5.5f, cy + 5.5f),
                -45, 90, false, p);
        c.drawArc(new RectF(cx + 1f - 10f, cy - 10f, cx + 1f + 10f, cy + 10f),
                -45, 90, false, p);
    }

    private void drawTorchGlyph(Canvas c, float cx, float cy, Paint p) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2.2f);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        // beam rays
        c.drawLine(cx, cy - 15f, cx, cy - 12f, p);
        c.drawLine(cx - 5.5f, cy - 14f, cx - 4f, cy - 11.5f, p);
        c.drawLine(cx + 5.5f, cy - 14f, cx + 4f, cy - 11.5f, p);
        // head
        Path head = new Path();
        head.moveTo(cx - 6f, cy - 9f);
        head.lineTo(cx + 6f, cy - 9f);
        head.lineTo(cx + 4f, cy - 3f);
        head.lineTo(cx - 4f, cy - 3f);
        head.close();
        c.drawPath(head, p);
        // handle
        c.drawRoundRect(new RectF(cx - 2.8f, cy - 3f,
                cx + 2.8f, cy + 11f), 1.2f, 1.2f, p);
        c.drawLine(cx, cy + 2f, cx, cy + 6f, p);
    }

    @Override
    protected void onDraw(Canvas c) {
        int W = getWidth();
        int H = getHeight();
        c.drawBitmap(Ui.background(W, H), 0, 0, null);
        c.drawColor(0xD9000000); // dim the wallpaper

        // ---- quick tiles row
        int sx = (W - (5 * TILE_W + 4 * TILE_GAP)) / 2;
        for (int i = 0; i < 5; i++) {
            int x0 = sx + i * (TILE_W + TILE_GAP);
            int y0 = TILE_Y;
            boolean focusedTile = (section == 0 && tileSel == i);
            boolean on = (i < 4) && isOnTile(i);

            if (on) {
                c.drawRect(x0, y0, x0 + TILE_W, y0 + TILE_H, Ui.fill(Ui.FG));
            } else {
                Ui.dottedRect(c, new RectF(x0, y0, x0 + TILE_W, y0 + TILE_H), Ui.FG);
            }
            if (focusedTile) {
                Paint rp = Ui.fill(Ui.RED);
                rp.setStyle(Paint.Style.STROKE);
                rp.setStrokeWidth(2f);
                c.drawRect(x0 - 2, y0 - 2, x0 + TILE_W + 2, y0 + TILE_H + 2, rp);
                rp.setStyle(Paint.Style.FILL);
            }

            int glyphColor = on ? Ui.BG : Ui.FG;
            Paint gp = Ui.fill(glyphColor);
            float gcx = x0 + TILE_W / 2f;
            float gcy = y0 + TILE_H / 2f;
            String key = (i == 0) ? "wifi" : (i == 1) ? "bluetooth"
                    : (i == 2) ? "sound" : (i == 3) ? "torch" : "settings";
            if (GlyphIcons.get(key) != null) {
                drawGlyph(c, key, gcx, gcy, glyphColor);
            } else {
                switch (i) {
                    case 0:
                        drawWifiGlyph(c, gcx, gcy, gp);
                        break;
                    case 1:
                        drawBluetoothGlyph(c, gcx, gcy, gp);
                        break;
                    case 2:
                        drawSoundGlyph(c, gcx, gcy, gp);
                        break;
                    case 3:
                        drawTorchGlyph(c, gcx, gcy, gp);
                        break;
                    default:
                        drawGear(c, gcx, gcy, gp);
                        break;
                }
            }
        }

        // ---- clear-all row
        Paint ca = Ui.text(12, items.isEmpty() ? Ui.DIM : Ui.FG, Ui.NDOT);
        ca.setTextAlign(Paint.Align.LEFT);
        c.drawText("CLEAR ALL", 10, CLEAR_Y, ca);
        Paint cnt = Ui.text(11, Ui.DIM, null);
        cnt.setTextAlign(Paint.Align.RIGHT);
        c.drawText(String.valueOf(items.size()), W - 10, CLEAR_Y, cnt);
        if (section == 1) {
            c.drawRect(6, CLEAR_Y + 4, W - 6, CLEAR_Y + 6, Ui.fill(Ui.FG));
            c.drawCircle(4, CLEAR_Y - 4, 2.5f, Ui.fill(Ui.RED));
        }

        // ---- notification cards
        if (items.isEmpty()) {
            Paint none = Ui.text(12, Ui.DIM, Ui.NDOT);
            none.setTextAlign(Paint.Align.CENTER);
            c.drawText("NO NOTIFICATIONS", W / 2f, LIST_TOP + 34, none);
        } else {
            int vis = visibleCards();
            for (int i = cardScroll; i < items.size() && i < cardScroll + vis; i++) {
                NotifStore.Item it = items.get(i);
                float y = LIST_TOP + (i - cardScroll) * CARD_H;
                boolean focusedCard = (section == 2 && i == cardSel);

                if (focusedCard) {
                    c.drawRect(6, y, W - 6, y + CARD_H - 4, Ui.fill(CARD_FOCUS_BG));
                }
                Paint tp = Ui.text(11, Ui.FG, null);
                tp.setTextAlign(Paint.Align.LEFT);
                c.drawText(ellipsize(tp, it.title, W - 40), 14, y + 15, tp);

                Paint mp = Ui.text(9, Ui.DIM, null);
                mp.setTextAlign(Paint.Align.LEFT);
                c.drawText(it.label + "  ·  " + cardTime.format(new Date(it.when)),
                        14, y + 28, mp);

                if (!it.text.isEmpty()) {
                    Paint bp = Ui.text(10, Ui.DIM, null);
                    bp.setTextAlign(Paint.Align.LEFT);
                    c.drawText(ellipsize(bp, it.text, W - 28), 14, y + 42, bp);
                }
                Ui.dottedLine(c, 6, y + CARD_H - 2, W - 6, y + CARD_H - 2, 0xFF555555);
            }
        }

        // ---- softkey bar
        Ui.dottedLine(c, 6, H - BAR_H, W - 6, H - BAR_H, Ui.DIM);
        Paint sk = Ui.text(10, Ui.FG, Ui.NDOT);
        sk.setTextAlign(Paint.Align.CENTER);
        c.drawText("SELECT", W / 2f, H - 9, sk);
        Ui.drawChevronLeft(c, W - 10, H - BAR_H / 2f, Ui.fill(Ui.FG));
    }
}
