package com.sillytavern.pet;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

import com.google.gson.Gson;
import com.google.gson.JsonObject;

import org.java_websocket.client.WebSocketClient;
import org.java_websocket.handshake.ServerHandshake;

import java.net.URI;
import java.util.Random;

public class PetOverlayService extends Service {

    private static final String TAG = "PetOverlay";
    private static final String CHANNEL_ID = "pet_overlay_channel";
    private static final int NOTIFICATION_ID = 1;

    private static boolean running = false;

    private WindowManager windowManager;
    private View overlayView;
    private View petView;
    private TextView speechBubble;
    private ImageView petImage;
    private WindowManager.LayoutParams params;
    private Handler handler;
    private Runnable idleRunnable;
    private WebSocketClient wsClient;
    private Gson gson;
    private SharedPreferences prefs;

    private String currentPetEmoji = "🐱";
    private String currentPetName = "";
    private int petSize = 128;
    private float animationSpeed = 1.0f;
    private boolean idleAnimation = true;
    private boolean speechEnabled = true;
    private long speechDuration = 4000;
    private boolean isDragging = false;
    private float lastTouchX, lastTouchY;
    private long lastClickTime = 0;
    private Runnable speechHideRunnable;

    private static final String[] PET_PHRASES = {
        "喵~", "今天天气不错呢~", "摸摸我~", "好困...", "有什么好玩的吗？",
        "嘻嘻~", "我在看着你哦~", "饿了...", "陪我玩~", "好无聊啊~",
        "你今天开心吗？", "嘿嘿~", "想睡觉了...", "你好呀~", "我最可爱了！",
        "嗯哼~", "不要走嘛~", "好温暖~", "再摸摸~", "我在这儿呢~",
    };

    private static final String[] CHAT_PHRASES = {
        "新消息！", "有人说话了~", "听到了听到了~", "好热闹！", "来消息啦~",
    };

