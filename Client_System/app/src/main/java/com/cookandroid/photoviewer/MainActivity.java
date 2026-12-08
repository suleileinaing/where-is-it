package com.cookandroid.photoviewer;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.widget.Button;
import android.widget.ProgressBar;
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
    private Button showAllButton;
    private boolean hasSearched;
    private boolean pendingShowAll;
    private RecyclerView recyclerView;
    private ProgressBar historyLoading;
    private boolean loadingRecords;

    private android.widget.AutoCompleteTextView objectSearch;
    private Spinner sourceSpinner;
    private String selectedClass = "";
    private String selectedSource = "cctv";

    private final List<PhotoPost> allPosts = new ArrayList<>();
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
        showAllButton = findViewById(R.id.showAllRecords);
        recyclerView = findViewById(R.id.recyclerView);
        historyLoading = findViewById(R.id.historyLoading);

        recyclerView.setLayoutManager(
                new GridLayoutManager(this, 2)
        );

        loadButton.setOnClickListener(v -> searchRecords(false));
        showAllButton.setOnClickListener(v -> searchRecords(true));

        objectSearch = findViewById(R.id.objectSearch);
        ObjectClasses.bind(objectSearch, findViewById(R.id.showAllObjects));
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
                        if (!loadingRecords && hasSearched) displayPosts();
                    }

                    @Override
                    public void onNothingSelected(AdapterView<?> parent) {
                    }
                }
        );
        findViewById(R.id.backHome).setOnClickListener(v -> finish());
        String target = getIntent().getStringExtra("target_class");
        if (target != null) objectSearch.setText(target, false);
        String source = getIntent().getStringExtra("source_type");
        sourceSpinner.setSelection("cctv".equals(source) ? 0 : "phone".equals(source) ? 1 : 2);
        textView.setText("물건을 검색하거나 전체 기록 보기를 눌러 주세요.");
    }
    private void searchRecords(boolean showAll) {
        if (!showAll && objectSearch.getText().toString().trim().isEmpty()) {
            objectSearch.setError("찾을 물건을 선택해 주세요.");
            return;
        }
        String target = showAll ? "" : ObjectClasses.read(objectSearch);
        if (target == null) return;
        pendingShowAll = showAll;
        if (android.os.Build.VERSION.SDK_INT >= 37
                && checkSelfPermission("android.permission.ACCESS_LOCAL_NETWORK")
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{"android.permission.ACCESS_LOCAL_NETWORK"}, 100);
            return;
        }
        if (showAll) {
            objectSearch.setText("", false);
            objectSearch.setError(null);
            sourceSpinner.setSelection(2);
        }
        selectedClass = target;
        selectedSource = new String[]{"cctv", "phone", ""}[sourceSpinner.getSelectedItemPosition()];
        downloadImages();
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

    private void downloadImages() {
        loadingRecords = true;
        hasSearched = true;
        showAllButton.setEnabled(false);
        objectSearch.setEnabled(false);
        sourceSpinner.setEnabled(false);
        loadButton.setEnabled(false);
        loadButton.setText("불러오는 중…");
        historyLoading.setVisibility(View.VISIBLE);
        recyclerView.setVisibility(View.GONE);
        allPosts.clear();
        recyclerView.setAdapter(null);
        textView.setText("기록을 찾고 있어요. 잠시 기다려 주세요.");
        textView.announceForAccessibility("발견 기록을 불러오는 중입니다.");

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
                final int totalImages = selectedClass.isEmpty() ? posts.length() : Math.min(10, posts.length());
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed() && loadingRecords)
                        textView.setText("사진 불러오는 중… 0 / " + totalImages);
                });

                for (int i = 0; i < totalImages; i++) {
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
                            final int loadedImages = images.size();
                            runOnUiThread(() -> {
                                if (!isFinishing() && !isDestroyed() && loadingRecords)
                                    textView.setText("사진 불러오는 중… " + loadedImages + " / " + totalImages);
                            });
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
                    finishLoadingRecords();
                    displayPosts();
                    textView.announceForAccessibility("발견 기록 " + images.size() + "개를 불러왔습니다.");
                });

            } catch (Exception error) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }

                    textView.setText(
                            "기록을 불러오지 못했어요. 다시 눌러 주세요.\n" + error.getMessage()
                    );
                    finishLoadingRecords();
                });
                android.util.Log.e("PhotoViewerNetwork", "Sync failed", error);
            }
        });
    }

    private void finishLoadingRecords() {
        loadingRecords = false;
        historyLoading.setVisibility(View.GONE);
        recyclerView.setVisibility(View.VISIBLE);
        loadButton.setText("기록 찾기");
        loadButton.setEnabled(true);
        showAllButton.setEnabled(true);
        objectSearch.setEnabled(true);
        sourceSpinner.setEnabled(true);
    }

    private void displayPosts() {
        List<PhotoPost> visiblePosts = new ArrayList<>(allPosts);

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
                        currentUserId,
                        this::deletePost,
                        selectedClass
                )
        );

        textView.setText(
                visiblePosts.isEmpty()
                        ? "발견 기록이 없습니다. 다른 물건이나 입력을 선택해 주세요."
                        : "발견 기록: " + visiblePosts.size() + "개"
        );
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
                searchRecords(pendingShowAll);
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
