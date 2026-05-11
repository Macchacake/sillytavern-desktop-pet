package com.sillytavern.pet;

import android.Manifest;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

public class MainActivity extends AppCompatActivity {

    private static final int OVERLAY_PERMISSION_REQUEST_CODE = 1001;
    private static final int STORAGE_PERMISSION_REQUEST_CODE = 1002;

    private Switch switchEnabled;
    private EditText editServerUrl;
    private EditText editWsPort;
    private Button btnStartService;
    private Button btnStopService;
    private Button btnOpenSettings;
    private TextView textStatus;
    private SharedPreferences prefs;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        prefs = getSharedPreferences("pet_prefs", MODE_PRIVATE);

        switchEnabled = findViewById(R.id.switch_enabled);
        editServerUrl = findViewById(R.id.edit_server_url);
        editWsPort = findViewById(R.id.edit_ws_port);
        btnStartService = findViewById(R.id.btn_start_service);
        btnStopService = findViewById(R.id.btn_stop_service);
        btnOpenSettings = findViewById(R.id.btn_open_settings);
        textStatus = findViewById(R.id.text_status);

        loadSettings();

        btnStartService.setOnClickListener(v -> {
            if (!hasOverlayPermission()) {
                requestOverlayPermission();
                return;
            }
            saveSettings();
            startOverlayService();
        });

        btnStopService.setOnClickListener(v -> {
            stopOverlayService();
        });

        btnOpenSettings.setOnClickListener(v -> {
            Intent intent = new Intent(this, PetSettingsActivity.class);
            startActivity(intent);
        });

        switchEnabled.setOnCheckedChangeListener((buttonView, isChecked) -> {
            prefs.edit().putBoolean("enabled", isChecked).apply();
            if (isChecked) {
                if (hasOverlayPermission()) {
                    saveSettings();
                    startOverlayService();
                } else {
                    requestOverlayPermission();
                    switchEnabled.setChecked(false);
                }
            } else {
                stopOverlayService();
            }
        });

        updateServiceStatus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateServiceStatus();
    }

    private void loadSettings() {
        switchEnabled.setChecked(prefs.getBoolean("enabled", false));
        editServerUrl.setText(prefs.getString("server_url", "http://127.0.0.1:8000"));
        editWsPort.setText(String.valueOf(prefs.getInt("ws_port", 8765)));
    }

    private void saveSettings() {
        prefs.edit()
            .putBoolean("enabled", switchEnabled.isChecked())
            .putString("server_url", editServerUrl.getText().toString().trim())
            .putInt("ws_port", Integer.parseInt(editWsPort.getText().toString().trim()))
            .apply();
    }

    private boolean hasOverlayPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            return Settings.canDrawOverlays(this);
        }
        return true;
    }

    private void requestOverlayPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getPackageName()));
            startActivityForResult(intent, OVERLAY_PERMISSION_REQUEST_CODE);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == OVERLAY_PERMISSION_REQUEST_CODE) {
            if (hasOverlayPermission()) {
                Toast.makeText(this, "浮窗权限已获取", Toast.LENGTH_SHORT).show();
                if (switchEnabled.isChecked()) {
                    saveSettings();
                    startOverlayService();
                }
            } else {
                Toast.makeText(this, "需要浮窗权限才能显示桌宠", Toast.LENGTH_LONG).show();
                switchEnabled.setChecked(false);
            }
        }
    }

    private void startOverlayService() {
        saveSettings();
        Intent intent = new Intent(this, PetOverlayService.class);
        intent.putExtra("server_url", editServerUrl.getText().toString().trim());
        intent.putExtra("ws_port", Integer.parseInt(editWsPort.getText().toString().trim()));

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent);
        } else {
            startService(intent);
        }

        textStatus.setText("桌宠运行中 🐾");
        Toast.makeText(this, "桌宠已启动！", Toast.LENGTH_SHORT).show();
    }

    private void stopOverlayService() {
        Intent intent = new Intent(this, PetOverlayService.class);
        stopService(intent);
        textStatus.setText("桌宠已停止");
        switchEnabled.setChecked(false);
    }

    private void updateServiceStatus() {
        boolean running = PetOverlayService.isRunning();
        if (running) {
            textStatus.setText("桌宠运行中 🐾");
        } else {
            textStatus.setText("桌宠已停止");
        }
    }
}
