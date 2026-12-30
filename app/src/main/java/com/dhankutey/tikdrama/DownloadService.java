package com.dhankutey.tikdrama;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.webkit.CookieManager;
import org.json.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;

public class DownloadService extends Service {
    static volatile String status = "{}";
    static final Set<String> cancelled = ConcurrentHashMap.newKeySet();
    private final ExecutorService queue = Executors.newSingleThreadExecutor();
    private int jobs = 0;
    private PowerManager.WakeLock lock;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel("dl", "Downloads", NotificationManager.IMPORTANCE_LOW));
        lock = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "tikdrama:dl");
        lock.setReferenceCounted(false);
    }

    private Notification note(String text) {
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, "dl").setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle("TikDrama").setContentText(text).setContentIntent(open).setOnlyAlertOnce(true).build();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        startForeground(1, note("Downloading…"));
        if (intent == null || intent.getStringExtra("id") == null) { if (jobs == 0) stopSelf(); return START_NOT_STICKY; }
        String id = intent.getStringExtra("id"), ua = intent.getStringExtra("ua");
        cancelled.remove(id);
        jobs++;
        lock.acquire(6 * 60 * 60 * 1000L);
        queue.execute(() -> {
            run(id, ua);
            new Handler(Looper.getMainLooper()).post(() -> {
                if (--jobs == 0) { lock.release(); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); }
            });
        });
        return START_NOT_STICKY;
    }

    private void run(String id, String ua) {
        try {
            JSONObject p = Library.find(this, id);
            if (p == null) return;
            saveCover(p, ua);
            JSONArray v = p.getJSONArray("videos");
            int failed = 0;
            for (int i = 0; i < v.length() && !cancelled.contains(id); i++) {
                JSONObject item = v.getJSONObject(i);
                report(id, i + 1, v.length(), failed, false);
                if (item.has("uri") && exists(item.getString("uri"))) continue;
                try {
                    Uri uri = saveVideo(p.getString("title"), i + 1, item, ua);
                    Library.setUri(this, id, item.getString("id"), uri.toString());
                } catch (Exception e) { failed++; }
            }
            report(id, v.length(), v.length(), failed, true);
        } catch (Exception e) {
            report(id, 0, 0, 1, true);
        }
    }

    private void report(String id, int n, int total, int failed, boolean done) {
        try {
            status = new JSONObject().put("id", id).put("n", n).put("total", total).put("failed", failed).put("done", done).toString();
        } catch (JSONException ignored) { }
        if (!done) getSystemService(NotificationManager.class).notify(1, note("Video " + n + " of " + total));
    }

    private boolean exists(String uri) {
        try (ParcelFileDescriptor f = getContentResolver().openFileDescriptor(Uri.parse(uri), "r")) { return f != null; }
        catch (Exception e) { return false; }
    }

    static boolean trusted(String url) {
        Uri u = Uri.parse(url);
        String h = u.getHost();
        if (!"https".equals(u.getScheme()) || h == null) return false;
        for (String d : new String[]{"tiktok.com", "tiktokcdn.com", "tiktokcdn-us.com", "tiktokcdn-eu.com", "tiktokv.com", "tiktokv.us", "byteoversea.com", "ibytedtos.com", "muscdn.com"})
            if (h.equals(d) || h.endsWith("." + d)) return true;
        return false;
    }

    private HttpURLConnection open(String url, String ua) throws IOException {
        for (int hop = 0; hop < 6; hop++) {
            if (!trusted(url)) throw new IOException("Unexpected host");
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(20000);
            c.setReadTimeout(30000);
            c.setRequestProperty("User-Agent", ua);
            c.setRequestProperty("Referer", "https://www.tiktok.com/");
            String cookie = CookieManager.getInstance().getCookie(url);
            if (cookie != null) c.setRequestProperty("Cookie", cookie);
            int code = c.getResponseCode();
            if (code == 200) return c;
            String next = c.getHeaderField("Location");
            c.disconnect();
            if (code < 300 || code > 399 || next == null) throw new IOException("HTTP " + code);
            url = new URL(new URL(url), next).toString();
        }
        throw new IOException("Too many redirects");
    }

    private void saveCover(JSONObject p, String ua) {
        File f = Library.cover(this, p.optString("id"));
        try {
            HttpURLConnection c = open(p.getString("cover"), ua);
            try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(f)) { copy(in, out); }
        } catch (Exception ignored) { }
    }

    private Uri saveVideo(String title, int number, JSONObject item, String ua) throws Exception {
        String folder = title.replaceAll("[\\\\/:*?\"<>|.\\p{Cntrl}]", " ").trim();
        if (folder.length() > 60) folder = folder.substring(0, 60).trim();
        if (folder.isEmpty()) folder = "Playlist";
        HttpURLConnection c = open(item.getString("url"), ua);
        String type = c.getContentType();
        if (type != null && type.startsWith("text/")) throw new IOException("Not a video");
        ContentValues cv = new ContentValues();
        cv.put(MediaStore.MediaColumns.DISPLAY_NAME, String.format(Locale.US, "%03d_%s.mp4", number, item.getString("id")));
        cv.put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4");
        cv.put(MediaStore.MediaColumns.RELATIVE_PATH, "Movies/TikDrama/" + folder);
        cv.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri uri = getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cv);
        if (uri == null) throw new IOException("Cannot create file");
        try {
            try (InputStream in = c.getInputStream(); OutputStream out = getContentResolver().openOutputStream(uri)) {
                long size = copy(in, out), expected = c.getContentLengthLong();
                if (size == 0 || (expected > 0 && size != expected)) throw new IOException("Incomplete");
            }
            ContentValues done = new ContentValues();
            done.put(MediaStore.MediaColumns.IS_PENDING, 0);
            getContentResolver().update(uri, done, null, null);
            return uri;
        } catch (Exception e) {
            getContentResolver().delete(uri, null, null);
            throw e;
        }
    }

    private static long copy(InputStream in, OutputStream out) throws IOException {
        byte[] b = new byte[65536];
        long total = 0;
        for (int n; (n = in.read(b)) > 0; ) { out.write(b, 0, n); total += n; }
        return total;
    }
}
