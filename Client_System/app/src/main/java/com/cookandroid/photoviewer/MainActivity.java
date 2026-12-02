package com.cookandroid.photoviewer;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.RecyclerView;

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

import android.view.View;
import android.net.Uri;

import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Spinner;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import androidx.recyclerview.widget.GridLayoutManager;

public class MainActivity extends AppCompatActivity {

    private final String siteUrl = BuildConfig.PHOTO_BASE_URL;
    private final ExecutorService executor =
            Executors.newSingleThreadExecutor();

    private TextView textView;
    private Button loadButton;
    private RecyclerView recyclerView;

    private android.widget.AutoCompleteTextView objectSearch;
    private Spinner sourceSpinner;
    private String selectedClass = "";
    private String selectedSource = "cctv";

    private final List<PhotoPost> allPosts = new ArrayList<>();
    private boolean showSavedOnly = false;
    private boolean latestFirst = true;

    private long currentUserId = -1;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_main);

        ViewCompat.setOnApplyWindowInsetsListener(
                findViewById(R.id.main), (v, insets) -> {
                    Insets bars = insets.getInsets(
                            WindowInsetsCompat.Type.systemBars()
                    );
                    v.setPadding(
                            bars.left, bars.top,
                            bars.right, bars.bottom
                    );
                    return insets;
                }
        );

        textView = findViewById(R.id.textView);
        loadButton = findViewById(R.id.btn_load);
        recyclerView = findViewById(R.id.recyclerView);

        recyclerView.setLayoutManager(
                new GridLayoutManager(this, 2)
        );

        findViewById(R.id.btnAllPosts).setOnClickListener(v -> {
            showSavedOnly = false;
            displayPosts();
        });

        findViewById(R.id.btnSavedPosts).setOnClickListener(v -> {
            showSavedOnly = true;
            displayPosts();
        });

        loadButton.setOnClickListener(v -> {
            if (android.os.Build.VERSION.SDK_INT >= 37
                    && checkSelfPermission(
                    "android.permission.ACCESS_LOCAL_NETWORK"
            ) != android.content.pm.PackageManager.PERMISSION_GRANTED) {

                requestPermissions(
                        new String[]{
                                "android.permission.ACCESS_LOCAL_NETWORK"
                        },
                        100
                );
                return;
            }

            String target = readSelectedClass();
            if (target == null) return;
            selectedClass = target;
            selectedSource = new String[]{"cctv", "phone", ""}[sourceSpinner.getSelectedItemPosition()];
            downloadImages();
        });

        objectSearch = findViewById(R.id.objectSearch);
        objectSearch.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_dropdown_item_1line,
                getResources().getStringArray(R.array.object_classes)));
        objectSearch.setOnClickListener(v -> objectSearch.showDropDown());
        findViewById(R.id.btn_camera).setOnClickListener(v -> {
            String target = readSelectedClass();
            if (target == null) return;
            android.content.Intent intent = new android.content.Intent(this, CameraSearchActivity.class);
            intent.putExtra("target_class", target);
            startActivity(intent);
        });
        sourceSpinner = findViewById(R.id.spinnerSource);
        sourceSpinner.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item,
                new String[]{"CCTV", "Phone Camera", "전체"}));

        Spinner sortSpinner = findViewById(R.id.spinnerSort);

        ArrayAdapter<String> sortAdapter = new ArrayAdapter<>(
                this,
                R.layout.item_sort_selected,
                new String[]{"최신순", "오래된순"}
        );

        sortAdapter.setDropDownViewResource(
                android.R.layout.simple_spinner_dropdown_item
        );

        sortSpinner.setAdapter(sortAdapter);

        sortSpinner.setOnItemSelectedListener(
                new AdapterView.OnItemSelectedListener() {
                    @Override
                    public void onItemSelected(
                            AdapterView<?> parent,
                            View view,
                            int position,
                            long id) {

                        latestFirst = position == 0;
                        displayPosts();
                    }

                    @Override
                    public void onNothingSelected(AdapterView<?> parent) {
                    }
                }
        );
    }
    private HttpURLConnection connect(String address)
            throws IOException {

        HttpURLConnection connection =
                (HttpURLConnection) new URL(address).openConnection();

        connection.setRequestMethod("GET");
        connection.setConnectTimeout(10000);
        connection.setReadTimeout(10000);
        if (address.startsWith(siteUrl + "/")) {
            String token = BuildConfig.PHOTO_API_TOKEN.trim();
            if (!token.isEmpty()) connection.setRequestProperty("Authorization", "Token " + token);
        }
        return connection;
    }

    private String readSelectedClass() {
        String value = normalizeClass(objectSearch.getText().toString());
        for (String item : getResources().getStringArray(R.array.object_classes)) {
            if (normalizeClass(item).equals(value)) {
                objectSearch.setError(null);
                return value;
            }
        }
        objectSearch.setError("지원하는 물건을 선택하거나 입력해 주세요.");
        return null;
    }

    private String normalizeClass(String value) {
        value = value.trim().toLowerCase(java.util.Locale.ROOT);
        int open = value.lastIndexOf('(');
        if (open >= 0 && value.endsWith(")")) value = value.substring(open + 1, value.length() - 1);
        switch (value) {
            case "병": return "bottle";
            case "휴대폰": case "핸드폰": case "phone": return "cell phone";
            case "노트북": return "laptop";
            case "컵": return "cup";
            case "책": return "book";
            case "꽃병": return "vase";
            default: return value;
        }
    }

    private void downloadImages() {
        loadButton.setEnabled(false);
        textView.setText("발견 기록 검색 중...");

        executor.execute(() -> {
            List<PhotoPost> images = new ArrayList<>();

            try {
                final long loadedUserId = fetchCurrentUserId();
                StringBuilder json = new StringBuilder();

                HttpURLConnection api =
                        connect(siteUrl + "/api_root/Post/?object_class="
                                + Uri.encode(selectedClass) + "&source_type=" + Uri.encode(selectedSource));

                api.setRequestProperty("Accept", "application/json");

                try {
                    if (api.getResponseCode() != 200) {
                        throw new IOException(
                                "API HTTP " + api.getResponseCode()
                        );
                    }

                    try (BufferedReader reader = new BufferedReader(
                            new InputStreamReader(
                                    api.getInputStream(), "UTF-8"
                            ))) {

                        String line;
                        while ((line = reader.readLine()) != null) {
                            json.append(line);
                        }
                    }
                } finally {
                    api.disconnect();
                }

                JSONArray posts = new JSONArray(json.toString());

                for (int i = 0; i < posts.length(); i++) {
                    JSONObject post = posts.getJSONObject(i);
                    if (post.optString("source_type", "").isEmpty()) continue;
                    String imageUrl = post.optString("image", "");

                    if (imageUrl.isEmpty()
                            || imageUrl.equals("null")) {
                        continue;
                    }

                    HttpURLConnection imageConnection =
                            connect(imageUrl);

                    try {
                        if (imageConnection.getResponseCode() != 200) {
                            throw new IOException(
                                    "Image HTTP "
                                            + imageConnection.getResponseCode()
                            );
                        }

                        try (InputStream stream =
                                     imageConnection.getInputStream()) {

                            Bitmap bitmap =
                                    BitmapFactory.decodeStream(stream);

                            if (bitmap == null) {
                                throw new IOException(
                                        "Cannot decode image"
                                );
                            }

                            images.add(new PhotoPost(
                                    post.getLong("id"),
                                    post.getLong("author"),
                                    post.optString("title", ""),
                                    post.optString("text", ""),
                                    post.optString("published_date", ""),
                                    imageUrl,
                                    bitmap,
                                    post.optString("source_type", ""),
                                    post.optString("last_seen_at", ""),
                                    post.optJSONArray("objects")
                            ));
                        }
                    } finally {
                        imageConnection.disconnect();
                    }
                }

                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }

                    currentUserId = loadedUserId;

                    allPosts.clear();
                    allPosts.addAll(images);
                    displayPosts();

                    loadButton.setEnabled(true);
                });

            } catch (Exception error) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }

                    textView.setText(
                            "검색 실패: " + error.getMessage()
                    );
                    loadButton.setEnabled(true);
                });
                android.util.Log.e("PhotoViewerNetwork", "Sync failed", error);
            }
        });
    }

    private void displayPosts() {
        android.content.SharedPreferences savedPosts =
                getSharedPreferences(
                        "saved_posts",
                        MODE_PRIVATE
                );

        List<PhotoPost> visiblePosts = new ArrayList<>();

        for (PhotoPost post : allPosts) {
            boolean isSaved = savedPosts.getBoolean(
                    "post_" + post.id,
                    false
            );

            if (!showSavedOnly || isSaved) {
                visiblePosts.add(post);
            }
        }

        visiblePosts.sort((first, second) -> {
            int result = postTime(first).compareTo(postTime(second));

            if (result == 0) {
                result = Long.compare(first.id, second.id);
            }

            return latestFirst ? -result : result;
        });

        recyclerView.setAdapter(
                new ImageAdapter(
                        visiblePosts,
                        this::displayPosts,
                        currentUserId,
                        this::deletePost,
                        selectedClass
                )
        );

        if (showSavedOnly) {
            textView.setText(
                    visiblePosts.isEmpty()
                            ? "저장한 게시물이 없습니다."
                            : "저장한 게시물: "
                            + visiblePosts.size() + "개"
            );
        } else {
            textView.setText(
                    visiblePosts.isEmpty()
                            ? "발견 기록이 없습니다. 다른 물건이나 입력을 선택해 주세요."
                            : "발견 기록: "
                            + visiblePosts.size() + "개"
            );
        }
    }

    private Instant postTime(PhotoPost post) {
        try {
            return OffsetDateTime.parse(
                    post.lastSeenAt(selectedClass)
            ).toInstant();
        } catch (DateTimeParseException error) {
            return Instant.MIN;
        }
    }

    private long fetchCurrentUserId() throws Exception {
        String token = BuildConfig.PHOTO_API_TOKEN.trim();

        if (token.isEmpty()) {
            throw new IOException("local.properties에 PHOTO_API_TOKEN을 설정해 주세요.");
        }

        HttpURLConnection connection =
                connect(siteUrl + "/api_root/me/");

        connection.setRequestProperty(
                "Authorization",
                "Token " + token
        );
        connection.setRequestProperty(
                "Accept",
                "application/json"
        );

        try {
            int code = connection.getResponseCode();

            if (code == 401 || code == 403) {
                throw new IOException("로그인 토큰을 확인해 주세요.");
            }

            if (code != 200) {
                throw new IOException("User API HTTP " + code);
            }

            StringBuilder result = new StringBuilder();

            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(
                            connection.getInputStream(),
                            "UTF-8"
                    )
            )) {
                String line;

                while ((line = reader.readLine()) != null) {
                    result.append(line);
                }
            }

            JSONObject user = new JSONObject(result.toString());
            return user.getLong("id");

        } finally {
            connection.disconnect();
        }
    }

    private void deletePost(PhotoPost post) {
        String token = BuildConfig.PHOTO_API_TOKEN.trim();

        if (token.isEmpty() || post.authorId != currentUserId) {
            Toast.makeText(
                    this,
                    "삭제 권한이 없습니다.",
                    Toast.LENGTH_SHORT
            ).show();
            return;
        }

        loadButton.setEnabled(false);
        textView.setText("삭제 중...");

        executor.execute(() -> {
            HttpURLConnection connection = null;

            try {
                connection = (HttpURLConnection) new URL(
                        siteUrl + "/api_root/Post/" + post.id + "/"
                ).openConnection();

                connection.setRequestMethod("DELETE");
                connection.setConnectTimeout(10000);
                connection.setReadTimeout(10000);
                connection.setRequestProperty(
                        "Authorization",
                        "Token " + token
                );

                int code = connection.getResponseCode();

                if (code != 204) {
                    throw new IOException("Delete HTTP " + code);
                }

                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }

                    allPosts.removeIf(item -> item.id == post.id);

                    getSharedPreferences("saved_posts", MODE_PRIVATE)
                            .edit()
                            .remove("post_" + post.id)
                            .apply();

                    displayPosts();
                    loadButton.setEnabled(true);

                    Toast.makeText(
                            this,
                            "게시물이 삭제되었습니다.",
                            Toast.LENGTH_SHORT
                    ).show();
                });

            } catch (Exception error) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }

                    textView.setText(
                            "삭제 실패: " + error.getMessage()
                    );
                    loadButton.setEnabled(true);
                });

            } finally {
                if (connection != null) {
                    connection.disconnect();
                }
            }
        });
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 100) {
            if (grantResults.length > 0 && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                loadButton.performClick();
            } else {
                textView.setText("로컬 서버에 연결하려면 네트워크 접근을 허용해 주세요.");
            }
        }
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }
}
