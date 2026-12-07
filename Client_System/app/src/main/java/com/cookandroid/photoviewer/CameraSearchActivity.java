package com.cookandroid.photoviewer;

import android.Manifest;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.Size;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.common.util.concurrent.ListenableFuture;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okio.ByteString;

public class CameraSearchActivity extends AppCompatActivity {
    private PreviewView preview;
    private ImageView foundFrame;
    private TextView status;
    private TextView latency;
    private TextView qualityHint;
    private FrameQuality.State qualityCandidate = FrameQuality.State.GOOD;
    private int qualitySamples;
    private String target;
    private ProcessCameraProvider cameraProvider;
    private final ExecutorService cameraExecutor = Executors.newSingleThreadExecutor();
    private final OkHttpClient client = new OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS).readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(15, TimeUnit.SECONDS).build();
    private WebSocket socket;
    private volatile boolean ready;
    private volatile boolean found;
    private volatile boolean stopped = true;
    private volatile int sessionId;
    private final AtomicBoolean awaitingResponse = new AtomicBoolean(false);
    private volatile Bitmap inFlightFrame;
    private volatile long inFlightId;
    private volatile long frameStartedAt;
    private long sequence;
    private long lastSentAt;
    private long totalRtt;
    private long samples;

    private final ActivityResultLauncher<String[]> permissions = registerForActivityResult(
            new ActivityResultContracts.RequestMultiplePermissions(), results -> {
                if (results.values().stream().allMatch(Boolean.TRUE::equals)) beginSearch();
                else status.setText("카메라와 로컬 네트워크 접근을 허용한 뒤 다시 찾기를 눌러 주세요.");
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_camera_search);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.cameraMain), (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        target = getIntent().getStringExtra("target_class");
        if (target == null || target.isEmpty()) { finish(); return; }
        preview = findViewById(R.id.cameraPreview);
        preview.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE);
        foundFrame = findViewById(R.id.foundFrame);
        status = findViewById(R.id.cameraStatus);
        latency = findViewById(R.id.cameraLatency);
        qualityHint = findViewById(R.id.cameraQualityHint);
        ((TextView) findViewById(R.id.cameraTarget)).setText("찾는 물건: " + target);
        findViewById(R.id.retryCameraSearch).setOnClickListener(v -> requestCameraAccess());
        findViewById(R.id.closeCameraSearch).setOnClickListener(v -> {
            startActivity(new android.content.Intent(this, MainActivity.class)
                    .putExtra("target_class", target).putExtra("source_type", "phone"));
            finish();
        });
        requestCameraAccess();
    }

    private void requestCameraAccess() {
        List<String> needed = new ArrayList<>();
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.CAMERA);
        }
        if (Build.VERSION.SDK_INT >= 37 && checkSelfPermission("android.permission.ACCESS_LOCAL_NETWORK")
                != PackageManager.PERMISSION_GRANTED) needed.add("android.permission.ACCESS_LOCAL_NETWORK");
        if (needed.isEmpty()) beginSearch();
        else permissions.launch(needed.toArray(new String[0]));
    }

    private void beginSearch() {
        stopConnection();
        final int session = sessionId;
        stopped = false;
        found = false;
        sequence = 0;
        lastSentAt = 0;
        totalRtt = 0;
        samples = 0;
        qualitySamples = 0;
        qualityCandidate = FrameQuality.State.GOOD;
        qualityHint.setVisibility(View.GONE);
        foundFrame.setImageDrawable(null);
        foundFrame.setVisibility(View.GONE);
        preview.setVisibility(View.VISIBLE);
        status.setText("Edge 연결 중... 카메라를 천천히 움직여 주세요.");
        latency.setText("프레임 응답 시간: 측정 전");
        if (BuildConfig.PHOTO_API_TOKEN.trim().isEmpty()) {
            status.setText("local.properties의 PHOTO_API_TOKEN을 확인해 주세요.");
            return;
        }
        socket = client.newWebSocket(new Request.Builder().url(BuildConfig.PHONE_EDGE_URL).build(),
                new WebSocketListener() {
                    private boolean active() { return session == sessionId && !stopped; }

                    @Override
                    public void onOpen(WebSocket connection, Response response) {
                        if (!active()) { connection.cancel(); return; }
                        try {
                            connection.send(new JSONObject().put("target_class", target)
                                    .put("token", BuildConfig.PHOTO_API_TOKEN.trim()).toString());
                        } catch (Exception error) {
                            connection.cancel();
                        }
                    }

                    @Override
                    public void onMessage(WebSocket connection, String message) {
                        // Serialize results with Retry/Back lifecycle changes on the UI thread.
                        runOnUiThread(() -> {
                            if (!active()) return;
                            try {
                                JSONObject result = new JSONObject(message);
                                String type = result.getString("type");
                                if (type.equals("ready")) {
                                    ready = true;
                                    status.setText("검색 중 · 카메라로 주변을 천천히 비춰 주세요.");
                                } else if (type.equals("result")) {
                                    long frameId = result.getLong("frame_id");
                                    if (!awaitingResponse.get() || frameId != inFlightId) {
                                        throw new IllegalStateException("응답 프레임 번호가 일치하지 않습니다.");
                                    }
                                    long elapsed = SystemClock.elapsedRealtime() - frameStartedAt;
                                    totalRtt += elapsed;
                                    samples++;
                                    latency.setText(String.format(Locale.KOREA,
                                            "프레임 응답: %d ms · 평균 %d ms (%d회)\nEdge 추론: %.1f ms · frame %d",
                                            elapsed, totalRtt / samples, samples,
                                            result.getDouble("inference_ms"), frameId));
                                    if (result.getBoolean("found")) {
                                        found = true;
                                        ready = false;
                                        qualityHint.setVisibility(View.GONE);
                                        PhotoPost post = new PhotoPost(0, 0, "", "", "", "", inFlightFrame,
                                                "phone", "", result.getJSONArray("objects"));
                                        if (cameraProvider != null) cameraProvider.unbindAll();
                                        preview.setVisibility(View.GONE);
                                        foundFrame.setImageBitmap(post.highlightedImage(target));
                                        foundFrame.setVisibility(View.VISIBLE);
                                        status.setText("물건을 찾았습니다! Phone 기록 저장 중...");
                                        notifyFound();
                                    }
                                    inFlightFrame = null;
                                    awaitingResponse.set(false);
                                } else if (type.equals("history_saved")) {
                                    if (!result.optString("post_title").isEmpty()) {
                                        ((TextView) findViewById(R.id.cameraTarget)).setText(result.optString("post_title"));
                                    }
                                    status.setText(result.optBoolean("saved")
                                            ? "물건을 찾았습니다!\nPhone 기록 저장 완료 · 기록 번호: " + result.optLong("post_id")
                                            : "물건을 찾았습니다. 기록 저장 실패: Django 연결을 확인해 주세요.");
                                } else if (type.equals("error")) {
                                    throw new IllegalStateException(result.optString("message"));
                                }
                            } catch (Exception error) {
                                ready = false;
                                awaitingResponse.set(false);
                                connection.cancel();
                                status.setText("처리 오류: " + error.getMessage() + "\n다시 찾기를 눌러 주세요.");
                            }
                        });
                    }

                    @Override
                    public void onClosing(WebSocket connection, int code, String reason) {
                        connection.close(code, reason);
                    }

                    @Override
                    public void onFailure(WebSocket connection, Throwable error, Response response) {
                        if (!active()) return;
                        ready = false;
                        awaitingResponse.set(false);
                        runOnUiThread(() -> {
                            if (active()) status.setText("Edge 연결 실패: " + error.getMessage()
                                    + "\nPython phone_server.py를 실행했는지 확인해 주세요.");
                        });
                    }

                    @Override
                    public void onClosed(WebSocket connection, int code, String reason) {
                        if (!active()) return;
                        ready = false;
                        if (!found) runOnUiThread(() -> {
                            if (active()) status.setText("연결 종료: " + reason + "\n다시 찾기를 눌러 주세요.");
                        });
                    }
                });
        startCamera(session);
    }

    private void startCamera(int session) {
        ListenableFuture<ProcessCameraProvider> future = ProcessCameraProvider.getInstance(this);
        future.addListener(() -> {
            if (stopped || session != sessionId) return;
            try {
                cameraProvider = future.get();
                Preview cameraPreview = new Preview.Builder().build();
                cameraPreview.setSurfaceProvider(preview.getSurfaceProvider());
                ImageAnalysis analysis = new ImageAnalysis.Builder()
                        .setTargetResolution(new Size(640, 480))
                        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build();
                analysis.setAnalyzer(cameraExecutor, image -> sendLatestFrame(image, session));
                cameraProvider.unbindAll();
                CameraSelector camera = cameraProvider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)
                        ? CameraSelector.DEFAULT_BACK_CAMERA : CameraSelector.DEFAULT_FRONT_CAMERA;
                cameraProvider.bindToLifecycle(this, camera, cameraPreview, analysis);
            } catch (Exception error) {
                status.setText("카메라 오류: " + error.getMessage());
            }
        }, ContextCompat.getMainExecutor(this));
    }

    private void sendLatestFrame(ImageProxy image, int session) {
        try {
            long now = SystemClock.elapsedRealtime();
            synchronized (this) {
                if (session != sessionId || !ready || found || stopped || now - lastSentAt < 200
                        || !awaitingResponse.compareAndSet(false, true)) return;
                frameStartedAt = now;
            }
            Bitmap frame = image.toBitmap();
            int rotation = image.getImageInfo().getRotationDegrees();
            if (rotation != 0) {
                Matrix matrix = new Matrix();
                matrix.postRotate(rotation);
                frame = Bitmap.createBitmap(frame, 0, 0, frame.getWidth(), frame.getHeight(), matrix, true);
            }
            float scale = Math.min(1f, 640f / Math.max(frame.getWidth(), frame.getHeight()));
            frame = Bitmap.createScaledBitmap(frame, Math.max(1, Math.round(frame.getWidth() * scale)),
                    Math.max(1, Math.round(frame.getHeight() * scale)), true);
            checkFrameQuality(frame, session);
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            if (!frame.compress(Bitmap.CompressFormat.JPEG, 75, bytes)) throw new IllegalStateException("JPEG 변환 실패");
            byte[] jpeg = bytes.toByteArray();
            synchronized (this) {
                if (session != sessionId || stopped || !ready) return;
                long id = ++sequence;
                inFlightId = id;
                inFlightFrame = frame;
                lastSentAt = now;
                byte[] packet = ByteBuffer.allocate(8 + jpeg.length).putLong(id).put(jpeg).array();
                if (socket == null || !socket.send(ByteString.of(packet))) {
                    awaitingResponse.set(false);
                    inFlightFrame = null;
                }
            }
        } catch (Exception error) {
            if (session == sessionId) awaitingResponse.set(false);
            runOnUiThread(() -> {
                if (session == sessionId && !stopped) status.setText("프레임 전송 오류: " + error.getMessage());
            });
        } finally {
            image.close();
        }
    }

    private void checkFrameQuality(Bitmap frame, int session) {
        float scale = 160f / Math.max(frame.getWidth(), frame.getHeight());
        Bitmap small = Bitmap.createScaledBitmap(frame, Math.max(3, Math.round(frame.getWidth() * scale)),
                Math.max(3, Math.round(frame.getHeight() * scale)), true);
        int width = small.getWidth();
        int height = small.getHeight();
        int[] pixels = new int[width * height];
        small.getPixels(pixels, 0, width, 0, 0, width, height);
        if (small != frame) small.recycle();
        FrameQuality.State quality = FrameQuality.analyze(pixels, width, height);
        runOnUiThread(() -> {
            if (session != sessionId || stopped || found) return;
            qualitySamples = quality == qualityCandidate ? qualitySamples + 1 : 1;
            qualityCandidate = quality;
            // Require three consecutive samples to avoid a flickering warning.
            if (qualitySamples < 3) return;
            if (quality == FrameQuality.State.GOOD) {
                qualityHint.setVisibility(View.GONE);
            } else {
                qualityHint.setText(quality == FrameQuality.State.DARK
                        ? "화면이 너무 어두워요. 불을 켜거나 밝은 곳을 비춰 주세요."
                        : "초점이 흐리거나 화면에 특징이 적어요. 물건을 가까이 비추고 카메라를 고정해 주세요.");
                qualityHint.setVisibility(View.VISIBLE);
            }
        });
    }

    private void notifyFound() {
        Toast.makeText(this, "물건을 찾았습니다!", Toast.LENGTH_SHORT).show();
        Vibrator vibrator = getSystemService(Vibrator.class);
        if (vibrator != null && vibrator.hasVibrator()) {
            vibrator.vibrate(VibrationEffect.createOneShot(250, VibrationEffect.DEFAULT_AMPLITUDE));
        }
        ToneGenerator tone = new ToneGenerator(AudioManager.STREAM_NOTIFICATION, 70);
        tone.startTone(ToneGenerator.TONE_PROP_ACK, 200);
        status.postDelayed(tone::release, 300);
    }

    private synchronized void stopConnection() {
        stopped = true;
        sessionId++;
        ready = false;
        awaitingResponse.set(false);
        inFlightFrame = null;
        if (socket != null) { socket.cancel(); socket = null; }
        if (cameraProvider != null) cameraProvider.unbindAll();
    }

    @Override
    protected void onPause() {
        super.onPause();
        stopConnection();
        if (qualityHint != null) qualityHint.setVisibility(View.GONE);
        if (!found && status != null) status.setText("검색 중단 · 다시 찾기를 눌러 주세요.");
    }

    @Override
    protected void onDestroy() {
        stopConnection();
        cameraExecutor.shutdownNow();
        client.dispatcher().executorService().shutdown();
        client.connectionPool().evictAll();
        super.onDestroy();
    }
}
