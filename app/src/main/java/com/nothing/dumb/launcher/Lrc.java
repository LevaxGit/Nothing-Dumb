package com.nothing.dumb.launcher;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parser for LRC ("synced") lyrics, e.g. embedded in the ID3 USLT frame:
 *
 *   [ar:Artist]
 *   [ti:Title]
 *   [00:10.14] First line
 *   [00:16.18] Second line
 *
 * Header tags ([ar:], [al:], [ti:], [length:], [by:] ...) are never shown.
 * [offset:+500] is honored. A line may carry several timestamps
 * ("[00:10.00][01:30.00] Chorus"). Enhanced word tags like &lt;00:10.50&gt;
 * are stripped. No Android classes are used here, so it can be unit-tested
 * on a plain JVM.
 */
final class Lrc {

    private static final Pattern TIME =
            Pattern.compile("^\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?\\]");
    private static final Pattern META =
            Pattern.compile("^\\[([A-Za-z]+):([^\\]]*)\\]\\s*$");
    private static final Pattern WORD_TAG =
            Pattern.compile("<\\d{1,3}:\\d{1,2}(?:[.:]\\d{1,3})?>");

    /** Line start times in ms, sorted ascending. */
    final long[] times;
    /** Text of each line (may be empty for an instrumental gap). */
    final String[] texts;

    private Lrc(long[] times, String[] texts) {
        this.times = times;
        this.texts = texts;
    }

    /** true if at least one timestamped line was found. */
    boolean isSynced() {
        return times.length > 0;
    }

    /**
     * Index of the line that is active at posMs (the last line whose time
     * is &lt;= posMs), or -1 before the first line.
     */
    int indexAt(long posMs) {
        int lo = 0, hi = times.length - 1, ans = -1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (times[mid] <= posMs) {
                ans = mid;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        return ans;
    }

    /** Parses raw lyric lines. Never returns null. */
    static Lrc parse(List<String> rawLines) {
        final List<long[]> entries = new ArrayList<>(); // {time}
        final List<String> texts = new ArrayList<>();
        long offset = 0;

        for (String raw : rawLines) {
            if (raw == null) continue;
            String s = raw.trim();
            if (s.isEmpty()) continue;

            // leading timestamps (one or more)
            List<Long> stamps = new ArrayList<>();
            String rest = s;
            Matcher m;
            while ((m = TIME.matcher(rest)).find()) {
                stamps.add(toMs(m.group(1), m.group(2), m.group(3)));
                rest = rest.substring(m.end()).trim();
            }

            if (stamps.isEmpty()) {
                Matcher meta = META.matcher(s);
                if (meta.matches() && "offset".equalsIgnoreCase(meta.group(1))) {
                    try {
                        offset = Long.parseLong(meta.group(2).trim().replace("+", ""));
                    } catch (NumberFormatException ignored) {
                    }
                }
                continue; // header tag or stray text: not a synced line
            }

            String text = WORD_TAG.matcher(rest).replaceAll("").trim();
            for (Long t : stamps) {
                entries.add(new long[]{t});
                texts.add(text);
            }
        }

        final int n = entries.size();
        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) order[i] = i;
        final List<long[]> fe = entries;
        Collections.sort(java.util.Arrays.asList(order), new Comparator<Integer>() {
            @Override
            public int compare(Integer a, Integer b) {
                int c = Long.compare(fe.get(a)[0], fe.get(b)[0]);
                return c != 0 ? c : Integer.compare(a, b); // stable
            }
        });

        long[] t = new long[n];
        String[] x = new String[n];
        for (int i = 0; i < n; i++) {
            t[i] = Math.max(0, entries.get(order[i])[0] - offset);
            x[i] = texts.get(order[i]);
        }
        return new Lrc(t, x);
    }

    /**
     * Plain-text fallback for lyrics without timestamps: drops header tags
     * and enhanced word tags, keeps everything else (including blank lines).
     */
    static List<String> plainLines(List<String> rawLines) {
        List<String> out = new ArrayList<>();
        for (String raw : rawLines) {
            String s = raw == null ? "" : raw.trim();
            if (META.matcher(s).matches()) continue;
            out.add(WORD_TAG.matcher(s).replaceAll("").trim());
        }
        return out;
    }

    private static long toMs(String min, String sec, String frac) {
        long ms = Long.parseLong(min) * 60000L + Long.parseLong(sec) * 1000L;
        if (frac != null && !frac.isEmpty()) {
            long f = Long.parseLong(frac);
            if (frac.length() == 1) f *= 100;
            else if (frac.length() == 2) f *= 10;
            ms += f;
        }
        return ms;
    }
}
