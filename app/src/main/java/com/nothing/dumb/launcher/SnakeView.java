package com.nothing.dumb.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.View;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Built-in Snake on a 15x15 dot grid, Nothing-style (white snake,
 * red food, wrap-around edges):
 *   d-pad or 2/4/6/8 steer · center tap = start / pause / restart
 *   ☰ = options menu (pauses the game) · back = exit
 *   speed ramps up with every food eaten
 * High score persists in SettingsStore ("snake_high").
 */
public class SnakeView extends View implements LocalApps.Local {

    private static final int COLS = 15, ROWS = 15;
    private static final long START_TICK = 150;   // ms per step at start
    private static final long MIN_TICK = 80;      // fastest step
    private static final long SPEEDUP = 3;        // ms faster per food

    /** Directions as (dx, dy); the deque is the pressed-order queue. */
    private static final int[][] DIRS = {
            {0, -1}, {0, 1}, {-1, 0}, {1, 0}   // up, down, left, right
    };

    private Runnable onClose;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final LocalMenu menu = new LocalMenu();

    /** Board states. */
    private static final int READY = 0, RUNNING = 1, PAUSED = 2, OVER = 3;
    private int state = READY;

    private final Deque<int[]> body = new ArrayDeque<>(); // {col, row}, head first
    private final Deque<Integer> dirQueue = new ArrayDeque<>(); // indices into DIRS
    private int dir = 3;                 // current heading (starts right)
    private int foodCol, foodRow;
    private int score = 0;
    private int high = 0;
    private long tick = START_TICK;
    private int growPending = 0;

    private final Runnable stepper = new Runnable() {
        @Override
        public void run() {
            if (state != RUNNING) return;
            step();
            if (state == RUNNING) {
                handler.postDelayed(this, tick);
            }
        }
    };

    public SnakeView(Context c) {
        this(c, null);
    }

