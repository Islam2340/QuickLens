package com.quicklens.app;

import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;

public class MainActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setTitle("QuickLens — Настройки");

        float d = getResources().getDisplayMetrics().density;
        int pad = (int) (20 * d);

        ScrollView scroll = new ScrollView(this);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(pad, pad, pad, pad);
        scroll.addView(layout);

        Button btnAcc = new Button(this);
        btnAcc.setText("Открыть Специальные возможности");
        btnAcc.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        layout.addView(btnAcc);

        TextView headerTriggers = makeHeader("Способы вызова (можно выбрать несколько):", d);
        layout.addView(headerTriggers);

        CheckBox cbZone = makeCheck("Удержание внизу по центру", Prefs.isZoneEnabled(this), (b) -> saveBool(Prefs.KEY_ZONE_ENABLED, b));
        CheckBox cbVolUp = makeCheck("Двойное нажатие Громкость +", Prefs.isVolUpDouble(this), (b) -> saveBool(Prefs.KEY_VOL_UP_DOUBLE, b));
        CheckBox cbVolDown = makeCheck("Двойное нажатие Громкость -", Prefs.isVolDownDouble(this), (b) -> saveBool(Prefs.KEY_VOL_DOWN_DOUBLE, b));
        CheckBox cbVolBoth = makeCheck("Одновременное нажатие Громкость + и -", Prefs.isVolBoth(this), (b) -> saveBool(Prefs.KEY_VOL_BOTH, b));

        layout.addView(cbZone);
        layout.addView(cbVolUp);
        layout.addView(cbVolDown);
        layout.addView(cbVolBoth);

        TextView headerZone = makeHeader("Размер нижней зоны:", d);
        layout.addView(headerZone);

        int curW = Prefs.getZoneWidthDp(this);
        TextView tvWidth = new TextView(this);
        tvWidth.setText("Ширина зоны: " + curW + " dp");
        layout.addView(tvWidth);

        SeekBar sbWidth = new SeekBar(this);
        sbWidth.setMax(200); // 60..260 dp
        sbWidth.setProgress(Math.max(0, curW - 60));
        sbWidth.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int val = 60 + progress;
                tvWidth.setText("Ширина зоны: " + val + " dp");
                saveInt(Prefs.KEY_ZONE_WIDTH, val);
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        layout.addView(sbWidth);

        int curH = Prefs.getZoneHeightDp(this);
        TextView tvHeight = new TextView(this);
        tvHeight.setText("Высота зоны: " + curH + " dp");
        tvHeight.setPadding(0, (int) (12 * d), 0, 0);
        layout.addView(tvHeight);

        SeekBar sbHeight = new SeekBar(this);
        sbHeight.setMax(50); // 16..66 dp
        sbHeight.setProgress(Math.max(0, curH - 16));
        sbHeight.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int val = 16 + progress;
                tvHeight.setText("Высота зоны: " + val + " dp");
                saveInt(Prefs.KEY_ZONE_HEIGHT, val);
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        layout.addView(sbHeight);

        CheckBox cbVisible = makeCheck("Подсветить зону (для удобной настройки)", Prefs.isZoneVisible(this), (b) -> saveBool(Prefs.KEY_ZONE_VISIBLE, b));
        cbVisible.setPadding(0, (int) (10 * d), 0, 0);
        layout.addView(cbVisible);

        TextView note = new TextView(this);
        note.setTextSize(13);
        note.setPadding(0, (int) (18 * d), 0, 0);
        note.setText("Настройки сохраняются автоматически при обновлениях и перезагрузке телефона.");
        layout.addView(note);

        setContentView(scroll);
    }

    private TextView makeHeader(String text, float d) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(16);
        tv.setPadding(0, (int) (18 * d), 0, (int) (8 * d));
        return tv;
    }

    interface BoolCallback { void onChanged(boolean val); }

    private CheckBox makeCheck(String title, boolean checked, BoolCallback cb) {
        CheckBox box = new CheckBox(this);
        box.setText(title);
        box.setChecked(checked);
        box.setOnCheckedChangeListener((buttonView, isChecked) -> cb.onChanged(isChecked));
        return box;
    }

    private void saveBool(String key, boolean val) {
        SharedPreferences.Editor ed = Prefs.get(this).edit();
        ed.putBoolean(key, val);
        ed.apply();
        notifyService();
    }

    private void saveInt(String key, int val) {
        SharedPreferences.Editor ed = Prefs.get(this).edit();
        ed.putInt(key, val);
        ed.apply();
        notifyService();
    }

    private void notifyService() {
        Intent intent = new Intent(Prefs.ACTION_RELOAD_SETTINGS);
        intent.setPackage(getPackageName());
        sendBroadcast(intent);
    }
}
