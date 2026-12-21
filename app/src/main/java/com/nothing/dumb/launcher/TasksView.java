package com.nothing.dumb.launcher;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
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
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * Built-in simple task list with done/undone checkboxes and Notes-style
 * multi-tap typing:
 *   list: up/down = select, center tap = toggle done (hold = delete)
 *         menu = Options (New task / Edit task / Set reminder /
 *                Clear reminder / Delete task / Clear done / Exit)
 *         back = exit
 *   editor: digits 2-9 cycle letters (2 = a b c 2 ...) with a 1000 ms commit
 *           window, 0 = space then digit 0, 1 = punctuation,
 *           # = switch language (EN/RU), * = abc/ABC,
 *           menu = backspace, left/right = move cursor, up/down = buffer ends
 *           center hold = newline, center tap or back = save
 *   reminder: digits type HHMM (next 24h) or DDMMHHMM (date + time),
 *             center = save, menu = backspace, * = clear, back = cancel
 *
 * Reminders fire through AlarmManager + a system notification; the last
 * task text is read when it fires. Tasks persist in their own prefs file,
 * so "Reset settings" keeps them (and their reminders).
 */
public class TasksView extends View implements LocalApps.Local {

    private static final int ROW_H = 30, HEADER_H = 34, BAR_H = 26;
    private static final long COMMIT_MS = 1000;

    static final String ACTION_REMIND =
            "com.nothing.dumb.launcher.action.TASK_REMINDER";
    static final String EXTRA_TASK_ID = "task_id";
    static final String REMINDER_CHANNEL = "task_reminders";
    private static final int REMINDER_NOTIF_BASE = 10000;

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
        int id;
        String text;
        boolean done;
        long remindAt;

        Task(int id, String text, boolean done, long remindAt) {
            this.id = id;
            this.text = text;
            this.done = done;
            this.remindAt = remindAt;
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
    private int nextId = 1;
    private int sel = 0, scroll = 0;

    // reminder date/time entry
    private boolean reminding = false;
    private int remindIdx = -1;
    private final StringBuilder remindType = new StringBuilder();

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
                } else if (item.equals("Set reminder")) {
                    if (tasks.isEmpty()) {
                        Toast.makeText(getContext(), "No tasks", Toast.LENGTH_SHORT).show();
                    } else {
                        startReminder(sel);
                    }
                } else if (item.equals("Clear reminder")) {
                    if (tasks.isEmpty()) {
                        Toast.makeText(getContext(), "No tasks", Toast.LENGTH_SHORT).show();
                    } else {
                        clearReminder(sel);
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
                    String head = line.substring(0, bar);
                    String[] parts = head.split("~");
                    boolean done = parts[0].charAt(0) == '1';
                    int id = 0;
                    long remindAt = 0;
                    if (parts.length >= 2) {
                        try {
                            id = Integer.parseInt(parts[1]);
                        } catch (Exception ignored) {
                        }
                    }
                    if (parts.length >= 3) {
                        try {
                            remindAt = Long.parseLong(parts[2]);
                        } catch (Exception ignored) {
                        }
                    }
                    String text = URLDecoder.decode(line.substring(bar + 1), "UTF-8");
                    if (text.trim().length() > 0) {
                        out.add(new Task(id, text, done, remindAt));
                    }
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
            sb.append(t.done ? '1' : '0').append('~')
                    .append(t.id).append('~').append(t.remindAt).append(':');
            try {
                sb.append(URLEncoder.encode(t.text, "UTF-8"));
            } catch (Exception ignored) {
            }
        }
        getContext().getSharedPreferences("nothing_tasks", Context.MODE_PRIVATE)
                .edit().putString("tasks", sb.toString()).apply();
    }

    // ---------------------------------------------------------------- reminders

    private static PendingIntent reminderIntent(Context c, int id) {
        Intent i = new Intent(c, ReminderReceiver.class);
        i.setAction(ACTION_REMIND);
        i.putExtra(EXTRA_TASK_ID, id);
        return PendingIntent.getBroadcast(c, id, i,
                PendingIntent.FLAG_UPDATE_CURRENT
                        | PendingIntent.FLAG_IMMUTABLE);
    }

