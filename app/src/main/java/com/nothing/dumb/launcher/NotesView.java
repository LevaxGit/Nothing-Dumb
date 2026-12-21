package com.nothing.dumb.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.View;
import android.widget.Toast;

import java.net.URLDecoder;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;

/**
 * Built-in memo pad with multi-tap keypad typing (feature-phone style):
 *   digits 2-9 cycle letters (2 = a b c 2 ...) with a 1000 ms commit window
 *   0 = space then digit 0 · 1 = punctuation · # = switch language (EN/RU) · * = abc/ABC
 *   ☰ = backspace in the editor, Options menu in the list
 *   ← → move the cursor · center = newline (hold) / save (tap) · back = save
 *
 * Notes persist in their own prefs file, so "Reset settings" keeps them.
 */
public class NotesView extends View implements LocalApps.Local {

    private static final int ROW_H = 30, HEADER_H = 34, BAR_H = 26;
    private static final long COMMIT_MS = 1000;

    /** Multi-tap character sets (English), indexed by digit 0..9. */
    private static final String[] SETS_EN = {
            " 0", ".,!?", "abc", "def", "ghi", "jkl", "mno", "pqrs",
            "tuv", "wxyz"
    };

    /** Multi-tap character sets (Russian ЙЦУКЕН multi-tap). */
    private static final String[] SETS_RU = {
            " 0", ".,!?", "абвг", "дежз", "ийкл", "мноп", "рсту",
            "фхцч", "шщъы", "ьэюя"
    };

    private Runnable onClose;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final LocalMenu menu = new LocalMenu();

    /** Typing language: 0 = English, 1 = Russian. */
    private int lang = 0;

    private String[] sets() {
        return (lang == 1) ? SETS_RU : SETS_EN;
    }

    private List<String> notes = new ArrayList<>();
    private int sel = 0, scroll = 0;

    private boolean editing = false;
    private int editIdx = -1;          // -1 = creating a new note
    private final StringBuilder buf = new StringBuilder();
    private int cursor = 0;
    private boolean upper = false;

    // multi-tap state
    private int pendingPos = -1;       // buffer index of the cycling char
    private String pendingSet = null;
    private int cycleIdx = 0;
    private long lastKeyTime = 0;
    private int lastDigit = -1;
    private boolean newlineDone = false;
    private boolean deleteDone = false;   // list hold-center delete latch

    private final Runnable commitCycle = new Runnable() {
        @Override
        public void run() {
            pendingSet = null;
            pendingPos = -1;
            invalidate();
        }
    };

    public NotesView(Context c) {
        this(c, null);
    }

