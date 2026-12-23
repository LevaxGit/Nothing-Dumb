package com.nothing.dumb.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.View;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Built-in weather app using Open-Meteo (no API key, manual city choice):
 *   tabs: NOW / HOURLY / 7 DAYS switched with left/right; city search has its
 *         own screens.
 *   main: current conditions + next 3 days; center = refresh; menu = options;
 *         back = exit
 *   hourly: next 24 hours, up/down selects; center = refresh;
 *         menu = options; back = now
 *   forecast: 7-day list; center = refresh; menu = Change city / Refresh /
 *             Back / Exit; back = main
 *   city search: multi-tap typing (0 or hold center = space), center = search,
 *         menu = backspace, back = cancel; results list uses up/down + center
 *         to pick a city.
 *
 * The last forecast is cached in SharedPreferences so it still shows offline.
 */
public class WeatherView extends View implements LocalApps.Local {

    private static final int HEADER_H = 34, BAR_H = 26;
    private static final long STALE_MS = 30 * 60 * 1000L;

    private static final int SCREEN_MAIN = 0;
    private static final int SCREEN_FORECAST = 1;
    private static final int SCREEN_CITY_EDIT = 2;
    private static final int SCREEN_CITY_RESULTS = 3;
    private static final int SCREEN_HOURLY = 4;

    private static final int HOURLY_TOP = 48;
    private static final int HOURLY_ROW_H = 27;
    private static final int HOURLY_MAX = 24;

    private static final String PREFS = "nothing_weather";

    /** Multi-tap character sets (English), indexed by digit 0..9. */
    private static final String[] SETS_EN = {
            "0", ".,!?", "abc", "def", "ghi", "jkl", "mno", "pqrs",
            "tuv", "wxyz"
    };

    /** Multi-tap character sets (Russian ЙЦУКЕН multi-tap). */
    private static final String[] SETS_RU = {
            "0", ".,!?", "абвг", "дежз", "ийкл", "мноп", "рсту",
            "фхцч", "шщъы", "ьэюя"
    };

    /** Digit 0 in city search: first tap = space, cycle again = digit 0. */
    private static final String CITY_ZERO_SET = " 0";

    private static final String[] WEEKDAYS = {
            "SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT"
    };

    private static final long COMMIT_MS = 1000;

    private static class City {
        String name = "", country = "", admin = "";
        double lat, lon;
    }

    private static class Current {
        double temp, feels, wind;
        int humidity, code;
    }

    private static class Day {
        String date = "";
        int code;
        double tmax, tmin;
        int precip;
    }

    private static class Hour {
        String time = "";
        int code;
        double temp;
        int precip;
    }

    private static class Forecast {
        Current cur;
        final List<Day> days = new ArrayList<>();
        final List<Hour> hours = new ArrayList<>();
        int utcOffsetSeconds = 0;
        long updatedAt;
    }

    private Runnable onClose;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final LocalMenu menu = new LocalMenu();

    private int screen = SCREEN_MAIN;

    private City city;
    private Forecast forecast;
    private long cacheTime = 0;
    private boolean lastError = false;
    private boolean fetching = false;
    private int weatherGen = 0;
    private int hourlySel = 0, hourlyScroll = 0;

    private List<City> cityResults = new ArrayList<>();
    private int citySel = 0, cityScroll = 0;
    private boolean searching = false;
    private int searchGen = 0;

    // city search typing state
    private int lang = 0;
    private final StringBuilder buf = new StringBuilder();
    private int cursor = 0;
    private boolean upper = false;
    private int pendingPos = -1;
    private String pendingSet = null;
    private int cycleIdx = 0;
    private long lastKeyTime = 0;
    private int lastDigit = -1;
    private boolean spaceDone = false;
    private boolean skipSearchUp = false;

    private final Runnable commitCycle = new Runnable() {
        @Override
        public void run() {
            pendingSet = null;
            pendingPos = -1;
            invalidate();
        }
    };

    public WeatherView(Context c) {
        this(c, null);
    }

