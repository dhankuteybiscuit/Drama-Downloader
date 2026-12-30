package com.dhankutey.tikdrama;

import android.content.Context;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;

/** All playlists, kept in one small JSON file. */
final class Library {
    static synchronized JSONArray read(Context c) {
        try {
            return new JSONArray(new String(Files.readAllBytes(new File(c.getFilesDir(), "library.json").toPath()), StandardCharsets.UTF_8));
        } catch (Exception e) { return new JSONArray(); }
    }
    private static void write(Context c, JSONArray a) throws IOException {
        File tmp = new File(c.getFilesDir(), "library.tmp");
        Files.write(tmp.toPath(), a.toString().getBytes(StandardCharsets.UTF_8));
        Files.move(tmp.toPath(), new File(c.getFilesDir(), "library.json").toPath(), StandardCopyOption.REPLACE_EXISTING);
    }
    static synchronized JSONObject find(Context c, String id) {
        JSONArray a = read(c);
        for (int i = 0; i < a.length(); i++)
            if (a.optJSONObject(i).optString("id").equals(id)) return a.optJSONObject(i);
        return null;
    }
    /** Replace or add a playlist, keeping files already downloaded. */
    static synchronized void save(Context c, JSONObject p) throws Exception {
        JSONArray a = read(c), out = new JSONArray();
        JSONObject old = find(c, p.getString("id"));
        if (old != null) {
            JSONArray now = p.getJSONArray("videos"), before = old.getJSONArray("videos");
            for (int i = 0; i < now.length(); i++)
                for (int j = 0; j < before.length(); j++) {
                    JSONObject n = now.getJSONObject(i), b = before.getJSONObject(j);
                    if (n.getString("id").equals(b.getString("id")) && b.has("uri")) n.put("uri", b.getString("uri"));
                }
        }
        out.put(p);
        for (int i = 0; i < a.length(); i++)
            if (!a.getJSONObject(i).getString("id").equals(p.getString("id"))) out.put(a.getJSONObject(i));
        write(c, out);
    }
    static synchronized void setUri(Context c, String playlist, String video, String uri) throws Exception {
        JSONArray a = read(c);
        for (int i = 0; i < a.length(); i++) {
            JSONObject p = a.getJSONObject(i);
            if (!p.getString("id").equals(playlist)) continue;
            JSONArray v = p.getJSONArray("videos");
            for (int j = 0; j < v.length(); j++)
                if (v.getJSONObject(j).getString("id").equals(video)) v.getJSONObject(j).put("uri", uri);
        }
        write(c, a);
    }
    static synchronized void remove(Context c, String id) throws Exception {
        JSONArray a = read(c), out = new JSONArray();
        for (int i = 0; i < a.length(); i++)
            if (!a.getJSONObject(i).getString("id").equals(id)) out.put(a.getJSONObject(i));
        write(c, out);
    }
    static File cover(Context c, String id) { return new File(c.getFilesDir(), "cover_" + id.replaceAll("\\D", "") + ".img"); }
}
