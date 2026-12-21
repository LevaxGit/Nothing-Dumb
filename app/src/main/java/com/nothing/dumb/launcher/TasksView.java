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
 * Built-in simple task list with done/undone checkboxes and Notes-style
 * multi-tap typing:
 *   list: up/down = select, center tap = toggle done (hold = delete)
 *         menu = Options (New task / Edit task / Delete task / Clear done / Exit)
 *         back = exit
 *   editor: digits 2-9 cycle letters (2 = a b c 2 ...) with a 1000 ms commit
 *           window, 0 = space then digit 0, 1 = punctuation,
 *           # = switch language (EN/RU), * = abc/ABC,
 *           menu = backspace, left/right = move cursor, up/down = buffer ends
 *           center hold = newline, center tap or back = save
 *
 * Tasks persist in their own prefs file, so "Reset settings" keeps them.
 */
public class TasksView extends View implements LocalApps.Local {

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

    private static class Task {
        String text;
        boolean done;

        Task(String text, boolean done) {
            this.text = text;
            this.done = done;
        }
    }

    private Runnable onClose;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final LocalMenu menu = new LocalMenu();

    /** Typing language: 0 = English, 1 = Russian. */
    private int lang = 0;

    private String[] sets() {
        return (lang == 1) ? SETS_RU : SETS_EN;
    }

    private final List<Task> tasks = new ArrayList<>();
    private int sel = 0, scroll = 0;

    private boolean editing = false;
    private int editIdx = -1;          // -1 = creating a new task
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

    public TasksView(Context c) {
        this(c, null);
    }