    private static void scheduleReminder(Context c, Task t) {
        if (t == null || t.id <= 0 || t.remindAt <= System.currentTimeMillis()) return;
        try {
            AlarmManager am = (AlarmManager)
                    c.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,
                    t.remindAt, reminderIntent(c, t.id));
        } catch (Exception ignored) {
        }
    }

    private static void cancelReminder(Context c, Task t) {
        if (t == null || t.id <= 0) return;
        try {
            AlarmManager am = (AlarmManager)
                    c.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            am.cancel(reminderIntent(c, t.id));
        } catch (Exception ignored) {
        }
    }

    /** Fires a task reminder (and reschedules after boot). */
    public static class ReminderReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (context == null || intent == null) return;
            if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
                for (Task t : load(context)) {
                    if (!t.done && t.remindAt > System.currentTimeMillis()) {
                        scheduleReminder(context, t);
                    }
                }
                return;
            }
            if (!ACTION_REMIND.equals(intent.getAction())) return;
            int id = intent.getIntExtra(EXTRA_TASK_ID, -1);
            if (id <= 0) return;
            Task found = null;
            for (Task t : load(context)) {
                if (t.id == id) {
                    found = t;
                    break;
                }
            }
            if (found == null || found.done || found.remindAt <= 0) return;
            postReminder(context, found);
        }
    }

    private static void postReminder(Context context, Task t) {
        String text = t.text.replace('\n', ' ').trim();
        if (text.isEmpty()) text = "Task reminder";
        try {
            NotificationManager nm = (NotificationManager) context
                    .getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                NotificationChannel ch = new NotificationChannel(
                        REMINDER_CHANNEL, "Task reminders",
                        NotificationManager.IMPORTANCE_HIGH);
                ch.setDescription("Task reminders at the time you set");
                nm.createNotificationChannel(ch);
                Intent open = new Intent(context, LauncherActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                                | Intent.FLAG_ACTIVITY_CLEAR_TOP
                                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                PendingIntent pi = PendingIntent.getActivity(context,
                        9000 + t.id, open,
                        PendingIntent.FLAG_UPDATE_CURRENT
                                | PendingIntent.FLAG_IMMUTABLE);
                Notification.Builder b = new Notification.Builder(
                        context, REMINDER_CHANNEL)
                        .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                        .setContentTitle("Task reminder")
                        .setContentText(text)
                        .setStyle(new Notification.BigTextStyle().bigText(text))
                        .setAutoCancel(true)
                        .setContentIntent(pi)
                        .setDefaults(Notification.DEFAULT_ALL)
                        .setCategory(Notification.CATEGORY_REMINDER);
                nm.notify(REMINDER_NOTIF_BASE + t.id, b.build());
            }
        } catch (Exception ignored) {
        }
        try {
            String label = "Tasks";
            NotifStore.upsert(new NotifStore.Item(
                    "task-reminder-" + t.id, context.getPackageName(),
                    label, "Task reminder", text, System.currentTimeMillis()));
            Intent i = new Intent(NotificationListener.ACTION_POSTED);
            i.setPackage(context.getPackageName());
            i.putExtra(NotificationListener.EXTRA_LABEL, label);
            context.sendBroadcast(i);
        } catch (Exception ignored) {
        }
    }

    private void startReminder(int idx) {
        if (idx < 0 || idx >= tasks.size()) return;
        reminding = true;
        remindIdx = idx;
        remindType.setLength(0);
        Task t = tasks.get(idx);
        if (t.remindAt > 0) {
            Calendar cal = Calendar.getInstance();
            cal.setTimeInMillis(t.remindAt);
            remindType.append(String.format(Locale.US, "%02d%02d%02d%02d",
                    cal.get(Calendar.DAY_OF_MONTH),
                    cal.get(Calendar.MONTH) + 1,
                    cal.get(Calendar.HOUR_OF_DAY),
                    cal.get(Calendar.MINUTE)));
        }
        editing = false;
        commitPending();
        handler.removeCallbacks(commitCycle);
        menu.close();
        invalidate();
    }

    private void clearReminder(int idx) {
        if (idx < 0 || idx >= tasks.size()) return;
        Task t = tasks.get(idx);
        if (t.remindAt <= 0) {
            Toast.makeText(getContext(), "No reminder",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        cancelReminder(getContext(), t);
        t.remindAt = 0;
        save();
        Toast.makeText(getContext(), "Reminder cleared",
                Toast.LENGTH_SHORT).show();
        invalidate();
    }

    private void cancelReminderEntry() {
        reminding = false;
        remindIdx = -1;
        remindType.setLength(0);
        invalidate();
    }

    /** Parse HHMM (next 24h) or DDMMHHMM -> local epoch ms, or -1. */
    private static long parseReminderDigits(String s) {
        if (s == null) return -1;
        int n = s.length();
        if (n != 4 && n != 8) return -1;
        try {
            int hh, mm;
            Calendar cal = Calendar.getInstance();
            if (n == 4) {
                hh = Integer.parseInt(s.substring(0, 2));
                mm = Integer.parseInt(s.substring(2, 4));
                if (hh > 23 || mm > 59) return -1;
                cal.set(Calendar.HOUR_OF_DAY, hh);
                cal.set(Calendar.MINUTE, mm);
                cal.set(Calendar.SECOND, 0);
                cal.set(Calendar.MILLISECOND, 0);
                if (cal.getTimeInMillis() <= System.currentTimeMillis()) {
                    cal.add(Calendar.DAY_OF_YEAR, 1);
                }
                return cal.getTimeInMillis();
            }
            int dd = Integer.parseInt(s.substring(0, 2));
            int mo = Integer.parseInt(s.substring(2, 4));
            hh = Integer.parseInt(s.substring(4, 6));
            mm = Integer.parseInt(s.substring(6, 8));
            if (mo < 1 || mo > 12 || dd < 1 || dd > 31
                    || hh > 23 || mm > 59) {
                return -1;
            }
            int year = cal.get(Calendar.YEAR);
            for (int attempt = 0; attempt < 2; attempt++) {
                Calendar target = Calendar.getInstance();
                target.clear();
                target.setLenient(false);
                target.set(year, mo - 1, dd, hh, mm, 0);
                try {
                    long ms = target.getTimeInMillis();
                    if (ms > System.currentTimeMillis()) return ms;
                } catch (Exception e) {
                    return -1;
                }
                year++;
            }
            return -1;
        } catch (Exception e) {
            return -1;
        }
    }

    private void saveReminderEntry() {
        if (!reminding) return;
        if (remindIdx < 0 || remindIdx >= tasks.size()) {
            cancelReminderEntry();
            return;
        }
        long when = parseReminderDigits(remindType.toString());
        if (when <= 0) {
            Toast.makeText(getContext(), "Type HHMM or DDMMHHMM",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        Task t = tasks.get(remindIdx);
        if (t.remindAt > 0) cancelReminder(getContext(), t);
        t.remindAt = when;
        save();
        scheduleReminder(getContext(), t);
        reminding = false;
        remindIdx = -1;
        remindType.setLength(0);
        Toast.makeText(getContext(), "Reminder set " + reminderFullLabel(when),
                Toast.LENGTH_SHORT).show();
        invalidate();
    }

    private static String reminderFullLabel(long when) {
        Calendar r = Calendar.getInstance();
        r.setTimeInMillis(when);
        Calendar now = Calendar.getInstance();
        String hm = String.format(Locale.US, "%02d:%02d",
                r.get(Calendar.HOUR_OF_DAY), r.get(Calendar.MINUTE));
        if (r.get(Calendar.YEAR) == now.get(Calendar.YEAR)
                && r.get(Calendar.DAY_OF_YEAR) == now.get(Calendar.DAY_OF_YEAR)) {
            return hm;
        }
        return String.format(Locale.US, "%02d.%02d %s",
                r.get(Calendar.DAY_OF_MONTH), r.get(Calendar.MONTH) + 1, hm);
    }

    private static String reminderLabel(long when) {
        if (when <= 0) return "";
        Calendar r = Calendar.getInstance();
        r.setTimeInMillis(when);
        Calendar now = Calendar.getInstance();
        if (r.get(Calendar.YEAR) == now.get(Calendar.YEAR)
                && r.get(Calendar.DAY_OF_YEAR) == now.get(Calendar.DAY_OF_YEAR)) {
            return String.format(Locale.US, "%02d:%02d",
                    r.get(Calendar.HOUR_OF_DAY), r.get(Calendar.MINUTE));
        }
        return String.format(Locale.US, "%02d.%02d",
                r.get(Calendar.DAY_OF_MONTH), r.get(Calendar.MONTH) + 1);
    }

    private static String typedReminderLabel(String s) {
        int n = s.length();
        if (n == 0) return "--:--";
        if (n <= 4) {
            return n > 2
                    ? s.substring(0, 2) + ":" + s.substring(2)
                    : s;
        }
        StringBuilder sb = new StringBuilder();
        sb.append(s, 0, 2).append('.');
        if (n > 2) sb.append(s, 2, Math.min(4, n));
        if (n > 4) {
            sb.append(' ');
            if (n > 6) sb.append(s, 4, 6).append(':').append(s.substring(6));
            else sb.append(s, 4, n);
        }
        return sb.toString();
    }

    // ---------------------------------------------------------------- modes

    @Override
    public void open() {
        tasks.clear();
        tasks.addAll(load(getContext()));
        int maxId = 0;
        for (Task t : tasks) if (t.id > maxId) maxId = t.id;
        boolean migrated = false;
        for (Task t : tasks) {
            if (t.id <= 0) {
                t.id = ++maxId;
                migrated = true;
            }
        }
        nextId = maxId + 1;
        if (migrated) save();
        if (sel >= tasks.size()) sel = Math.max(0, tasks.size() - 1);
        editing = false;
        reminding = false;
        remindIdx = -1;
        remindType.setLength(0);
        menu.close();
        scroll = 0;
        clampScroll();
        lang = SettingsStore.typingLanguage(getContext());
        // Re-arm future reminders (covers alarms cleared by a reboot).
        for (Task t : tasks) {
            if (!t.done && t.remindAt > System.currentTimeMillis()) {
                scheduleReminder(getContext(), t);
            }
        }
        setVisibility(VISIBLE);
        invalidate();
    }

    @Override
    public void close() {
        menu.close();
        reminding = false;
        remindIdx = -1;
        remindType.setLength(0);
        editing = false;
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
                tasks.add(new Task(nextId++, text, false, 0));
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
            Task removed = tasks.remove(sel);
            cancelReminder(getContext(), removed);
            save();
            if (sel >= tasks.size()) sel = Math.max(0, tasks.size() - 1);
            clampScroll();
        }
        invalidate();
    }

    private void clearDone() {
        int before = tasks.size();
        for (int i = tasks.size() - 1; i >= 0; i--) {
            if (tasks.get(i).done) {
                cancelReminder(getContext(), tasks.get(i));
                tasks.remove(i);
            }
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
        if (t.done && t.remindAt > 0) {
            cancelReminder(getContext(), t);
            t.remindAt = 0;
        }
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
        if (reminding) {
            int repeat = event.getRepeatCount();
            switch (keyCode) {
                case KeyEvent.KEYCODE_BACK:
                    if (repeat == 0) cancelReminderEntry();
                    return true;
                case KeyEvent.KEYCODE_MENU:
                    if (repeat <= 1 && remindType.length() > 0) {
                        remindType.deleteCharAt(remindType.length() - 1);
                        invalidate();
                    }
                    return true;
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                    return true;    // save happens on key-up
                case KeyEvent.KEYCODE_STAR:
                    if (repeat == 0) {
                        remindType.setLength(0);
                        invalidate();
                    }
                    return true;
            }
            if (keyCode >= KeyEvent.KEYCODE_0
                    && keyCode <= KeyEvent.KEYCODE_9 && repeat == 0) {
                if (remindType.length() < 8) {
                    remindType.append((char) ('0' + keyCode - KeyEvent.KEYCODE_0));
                    invalidate();
                }
                return true;
            }
            return true;
        }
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
                            "New task", "Edit task", "Set reminder",
                            "Clear reminder", "Delete task",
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
        if (reminding) {
            saveReminderEntry();
            return true;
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
        if (reminding) drawReminder(c, W, H);
        else if (editing) drawEditor(c, W, H);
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

            String rem = reminderLabel(t.remindAt);
            float remW = 0;
            if (!rem.isEmpty()) {
                boolean overdue = t.remindAt <= System.currentTimeMillis();
                int rc = overdue ? (focused ? 0xFF555555 : Ui.DIM) : Ui.RED;
                Paint rp = Ui.text(9, rc, null);
                rp.setTextAlign(Paint.Align.RIGHT);
                remW = rp.measureText(rem);
                c.drawText(rem, W - 10, y + 19, rp);
            }

            String line = t.text.replace('\n', ' ').trim();
            Paint lp = Ui.text(12, focused ? Ui.BG : (t.done ? Ui.DIM : Ui.FG), null);
            lp.setTextAlign(Paint.Align.LEFT);
            lp.setStrikeThruText(t.done);
            float maxTextW = W - 38 - (remW > 0 ? remW + 6 : 0);
            String shown = line;
            while (shown.length() > 1 && lp.measureText(shown + "\u2026") > maxTextW) {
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

    private void drawReminder(Canvas c, int W, int H) {
        Paint th = Ui.text(14, Ui.FG, Ui.NDOT);
        th.setTextAlign(Paint.Align.LEFT);
        c.drawText("REMINDER", 10, 20, th);
        Paint src = Ui.text(9, Ui.DIM, null);
        src.setTextAlign(Paint.Align.RIGHT);
        String taskText = "";
        if (remindIdx >= 0 && remindIdx < tasks.size()) {
            taskText = tasks.get(remindIdx).text.replace('\n', ' ').trim();
        }
        c.drawText(fit(src, taskText, W - 100), W - 10, 20, src);
        Ui.dottedLine(c, 6, 26, W - 6, 26, Ui.DIM);

        String typed = remindType.toString();
        Paint big = Ui.text(30, Ui.FG, Ui.NDOT);
        big.setTextAlign(Paint.Align.CENTER);
        c.drawText(typedReminderLabel(typed), W / 2f, 112, big);

        long parsed = parseReminderDigits(typed);
        if (typed.length() == 4 || typed.length() == 8) {
            Paint pv = Ui.text(11, parsed > 0 ? Ui.RED : Ui.DIM, null);
            pv.setTextAlign(Paint.Align.CENTER);
            if (parsed > 0) {
                Calendar cal = Calendar.getInstance();
                cal.setTimeInMillis(parsed);
                Calendar now = Calendar.getInstance();
                boolean today = cal.get(Calendar.YEAR) == now.get(Calendar.YEAR)
                        && cal.get(Calendar.DAY_OF_YEAR) == now.get(Calendar.DAY_OF_YEAR);
                String when = today
                        ? "TODAY " + String.format(Locale.US, "%02d:%02d",
                                cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))
                        : String.format(Locale.US, "%02d.%02d %02d:%02d",
                                cal.get(Calendar.DAY_OF_MONTH),
                                cal.get(Calendar.MONTH) + 1,
                                cal.get(Calendar.HOUR_OF_DAY),
                                cal.get(Calendar.MINUTE));
                c.drawText(when, W / 2f, 136, pv);
            } else {
                c.drawText("INVALID DATE/TIME", W / 2f, 136, pv);
            }
        }

        Paint h1 = Ui.text(9, Ui.DIM, null);
        h1.setTextAlign(Paint.Align.CENTER);
        c.drawText("HHMM = TODAY, OR TOMORROW IF PASSED", W / 2f, 206, h1);
        c.drawText("DDMMHHMM = DATE AND TIME", W / 2f, 222, h1);
        Paint h2 = Ui.text(9, Ui.FG, null);
        h2.setTextAlign(Paint.Align.CENTER);
        c.drawText("0-9 TYPE  * CLEAR", W / 2f, 246, h2);
        c.drawText("OK SAVE  \u2630 DEL  \u2190 CANCEL", W / 2f, 260, h2);

        Ui.dottedLine(c, 6, H - BAR_H, W - 6, H - BAR_H, Ui.DIM);
        Ui.drawHamburger(c, 7, H - BAR_H + 6, Ui.fill(Ui.FG));
        Paint sk = Ui.text(10, Ui.FG, Ui.NDOT);
        sk.setTextAlign(Paint.Align.CENTER);
        c.drawText("SAVE", W / 2f, H - 9, sk);
        Ui.drawChevronLeft(c, W - 10, H - BAR_H / 2f, Ui.fill(Ui.FG));
    }

    private static String fit(Paint p, String s, float maxW) {
        if (s == null) return "";
        if (p.measureText(s) <= maxW) return s;
        String t = s;
        while (t.length() > 1 && p.measureText(t + "\u2026") > maxW) {
            t = t.substring(0, t.length() - 1);
        }
        return t + "\u2026";
    }
}