    public static boolean isRunning() {
        return running;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        running = true;
        gson = new Gson();
        prefs = getSharedPreferences("pet_prefs", MODE_PRIVATE);
        handler = new Handler(Looper.getMainLooper());

        loadPetConfig();
        createNotificationChannel();
        startForeground(NOTIFICATION_ID, createNotification());
        createOverlay();
        connectWebSocket();
        startIdleAnimation();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null) {
            String serverUrl = intent.getStringExtra("server_url");
            int wsPort = intent.getIntExtra("ws_port", 8765);
            prefs.edit()
                .putString("server_url", serverUrl)
                .putInt("ws_port", wsPort)
                .apply();
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        running = false;
        stopIdleAnimation();
        disconnectWebSocket();
        removeOverlay();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void loadPetConfig() {
        currentPetEmoji = prefs.getString("pet_emoji", "🐱");
        currentPetName = prefs.getString("pet_name", "");
        petSize = prefs.getInt("pet_size", 128);
        animationSpeed = prefs.getFloat("animation_speed", 1.0f);
        idleAnimation = prefs.getBoolean("idle_animation", true);
        speechEnabled = prefs.getBoolean("speech_enabled", true);
        speechDuration = prefs.getLong("speech_duration", 4000);
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                "桌宠服务",
                NotificationManager.IMPORTANCE_LOW
            );
            channel.setDescription("桌宠浮窗运行通知");
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }
    }

    private Notification createNotification() {
        return new NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("桌宠运行中")
            .setContentText(currentPetName.isEmpty() ? "🐾 桌宠在你的桌面上" : "🐾 " + currentPetName + "在桌面上")
            .setSmallIcon(R.drawable.ic_pet_notification)
            .setOngoing(true)
            .build();
    }

    private void createOverlay() {
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);

        overlayView = new FrameLayout(this);
        overlayView.setLayoutParams(new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        ));

        View overlayLayout = View.inflate(this, R.layout.overlay_pet, null);
        ((FrameLayout) overlayView).addView(overlayLayout);

        speechBubble = overlayLayout.findViewById(R.id.speech_bubble);
        petView = overlayLayout.findViewById(R.id.pet_view);
        petImage = overlayLayout.findViewById(R.id.pet_image);

        updatePetDisplay();

        int overlayType = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
            ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            : WindowManager.LayoutParams.TYPE_PHONE;

        params = new WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        );

        params.gravity = Gravity.TOP | Gravity.START;
        params.x = prefs.getInt("overlay_x", 50);
        params.y = prefs.getInt("overlay_y", 200);

        windowManager.addView(overlayView, params);

        setupTouchHandling();
    }

    private void updatePetDisplay() {
        if (petImage == null) return;

        petImage.setTextSize(petSize * 0.6f / petImage.getResources().getDisplayMetrics().density);
        petImage.setText(currentPetEmoji);

        FrameLayout.LayoutParams petParams = (FrameLayout.LayoutParams) petView.getLayoutParams();
        petParams.width = petSize;
        petParams.height = petSize;
        petView.setLayoutParams(petParams);
    }

    private void setupTouchHandling() {
        overlayView.setOnTouchListener((v, event) -> {
            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    isDragging = false;
                    lastTouchX = event.getRawX();
                    lastTouchY = event.getRawY();
                    return true;

                case MotionEvent.ACTION_MOVE:
                    float dx = event.getRawX() - lastTouchX;
                    float dy = event.getRawY() - lastTouchY;

                    if (Math.abs(dx) > 5 || Math.abs(dy) > 5) {
                        isDragging = true;
                        params.x += (int) dx;
                        params.y += (int) dy;
                        windowManager.updateViewLayout(overlayView, params);
                    }

                    lastTouchX = event.getRawX();
                    lastTouchY = event.getRawY();
                    return true;

                case MotionEvent.ACTION_UP:
                    if (!isDragging) {
                        handlePetClick();
                    } else {
                        prefs.edit()
                            .putInt("overlay_x", params.x)
                            .putInt("overlay_y", params.y)
                            .apply();
                    }
                    return true;
            }
            return false;
        });
    }

    private void handlePetClick() {
        long now = System.currentTimeMillis();
        if (now - lastClickTime < 300) {
            triggerReaction("spin");
            showSpeechBubble("好晕！💫");
            lastClickTime = 0;
        } else {
            lastClickTime = now;
            handler.postDelayed(() -> {
                if (lastClickTime != 0) {
                    triggerReaction("bounce");
                    showSpeechBubble(getRandomPhrase(PET_PHRASES));
                    lastClickTime = 0;
                }
            }, 300);
        }
    }

    private void triggerReaction(String type) {
        if (petView == null) return;
        handler.post(() -> {
            petView.animate().cancel();
            switch (type) {
                case "bounce":
                    petView.animate()
                        .scaleX(1.3f).scaleY(1.3f).translationY(-30f)
                        .setDuration(200)
                        .withEndAction(() -> petView.animate()
                            .scaleX(0.9f).scaleY(0.9f).translationY(0f)
                            .setDuration(150)
                            .withEndAction(() -> petView.animate()
                                .scaleX(1f).scaleY(1f)
                                .setDuration(100)
                                .start())
                            .start())
                        .start();
                    break;
                case "spin":
                    petView.animate()
                        .rotationBy(360f)
                        .setDuration(500)
                        .withEndAction(() -> petView.setRotation(0f))
                        .start();
                    break;
                case "shake":
                    petView.animate()
                        .translationXBy(-20f).setDuration(50)
                        .withEndAction(() -> petView.animate()
                            .translationXBy(40f).setDuration(50)
                            .withEndAction(() -> petView.animate()
                                .translationXBy(-30f).setDuration(50)
                                .withEndAction(() -> petView.animate()
                                    .translationXBy(10f).setDuration(50)
                                    .start())
                                .start())
                            .start())
                        .start();
                    break;
                case "jump":
                    petView.animate()
                        .translationY(-60f).scaleX(1.2f).scaleY(1.2f)
                        .setDuration(200)
                        .withEndAction(() -> petView.animate()
                            .translationY(0f).scaleX(1f).scaleY(1f).rotationBy(10f)
                            .setDuration(300)
                            .withEndAction(() -> petView.animate().rotationBy(-10f).setDuration(100)
                                .withEndAction(() -> petView.setRotation(0f)).start())
                            .start())
                        .start();
                    break;
            }
        });
    }

    private void showSpeechBubble(String text) {
        if (!speechEnabled || speechBubble == null) return;
        handler.post(() -> {
            if (speechHideRunnable != null) {
                handler.removeCallbacks(speechHideRunnable);
            }
            speechBubble.setText(text);
            speechBubble.setVisibility(View.VISIBLE);
            speechBubble.setAlpha(1f);
            speechHideRunnable = () -> {
                speechBubble.animate().alpha(0f).setDuration(300)
                    .withEndAction(() -> speechBubble.setVisibility(View.GONE))
                    .start();
            };
            handler.postDelayed(speechHideRunnable, speechDuration);
        });
    }

    private String getRandomPhrase(String[] phrases) {
        return phrases[new Random().nextInt(phrases.length)];
    }

    private void startIdleAnimation() {
        if (!idleAnimation) return;
        final long interval = (long) (2000 / animationSpeed);
        idleRunnable = new Runnable() {
            @Override
            public void run() {
                if (petView != null && !isDragging) {
                    petView.animate()
                        .translationY(-12f)
                        .setDuration((long) (800 / animationSpeed))
                        .withEndAction(() -> {
                            if (petView != null) {
                                petView.animate()
                                    .translationY(0f)
                                    .setDuration((long) (800 / animationSpeed))
                                    .start();
                            }
                        })
                        .start();
                }
                handler.postDelayed(this, interval);
            }
        };
        handler.postDelayed(idleRunnable, interval);
    }

    private void stopIdleAnimation() {
        if (idleRunnable != null) {
            handler.removeCallbacks(idleRunnable);
        }
    }

    private void connectWebSocket() {
        int port = prefs.getInt("ws_port", 8765);
        String wsUrl = "ws://127.0.0.1:" + port;

        try {
            URI uri = new URI(wsUrl);
            wsClient = new WebSocketClient(uri) {
                @Override
                public void onOpen(ServerHandshake handshake) {
                    Log.d(TAG, "WebSocket 已连接到酒馆");
                    handler.post(() -> showSpeechBubble("连上酒馆啦~🎉"));
                }

                @Override
                public void onMessage(String message) {
                    try {
                        JsonObject data = gson.fromJson(message, JsonObject.class);
                        String type = data.get("type").getAsString();
                        handleServerEvent(type, data);
                    } catch (Exception e) {
                        Log.w(TAG, "解析消息失败: " + e.getMessage());
                    }
                }

                @Override
                public void onClose(int code, String reason, boolean remote) {
                    Log.d(TAG, "WebSocket 断开: " + reason);
                    if (running) {
                        handler.postDelayed(() -> connectWebSocket(), 3000);
                    }
                }

                @Override
                public void onError(Exception ex) {
                    Log.e(TAG, "WebSocket 错误: " + ex.getMessage());
                }
            };
            wsClient.connect();
        } catch (Exception e) {
            Log.e(TAG, "WebSocket 连接失败: " + e.getMessage());
            handler.postDelayed(() -> connectWebSocket(), 5000);
        }
    }

    private void handleServerEvent(String type, JsonObject data) {
        switch (type) {
            case "init":
            case "state":
            case "pet_updated":
                if (data.has("payload")) {
                    JsonObject payload = data.getAsJsonObject("payload");
                    if (payload.has("pet")) {
                        JsonObject pet = payload.getAsJsonObject("pet");
                        if (pet.has("emoji")) {
                            currentPetEmoji = pet.get("emoji").getAsString();
                            prefs.edit().putString("pet_emoji", currentPetEmoji).apply();
                            handler.post(() -> updatePetDisplay());
                        }
                    }
                    if (payload.has("size")) {
                        petSize = payload.get("size").getAsInt();
                        prefs.edit().putInt("pet_size", petSize).apply();
                        handler.post(() -> updatePetDisplay());
                    }
                    if (payload.has("petName")) {
                        currentPetName = payload.get("petName").getAsString();
                        prefs.edit().putString("pet_name", currentPetName).apply();
                    }
                    if (payload.has("animationSpeed")) {
                        animationSpeed = payload.get("animationSpeed").getAsFloat();
                        prefs.edit().putFloat("animation_speed", animationSpeed).apply();
                    }
                    if (payload.has("idleAnimation")) {
                        idleAnimation = payload.get("idleAnimation").getAsBoolean();
                        prefs.edit().putBoolean("idle_animation", idleAnimation).apply();
                    }
                    if (payload.has("speechBubbleEnabled")) {
                        speechEnabled = payload.get("speechBubbleEnabled").getAsBoolean();
                        prefs.edit().putBoolean("speech_enabled", speechEnabled).apply();
                    }
                }
                break;

            case "chat_message":
                handler.post(() -> {
                    triggerReaction("bounce");
                    if (data.has("payload") && data.getAsJsonObject("payload").has("phrase")) {
                        showSpeechBubble(data.getAsJsonObject("payload").get("phrase").getAsString());
                    } else {
                        showSpeechBubble(getRandomPhrase(CHAT_PHRASES));
                    }
                });
                break;
        }
    }

    private void disconnectWebSocket() {
        if (wsClient != null) {
            try {
                wsClient.close();
            } catch (Exception e) {
                Log.w(TAG, "关闭 WebSocket 失败: " + e.getMessage());
            }
            wsClient = null;
        }
    }

    private void removeOverlay() {
        if (overlayView != null && windowManager != null) {
            try {
                windowManager.removeView(overlayView);
            } catch (Exception e) {
                Log.w(TAG, "移除浮窗失败: " + e.getMessage());
            }
            overlayView = null;
        }
    }
}
