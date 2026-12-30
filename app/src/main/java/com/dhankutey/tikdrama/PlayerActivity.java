package com.dhankutey.tikdrama;

import android.app.Activity;
import android.net.Uri;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.*;

public class PlayerActivity extends Activity {
    private final List<Uri> list = new ArrayList<>();
    private VideoView video;
    private int index, position;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        JSONObject p = Library.find(this, getIntent().getStringExtra("id"));
        String first = getIntent().getStringExtra("video");
        if (p != null) {
            JSONArray v = p.optJSONArray("videos");
            for (int i = 0; i < v.length(); i++) {
                JSONObject o = v.optJSONObject(i);
                if (!o.has("uri")) continue;
                if (o.optString("id").equals(first)) index = list.size();
                list.add(Uri.parse(o.optString("uri")));
            }
        }
        if (list.isEmpty()) { finish(); return; }
        FrameLayout root = new FrameLayout(this);
        video = new VideoView(this);
        root.addView(video, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        MediaController mc = new MediaController(this);
        mc.setAnchorView(video);
        mc.setPrevNextListeners(x -> play(index + 1), x -> play(index - 1));
        video.setMediaController(mc);
        video.setOnCompletionListener(m -> play(index + 1));
        video.setOnErrorListener((m, w, e) -> { Toast.makeText(this, "Can't play this video", Toast.LENGTH_SHORT).show(); play(index + 1); return true; });
        setContentView(root);
        play(index);
    }
    private void play(int i) {
        if (i < 0) return;
        if (i >= list.size()) { finish(); return; }
        index = i;
        video.setVideoURI(list.get(i));
        video.start();
    }
    @Override protected void onPause() { super.onPause(); if (video != null) position = video.getCurrentPosition(); }
    @Override protected void onResume() { super.onResume(); if (video != null && position > 0) { video.seekTo(position); video.start(); } }
}
