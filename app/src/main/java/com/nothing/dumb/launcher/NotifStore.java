package com.nothing.dumb.launcher;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/** In-memory store of recent notifications, newest first. */
public final class NotifStore {

    public static class Item {
        public final String key;
        public final String pkg;
        public final String label;
        public final String title;
        public final String text;
        public final long when;

        public Item(String key, String pkg, String label, String title, String text, long when) {
            this.key = key;
            this.pkg = pkg;
            this.label = label;
            this.title = (title == null) ? "" : title.replace('\n', ' ');
            this.text = (text == null) ? "" : text.replace('\n', ' ');
            this.when = when;
        }
    }

    private static final int MAX = 20;
    private static final List<Item> ITEMS = new ArrayList<>();

    private NotifStore() {
    }

    public static synchronized List<Item> all() {
        return new ArrayList<>(ITEMS);
    }

    public static synchronized void upsert(Item item) {
        remove(item.key);
        ITEMS.add(0, item);
        while (ITEMS.size() > MAX) ITEMS.remove(ITEMS.size() - 1);
    }

    public static synchronized void remove(String key) {
        Iterator<Item> it = ITEMS.iterator();
        while (it.hasNext()) {
            if (it.next().key.equals(key)) {
                it.remove();
                return;
            }
        }
    }

    public static synchronized void clearAll() {
        ITEMS.clear();
    }
}
