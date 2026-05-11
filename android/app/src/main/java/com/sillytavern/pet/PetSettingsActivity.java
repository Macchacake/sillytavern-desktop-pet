package com.sillytavern.pet;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.GridLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

public class PetSettingsActivity extends AppCompatActivity {

    private SharedPreferences prefs;
    private GridLayout petGrid;
    private EditText editPetName;
    private SeekBar seekBarSize;
    private TextView textSizeValue;
    private SeekBar seekBarSpeed;
    private TextView textSpeedValue;
    private Switch switchIdle;
    private Switch switchSpeech;
    private Button btnSave;

    private final String[][] BUILT_IN_PETS = {
        {"cat", "猫咪", "🐱"},
        {"dog", "小狗", "🐶"},
        {"bunny", "兔子", "🐰"},
        {"fox", "狐狸", "🦊"},
        {"panda", "熊猫", "🐼"},
        {"hamster", "仓鼠", "🐹"},
        {"penguin", "企鹅", "🐧"},
        {"dragon", "小龙", "🐉"},
        {"ghost", "幽灵", "👻"},
        {"slime", "史莱姆", "🟢"},
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);

        prefs = getSharedPreferences("pet_prefs", MODE_PRIVATE);

        petGrid = findViewById(R.id.pet_grid);
        editPetName = findViewById(R.id.edit_pet_name);
        seekBarSize = findViewById(R.id.seek_bar_size);
        textSizeValue = findViewById(R.id.text_size_value);
        seekBarSpeed = findViewById(R.id.seek_bar_speed);
        textSpeedValue = findViewById(R.id.text_speed_value);
        switchIdle = findViewById(R.id.switch_idle);
        switchSpeech = findViewById(R.id.switch_speech);
        btnSave = findViewById(R.id.btn_save);

        loadCurrentSettings();
        buildPetGrid();
        setupListeners();
    }

    private void loadCurrentSettings() {
        editPetName.setText(prefs.getString("pet_name", ""));
        int size = prefs.getInt("pet_size", 128);
        seekBarSize.setProgress(size);
        textSizeValue.setText(size + "px");

        float speed = prefs.getFloat("animation_speed", 1.0f);
        seekBarSpeed.setProgress((int) (speed * 10));
        textSpeedValue.setText(String.format("%.1fx", speed));

        switchIdle.setChecked(prefs.getBoolean("idle_animation", true));
        switchSpeech.setChecked(prefs.getBoolean("speech_enabled", true));
    }

    private void buildPetGrid() {
        String currentPetId = prefs.getString("pet_id", "cat");
        petGrid.removeAllViews();

        for (String[] pet : BUILT_IN_PETS) {
            String id = pet[0];
            String name = pet[1];
            String emoji = pet[2];

            Button btn = new Button(this);
            btn.setText(emoji + "\n" + name);
            btn.setTextSize(14);
            btn.setAllCaps(false);
            btn.setPadding(8, 8, 8, 8);

            if (id.equals(currentPetId)) {
                btn.setBackgroundColor(0xFF4CAF50);
                btn.setTextColor(0xFFFFFFFF);
            }

            btn.setOnClickListener(v -> {
                prefs.edit()
                    .putString("pet_id", id)
                    .putString("pet_emoji", emoji)
                    .apply();
                buildPetGrid();
                Toast.makeText(this, "已选择 " + name, Toast.LENGTH_SHORT).show();
            });

            GridLayout.LayoutParams params = new GridLayout.LayoutParams();
            params.width = 0;
            params.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
            params.setMargins(4, 4, 4, 4);
            btn.setLayoutParams(params);

            petGrid.addView(btn);
        }
    }

    private void setupListeners() {
        seekBarSize.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                textSizeValue.setText(progress + "px");
            }
            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        seekBarSpeed.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                float speed = progress / 10f;
                textSpeedValue.setText(String.format("%.1fx", speed));
            }
            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        btnSave.setOnClickListener(v -> {
            float speed = seekBarSpeed.getProgress() / 10f;
            prefs.edit()
                .putString("pet_name", editPetName.getText().toString().trim())
                .putInt("pet_size", seekBarSize.getProgress())
                .putFloat("animation_speed", speed)
                .putBoolean("idle_animation", switchIdle.isChecked())
                .putBoolean("speech_enabled", switchSpeech.isChecked())
                .apply();

            Toast.makeText(this, "设置已保存", Toast.LENGTH_SHORT).show();
            finish();
        });
    }
}