    public NotesView(Context c, AttributeSet a) {
        super(c, a);
        menu.attach(this);
        menu.setCallback(new LocalMenu.Callback() {
            @Override
            public void onSelect(int index, String item) {
                if (item.equals("New note")) {
                    startEdit(-1);
                } else if (item.equals("Delete note")) {
                    deleteNote();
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

    // ---------------------------------------------------------------- storage

    private static List<String> load(Context c) {
        List<String> out = new ArrayList<>();
        String raw = c.getSharedPreferences("nothing_notes", Context.MODE_PRIVATE)
                .getString("notes", "");
        if (!raw.isEmpty()) {
            for (String enc : raw.split("\n")) {
                try {
                    out.add(URLDecoder.decode(enc, "UTF-8"));
                } catch (Exception ignored) {
                }
            }
        }
        return out;
    }

    private void save() {
        StringBuilder sb = new StringBuilder();
        for (String n : notes) {
            if (sb.length() > 0) sb.append('\n');
            try {
                sb.append(URLEncoder.encode(n, "UTF-8"));
            } catch (Exception ignored) {
            }
        }
        getContext().getSharedPreferences("nothing_notes", Context.MODE_PRIVATE)
                .edit().putString("notes", sb.toString()).apply();
    }

    // ---------------------------------------------------------------- modes

    @Override
    public void open() {
        notes = load(getContext());
        if (sel >= notes.size()) sel = Math.max(0, notes.size() - 1);
        editing = false;
        scroll = 0;
        lang = SettingsStore.typingLanguage(getContext());
        setVisibility(VISIBLE);
        invalidate();
    }

    @Override
    public void close() {
        handler.removeCallbacks(commitCycle);
        setVisibility(GONE);
    }

    private void startEdit(int idx) {
        editing = true;
        editIdx = idx;
        buf.setLength(0);
        if (idx >= 0 && idx < notes.size()) buf.append(notes.get(idx));
        cursor = buf.length();
        upper = false;
        pendingSet = null;
        pendingPos = -1;
        invalidate();
    }

    private void finishEdit(boolean discard) {
        editing = false;
        if (!discard && buf.toString().trim().length() > 0) {
            if (editIdx >= 0 && editIdx < notes.size()) {
                notes.set(editIdx, buf.toString());
            } else {
                notes.add(buf.toString());
                sel = notes.size() - 1;
            }
            save();
        }
        handler.removeCallbacks(commitCycle);
        invalidate();
    }

    private void deleteNote() {
        if (sel < notes.size()) {
            notes.remove(sel);
            save();
            if (sel >= notes.size()) sel = Math.max(0, notes.size() - 1);
        }
        invalidate();
    }

    // ---------------------------------------------------------------- typing

    private void type(int d) {
        String set = sets()[d];
        if (set.isEmpty()) return;
        long now = SystemClock.uptimeMillis();
        if (d == lastDigit && pendingSet == set && pendingPos >= 0
                && now - lastKeyTime < COMMIT_MS) {
            cycleIdx = (cycleIdx + 1) % set.length();
        } else {
            commitPending();
            cycleIdx = 0;
            buf.insert(cursor, ' ');   // placeholder, replaced below
            pendingPos = cursor;
            cursor++;
            pendingSet = set;
        }
        char ch = set.charAt(cycleIdx);
        if (upper) ch = Character.toUpperCase(ch);
        buf.setCharAt(pendingPos, ch);
        lastDigit = d;
        lastKeyTime = now;
        handler.removeCallbacks(commitCycle);
        handler.postDelayed(commitCycle, COMMIT_MS);
        invalidate();
    }

    /** Seals the currently cycling char so the next key inserts fresh. */
    private void commitPending() {
        pendingSet = null;
        pendingPos = -1;
    }

    private void backspace() {
        if (pendingPos >= 0) {
            // remove the still-cycling char entirely
            buf.deleteCharAt(pendingPos);
            cursor = pendingPos;
            commitPending();
        } else if (cursor > 0) {
            buf.deleteCharAt(cursor - 1);
            cursor--;
        }
        invalidate();
    }

    private void cycleLanguage() {
        commitPending();
        lang = (lang == 0) ? 1 : 0;
        SettingsStore.setTypingLanguage(getContext(), lang);
        Toast.makeText(getContext(),
                (lang == 1) ? "РУССКИЙ" : "ENGLISH", Toast.LENGTH_SHORT).show();
        invalidate();
    }

    private void moveCursor(int delta) {
        commitPending();
        int nc = Math.max(0, Math.min(buf.length(), cursor + delta));
        if (nc != cursor) {
            cursor = nc;
            invalidate();
        }
    }

    private void insert(char ch) {
        commitPending();
        buf.insert(cursor, ch);
        cursor++;
        invalidate();
    }

    // ---------------------------------------------------------------- keys

    @Override
    public boolean onKey(int keyCode, KeyEvent event) {
        // options menu takes over every key while open (list mode only)
        if (menu.isOpen()) return menu.onKey(keyCode);
        switch (keyCode) {
            case KeyEvent.KEYCODE_BACK:
                if (event.getRepeatCount() == 0) {
                    if (editing) finishEdit(false);
                    else if (onClose != null) onClose.run();
                }
                return true;
            case KeyEvent.KEYCODE_MENU:
                if (editing) {
                    if (event.getRepeatCount() <= 1) backspace();
                    return true;
                }
                if (event.getRepeatCount() == 0) {
                    menu.open(java.util.Arrays.asList(
                            "New note", "Delete note", "Exit"));
                    invalidate();
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (editing) {
                    // hold center = newline; tap = save (on key-up)
                    if (event.getRepeatCount() == 1 && !newlineDone) {
                        insert('\n');
                        newlineDone = true;
                    } else if (event.getRepeatCount() == 0) {
                        newlineDone = false;
                    }
                } else if (event.getRepeatCount() == 0) {
                    deleteDone = false;    // tap: editor opens on key-up
                } else if (!deleteDone) {
                    deleteNote();          // hold in list = delete selected note
                    deleteDone = true;
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                if (editing) {
                    if (event.getRepeatCount() == 0) moveCursor(-cursor);
                } else if (sel > 0) {
                    sel--;
                    if (sel < scroll) scroll = sel;
                    invalidate();
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (editing) {
                    if (event.getRepeatCount() == 0) moveCursor(buf.length() - cursor);
                } else if (sel < notes.size() - 1) {
                    sel++;
                    if (sel >= scroll + visibleRows()) scroll = sel - visibleRows() + 1;
                    invalidate();
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (editing && event.getRepeatCount() <= 2) moveCursor(-1);
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (editing && event.getRepeatCount() <= 2) moveCursor(1);
                return true;
            case KeyEvent.KEYCODE_STAR:
                if (editing) {
                    upper = !upper;
                    invalidate();
                }
                return true;
            case KeyEvent.KEYCODE_POUND:
                if (editing && event.getRepeatCount() == 0) cycleLanguage();
                return true;
        }
        if (editing && keyCode >= KeyEvent.KEYCODE_0 && keyCode <= KeyEvent.KEYCODE_9
                && event.getRepeatCount() == 0) {
            type(keyCode - KeyEvent.KEYCODE_0);
            return true;
        }
        return false;
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (menu.isOpen()) return menu.onKeyUp(keyCode);
        if (keyCode != KeyEvent.KEYCODE_DPAD_CENTER
                && keyCode != KeyEvent.KEYCODE_ENTER) {
            return false;
        }
        if (editing) {
            if (!newlineDone) finishEdit(false);   // tap = save
        } else {
            // a hold already deleted the note; don't also open the editor
            if (!deleteDone) {
                if (notes.isEmpty()) startEdit(-1);    // nothing yet -> write one
                else startEdit(sel);
            }
        }
        deleteDone = false;
        return true;
    }

    private int visibleRows() {
        return Math.max(1, (getHeight() - BAR_H - HEADER_H) / ROW_H);
    }

    // ---------------------------------------------------------------- drawing

    @Override
    protected void onDraw(Canvas c) {
        int W = getWidth();
        int H = getHeight();
        c.drawBitmap(Ui.background(W, H), 0, 0, null);
        if (editing) drawEditor(c, W, H);
        else drawList(c, W, H);
        menu.draw(c, W, H);
    }

    private void drawList(Canvas c, int W, int H) {
        Paint th = Ui.text(14, Ui.FG, Ui.NDOT);
        th.setTextAlign(Paint.Align.CENTER);
        c.drawText("NOTES", W / 2f, 20, th);
        Ui.dottedLine(c, 6, 26, W - 6, 26, Ui.DIM);

        if (notes.isEmpty()) {
            Paint np = Ui.text(12, Ui.DIM, Ui.NDOT);
            np.setTextAlign(Paint.Align.CENTER);
            c.drawText("NO NOTES", W / 2f, 90, np);
            Paint np2 = Ui.text(10, Ui.DIM, null);
            np2.setTextAlign(Paint.Align.CENTER);
            c.drawText("\u2630 = options", W / 2f, 110, np2);
        }

        for (int i = scroll; i < notes.size() && i < scroll + visibleRows(); i++) {
            float y = HEADER_H + (i - scroll) * ROW_H;
            boolean focused = (i == sel);
            if (focused) {
                c.drawRect(0, y, W, y + ROW_H, Ui.fill(Ui.FG));
            } else {
                Ui.dottedLine(c, 6, y, W - 6, y, 0xFF333333);
            }
            String line = notes.get(i).replace('\n', ' ').trim();
            Paint lp = Ui.text(12, focused ? Ui.BG : Ui.FG, null);
            lp.setTextAlign(Paint.Align.LEFT);
            String t = line;
            while (t.length() > 1 && lp.measureText(t + "\u2026") > W - 30) {
                t = t.substring(0, t.length() - 1);
            }
            if (!t.equals(line)) t += "\u2026";
            c.drawText(t, 10, y + 19, lp);
        }

        // softkey bar
        Ui.dottedLine(c, 6, H - BAR_H, W - 6, H - BAR_H, Ui.DIM);
        Ui.drawHamburger(c, 7, H - BAR_H + 6, Ui.fill(Ui.FG));
        Paint sk = Ui.text(10, Ui.FG, Ui.NDOT);
        sk.setTextAlign(Paint.Align.CENTER);
        c.drawText(notes.isEmpty() ? "NEW" : "OPEN", W / 2f, H - 9, sk);
        Ui.drawChevronLeft(c, W - 10, H - BAR_H / 2f, Ui.fill(Ui.FG));
    }

    /** Greedy word-wrap of the buffer; returns lines + their start indexes. */
    private void wrap(Paint p, float maxW, List<String> lines, List<Integer> starts) {
        lines.clear();
        starts.clear();
        int i = 0;
        int n = buf.length();
        while (i <= n) {
            int lineStart = i;
            StringBuilder line = new StringBuilder();
            float x = 0;
            while (i < n && buf.charAt(i) != '\n') {
                int wordEnd = i;
                while (wordEnd < n && buf.charAt(wordEnd) != ' '
                        && buf.charAt(wordEnd) != '\n') {
                    wordEnd++;
                }
                if (wordEnd == i) wordEnd = i + 1; // single space/char
                String word = buf.substring(i, Math.min(wordEnd, n));
                float w = p.measureText(word);
                if (x > 0 && x + w > maxW && line.length() > 0) {
                    break; // wrap before this word
                }
                line.append(word);
                x += w;
                i = Math.min(wordEnd, n);
                if (i < n && buf.charAt(i) == ' ') {
                    line.append(' ');
                    x += p.measureText(" ");
                    i++;
                }
            }
            lines.add(line.toString());
            starts.add(lineStart);
            if (i < n && buf.charAt(i) == '\n') i++;
            if (i >= n) break;
        }
        if (lines.isEmpty()) {
            lines.add("");
            starts.add(0);
        }
    }

    private void drawEditor(Canvas c, int W, int H) {
        Paint th = Ui.text(14, Ui.FG, Ui.NDOT);
        th.setTextAlign(Paint.Align.LEFT);
        c.drawText("EDIT", 10, 20, th);
        Paint cs = Ui.text(11, Ui.DIM, null);
        cs.setTextAlign(Paint.Align.RIGHT);
        String caseTag;
        if (lang == 1) {
            caseTag = upper ? "РУС" : "рус";
        } else {
            caseTag = upper ? "ABC" : "abc";
        }
        c.drawText(caseTag, W - 10, 20, cs);
        Ui.dottedLine(c, 6, 26, W - 6, 26, Ui.DIM);

        Paint tp = Ui.text(13, Ui.FG, null);
        float maxW = W - 24;
        List<String> lines = new ArrayList<>();
        List<Integer> starts = new ArrayList<>();
        wrap(tp, maxW, lines, starts);

        // find the wrapped line containing the cursor
        int cursorLine = lines.size() - 1;
        for (int i = 0; i < lines.size(); i++) {
            int s = starts.get(i);
            int e = s + lines.get(i).length();
            if (cursor >= s && cursor <= e) {
                cursorLine = i;
                break;
            }
        }
        int first = Math.max(0, Math.min(cursorLine - 6, lines.size() - 9));

        float y = 50;
        for (int i = first; i < lines.size() && y < H - BAR_H - 8; i++, y += 22) {
            float x = 12;
            String line = lines.get(i);
            int s = starts.get(i);
            for (int j = 0; j <= line.length(); j++) {
                int idx = s + j;
                if (idx == cursor && (pendingPos < 0 || cursor != pendingPos + 1)) {
                    // solid cursor block
                    c.drawRect(x, y - 13, x + 3, y + 3, Ui.fill(Ui.RED));
                }
                if (j < line.length()) {
                    if (idx == pendingPos) {
                        // the char still cycling: underline it
                        float cw = tp.measureText(String.valueOf(line.charAt(j)));
                        c.drawRect(x, y + 3, x + cw, y + 5, Ui.fill(Ui.RED));
                    }
                    c.drawText(String.valueOf(line.charAt(j)), x, y, tp);
                    x += tp.measureText(String.valueOf(line.charAt(j)));
                }
            }
        }

        // softkey bar
        Ui.dottedLine(c, 6, H - BAR_H, W - 6, H - BAR_H, Ui.DIM);
        Ui.drawHamburger(c, 7, H - BAR_H + 6, Ui.fill(Ui.FG));
        Paint sk = Ui.text(10, Ui.FG, Ui.NDOT);
        sk.setTextAlign(Paint.Align.CENTER);
        c.drawText("SAVE", W / 2f, H - 9, sk);
        Ui.drawChevronLeft(c, W - 10, H - BAR_H / 2f, Ui.fill(Ui.FG));
    }
}
