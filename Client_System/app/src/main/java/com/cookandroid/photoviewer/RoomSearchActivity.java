package com.cookandroid.photoviewer;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class RoomSearchActivity extends AppCompatActivity {
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final List<PhotoPost> scenes = new ArrayList<>();
    private String target;
    private String label;
    private int position;
    private TextView heading, seen, caption;
    private ImageView image;
    private Button older, newer, retry;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_room_search);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.roomMain), (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        target = getIntent().getStringExtra("target_class");
        if (target == null || target.isEmpty()) { finish(); return; }
        label = target;
        for (String item : getResources().getStringArray(R.array.object_classes)) {
            if (item.endsWith("(" + target + ")")) {
                label = item.substring(0, item.lastIndexOf('(')).trim();
                break;
            }
        }
        heading = findViewById(R.id.roomHeading);
        seen = findViewById(R.id.roomSeen);
        caption = findViewById(R.id.roomCaption);
        image = findViewById(R.id.roomImage);
        older = findViewById(R.id.roomOlder);
        newer = findViewById(R.id.roomNewer);
        retry = findViewById(R.id.roomRetry);
        findViewById(R.id.roomHome).setOnClickListener(v -> finish());
        findViewById(R.id.roomCamera).setOnClickListener(v -> {
            startActivity(new Intent(this, CameraSearchActivity.class).putExtra("target_class", target));
            finish();
        });
        older.setOnClickListener(v -> { if (position + 1 < scenes.size()) { position++; showScene(); } });
        newer.setOnClickListener(v -> { if (position > 0) { position--; showScene(); } });
        retry.setOnClickListener(v -> requestHistory());
        requestHistory();
    }

    private void requestHistory() {
        if (android.os.Build.VERSION.SDK_INT >= 37 && checkSelfPermission(
                "android.permission.ACCESS_LOCAL_NETWORK") != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            heading.setText("기록을 불러오려면 네트워크 접근을 허용해 주세요.");
            requestPermissions(new String[]{"android.permission.ACCESS_LOCAL_NETWORK"}, 100);
            return;
        }
        heading.setText(label + " · 마지막 장면을 찾고 있어요.");
        seen.setText("CCTV 발견 기록 확인 중…");
        caption.setText("");
        image.setImageDrawable(null);
        image.setVisibility(View.GONE);
        older.setVisibility(View.GONE);
        newer.setVisibility(View.GONE);
        findViewById(R.id.roomCamera).setVisibility(View.GONE);
        retry.setVisibility(View.GONE);
        executor.execute(() -> {
            try {
                JSONArray records = new JSONArray(readJson(BuildConfig.PHOTO_BASE_URL
                        + "/api_root/Post/?source_type=cctv&object_class=" + Uri.encode(target)));
                List<PhotoPost> loaded = new ArrayList<>();
                // The API orders by this class's last-seen time; only its retained three scenes are needed.
                for (int i = 0; i < records.length() && loaded.size() < 3; i++) {
                    JSONObject post = records.getJSONObject(i);
                    if (!"cctv".equals(post.optString("source_type"))) continue;
                    String address = post.optString("image");
                    if (address.isEmpty() || address.equals("null")) continue;
                    HttpURLConnection connection = connect(address);
                    try {
                        if (connection.getResponseCode() != 200) throw new IOException("Image HTTP " + connection.getResponseCode());
                        Bitmap bitmap;
                        try (InputStream stream = connection.getInputStream()) { bitmap = BitmapFactory.decodeStream(stream); }
                        if (bitmap == null) throw new IOException("사진을 읽을 수 없습니다.");
                        loaded.add(new PhotoPost(post.getLong("id"), post.getLong("author"),
                                post.optString("title"), post.optString("text"), post.optString("published_date"),
                                address, bitmap, "cctv", post.optString("last_seen_at"), post.optJSONArray("objects")));
                    } finally { connection.disconnect(); }
                }
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    scenes.clear(); scenes.addAll(loaded); position = 0;
                    if (scenes.isEmpty()) {
                        heading.setText(label + " · 아직 발견한 기록이 없어요.");
                        seen.setText("아직 CCTV에서 발견한 기록이 없어요.");
                        caption.setText("휴대폰 카메라로 주변을 직접 찾아보세요.");
                        findViewById(R.id.roomCamera).setVisibility(View.VISIBLE);
                        retry.setVisibility(View.VISIBLE);
                    } else showScene();
                });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    heading.setText("기록을 불러오지 못했어요.");
                    seen.setText("서버 연결을 확인하고 다시 시도해 주세요.");
                    caption.setText("연결 오류: " + error.getMessage());
                    retry.setVisibility(View.VISIBLE);
                });
            }
        });
    }

    private void showScene() {
        PhotoPost post = scenes.get(position);
        heading.setText(position == 0 ? "마지막으로 여기에서 발견했어요." : "이전에는 여기에서 발견했어요.");
        image.setImageBitmap(post.highlightedImage(target));
        image.setVisibility(View.VISIBLE);
        seen.setText((position == 0 ? "마지막 발견 · " : "이전 발견 · ") + post.formattedSeenAt(target));
        caption.setText("CCTV · " + (position + 1) + " / " + scenes.size() + " 장면 · 기록 #" + post.id
                + "\n" + post.title + "\n마지막으로 발견한 장소예요. 이 주변을 찾아보세요.");
        older.setVisibility(scenes.size() > 1 ? View.VISIBLE : View.GONE);
        older.setEnabled(position + 1 < scenes.size());
        newer.setVisibility(position > 0 ? View.VISIBLE : View.GONE);
    }

    private HttpURLConnection connect(String address) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setConnectTimeout(10000); connection.setReadTimeout(10000);
        if (address.startsWith(BuildConfig.PHOTO_BASE_URL + "/")) {
            String token = BuildConfig.PHOTO_API_TOKEN.trim();
            if (!token.isEmpty()) connection.setRequestProperty("Authorization", "Token " + token);
        }
        return connection;
    }

    private String readJson(String address) throws IOException {
        HttpURLConnection connection = connect(address);
        connection.setRequestProperty("Accept", "application/json");
        try {
            if (connection.getResponseCode() != 200) throw new IOException("API HTTP " + connection.getResponseCode());
            StringBuilder json = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(connection.getInputStream(), "UTF-8"))) {
                String line;
                while ((line = reader.readLine()) != null) json.append(line);
            }
            return json.toString();
        } finally { connection.disconnect(); }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code == 100) {
            if (results.length > 0 && results[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) requestHistory();
            else { seen.setText("네트워크 접근을 허용한 뒤 다시 시도해 주세요."); retry.setVisibility(View.VISIBLE); }
        }
    }

    @Override
    protected void onDestroy() { executor.shutdownNow(); super.onDestroy(); }
}