    public SnakeView(Context c, AttributeSet a) {
        super(c, a);
        menu.attach(this);
        menu.setCallback(new LocalMenu.Callback() {
            @Override
            public void onSelect(int index, String item) {
                if (item.equals("Resume")) {
                    startRun();
                } else if (item.equals("New game")) {
                    resetGame();
                    startRun();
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
        high = SettingsStore.snakeHigh(getContext());
        resetGame();
        state = READY;
        setVisibility(VISIBLE);
        invalidate();
    }

    @Override
    public void close() {
        state = READY;
        handler.removeCallbacks(stepper);
        menu.close();
        setVisibility(GONE);
    }

    private void resetGame() {
        body.clear();
        dirQueue.clear();
        // start with a 3-segment snake in the middle row
        int r = ROWS / 2;
        body.addLast(new int[]{5, r});
        body.addLast(new int[]{4, r});
        body.addLast(new int[]{3, r});
        dir = 3;
        score = 0;
        tick = START_TICK;
        growPending = 0;
        placeFood();
    }

    /** Puts the food on any free cell (wrap-free scan, board is small). */
    private void placeFood() {
        for (int attempt = 0; attempt < 400; attempt++) {
            int c = (int) (Math.random() * COLS);
            int r = (int) (Math.random() * ROWS);
            if (!occupied(c, r)) {
                foodCol = c;
                foodRow = r;
                return;
            }
        }
        // board completely full -> you won
        foodCol = -1;
    }

    private boolean occupied(int c, int r) {
        for (int[] p : body) {
            if (p[0] == c && p[1] == r) return true;
        }
        return false;
    }

    /** One simulation step; sets OVER on a self-collision. */
    private void step() {
        // consume the newest queued direction (keeps quick corner turns)
        while (!dirQueue.isEmpty()) {
            int nd = dirQueue.pollLast();
            int cur = dir;
            // no 180-degree turns
            if (!(DIRS[nd][0] == -DIRS[cur][0] && DIRS[nd][1] == -DIRS[cur][1])) {
                dir = nd;
                break;
            }
        }
        int[] head = body.getFirst();
        int nc = (head[0] + DIRS[dir][0] + COLS) % COLS;
        int nr = (head[1] + DIRS[dir][1] + ROWS) % ROWS;

        // self-collision: the tail cell is vacated this step unless growing
        boolean growing = growPending > 0;
        for (int[] p : body) {
            if (p[0] == nc && p[1] == nr) {
                boolean tail = (p == body.getLast());
                if (!tail || growing) {
                    gameOver();
                    return;
                }
            }
        }

        body.addFirst(new int[]{nc, nr});
        if (growing) {
            growPending--;
        } else {
            body.removeLast();
        }

        if (nc == foodCol && nr == foodRow) {
            score++;
            growPending += 2;
            tick = Math.max(MIN_TICK, tick - SPEEDUP);
            if (score > high) {
                high = score;
                SettingsStore.setSnakeHigh(getContext(), high);
            }
            placeFood();
        }
        invalidate();
    }

    private void gameOver() {
        state = OVER;
        handler.removeCallbacks(stepper);
        invalidate();
    }

    private void startRun() {
        state = RUNNING;
        handler.removeCallbacks(stepper);
        handler.postDelayed(stepper, tick);
        invalidate();
    }

    private void togglePause() {
        if (state == RUNNING) {
            state = PAUSED;
            handler.removeCallbacks(stepper);
        } else if (state == PAUSED) {
            startRun();
        }
        invalidate();
    }

    private void pushDir(int d) {
        if (dirQueue.size() < 3) dirQueue.addLast(d);
    }

    // ---------------------------------------------------------------- keys

    @Override
    public boolean onKey(int keyCode, KeyEvent event) {
        // options menu takes over every key while open
        if (menu.isOpen()) return menu.onKey(keyCode);
        if (event.getRepeatCount() > 0) return keyCode == KeyEvent.KEYCODE_BACK; // ignore holds
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP:
                pushDir(0);
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                pushDir(1);
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                pushDir(2);
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                pushDir(3);
                return true;
            case KeyEvent.KEYCODE_2:
                pushDir(0);   // 2 = up
                return true;
            case KeyEvent.KEYCODE_4:
                pushDir(2);   // 4 = left
                return true;
            case KeyEvent.KEYCODE_6:
                pushDir(3);   // 6 = right
                return true;
            case KeyEvent.KEYCODE_8:
                pushDir(1);   // 8 = down
                return true;
            case KeyEvent.KEYCODE_MENU:
                if (state == RUNNING) {
                    state = PAUSED;         // open menu = pause first
                    handler.removeCallbacks(stepper);
                }
                if (state == OVER) {
                    menu.open(java.util.Arrays.asList("New game", "Exit"));
                } else {
                    menu.open(java.util.Arrays.asList(
                            state == PAUSED ? "Resume" : "New game",
                            "Exit"));
                }
                invalidate();
                return true;
            case KeyEvent.KEYCODE_BACK:
                if (onClose != null) onClose.run();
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
        switch (state) {
            case READY:
                resetGame();
                startRun();
                break;
            case RUNNING:
            case PAUSED:
                togglePause();
                break;
            case OVER:
                resetGame();
                state = READY;   // show the score, second tap starts again
                break;
        }
        return true;
    }

    // ---------------------------------------------------------------- drawing

    @Override
    protected void onDraw(Canvas c) {
        int W = getWidth();
        int H = getHeight();
        c.drawBitmap(Ui.background(W, H), 0, 0, null);

        Paint th = Ui.text(14, Ui.FG, Ui.NDOT);
        th.setTextAlign(Paint.Align.CENTER);
        c.drawText("SNAKE", W / 2f, 20, th);
        Paint sp = Ui.text(10, Ui.DIM, null);
        sp.setTextAlign(Paint.Align.LEFT);
        c.drawText("SCORE " + score, 8, 20, sp);
        Paint hp = Ui.text(10, Ui.DIM, null);
        hp.setTextAlign(Paint.Align.RIGHT);
        c.drawText("HI " + high, W - 8, 20, hp);

        Ui.dottedLine(c, 6, 26, W - 6, 26, Ui.DIM);

        // board: 15x15 cells of 15px -> 225px, centered horizontally;
        // leaves room for the status line + softkey bar below (y 32..257)
        int cell = 15;
        int bx = (W - COLS * cell) / 2;
        int by = 32;
        Paint fill = Ui.fill(Ui.FG);
        Paint red = Ui.fill(Ui.RED);

        // subtle board frame
        Paint frame = new Paint();
        frame.setColor(0xFF333333);
        frame.setStyle(Paint.Style.STROKE);
        frame.setStrokeWidth(1);
        c.drawRect(bx - 1, by - 1, bx + COLS * cell + 1, by + ROWS * cell + 1, frame);

        if (state != READY && foodCol >= 0) {
            c.drawCircle(bx + foodCol * cell + cell / 2f,
                    by + foodRow * cell + cell / 2f, 3.5f, red);
        }
        for (int[] p : body) {
            c.drawRect(bx + p[0] * cell + 2, by + p[1] * cell + 2,
                    bx + p[0] * cell + cell - 2, by + p[1] * cell + cell - 2, fill);
        }

        // status text under the board
        String msg;
        switch (state) {
            case READY:
                msg = "PRESS CENTER";
                break;
            case RUNNING:
                msg = "";
                break;
            case PAUSED:
                msg = "PAUSED";
                break;
            default:
                msg = "GAME OVER " + score;
                break;
        }
        if (!msg.isEmpty()) {
            Paint mp = Ui.text(12, state == OVER ? Ui.RED : Ui.FG, Ui.NDOT);
            mp.setTextAlign(Paint.Align.CENTER);
            c.drawText(msg, W / 2f, by + ROWS * cell + 20, mp);
        }

        // softkey bar
        Ui.dottedLine(c, 6, H - 26, W - 6, H - 26, Ui.DIM);
        Ui.drawHamburger(c, 7, H - 20, fill);
        Paint sk = Ui.text(10, Ui.FG, Ui.NDOT);
        sk.setTextAlign(Paint.Align.CENTER);
        c.drawText(state == RUNNING ? "PAUSE" : "START", W / 2f, H - 9, sk);
        Ui.drawChevronLeft(c, W - 10, H - 13, fill);
        menu.draw(c, W, H);
    }
}