    public WeatherView(Context c, AttributeSet a) {
        super(c, a);
        menu.attach(this);
        menu.setCallback(new LocalMenu.Callback() {
            @Override
            public void onSelect(int index, String item) {
                if (item.equals("Set city") || item.equals("Change city")
                        || item.equals("Search again")) {
                    openCityEditor();
                } else if (item.equals("Refresh")) {
                    refreshWeather(true);
                } else if (item.equals("Back")) {
                    screen = SCREEN_MAIN;
                    invalidate();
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

    private SharedPreferences prefs() {
        return getContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static String cityToJson(City c) {
        try {
            JSONObject o = new JSONObject();
            o.put("name", c.name);
            o.put("country", c.country);
            o.put("admin", c.admin);
            o.put("lat", c.lat);
            o.put("lon", c.lon);
            return o.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private static City cityFromJson(String raw) {
        if (raw == null || raw.isEmpty()) return null;
        try {
            JSONObject o = new JSONObject(raw);
            City c = new City();
            c.name = o.optString("name", "");
            c.country = o.optString("country", "");
            c.admin = o.optString("admin", "");
            c.lat = o.optDouble("lat", Double.NaN);
            c.lon = o.optDouble("lon", Double.NaN);
            if (c.name.trim().isEmpty() || Double.isNaN(c.lat)
                    || Double.isNaN(c.lon)) {
                return null;
            }
            return c;
        } catch (Exception e) {
            return null;
        }
    }

    // ---------------------------------------------------------------- lifecycle

    @Override
    public void open() {
        city = cityFromJson(prefs().getString("city", null));
        forecast = null;
        cacheTime = 0;
        lastError = false;
        if (city != null) {
            String raw = prefs().getString("cache_json", null);
            long t = prefs().getLong("cache_time", 0);
            if (raw != null && !raw.isEmpty()) {
                try {
                    forecast = parseForecast(raw, t);
                    cacheTime = t;
                } catch (Exception ignored) {
                }
            }
        }
        screen = SCREEN_MAIN;
        hourlySel = 0;
        hourlyScroll = 0;
        menu.close();
        searchGen++;
        searching = false;
        cityResults.clear();
        citySel = 0;
        cityScroll = 0;
        pendingSet = null;
        pendingPos = -1;
        spaceDone = false;
        skipSearchUp = false;
        handler.removeCallbacks(commitCycle);
        lang = SettingsStore.typingLanguage(getContext());
        setVisibility(VISIBLE);
        invalidate();
        if (city != null && (forecast == null
                || forecast.hours.isEmpty()
                || System.currentTimeMillis() - cacheTime > STALE_MS)) {
            refreshWeather(false);
        }
    }

    @Override
    public void close() {
        menu.close();
        handler.removeCallbacks(commitCycle);
        setVisibility(GONE);
    }

    private boolean isShowing() {
        return getVisibility() == VISIBLE && getWindowToken() != null;
    }

    private void toast(String msg) {
        if (isShowing()) {
            Toast.makeText(getContext(), msg, Toast.LENGTH_SHORT).show();
        }
    }

    // ---------------------------------------------------------------- network

    private static String httpGet(String urlStr) throws Exception {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(8000);
            conn.setRequestMethod("GET");
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("User-Agent", "NothingDumbLauncher/0.2");
            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                throw new java.io.IOException("HTTP " + code);
            }
            BufferedReader br = new BufferedReader(new InputStreamReader(
                    conn.getInputStream(), "UTF-8"));
            StringBuilder sb = new StringBuilder();
            char[] chunk = new char[4096];
            int n;
            while ((n = br.read(chunk)) > 0) {
                sb.append(chunk, 0, n);
            }
            br.close();
            return sb.toString();
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String forecastUrl(City c) {
        return "https://api.open-meteo.com/v1/forecast?latitude=" + c.lat
                + "&longitude=" + c.lon
                + "&current=temperature_2m,apparent_temperature,"
                + "relative_humidity_2m,weather_code,wind_speed_10m"
                + "&daily=weather_code,temperature_2m_max,temperature_2m_min,"
                + "precipitation_probability_max"
                + "&hourly=temperature_2m,weather_code,"
                + "precipitation_probability"
                + "&timezone=auto&forecast_days=7"
                + "&temperature_unit=celsius&wind_speed_unit=kmh";
    }

    private static Forecast parseForecast(String raw, long updatedAt)
            throws Exception {
        JSONObject root = new JSONObject(raw);
        JSONObject cur = root.optJSONObject("current");
        JSONObject daily = root.optJSONObject("daily");
        if (cur == null || daily == null) {
            throw new JSONException("Missing forecast sections");
        }
        Forecast f = new Forecast();
        f.updatedAt = updatedAt;
        f.cur = new Current();
        f.cur.temp = cur.getDouble("temperature_2m");
        f.cur.feels = cur.optDouble("apparent_temperature", f.cur.temp);
        f.cur.humidity = cur.optInt("relative_humidity_2m", 0);
        f.cur.code = cur.optInt("weather_code", -1);
        f.cur.wind = cur.optDouble("wind_speed_10m", 0);
        JSONArray times = daily.optJSONArray("time");
        JSONArray codes = daily.optJSONArray("weather_code");
        JSONArray tmax = daily.optJSONArray("temperature_2m_max");
        JSONArray tmin = daily.optJSONArray("temperature_2m_min");
        JSONArray precip = daily.optJSONArray("precipitation_probability_max");
        if (times == null || codes == null || tmax == null || tmin == null) {
            throw new JSONException("Missing daily forecast");
        }
        for (int i = 0; i < times.length(); i++) {
            Day d = new Day();
            d.date = times.optString(i, "");
            d.code = codes.optInt(i, -1);
            d.tmax = tmax.optDouble(i, 0);
            d.tmin = tmin.optDouble(i, 0);
            d.precip = precip != null ? precip.optInt(i, -1) : -1;
            f.days.add(d);
        }
        if (f.days.isEmpty()) throw new JSONException("No forecast days");
        f.utcOffsetSeconds = root.optInt("utc_offset_seconds", 0);
        JSONObject hourly = root.optJSONObject("hourly");
        if (hourly != null) {
            JSONArray hTime = hourly.optJSONArray("time");
            JSONArray hTemp = hourly.optJSONArray("temperature_2m");
            JSONArray hCode = hourly.optJSONArray("weather_code");
            JSONArray hPrec = hourly.optJSONArray("precipitation_probability");
            if (hTime != null && hTemp != null) {
                int n = Math.min(hTime.length(), hTemp.length());
                for (int i = 0; i < n; i++) {
                    if (hTime.isNull(i) || hTemp.isNull(i)) continue;
                    double t = hTemp.optDouble(i, Double.NaN);
                    if (Double.isNaN(t)) continue;
                    Hour h = new Hour();
                    h.time = hTime.optString(i, "");
                    h.temp = t;
                    h.code = (hCode != null && i < hCode.length()
                            && !hCode.isNull(i)) ? hCode.optInt(i, -1) : -1;
                    h.precip = (hPrec != null && i < hPrec.length()
                            && !hPrec.isNull(i)) ? hPrec.optInt(i, -1) : -1;
                    f.hours.add(h);
                }
            }
        }
        return f;
    }

    private static List<City> parseGeo(String raw) throws Exception {
        JSONObject root = new JSONObject(raw);
        JSONArray arr = root.optJSONArray("results");
        List<City> out = new ArrayList<>();
        if (arr != null) {
            for (int i = 0; i < arr.length() && out.size() < 6; i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                City c = new City();
                c.name = o.optString("name", "");
                c.country = o.optString("country", "");
                c.admin = o.optString("admin1", "");
                c.lat = o.optDouble("latitude", Double.NaN);
                c.lon = o.optDouble("longitude", Double.NaN);
                if (c.name.trim().isEmpty() || Double.isNaN(c.lat)
                        || Double.isNaN(c.lon)) {
                    continue;
                }
                out.add(c);
            }
        }
        return out;
    }

    private void refreshWeather(final boolean manual) {
        if (city == null || fetching) return;
        final City c = city;
        final int gen = ++weatherGen;
        fetching = true;
        invalidate();
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final String raw = httpGet(forecastUrl(c));
                    final long now = System.currentTimeMillis();
                    final Forecast parsed = parseForecast(raw, now);
                    handler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (gen != weatherGen) return;
                            fetching = false;
                            lastError = false;
                            forecast = parsed;
                            cacheTime = now;
                            try {
                                prefs().edit().putString("cache_json", raw)
                                        .putLong("cache_time", now).apply();
                            } catch (Exception ignored) {
                            }
                            if (manual) toast("Updated");
                            invalidate();
                        }
                    });
                } catch (Exception e) {
                    handler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (gen != weatherGen) return;
                            fetching = false;
                            lastError = true;
                            if (manual || forecast == null) {
                                toast(forecast == null
                                        ? "No connection"
                                        : "Offline - showing cached");
                            }
                            invalidate();
                        }
                    });
                }
            }
        }).start();
    }

    // ---------------------------------------------------------------- city search

    private void openCityEditor() {
        screen = SCREEN_CITY_EDIT;
        buf.setLength(0);
        cursor = 0;
        upper = false;
        pendingSet = null;
        pendingPos = -1;
        spaceDone = false;
        skipSearchUp = false;
        searching = false;
        searchGen++;
        handler.removeCallbacks(commitCycle);
        lang = SettingsStore.typingLanguage(getContext());
        invalidate();
    }

    private void searchCity() {
        if (searching) return;
        final String q = buf.toString().trim();
        if (q.isEmpty()) {
            toast("Type a city");
            return;
        }
        commitPending();
        final int gen = ++searchGen;
        final int langNow = lang;
        searching = true;
        invalidate();
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    String enc = URLEncoder.encode(q, "UTF-8").replace("+", "%20");
                    String url = "https://geocoding-api.open-meteo.com/v1/search?name="
                            + enc + "&count=6&language="
                            + (langNow == 1 ? "ru" : "en") + "&format=json";
                    final List<City> list = parseGeo(httpGet(url));
                    handler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (gen != searchGen) return;
                            searching = false;
                            if (screen != SCREEN_CITY_EDIT) {
                                invalidate();
                                return;
                            }
                            if (list.isEmpty()) {
                                toast("No matches");
                                invalidate();
                            } else {
                                cityResults = list;
                                citySel = 0;
                                cityScroll = 0;
                                screen = SCREEN_CITY_RESULTS;
                                invalidate();
                            }
                        }
                    });
                } catch (Exception e) {
                    handler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (gen != searchGen) return;
                            searching = false;
                            toast("Search failed - check connection");
                            invalidate();
                        }
                    });
                }
            }
        }).start();
    }

    private void pickCity(int idx) {
        if (idx < 0 || idx >= cityResults.size()) return;
        City c = cityResults.get(idx);
        city = c;
        forecast = null;
        cacheTime = 0;
        lastError = false;
        fetching = false;
        weatherGen++;
        cityResults.clear();
        searching = false;
        searchGen++;
        screen = SCREEN_MAIN;
        hourlySel = 0;
        hourlyScroll = 0;
        prefs().edit().putString("city", cityToJson(c))
                .remove("cache_json").remove("cache_time").apply();
        invalidate();
        refreshWeather(false);
    }

    private int cityVisibleRows() {
        return Math.max(1, (getHeight() - BAR_H - HEADER_H) / 34);
    }

    private void moveCitySel(int delta) {
        if (cityResults.isEmpty()) return;
        int next = Math.max(0, Math.min(cityResults.size() - 1, citySel + delta));
        if (next == citySel) return;
        citySel = next;
        int rows = cityVisibleRows();
        if (citySel < cityScroll) cityScroll = citySel;
        else if (citySel >= cityScroll + rows) cityScroll = citySel - rows + 1;
        invalidate();
    }

    // ---------------------------------------------------------------- hourly

    private static boolean isWeatherTab(int scr) {
        return scr == SCREEN_MAIN || scr == SCREEN_HOURLY
                || scr == SCREEN_FORECAST;
    }

    private static int tabIndex(int scr) {
        if (scr == SCREEN_HOURLY) return 1;
        if (scr == SCREEN_FORECAST) return 2;
        return 0;
    }

    private void switchTab(int dir) {
        int next = (tabIndex(screen) + dir + 3) % 3;
        if (next == 0) screen = SCREEN_MAIN;
        else if (next == 1) screen = SCREEN_HOURLY;
        else screen = SCREEN_FORECAST;
        invalidate();
    }

    /** Index of the first hourly entry at or after the city's current hour. */
    private static int hourlyStart(Forecast f) {
        if (f == null || f.hours.isEmpty()) return 0;
        Calendar cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        cal.setTimeInMillis(System.currentTimeMillis()
                + f.utcOffsetSeconds * 1000L);
        String now = String.format(Locale.US, "%04d-%02d-%02dT%02d:00",
                cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1,
                cal.get(Calendar.DAY_OF_MONTH),
                cal.get(Calendar.HOUR_OF_DAY));
        for (int i = 0; i < f.hours.size(); i++) {
            if (f.hours.get(i).time.compareTo(now) >= 0) return i;
        }
        return f.hours.size() - 1;
    }

    private int hourlyCount() {
        if (forecast == null || forecast.hours.isEmpty()) return 0;
        int start = hourlyStart(forecast);
        return Math.max(0, Math.min(HOURLY_MAX, forecast.hours.size() - start));
    }

    private int hourlyRows() {
        return Math.max(1, (getHeight() - BAR_H - HOURLY_TOP) / HOURLY_ROW_H);
    }

    private void moveHourlySel(int delta) {
        int count = hourlyCount();
        if (count <= 0) return;
        int next = Math.max(0, Math.min(count - 1, hourlySel + delta));
        if (next == hourlySel) return;
        hourlySel = next;
        int rows = hourlyRows();
        if (hourlySel < hourlyScroll) hourlyScroll = hourlySel;
        else if (hourlySel >= hourlyScroll + rows) hourlyScroll = hourlySel - rows + 1;
        invalidate();
    }

    // ---------------------------------------------------------------- typing

    private String[] sets() {
        return (lang == 1) ? SETS_RU : SETS_EN;
    }

    private void type(int d) {
        String set = (d == 0) ? CITY_ZERO_SET : sets()[d];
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

    private void commitPending() {
        pendingSet = null;
        pendingPos = -1;
    }

    private void backspace() {
        if (pendingPos >= 0) {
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

    private void handleBack() {
        if (screen == SCREEN_CITY_EDIT) {
            searchGen++;
            searching = false;
            spaceDone = false;
            skipSearchUp = false;
            commitPending();
            handler.removeCallbacks(commitCycle);
            screen = SCREEN_MAIN;
            invalidate();
        } else if (screen == SCREEN_CITY_RESULTS) {
            cityResults.clear();
            searching = false;
            screen = SCREEN_CITY_EDIT;
            invalidate();
        } else if (screen == SCREEN_FORECAST || screen == SCREEN_HOURLY) {
            screen = SCREEN_MAIN;
            invalidate();
        } else {
            if (onClose != null) onClose.run();
        }
    }

    private void handleMenuKey(int repeat) {
        if (screen == SCREEN_CITY_EDIT) {
            if (repeat <= 1) backspace();
            return;
        }
        if (repeat != 0) return;
        if (screen == SCREEN_FORECAST || screen == SCREEN_HOURLY) {
            menu.open(java.util.Arrays.asList(
                    "Change city", "Refresh", "Back", "Exit"));
            invalidate();
        } else if (screen == SCREEN_CITY_RESULTS) {
            menu.open(java.util.Arrays.asList("Search again", "Exit"));
            invalidate();
        } else if (city == null) {
            menu.open(java.util.Arrays.asList("Set city", "Exit"));
            invalidate();
        } else {
            menu.open(java.util.Arrays.asList("Change city", "Refresh", "Exit"));
            invalidate();
        }
    }

    @Override
    public boolean onKey(int keyCode, KeyEvent event) {
        // options menu takes over every key while open
        if (menu.isOpen()) return menu.onKey(keyCode);
        int repeat = event.getRepeatCount();
        switch (keyCode) {
            case KeyEvent.KEYCODE_BACK:
                if (repeat == 0) handleBack();
                return true;
            case KeyEvent.KEYCODE_MENU:
                handleMenuKey(repeat);
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (screen == SCREEN_CITY_EDIT) {
                    // hold center = space; tap searches on key-up
                    if (repeat == 0) {
                        skipSearchUp = false;
                        spaceDone = false;
                    } else if (!spaceDone && !skipSearchUp) {
                        insert(' ');
                        spaceDone = true;
                    }
                } else if (screen == SCREEN_CITY_RESULTS) {
                    // selection happens on key-up
                } else if (repeat == 0) {
                    if (city == null) {
                        // opened on key-down: swallow this press's key-up
                        openCityEditor();
                        skipSearchUp = true;
                    } else {
                        refreshWeather(true);
                    }
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                if (screen == SCREEN_CITY_RESULTS) moveCitySel(-1);
                else if (screen == SCREEN_HOURLY) moveHourlySel(-1);
                else if (screen == SCREEN_CITY_EDIT && repeat == 0) {
                    moveCursor(-cursor);
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (screen == SCREEN_CITY_RESULTS) moveCitySel(1);
                else if (screen == SCREEN_HOURLY) moveHourlySel(1);
                else if (screen == SCREEN_CITY_EDIT && repeat == 0) {
                    moveCursor(buf.length() - cursor);
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (screen == SCREEN_CITY_EDIT && repeat <= 2) moveCursor(-1);
                else if (isWeatherTab(screen) && repeat == 0) switchTab(-1);
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (screen == SCREEN_CITY_EDIT && repeat <= 2) moveCursor(1);
                else if (isWeatherTab(screen) && repeat == 0) switchTab(1);
                return true;
            case KeyEvent.KEYCODE_STAR:
                if (screen == SCREEN_CITY_EDIT) {
                    upper = !upper;
                    invalidate();
                }
                return true;
            case KeyEvent.KEYCODE_POUND:
                if (screen == SCREEN_CITY_EDIT && repeat == 0) cycleLanguage();
                return true;
        }
        if (screen == SCREEN_CITY_EDIT && keyCode >= KeyEvent.KEYCODE_0
                && keyCode <= KeyEvent.KEYCODE_9 && repeat == 0) {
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
        if (screen == SCREEN_CITY_EDIT) {
            if (skipSearchUp) {
                skipSearchUp = false;
                spaceDone = false;
            } else if (!spaceDone) {
                searchCity();
                spaceDone = false;
            } else {
                spaceDone = false;
            }
        } else if (screen == SCREEN_CITY_RESULTS) {
            pickCity(citySel);
        }
        return true;
    }

    // ---------------------------------------------------------------- helpers

    private static String fit(Paint p, String s, float maxW) {
        if (s == null) return "";
        if (p.measureText(s) <= maxW) return s;
        String t = s;
        while (t.length() > 1 && p.measureText(t + "\u2026") > maxW) {
            t = t.substring(0, t.length() - 1);
        }
        return t + "\u2026";
    }

    private static String clockLabel(long millis) {
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(millis);
        return String.format(Locale.US, "%02d:%02d",
                cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE));
    }

    private static int dayOfWeek(String date) {
        try {
            int y = Integer.parseInt(date.substring(0, 4));
            int m = Integer.parseInt(date.substring(5, 7));
            int d = Integer.parseInt(date.substring(8, 10));
            Calendar cal = Calendar.getInstance();
            cal.set(y, m - 1, d);
            return cal.get(Calendar.DAY_OF_WEEK);
        } catch (Exception e) {
            return -1;
        }
    }

    private static String dayLabel(String date, boolean today) {
        if (today) return "TODAY";
        int dow = dayOfWeek(date);
        return (dow < 1 || dow > 7) ? "--" : WEEKDAYS[dow - 1];
    }

    private static String dateLabel(String date) {
        try {
            return date.substring(8, 10) + "." + date.substring(5, 7);
        } catch (Exception e) {
            return "";
        }
    }

    private static String conditionText(int code) {
        if (code == 0) return "CLEAR";
        if (code == 1) return "MAINLY CLEAR";
        if (code == 2) return "PARTLY CLOUDY";
        if (code == 3) return "OVERCAST";
        if (code == 45 || code == 48) return "FOG";
        if (code >= 51 && code <= 57) return "DRIZZLE";
        if (code >= 61 && code <= 67) return "RAIN";
        if (code >= 71 && code <= 77) return "SNOW";
        if (code >= 80 && code <= 82) return "SHOWERS";
        if (code == 85 || code == 86) return "SNOW SHOWERS";
        if (code >= 95 && code <= 99) return "THUNDERSTORM";
        return "WEATHER";
    }

    private static int iconKind(int code) {
        if (code == 0) return 0;                       // sun
        if (code == 1 || code == 2) return 1;          // sun + cloud
        if (code == 3 || code < 0) return 2;           // cloud
        if (code == 45 || code == 48) return 3;        // fog
        if (code >= 51 && code <= 57) return 4;        // drizzle
        if ((code >= 61 && code <= 67) || (code >= 80 && code <= 82)) return 5;
        if ((code >= 71 && code <= 77) || code == 85 || code == 86) return 6;
        if (code >= 95 && code <= 99) return 7;        // storm
        return 2;
    }

    private static void drawSun(Canvas c, float cx, float cy, float r, Paint line) {
        c.drawCircle(cx, cy, r, line);
        for (int i = 0; i < 8; i++) {
            double a = Math.toRadians(i * 45);
            float ca = (float) Math.cos(a);
            float sa = (float) Math.sin(a);
            c.drawLine(cx + ca * (r + 2.8f), cy + sa * (r + 2.8f),
                    cx + ca * (r + 5.8f), cy + sa * (r + 5.8f), line);
        }
    }

    private static void drawCloud(Canvas c, float dx, float dy, float scale,
            Paint fill) {
        c.save();
        c.translate(dx, dy);
        c.scale(scale, scale);
        c.drawRoundRect(new RectF(-12, -3, 12, 5), 4, 4, fill);
        c.drawCircle(-5, -2, 5.2f, fill);
        c.drawCircle(2, -6, 6.8f, fill);
        c.drawCircle(8, -1, 4.2f, fill);
        c.restore();
    }

    private static void drawWeatherIcon(Canvas c, int code, float cx,
            float cy, float size) {
        int kind = iconKind(code);
        c.save();
        c.translate(cx, cy);
        float sc = size / 32f;
        c.scale(sc, sc);
        Paint white = Ui.fill(Ui.FG);
        Paint line = Ui.fill(Ui.FG);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(2.4f);
        line.setStrokeCap(Paint.Cap.ROUND);
        Paint red = Ui.fill(Ui.RED);
        switch (kind) {
            case 0:
                drawSun(c, 0, 0, 6.5f, line);
                break;
            case 1:
                drawSun(c, -5, -5, 4f, line);
                drawCloud(c, 4, 4, 0.78f, white);
                break;
            case 2:
                drawCloud(c, 0, -1, 1f, white);
                break;
            case 3:
                drawCloud(c, 0, -6, 0.8f, white);
                c.drawLine(-10, 6, 10, 6, line);
                c.drawLine(-7, 11, 7, 11, line);
                break;
            case 4:
                drawCloud(c, 0, -6, 0.82f, white);
                c.drawLine(-7, 6, -8, 9, line);
                c.drawLine(0, 6, -1, 9, line);
                c.drawLine(7, 6, 6, 9, line);
                break;
            case 5:
                drawCloud(c, 0, -6, 0.82f, white);
                c.drawLine(-7, 5, -9, 12, line);
                c.drawLine(0, 5, -2, 12, line);
                c.drawLine(7, 5, 5, 12, line);
                break;
            case 6:
                drawCloud(c, 0, -6, 0.82f, white);
                c.drawCircle(-7, 8, 1.8f, white);
                c.drawCircle(0, 11, 1.8f, white);
                c.drawCircle(7, 8, 1.8f, white);
                break;
            case 7:
                drawCloud(c, 0, -6, 0.82f, white);
                Path bolt = new Path();
                bolt.moveTo(2, 2);
                bolt.lineTo(-5, 9);
                bolt.lineTo(-1, 9);
                bolt.lineTo(-3, 14);
                bolt.lineTo(6, 7);
                bolt.lineTo(2, 7);
                bolt.lineTo(5, 2);
                bolt.close();
                c.drawPath(bolt, red);
                break;
        }
        c.restore();
    }

    private static void drawBigTemp(Canvas c, String num, int color, float cx,
            float baseline, float size) {
        Paint tp = Ui.text(size, color, Ui.NDOT);
        float numW = tp.measureText(num);
        float degR = size * 0.07f;
        Paint cp = Ui.text(size * 0.36f, color, Ui.NDOT);
        float cW = cp.measureText("C");
        float gap = size * 0.06f;
        float total = numW + gap + degR * 2 + gap * 0.5f + cW;
        float x = cx - total / 2f;
        c.drawText(num, x, baseline, tp);
        float dx = x + numW + gap + degR;
        float dy = baseline - size * 0.62f;
        Paint dp = Ui.fill(color);
        dp.setStyle(Paint.Style.STROKE);
        dp.setStrokeWidth(Math.max(1.4f, size * 0.045f));
        c.drawCircle(dx, dy, degR, dp);
        c.drawText("C", dx + degR + gap * 0.5f, baseline, cp);
    }

    // ---------------------------------------------------------------- drawing

    @Override
    protected void onDraw(Canvas c) {
        int W = getWidth();
        int H = getHeight();
        c.drawBitmap(Ui.background(W, H), 0, 0, null);
        if (screen == SCREEN_FORECAST) drawForecast(c, W, H);
        else if (screen == SCREEN_HOURLY) drawHourly(c, W, H);
        else if (screen == SCREEN_CITY_EDIT) drawCityEditor(c, W, H);
        else if (screen == SCREEN_CITY_RESULTS) drawCityResults(c, W, H);
        else drawMain(c, W, H);
        menu.draw(c, W, H);
    }

    /** NOW / HOURLY / 7 DAYS tab strip; active tab has a red marker. */
    private void drawTabs(Canvas c, int W, int active) {
        String[] labels = {"NOW", "HOURLY", "7 DAYS"};
        float[] cxs = {W / 6f, W / 2f, W * 5f / 6f};
        for (int i = 0; i < labels.length; i++) {
            Paint tp = Ui.text(11, i == active ? Ui.FG : Ui.DIM, Ui.NDOT);
            tp.setTextAlign(Paint.Align.CENTER);
            c.drawText(labels[i], cxs[i], 18, tp);
            if (i == active) {
                c.drawRoundRect(new RectF(cxs[i] - 16, 21.5f,
                        cxs[i] + 16, 24.5f), 1.5f, 1.5f, Ui.fill(Ui.RED));
            }
        }
        Ui.dottedLine(c, 6, 26, W - 6, 26, Ui.DIM);
    }

    private String statusText() {
        return lastError ? "OFFLINE"
                : (fetching ? "..." : (cacheTime > 0 ? clockLabel(cacheTime) : ""));
    }

    private void drawStatus(Canvas c, int W, int H) {
        String status = statusText();
        if (status.isEmpty()) return;
        Paint sp = Ui.text(8, lastError ? Ui.RED : Ui.DIM, null);
        sp.setTextAlign(Paint.Align.RIGHT);
        c.drawText(status, W - 18, H - 9, sp);
    }

    private void drawMain(Canvas c, int W, int H) {
        drawTabs(c, W, 0);

        if (city != null) {
            String label = city.name
                    + (city.country.isEmpty() ? "" : ", " + city.country);
            Paint cp = Ui.text(12, Ui.FG, null);
            cp.setTextAlign(Paint.Align.CENTER);
            c.drawText(fit(cp, label, W - 20), W / 2f, 45, cp);
        }

        if (city == null) {
            Paint np = Ui.text(13, Ui.FG, Ui.NDOT);
            np.setTextAlign(Paint.Align.CENTER);
            c.drawText("NO CITY", W / 2f, 118, np);
            Paint hp = Ui.text(10, Ui.DIM, null);
            hp.setTextAlign(Paint.Align.CENTER);
            c.drawText("SET A CITY TO SEE THE WEATHER", W / 2f, 143, hp);
            c.drawText("CENTER = CHOOSE CITY", W / 2f, 165, hp);
            c.drawText("\u2630 = OPTIONS", W / 2f, 187, hp);
        } else if (forecast == null) {
            Paint np = Ui.text(12, fetching ? Ui.DIM : Ui.FG, Ui.NDOT);
            np.setTextAlign(Paint.Align.CENTER);
            c.drawText(fetching ? "LOADING..." : "NO DATA", W / 2f, 132, np);
            if (!fetching) {
                Paint hp = Ui.text(10, Ui.DIM, null);
                hp.setTextAlign(Paint.Align.CENTER);
                c.drawText("CHECK CONNECTION", W / 2f, 157, hp);
                c.drawText("CENTER = RETRY", W / 2f, 177, hp);
            }
        } else {
            Forecast f = forecast;
            drawWeatherIcon(c, f.cur.code, W / 2f, 82, 42);
            drawBigTemp(c, String.valueOf(Math.round(f.cur.temp)), Ui.FG,
                    W / 2f, 152, 42);
            Paint cp = Ui.text(12, Ui.FG, Ui.NDOT);
            cp.setTextAlign(Paint.Align.CENTER);
            c.drawText(conditionText(f.cur.code), W / 2f, 173, cp);

            Day today = f.days.get(0);
            Paint hp = Ui.text(11, Ui.FG, null);
            hp.setTextAlign(Paint.Align.CENTER);
            c.drawText("H " + Math.round(today.tmax) + "\u00B0   L "
                    + Math.round(today.tmin) + "\u00B0", W / 2f, 191, hp);
            Paint fp = Ui.text(9, Ui.DIM, null);
            fp.setTextAlign(Paint.Align.CENTER);
            c.drawText("FEELS " + Math.round(f.cur.feels) + "\u00B0  HUM "
                    + f.cur.humidity + "%  " + Math.round(f.cur.wind) + " KM/H",
                    W / 2f, 205, fp);

            Ui.dottedLine(c, 6, 213, W - 6, 213, Ui.DIM);
            for (int n = 0; n < 3; n++) {
                int di = n + 1;
                if (di >= f.days.size()) break;
                Day d = f.days.get(di);
                float top = 213 + n * 24;
                if (n > 0) {
                    Ui.dottedLine(c, 10, top, W - 10, top, 0xFF333333);
                }
                Paint dp = Ui.text(10, Ui.FG, null);
                dp.setTextAlign(Paint.Align.LEFT);
                c.drawText(dayLabel(d.date, false), 10, top + 16, dp);
                drawWeatherIcon(c, d.code, 62, top + 12, 16);
                Paint qp = Ui.text(10, Ui.DIM, null);
                qp.setTextAlign(Paint.Align.LEFT);
                c.drawText(fit(qp, conditionText(d.code), W - 10 - 78 - 48),
                        78, top + 16, qp);
                Paint tpm = Ui.text(10, Ui.FG, null);
                tpm.setTextAlign(Paint.Align.RIGHT);
                c.drawText(Math.round(d.tmax) + "\u00B0/"
                        + Math.round(d.tmin) + "\u00B0", W - 10, top + 16, tpm);
            }
        }

        String footer;
        if (city == null) footer = "CITY";
        else if (fetching) footer = "LOADING";
        else footer = "REFRESH";
        Ui.softkeyBar(c, W, H, footer, null);
        drawStatus(c, W, H);
    }

    private void drawHourly(Canvas c, int W, int H) {
        drawTabs(c, W, 1);

        String cityLabel = city != null
                ? city.name + (city.country.isEmpty() ? "" : ", " + city.country)
                : "NO CITY";
        Paint cp = Ui.text(11, Ui.DIM, null);
        cp.setTextAlign(Paint.Align.CENTER);
        c.drawText(fit(cp, cityLabel, W - 20), W / 2f, 41, cp);

        int bottom = H - BAR_H;
        int rows = hourlyRows();
        if (forecast == null || forecast.hours.isEmpty()) {
            Paint np = Ui.text(12, fetching ? Ui.DIM : Ui.FG, Ui.NDOT);
            np.setTextAlign(Paint.Align.CENTER);
            c.drawText(fetching ? "LOADING..." : "NO HOURLY DATA",
                    W / 2f, 142, np);
            if (!fetching) {
                Paint hp = Ui.text(10, Ui.DIM, null);
                hp.setTextAlign(Paint.Align.CENTER);
                c.drawText(city == null ? "CENTER = CHOOSE CITY"
                        : "CENTER = REFRESH", W / 2f, 167, hp);
            }
        } else {
            Forecast f = forecast;
            int start = hourlyStart(f);
            int count = hourlyCount();
            if (hourlySel >= count) hourlySel = Math.max(0, count - 1);
            if (hourlySel < hourlyScroll) hourlyScroll = hourlySel;
            else if (hourlySel >= hourlyScroll + rows) {
                hourlyScroll = hourlySel - rows + 1;
            }
            int maxScroll = Math.max(0, count - rows);
            if (hourlyScroll > maxScroll) hourlyScroll = maxScroll;
            if (hourlyScroll < 0) hourlyScroll = 0;

            for (int i = hourlyScroll; i < count && i < hourlyScroll + rows; i++) {
                Hour h = f.hours.get(start + i);
                float top = HOURLY_TOP + (i - hourlyScroll) * HOURLY_ROW_H;
                boolean focused = (i == hourlySel);
                if (focused) {
                    Ui.dottedRect(c, new RectF(4, top + 1, W - 4,
                            top + HOURLY_ROW_H - 1), Ui.RED);
                } else if (i != hourlyScroll) {
                    Ui.dottedLine(c, 8, top, W - 8, top, 0xFF333333);
                }

                String tl;
                if (i == 0) {
                    tl = "NOW";
                } else if (h.time.length() >= 16) {
                    tl = h.time.substring(11, 16);
                } else {
                    tl = h.time;
                }
                Paint tp = Ui.text(10, focused ? Ui.RED : Ui.FG, Ui.NDOT);
                tp.setTextAlign(Paint.Align.LEFT);
                c.drawText(tl, 10, top + 16, tp);

                drawWeatherIcon(c, h.code, 62, top + HOURLY_ROW_H / 2f, 17);

                Paint cond = Ui.text(10, Ui.FG, null);
                cond.setTextAlign(Paint.Align.LEFT);
                boolean hasRain = h.precip > 0;
                c.drawText(fit(cond, conditionText(h.code), W - 10 - 42 - 78),
                        78, top + (hasRain ? 12 : 17), cond);
                if (hasRain) {
                    Paint rp = Ui.text(8, Ui.DIM, null);
                    rp.setTextAlign(Paint.Align.LEFT);
                    c.drawText("RAIN " + h.precip + "%", 78, top + 23, rp);
                }

                Paint temp = Ui.text(11, Ui.FG, null);
                temp.setTextAlign(Paint.Align.RIGHT);
                c.drawText(Math.round(h.temp) + "\u00B0",
                        W - 10, top + 17, temp);
            }
        }
        Ui.softkeyBar(c, W, H, fetching ? "LOADING" : "REFRESH", null);
        drawStatus(c, W, H);
    }

    private void drawForecast(Canvas c, int W, int H) {
        drawTabs(c, W, 2);

        String cityLabel = city != null
                ? city.name + (city.country.isEmpty() ? "" : ", " + city.country)
                : "NO CITY";
        Paint cp = Ui.text(11, Ui.DIM, null);
        cp.setTextAlign(Paint.Align.CENTER);
        c.drawText(fit(cp, cityLabel, W - 20), W / 2f, 41, cp);

        int top0 = 46;
        int bottom = H - BAR_H;
        if (forecast == null) {
            Paint np = Ui.text(12, fetching ? Ui.DIM : Ui.FG, Ui.NDOT);
            np.setTextAlign(Paint.Align.CENTER);
            c.drawText(fetching ? "LOADING..." : "NO FORECAST DATA",
                    W / 2f, 145, np);
            if (!fetching) {
                Paint hp = Ui.text(10, Ui.DIM, null);
                hp.setTextAlign(Paint.Align.CENTER);
                c.drawText("CENTER = REFRESH", W / 2f, 170, hp);
            }
        } else {
            Forecast f = forecast;
            int count = Math.min(7, f.days.size());
            int rowH = Math.max(22, Math.min(34, (bottom - top0) / 7));
            for (int i = 0; i < count; i++) {
                Day d = f.days.get(i);
                float top = top0 + i * rowH;
                if (i > 0) {
                    Ui.dottedLine(c, 8, top, W - 8, top, 0xFF333333);
                }
                Paint ld = Ui.text(10, Ui.FG, null);
                ld.setTextAlign(Paint.Align.LEFT);
                c.drawText(dayLabel(d.date, i == 0), 10, top + rowH * 0.48f, ld);
                Paint dd = Ui.text(8, Ui.DIM, null);
                dd.setTextAlign(Paint.Align.LEFT);
                c.drawText(dateLabel(d.date), 10, top + rowH - 6, dd);

                drawWeatherIcon(c, d.code, 64, top + rowH / 2f, rowH - 12);

                Paint cp2 = Ui.text(11, Ui.FG, null);
                cp2.setTextAlign(Paint.Align.LEFT);
                c.drawText(fit(cp2, conditionText(d.code), W - 10 - 82 - 64),
                        82, top + rowH * 0.5f, cp2);
                if (d.precip > 0) {
                    Paint pp = Ui.text(8, Ui.DIM, null);
                    pp.setTextAlign(Paint.Align.LEFT);
                    c.drawText("RAIN " + d.precip + "%", 82, top + rowH - 5, pp);
                }
                Paint tp = Ui.text(11, Ui.FG, null);
                tp.setTextAlign(Paint.Align.RIGHT);
                c.drawText(Math.round(d.tmax) + "\u00B0 / "
                        + Math.round(d.tmin) + "\u00B0",
                        W - 10, top + rowH * 0.5f + 4, tp);
            }
        }
        Ui.softkeyBar(c, W, H, fetching ? "LOADING" : "REFRESH", null);
        drawStatus(c, W, H);
    }

    private void drawCityResults(Canvas c, int W, int H) {
        Paint th = Ui.text(14, Ui.FG, Ui.NDOT);
        th.setTextAlign(Paint.Align.CENTER);
        c.drawText("PICK CITY", W / 2f, 20, th);
        Ui.dottedLine(c, 6, 26, W - 6, 26, Ui.DIM);

        int rowH = 34;
        int rows = cityVisibleRows();
        for (int i = cityScroll;
                i < cityResults.size() && i < cityScroll + rows; i++) {
            City g = cityResults.get(i);
            float top = HEADER_H + (i - cityScroll) * rowH;
            boolean focused = (i == citySel);
            if (focused) {
                c.drawRect(0, top, W, top + rowH, Ui.fill(Ui.FG));
            } else {
                Ui.dottedLine(c, 6, top, W - 6, top, 0xFF333333);
            }
            Paint np = Ui.text(12, focused ? Ui.BG : Ui.FG, null);
            np.setTextAlign(Paint.Align.LEFT);
            c.drawText(fit(np, g.name, W - 20), 10, top + 15, np);
            String sub = (g.admin.isEmpty() || g.admin.equalsIgnoreCase(g.name))
                    ? g.country : g.admin + ", " + g.country;
            if (!sub.isEmpty()) {
                Paint sp = Ui.text(9, focused ? 0xFF333333 : Ui.DIM, null);
                sp.setTextAlign(Paint.Align.LEFT);
                c.drawText(fit(sp, sub, W - 20), 10, top + 28, sp);
            }
        }
        Ui.softkeyBar(c, W, H, "SELECT", null);
    }

    /** Greedy word-wrap of the search buffer; lines + their start indexes. */
    private void wrap(Paint p, float maxW, List<String> lines,
            List<Integer> starts) {
        lines.clear();
        starts.clear();
        int i = 0;
        int n = buf.length();
        while (i <= n) {
            int lineStart = i;
            StringBuilder line = new StringBuilder();
            float x = 0;
            while (i < n) {
                int wordEnd = i;
                while (wordEnd < n && buf.charAt(wordEnd) != ' ') {
                    wordEnd++;
                }
                if (wordEnd == i) wordEnd = i + 1; // single space
                String word = buf.substring(i, Math.min(wordEnd, n));
                float w = p.measureText(word);
                if (x > 0 && x + w > maxW && line.length() > 0) {
                    break;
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
            if (i >= n) break;
        }
        if (lines.isEmpty()) {
            lines.add("");
            starts.add(0);
        }
    }

    private void drawCityEditor(Canvas c, int W, int H) {
        Paint th = Ui.text(14, Ui.FG, Ui.NDOT);
        th.setTextAlign(Paint.Align.LEFT);
        c.drawText("SET CITY", 10, 20, th);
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

        if (buf.length() == 0) {
            Paint h1 = Ui.text(12, Ui.DIM, Ui.NDOT);
            h1.setTextAlign(Paint.Align.CENTER);
            c.drawText("TYPE A CITY", W / 2f, 95, h1);
            Paint h2 = Ui.text(10, Ui.DIM, null);
            h2.setTextAlign(Paint.Align.CENTER);
            c.drawText("0 OR HOLD OK = SPACE", W / 2f, 118, h2);
        }

        Paint tp = Ui.text(13, Ui.FG, null);
        List<String> lines = new ArrayList<>();
        List<Integer> starts = new ArrayList<>();
        wrap(tp, W - 24, lines, starts);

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
                    c.drawRect(x, y - 13, x + 3, y + 3, Ui.fill(Ui.RED));
                }
                if (j < line.length()) {
                    if (idx == pendingPos) {
                        float cw = tp.measureText(String.valueOf(line.charAt(j)));
                        c.drawRect(x, y + 3, x + cw, y + 5, Ui.fill(Ui.RED));
                    }
                    c.drawText(String.valueOf(line.charAt(j)), x, y, tp);
                    x += tp.measureText(String.valueOf(line.charAt(j)));
                }
            }
        }

        Ui.softkeyBar(c, W, H, searching ? "..." : "SEARCH", null);
    }
}
