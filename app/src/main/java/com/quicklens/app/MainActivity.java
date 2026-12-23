package com.quicklens.app;

import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.Window;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.widget.CompoundButtonCompat;

public class MainActivity extends AppCompatActivity {

    private static final int BG_DARK = Color.parseColor("#0F131B");
    private static final int CARD_BG = Color.parseColor("#19202D");
    private static final int ACCENT = Color.parseColor("#4FC3F7");
    private static final int STROKE_CYAN = Color.parseColor("#554FC3F7");
    private static final int TEXT_PRIMARY = Color.parseColor("#F1F5F9");
    private static final int TEXT_SECONDARY = Color.parseColor("#94A3B8");

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Window window = getWindow();
        window.setStatusBarColor(BG_DARK);
        window.setNavigationBarColor(BG_DARK);

        float d = getResources().getDisplayMetrics().density;
        int pad = (int) (18 * d);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG_DARK);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, (int) (28 * d), pad, (int) (32 * d));
        scroll.addView(root);

        // Заголовок
        TextView title = new TextView(this);
        title.setText("QuickLens");
        title.setTextSize(26);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(TEXT_PRIMARY);
        root.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("Настройки вызова и нижней зоны");
        subtitle.setTextSize(14);
        subtitle.setTextColor(TEXT_SECONDARY);
        subtitle.setPadding(0, (int) (4 * d), 0, (int) (20 * d));
        root.addView(subtitle);

        // Кнопка включения службы
        Button btnAcc = new Button(this);
        btnAcc.setText("Открыть Специальные возможности");
        btnAcc.setAllCaps(false);
        btnAcc.setTextColor(Color.parseColor("#0B111A"));
        btnAcc.setTextSize(15);
        btnAcc.setTypeface(Typeface.DEFAULT_BOLD);
        btnAcc.setBackground(makeRoundedBg(ACCENT, 24 * d, 0, 0));
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (int) (50 * d)
        );
        btnLp.bottomMargin = (int) (18 * d);
        btnAcc.setLayoutParams(btnLp);
        btnAcc.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        root.addView(btnAcc);

        // Карточка 1: Способы вызова
        LinearLayout cardTriggers = makeCard(d);
        cardTriggers.addView(makeSectionTitle("Способы вызова", d));
        cardTriggers.addView(makeSubHint("Можно включить сразу несколько вариантов", d));

        cardTriggers.addView(makeCheck("Удержание внизу по центру", Prefs.isZoneEnabled(this), (b) -> saveBool(Prefs.KEY_ZONE_ENABLED, b), d));
        cardTriggers.addView(makeCheck("Двойное нажатие Громкость +", Prefs.isVolUpDouble(this), (b) -> saveBool(Prefs.KEY_VOL_UP_DOUBLE, b), d));
        cardTriggers.addView(makeCheck("Двойное нажатие Громкость –", Prefs.isVolDownDouble(this), (b) -> saveBool(Prefs.KEY_VOL_DOWN_DOUBLE, b), d));
        cardTriggers.addView(makeCheck("Одновременно Громкость + и –", Prefs.isVolBoth(this), (b) -> saveBool(Prefs.KEY_VOL_BOTH, b), d));
        root.addView(cardTriggers);

        // Карточка 2: Настройка нижней зоны
        LinearLayout cardZone = makeCard(d);
        cardZone.addView(makeSectionTitle("Нижняя зона нажатия", d));

        int curW = Prefs.getZoneWidthDp(this);
        TextView tvWidth = makeLabel("Ширина зоны: " + curW + " dp", d);
        cardZone.addView(tvWidth);

        SeekBar sbWidth = makeSeekBar(200, Math.max(0, curW - 60), d);
        sbWidth.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int val = 60 + progress;
                tvWidth.setText("Ширина зоны: " + val + " dp");
                saveInt(Prefs.KEY_ZONE_WIDTH, val);
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        cardZone.addView(sbWidth);

        int curH = Prefs.getZoneHeightDp(this);
        TextView tvHeight = makeLabel("Высота зоны: " + curH + " dp", d);
        tvHeight.setPadding(0, (int) (14 * d), 0, (int) (4 * d));
        cardZone.addView(tvHeight);

        SeekBar sbHeight = makeSeekBar(50, Math.max(0, curH - 16), d);
        sbHeight.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int val = 16 + progress;
                tvHeight.setText("Высота зоны: " + val + " dp");
                saveInt(Prefs.KEY_ZONE_HEIGHT, val);
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        cardZone.addView(sbHeight);

        CheckBox cbVisible = makeCheck("Подсветить зону (для проверки границ)", Prefs.isZoneVisible(this), (b) -> saveBool(Prefs.KEY_ZONE_VISIBLE, b), d);
        cbVisible.setPadding((int) (6 * d), (int) (12 * d), 0, 0);
        cardZone.addView(cbVisible);

        root.addView(cardZone);

        TextView note = new TextView(this);
        note.setTextSize(12.5f);
        note.setTextColor(TEXT_SECONDARY);
        note.setGravity(Gravity.CENTER);
        note.setPadding(0, (int) (8 * d), 0, 0);
        note.setText("Все настройки сохраняются при обновлениях и перезагрузке.");
        root.addView(note);

        setContentView(scroll);
    }

    private LinearLayout makeCard(float d) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (18 * d);
        card.setPadding(p, p, p, p);
        card.setBackground(makeRoundedBg(CARD_BG, 22 * d, (int) (1.2f * d), STROKE_CYAN));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.bottomMargin = (int) (16 * d);
        card.setLayoutParams(lp);
        return card;
    }

    private GradientDrawable makeRoundedBg(int fillColor, float radius, int strokePx, int strokeColor) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(fillColor);
        bg.setCornerRadius(radius);
        if (strokePx > 0) {
            bg.setStroke(strokePx, strokeColor);
        }
        return bg;
    }

    private TextView makeSectionTitle(String text, float d) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(16.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(TEXT_PRIMARY);
        tv.setPadding(0, 0, 0, (int) (4 * d));
        return tv;
    }

    private TextView makeSubHint(String text, float d) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(13);
        tv.setTextColor(TEXT_SECONDARY);
        tv.setPadding(0, 0, 0, (int) (10 * d));
        return tv;
    }

    private TextView makeLabel(String text, float d) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(14);
        tv.setTextColor(TEXT_PRIMARY);
        tv.setPadding(0, (int) (8 * d), 0, (int) (4 * d));
        return tv;
    }

    private SeekBar makeSeekBar(int max, int progress, float d) {
        SeekBar sb = new SeekBar(this);
        sb.setMax(max);
        sb.setProgress(progress);
        sb.setProgressTintList(ColorStateList.valueOf(ACCENT));
        sb.setThumbTintList(ColorStateList.valueOf(ACCENT));
        sb.setProgressBackgroundTintList(ColorStateList.valueOf(Color.parseColor("#334155")));
        return sb;
    }

    interface BoolCallback { void onChanged(boolean val); }

    private CheckBox makeCheck(String title, boolean checked, BoolCallback cb, float d) {
        CheckBox box = new CheckBox(this);
        box.setText(title);
        box.setTextColor(TEXT_PRIMARY);
        box.setTextSize(14.5f);
        box.setChecked(checked);
        box.setPadding((int) (6 * d), (int) (8 * d), 0, (int) (8 * d));
        CompoundButtonCompat.setButtonTintList(box, ColorStateList.valueOf(ACCENT));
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