    public TasksView(Context c, AttributeSet a) {
        super(c, a);
        menu.attach(this);
        menu.setCallback(new LocalMenu.Callback() {
            @Override
            public void onSelect(int index, String item) {
                if (item.equals("New task")) {
                    startEdit(-1);
                } else if (item.equals("Edit task")) {
                    if (tasks.isEmpty()) {
                        Toast.makeText(getContext(), "No tasks", Toast.LENGTH_SHORT).show();
                    } else {
                        startEdit(sel);
                    }
                } else if (item.equals("Delete task")) {
                    deleteTask();
                } else if (item.equals("Clear done")) {
                    clearDone();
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

    private static List<Task> load(Context c) {
        List<Task> out = new ArrayList<>();
        String raw = c.getSharedPreferences("nothing_tasks", Context.MODE_PRIVATE)
                .getString("tasks", "");
        if (!raw.isEmpty()) {
            for (String line : raw.split("\n")) {
                int bar = line.indexOf(':');
                if (bar <= 0 || bar + 1 > line.length()) continue;
                try {
                    boolean done = line.charAt(0) == '1';
                    String text = URLDecoder.decode(line.substring(bar + 1), "UTF-8");
                    if (text.trim().length() > 0) out.add(new Task(text, done));
                } catch (Exception ignored) {
                }
            }
        }
        return out;
    }

    private void save() {
        StringBuilder sb = new StringBuilder();
        for (Task t : tasks) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(t.done ? '1' : '0').append(':');
            try {
                sb.append(URLEncoder.encode(t.text, "UTF-8"));
            } catch (Exception ignored) {
            }
        }
        getContext().getSharedPreferences("nothing_tasks", Context.MODE_PRIVATE)
                .edit().putString("tasks", sb.toString()).apply();
    }

    // ---------------------------------------------------------------- modes

    @Override
    public void open() {
        tasks.clear();
        tasks.addAll(load(getContext()));
        if (sel >= tasks.size()) sel = Math.max(0, tasks.size() - 1);
        editing = false;
        scroll = 0;
        clampScroll();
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
        if (idx >= 0 && idx < tasks.size()) buf.append(tasks.get(idx).text);
        cursor = buf.length();
        upper = false;
        pendingSet = null;
        pendingPos = -1;
        invalidate();
    }

    private void finishEdit(boolean discard) {
        editing = false;
        String text = buf.toString();
        if (!discard && text.trim().length() > 0) {
            if (editIdx >= 0 && editIdx < tasks.size()) {
                tasks.get(editIdx).text = text;
            } else {
                tasks.add(new Task(text, false));
                sel = tasks.size() - 1;
                clampScroll();
            }
            save();
        }
        handler.removeCallbacks(commitCycle);
        commitPending();
        invalidate();
    }

    private void deleteTask() {
        if (sel >= 0 && sel < tasks.size()) {
            tasks.remove(sel);
            save();
            if (sel >= tasks.size()) sel = Math.max(0, tasks.size() - 1);
            clampScroll();
        }
        invalidate();
    }

    private void clearDone() {
        int before = tasks.size();
        for (int i = tasks.size() - 1; i >= 0; i--) {
            if (tasks.get(i).done) tasks.remove(i);
        }
        if (tasks.size() != before) {
            save();
            if (sel >= tasks.size()) sel = Math.max(0, tasks.size() - 1);
            clampScroll();
        }
        invalidate();
    }

    private void toggleDone(int i) {
        if (i < 0 || i >= tasks.size()) return;
        Task t = tasks.get(i);
        t.done = !t.done;
        save();
        invalidate();
    }

    private void clampScroll() {
        int rows = visibleRows();
        if (sel < scroll) scroll = sel;
        if (sel >= scroll + rows) scroll = sel - rows + 1;
        if (scroll < 0) scroll = 0;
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
        // options menu takes over every key while open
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
                            "New task", "Edit task", "Delete task",
                            "Clear done", "Exit"));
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
                    deleteDone = false;    // tap: toggle / create on key-up
                } else if (!deleteDone) {
                    deleteTask();          // hold in list = delete selected task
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
                } else if (sel < tasks.size() - 1) {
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
            // a hold already deleted the task; don't also toggle/open
            if (!deleteDone) {
                if (tasks.isEmpty()) startEdit(-1);    // nothing yet -> add one
                else toggleDone(sel);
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
        c.drawText("TASKS", W / 2f, 20, th);
        Ui.dottedLine(c, 6, 26, W - 6, 26, Ui.DIM);

        int doneCount = 0;
        for (Task t : tasks) if (t.done) doneCount++;
        if (!tasks.isEmpty()) {
            Paint cp = Ui.text(9, Ui.DIM, null);
            cp.setTextAlign(Paint.Align.RIGHT);
            c.drawText(doneCount + "/" + tasks.size(), W - 10, 20, cp);
        }

        if (tasks.isEmpty()) {
            Paint np = Ui.text(12, Ui.DIM, Ui.NDOT);
            np.setTextAlign(Paint.Align.CENTER);
            c.drawText("NO TASKS", W / 2f, 90, np);
            Paint np2 = Ui.text(10, Ui.DIM, null);
            np2.setTextAlign(Paint.Align.CENTER);
            c.drawText("\u2630 = options", W / 2f, 110, np2);
        }

        for (int i = scroll; i < tasks.size() && i < scroll + visibleRows(); i++) {
            float y = HEADER_H + (i - scroll) * ROW_H;
            boolean focused = (i == sel);
            Task t = tasks.get(i);
            if (focused) {
                c.drawRect(0, y, W, y + ROW_H, Ui.fill(Ui.FG));
            } else {
                Ui.dottedLine(c, 6, y, W - 6, y, 0xFF333333);
            }

            // checkbox
            int boxColor = focused ? Ui.BG : Ui.FG;
            Paint box = Ui.fill(boxColor);
            box.setStyle(Paint.Style.STROKE);
            box.setStrokeWidth(1.8f);
            c.drawRect(10, y + 9, 21, y + 20, box);
            if (t.done) {
                Paint check = Ui.fill(Ui.RED);
                check.setStyle(Paint.Style.STROKE);
                check.setStrokeWidth(2f);
                check.setStrokeCap(Paint.Cap.ROUND);
                check.setStrokeJoin(Paint.Join.ROUND);
                android.graphics.Path p = new android.graphics.Path();
                p.moveTo(12.5f, y + 14.5f);
                p.lineTo(15f, y + 17f);
                p.lineTo(18.8f, y + 11.5f);
                c.drawPath(p, check);
            }

            String line = t.text.replace('\n', ' ').trim();
            Paint lp = Ui.text(12, focused ? Ui.BG : (t.done ? Ui.DIM : Ui.FG), null);
            lp.setTextAlign(Paint.Align.LEFT);
            lp.setStrikeThruText(t.done);
            String shown = line;
            while (shown.length() > 1 && lp.measureText(shown + "\u2026") > W - 38) {
                shown = shown.substring(0, shown.length() - 1);
            }
            if (!shown.equals(line)) shown += "\u2026";
            c.drawText(shown, 28, y + 19, lp);
        }

        // softkey bar
        Ui.dottedLine(c, 6, H - BAR_H, W - 6, H - BAR_H, Ui.DIM);
        Ui.drawHamburger(c, 7, H - BAR_H + 6, Ui.fill(Ui.FG));
        Paint sk = Ui.text(10, Ui.FG, Ui.NDOT);
        sk.setTextAlign(Paint.Align.CENTER);
        c.drawText(tasks.isEmpty() ? "NEW" : "TOGGLE", W / 2f, H - 9, sk);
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
        c.drawText(editIdx >= 0 ? "EDIT TASK" : "NEW TASK", 10, 20, th);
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
