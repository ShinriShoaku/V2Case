package ame.project.v2case.facetracking;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.CompoundButton;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import ame.project.v2case.R;

/**
 * Layar pengaturan n:2live.
 *
 * Slider (SeekBar) 1-3:
 *   1 = Power Saver (skip 30 frame, paling hemat baterai)
 *   2 = Balanced    (skip 15 frame, default)
 *   3 = Performance (skip 5 frame, paling responsif)
 *
 * Switch "Auto Thermal Adjust": kalau aktif, ThermalManager boleh
 * menurunkan/menaikkan mode secara otomatis saat device panas/dingin.
 *
 * Semua preferensi disimpan di SharedPreferences "n2live_prefs" supaya
 * bisa dibaca oleh komponen lain (mis. saat inisialisasi FaceTrackingEngine
 * di layar kamera / MainActivity kamu sendiri).
 */
public class Settings extends Activity {

    public static final String PREFS_NAME = "n2live_prefs";
    public static final String KEY_TRACKING_MODE = "tracking_mode"; // int 1..3
    public static final String KEY_AUTO_THERMAL = "auto_thermal_adjust"; // boolean
    public static final String KEY_SHOW_FACE_SHAPE = "show_face_shape"; // boolean

    private static final String[] MODE_LABELS = {
            "Power Saver — hemat baterai (skip 30 frame)",
            "Balanced — default (skip 15 frame)",
            "Performance — paling responsif (skip 5 frame)"
    };

    private SeekBar trackingModeSeekBar;
    private TextView trackingModeLabel;
    private Switch autoThermalSwitch;
    private Switch faceShapeSwitch;
    private SharedPreferences prefs;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);

        prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);

        trackingModeSeekBar = findViewById(R.id.seekbar_tracking_mode);
        trackingModeLabel = findViewById(R.id.text_tracking_mode_label);
        autoThermalSwitch = findViewById(R.id.switch_auto_thermal);
        faceShapeSwitch = findViewById(R.id.switch_show_face_shape);

        // SeekBar pakai range 0..2 secara internal, tapi disimpan/ditampilkan sebagai 1..3
        trackingModeSeekBar.setMax(2);

        int savedMode = prefs.getInt(KEY_TRACKING_MODE, 2); // default = Balanced
        trackingModeSeekBar.setProgress(clampModeToIndex(savedMode));
        updateModeLabel(savedMode);

        boolean savedAutoThermal = prefs.getBoolean(KEY_AUTO_THERMAL, true);
        autoThermalSwitch.setChecked(savedAutoThermal);

        boolean savedShowFaceShape = prefs.getBoolean(KEY_SHOW_FACE_SHAPE, false);
        faceShapeSwitch.setChecked(savedShowFaceShape);

        trackingModeSeekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int mode = progress + 1; // 0..2 -> 1..3
                updateModeLabel(mode);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
                // no-op
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                int mode = seekBar.getProgress() + 1;
                saveTrackingMode(mode);
            }
        });

        autoThermalSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                prefs.edit().putBoolean(KEY_AUTO_THERMAL, isChecked).apply();
                Toast.makeText(
                        Settings.this,
                        isChecked ? "Auto Thermal Adjust: ON" : "Auto Thermal Adjust: OFF",
                        Toast.LENGTH_SHORT
                ).show();
            }
        });

        faceShapeSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                prefs.edit().putBoolean(KEY_SHOW_FACE_SHAPE, isChecked).apply();
            }
        });
    }

    private void updateModeLabel(int mode) {
        int index = clampModeToIndex(mode);
        trackingModeLabel.setText(MODE_LABELS[index]);
    }

    private int clampModeToIndex(int mode) {
        int index = mode - 1;
        if (index < 0) return 0;
        if (index > 2) return 2;
        return index;
    }

    private void saveTrackingMode(int mode) {
        prefs.edit().putInt(KEY_TRACKING_MODE, mode).apply();
    }

    /**
     * Helper statis supaya komponen lain (mis. layar kamera) gampang baca
     * TrackingMode tersimpan tanpa perlu tahu detail SharedPreferences.
     */
    public static int getSavedTrackingModeValue(Context context) {
        SharedPreferences p = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return p.getInt(KEY_TRACKING_MODE, 2);
    }

    public static boolean isAutoThermalEnabled(Context context) {
        SharedPreferences p = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return p.getBoolean(KEY_AUTO_THERMAL, true);
    }

    public static boolean isShowFaceShapeEnabled(Context context) {
        SharedPreferences p = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return p.getBoolean(KEY_SHOW_FACE_SHAPE, false);
    }
}
