package com.quicklens.app;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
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
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.widget.CompoundButtonCompat;
import com.google.mlkit.nl.translate.TranslateLanguage;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {

    private static final int BG_DARK = Color.parseColor("#0F131B");
    private static final int CARD_BG = Color.parseColor("#19202D");
    private static final int ACCENT = Color.parseColor("#4FC3F7");
    private static final int STROKE_CYAN = Color.parseColor("#554FC3F7");
    private static final int TEXT_PRIMARY = Color.parseColor("#F1F5F9");
    private static final int TEXT_SECONDARY = Color.parseColor("#94A3B8");

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private Button btnEnModel;
    private Button btnZhModel;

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

        TextView title = new TextView(this);
        title.setText("QuickLens");
        title.setTextSize(26);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(TEXT_PRIMARY);
        root.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("Настройки вызова, перевода и нижних зон");
        subtitle.setTextSize(14);
        subtitle.setTextColor(TEXT_SECONDARY);
        subtitle.setPadding(0, (int) (4 * d), 0, (int) (20 * d));
        root.addView(subtitle);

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

        // Быстрый переключатель подсветки зон в самом верху
        LinearLayout cardVisibleTop = makeCard(d);
        CheckBox cbVisible = makeCheck("Подсветить все активные зоны", Prefs.isZoneVisible(this), (b) -> saveBool(Prefs.KEY_ZONE_VISIBLE, b), d);
        cardVisibleTop.addView(cbVisible);
        root.addView(cardVisibleTop);

        // Карточка 1: Переводчик (Онлайн / Офлайн)
        LinearLayout cardOffline = makeCard(d);
        cardOffline.addView(makeSectionTitle("Перевод на русский (Онлайн / Офлайн)", d));
        cardOffline.addView(makeSubHint("Онлайн-перевод точнее. Офлайн работает без интернета, если скачаны словари (~30 МБ).", d));

        cardOffline.addView(makeCheck(
                "Отдавать предпочтение офлайн-переводу",
                Prefs.isPreferOffline(this),
                (b) -> saveBool(Prefs.KEY_PREFER_OFFLINE, b),
                d
        ));

        btnEnModel = makeActionPill("Английский → Русский: проверка...", d);
        btnEnModel.setOnClickListener(v -> handleOfflineModelClick(TranslateLanguage.ENGLISH, "Английский", btnEnModel));
        cardOffline.addView(btnEnModel);

        btnZhModel = makeActionPill("Китайский → Русский: проверка...", d);
        btnZhModel.setOnClickListener(v -> handleOfflineModelClick(TranslateLanguage.CHINESE, "Китайский", btnZhModel));
        cardOffline.addView(btnZhModel);

        root.addView(cardOffline);
        refreshOfflineModelButtons();

        // Карточка 2: Способы вызова QuickLens
        LinearLayout cardTriggers = makeCard(d);
        cardTriggers.addView(makeSectionTitle("Способы вызова QuickLens", d));
        cardTriggers.addView(makeSubHint("Можно включить сразу несколько вариантов", d));
        cardTriggers.addView(makeCheck("Удержание внизу по центру", Prefs.isZoneEnabled(this), (b) -> saveBool(Prefs.KEY_ZONE_ENABLED, b), d));
        cardTriggers.addView(makeCheck("Двойное нажатие Громкость +", Prefs.isVolUpDouble(this), (b) -> saveBool(Prefs.KEY_VOL_UP_DOUBLE, b), d));
        cardTriggers.addView(makeCheck("Двойное нажатие Громкость –", Prefs.isVolDownDouble(this), (b) -> saveBool(Prefs.KEY_VOL_DOWN_DOUBLE, b), d));
        cardTriggers.addView(makeCheck("Одновременно Громкость + и –", Prefs.isVolBoth(this), (b) -> saveBool(Prefs.KEY_VOL_BOTH, b), d));
        root.addView(cardTriggers);

        // Карточка 3: Центральная зона
        LinearLayout cardZone = makeCard(d);
        cardZone.addView(makeSectionTitle("Центральная зона (голубая)", d));
        addSizeSliders(cardZone, Prefs.getZoneWidthDp(this), Prefs.getZoneHeightDp(this),
                60, 200, Prefs.KEY_ZONE_WIDTH, Prefs.KEY_ZONE_HEIGHT, d);
        root.addView(cardZone);

        // Карточка 4: Левая нижняя зона
        root.addView(makeCornerZoneCard(
                "Левая нижняя зона (зелёная)",
                Prefs.isLeftEnabled(this), Prefs.KEY_LEFT_ENABLED,
                Prefs.getLeftWidthDp(this), Prefs.getLeftHeightDp(this),
                Prefs.KEY_LEFT_WIDTH, Prefs.KEY_LEFT_HEIGHT,
                Prefs.getLeftLabel(this), Prefs.KEY_LEFT_PKG, Prefs.KEY_LEFT_LABEL,
                d
        ));

        // Карточка 5: Правая нижняя зона
        root.addView(makeCornerZoneCard(
                "Правая нижняя зона (оранжевая)",
                Prefs.isRightEnabled(this), Prefs.KEY_RIGHT_ENABLED,
                Prefs.getRightWidthDp(this), Prefs.getRightHeightDp(this),
                Prefs.KEY_RIGHT_WIDTH, Prefs.KEY_RIGHT_HEIGHT,
                Prefs.getRightLabel(this), Prefs.KEY_RIGHT_PKG, Prefs.KEY_RIGHT_LABEL,
                d
        ));

        TextView note = new TextView(this);
        note.setTextSize(12.5f);
        note.setTextColor(TEXT_SECONDARY);
        note.setGravity(Gravity.CENTER);
        note.setPadding(0, (int) (8 * d), 0, 0);
        note.setText("Удержание на кнопке «ПЕРЕВОД» открывает выбор языка (по умолчанию Авто).");
        root.addView(note);

        setContentView(scroll);
    }

    private void refreshOfflineModelButtons() {
        executor.execute(() -> {
            boolean enReady = TranslationHelper.isOfflineModelReady(TranslateLanguage.ENGLISH);
            boolean zhReady = TranslationHelper.isOfflineModelReady(TranslateLanguage.CHINESE);
            runOnUiThread(() -> {
                btnEnModel.setText(enReady ? "Английский: Скачан ✓ (нажмите, чтобы удалить)" : "Скачать Английский (офлайн)");
                btnZhModel.setText(zhReady ? "Китайский: Скачан ✓ (нажмите, чтобы удалить)" : "Скачать Китайский (офлайн)");
            });
        });
    }

    private void handleOfflineModelClick(String mlKitLang, String title, Button btn) {
        btn.setEnabled(false);
        executor.execute(() -> {
            boolean ready = TranslationHelper.isOfflineModelReady(mlKitLang);
            runOnUiThread(() -> {
                if (ready) {
                    btn.setText(title + ": удаление...");
                    TranslationHelper.deleteOfflineModel(mlKitLang, (ok, msg) -> {
                        btn.setEnabled(true);
                        Toast.makeText(this, ok ? title + " удалён" : "Ошибка: " + msg, Toast.LENGTH_SHORT).show();
                        refreshOfflineModelButtons();
                    });
                } else {
                    btn.setText(title + ": скачивание...");
                    TranslationHelper.downloadOfflineModel(mlKitLang, (ok, msg) -> {
                        btn.setEnabled(true);
                        Toast.makeText(this, ok ? title + " готов к офлайн-переводу!" : "Ошибка загрузки: " + msg, Toast.LENGTH_LONG).show();
                        refreshOfflineModelButtons();
                    });
                }
            });
        });
    }

    private Button makeActionPill(String text, float d) {
        Button btn = new Button(this);
        btn.setAllCaps(false);
        btn.setTextColor(TEXT_PRIMARY);
        btn.setTextSize(14);
        btn.setText(text);
        btn.setBackground(makeRoundedBg(Color.parseColor("#263348"), 16 * d, (int) (1 * d), STROKE_CYAN));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (int) (44 * d)
        );
        lp.topMargin = (int) (6 * d);
        lp.bottomMargin = (int) (6 * d);
        btn.setLayoutParams(lp);
        return btn;
    }

    private LinearLayout makeCornerZoneCard(
            String title, boolean enabled, String keyEnabled,
            int curW, int curH, String keyW, String keyH,
            String curAppLabel, String keyPkg, String keyLabel, float d
    ) {
        LinearLayout card = makeCard(d);
        card.addView(makeSectionTitle(title, d));
        card.addView(makeCheck("Включить удержание в этом углу", enabled, (b) -> saveBool(keyEnabled, b), d));

        Button btnPick = makeActionPill(curAppLabel.isEmpty() ? "Выбрать приложение..." : "Приложение: " + curAppLabel, d);
        btnPick.setOnClickListener(v -> showAppPickerDialog((pkg, label) -> {
            SharedPreferences.Editor ed = Prefs.get(this).edit();
            ed.putString(keyPkg, pkg);
            ed.putString(keyLabel, label);
            ed.apply();
            btnPick.setText("Приложение: " + label);
            notifyService();
        }));
        card.addView(btnPick);

        addSizeSliders(card, curW, curH, 30, 140, keyW, keyH, d);
        return card;
    }

    private void addSizeSliders(LinearLayout parent, int curW, int curH, int minW, int maxRangeW, String keyW, String keyH, float d) {
        TextView tvWidth = makeLabel("Длина (ширина): " + curW + " dp", d);
        parent.addView(tvWidth);

        SeekBar sbWidth = makeSeekBar(maxRangeW, Math.max(0, curW - minW), d);
        sbWidth.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int val = minW + progress;
                tvWidth.setText("Длина (ширина): " + val + " dp");
                saveInt(keyW, val);
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        parent.addView(sbWidth);

        TextView tvHeight = makeLabel("Высота: " + curH + " dp", d);
        tvHeight.setPadding(0, (int) (12 * d), 0, (int) (4 * d));
        parent.addView(tvHeight);

        SeekBar sbHeight = makeSeekBar(50, Math.max(0, curH - 16), d);
        sbHeight.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int val = 16 + progress;
                tvHeight.setText("Высота: " + val + " dp");
                saveInt(keyH, val);
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        parent.addView(sbHeight);
    }

    interface AppSelectedCallback { void onSelected(String pkg, String label); }

    private static class AppEntry {
        final String label;
        final String pkg;
        AppEntry(String label, String pkg) { this.label = label; this.pkg = pkg; }
    }

    private void showAppPickerDialog(AppSelectedCallback cb) {
        PackageManager pm = getPackageManager();
        Intent mainIntent = new Intent(Intent.ACTION_MAIN, null);
        mainIntent.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> resolved = pm.queryIntentActivities(mainIntent, 0);

        List<AppEntry> apps = new ArrayList<>();
        for (ResolveInfo info : resolved) {
            String pkg = info.activityInfo.packageName;
            if (pkg.equals(getPackageName())) continue;
            CharSequence label = info.loadLabel(pm);
            apps.add(new AppEntry(label != null ? label.toString() : pkg, pkg));
        }
        Collections.sort(apps, (a, b) -> a.label.compareToIgnoreCase(b.label));

        String[] names = new String[apps.size()];
        for (int i = 0; i < apps.size(); i++) names[i] = apps.get(i).label;

        new AlertDialog.Builder(this)
                .setTitle("Выберите приложение")
                .setItems(names, (dialog, which) -> {
                    AppEntry chosen = apps.get(which);
                    cb.onSelected(chosen.pkg, chosen.label);
                })
                .setNegativeButton("Отмена", null)
                .show();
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
        if (strokePx > 0) bg.setStroke(strokePx, strokeColor);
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
        Prefs.get(this).edit().putBoolean(key, val).apply();
        notifyService();
    }

    private void saveInt(String key, int val) {
        Prefs.get(this).edit().putInt(key, val).apply();
        notifyService();
    }

    private void notifyService() {
        Intent intent = new Intent(Prefs.ACTION_RELOAD_SETTINGS);
        intent.setPackage(getPackageName());
        sendBroadcast(intent);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        executor.shutdownNow();
    }
}
