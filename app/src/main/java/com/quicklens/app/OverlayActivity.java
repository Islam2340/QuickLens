package com.quicklens.app;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions;
import com.googlecode.tesseract.android.ResultIterator;
import com.googlecode.tesseract.android.TessBaseAPI;
import org.json.JSONArray;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class OverlayActivity extends AppCompatActivity {

    private OverlayView overlayView;
    private LinearLayout selectedTextBar;
    private TextView selectedTextPreview;
    private TextView hintTextView;
    private FrameLayout translateCircleBg;
    private TextView translateLabel;
    private FrameLayout circleModeBg;
    private boolean isTranslating = false;
    private String currentSelectedText = "";
    private final ExecutorService executor = Executors.newFixedThreadPool(2);
    private final List<OverlayView.TextBlockItem> mlKitBlocks = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Кнопка «Назад» просто закрывает оверлей и возвращает в предыдущее приложение
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                closeOverlay();
            }
        });

        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        getWindow().getAttributes().layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        WindowInsetsControllerCompat controller =
                new WindowInsetsControllerCompat(getWindow(), getWindow().getDecorView());
        controller.hide(WindowInsetsCompat.Type.systemBars());
        controller.setSystemBarsBehavior(
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);

        Bitmap screenshot = ScreenshotHolder.getBitmap();
        if (screenshot == null || screenshot.isRecycled()) {
            closeOverlay();
            return;
        }

        buildUi(screenshot);
        runOcr(screenshot);
    }

    private void closeOverlay() {
        finishAndRemoveTask();
        overridePendingTransition(0, 0);
    }

    private void buildUi(Bitmap screenshot) {
        float d = getResources().getDisplayMetrics().density;
        FrameLayout root = new FrameLayout(this);

        overlayView = new OverlayView(this);
        overlayView.setScreenshot(screenshot);
        overlayView.setOnInteractionListener(new OverlayView.OnInteractionListener() {
            @Override
            public void onTextBlockTapped(OverlayView.TextBlockItem item) {
                currentSelectedText = overlayView.isShowTranslation() && item.translatedText != null
                        ? item.translatedText
                        : item.originalText;
                selectedTextPreview.setText(currentSelectedText);
                selectedTextBar.setVisibility(View.VISIBLE);
            }

            @Override
            public void onEmptyTapped() {
                selectedTextBar.setVisibility(View.GONE);
            }

            @Override
            public void onRegionCircled(Bitmap croppedBitmap) {
                selectedTextBar.setVisibility(View.GONE);
                searchImageDirectly(croppedBitmap);
            }
        });
        root.addView(overlayView);

        LinearLayout bottomContainer = new LinearLayout(this);
        bottomContainer.setOrientation(LinearLayout.VERTICAL);
        bottomContainer.setGravity(Gravity.CENTER_HORIZONTAL);
        FrameLayout.LayoutParams bottomLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
        );
        bottomLp.bottomMargin = (int) (26 * d);
        bottomLp.leftMargin = (int) (18 * d);
        bottomLp.rightMargin = (int) (18 * d);
        bottomContainer.setLayoutParams(bottomLp);

        selectedTextBar = new LinearLayout(this);
        selectedTextBar.setOrientation(LinearLayout.VERTICAL);
        selectedTextBar.setBackground(makeGlassPanelBg(Color.parseColor("#D9161D28"), 20 * d, (int) (1.2f * d), Color.parseColor("#804FC3F7")));
        int sp = (int) (14 * d);
        selectedTextBar.setPadding(sp, (int) (12 * d), sp, (int) (10 * d));
        selectedTextBar.setVisibility(View.GONE);

        selectedTextPreview = new TextView(this);
        selectedTextPreview.setTextColor(Color.parseColor("#F1F5F9"));
        selectedTextPreview.setTextSize(14);
        selectedTextPreview.setMaxLines(3);
        selectedTextPreview.setPadding(0, 0, 0, (int) (10 * d));
        selectedTextBar.addView(selectedTextPreview);

        LinearLayout textActions = new LinearLayout(this);
        textActions.setOrientation(LinearLayout.HORIZONTAL);
        textActions.setGravity(Gravity.END);

        Button btnCopy = makeMiniPillButton("Копировать", Color.parseColor("#2AFFFFFF"), d);
        btnCopy.setOnClickListener(v -> copyToClipboard(currentSelectedText));
        LinearLayout.LayoutParams copyLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                (int) (36 * d)
        );
        copyLp.rightMargin = (int) (8 * d);
        btnCopy.setLayoutParams(copyLp);

        Button btnSearchText = makeMiniPillButton("Найти в Google", Color.parseColor("#4FC3F7"), d);
        btnSearchText.setTextColor(Color.parseColor("#0B111A"));
        btnSearchText.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                (int) (36 * d)
        ));
        btnSearchText.setOnClickListener(v -> searchWeb(currentSelectedText));

        textActions.addView(btnCopy);
        textActions.addView(btnSearchText);
        selectedTextBar.addView(textActions);

        LinearLayout.LayoutParams selLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        selLp.bottomMargin = (int) (12 * d);
        selectedTextBar.setLayoutParams(selLp);
        bottomContainer.addView(selectedTextBar);

        LinearLayout mainPanel = new LinearLayout(this);
        mainPanel.setOrientation(LinearLayout.VERTICAL);
        mainPanel.setGravity(Gravity.CENTER_HORIZONTAL);
        mainPanel.setBackground(makeGlassPanelBg(
                Color.parseColor("#CC1B2230"),
                24 * d,
                (int) (1.3f * d),
                Color.parseColor("#994FC3F7")
        ));
        mainPanel.setElevation(12 * d);
        mainPanel.setPadding((int) (14 * d), (int) (14 * d), (int) (14 * d), (int) (14 * d));
        mainPanel.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        ));

        hintTextView = new TextView(this);
        hintTextView.setText("Обведите объект или нажмите на текст");
        hintTextView.setTextColor(Color.parseColor("#E2E8F0"));
        hintTextView.setTextSize(13);
        hintTextView.setGravity(Gravity.CENTER);
        hintTextView.setPadding(0, 0, 0, (int) (14 * d));
        mainPanel.addView(hintTextView);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        row.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        ));

        ActionCircle circleItem = makeCircleAction(R.drawable.ic_sparkle, "ОБВЕСТИ", d, v -> {
            overlayView.clearSelection();
            selectedTextBar.setVisibility(View.GONE);
            hintTextView.setText("Проведите пальцем вокруг нужного объекта");
            circleModeBg.setBackground(makeCircleBg(Color.parseColor("#4D4FC3F7"), true, d));
        });
        circleModeBg = circleItem.circleBg;
        row.addView(circleItem.container);

        ActionCircle translateItem = makeCircleAction(R.drawable.ic_translate, "ПЕРЕВОД", d, v -> toggleTranslation());
        translateCircleBg = translateItem.circleBg;
        translateLabel = translateItem.label;
        row.addView(translateItem.container);

        ActionCircle settingsItem = makeCircleAction(R.drawable.ic_settings, "НАСТРОЙКИ", d, v -> {
            Intent intent = new Intent(this, MainActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
            closeOverlay();
        });
        row.addView(settingsItem.container);

        ActionCircle closeItem = makeCircleAction(R.drawable.ic_close, "ЗАКРЫТЬ", d, v -> closeOverlay());
        row.addView(closeItem.container);

        mainPanel.addView(row);
        bottomContainer.addView(mainPanel);

        root.addView(bottomContainer);
        setContentView(root);
    }

    private static class ActionCircle {
        final LinearLayout container;
        final FrameLayout circleBg;
        final TextView label;
        ActionCircle(LinearLayout container, FrameLayout circleBg, TextView label) {
            this.container = container; this.circleBg = circleBg; this.label = label;
        }
    }

    private ActionCircle makeCircleAction(int iconRes, String title, float d, View.OnClickListener clickListener) {
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER_HORIZONTAL);
        item.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        item.setClickable(true);
        item.setOnClickListener(clickListener);

        int size = (int) (46 * d);
        FrameLayout circle = new FrameLayout(this);
        circle.setBackground(makeCircleBg(Color.parseColor("#24FFFFFF"), false, d));
        circle.setLayoutParams(new LinearLayout.LayoutParams(size, size));

        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);
        int iconSize = (int) (22 * d);
        icon.setLayoutParams(new FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER));
        circle.addView(icon);

        TextView label = new TextView(this);
        label.setText(title);
        label.setTextColor(Color.parseColor("#CBD5E1"));
        label.setTextSize(9.5f);
        label.setTypeface(Typeface.DEFAULT_BOLD);
        label.setGravity(Gravity.CENTER);
        label.setSingleLine(true);
        label.setPadding(0, (int) (6 * d), 0, 0);

        item.addView(circle);
        item.addView(label);
        return new ActionCircle(item, circle, label);
    }

    private GradientDrawable makeCircleBg(int fillColor, boolean active, float d) {
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(fillColor);
        bg.setStroke((int) ((active ? 1.3f : 0.8f) * d), Color.parseColor(active ? "#4FC3F7" : "#33FFFFFF"));
        return bg;
    }

    private GradientDrawable makeGlassPanelBg(int fillColor, float radius, int strokePx, int strokeColor) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(fillColor);
        bg.setCornerRadius(radius);
        if (strokePx > 0) bg.setStroke(strokePx, strokeColor);
        return bg;
    }

    private Button makeMiniPillButton(String title, int bgColor, float d) {
        Button btn = new Button(this);
        btn.setText(title);
        btn.setAllCaps(false);
        btn.setTextSize(13);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setTextColor(Color.WHITE);
        btn.setPadding((int) (14 * d), 0, (int) (14 * d), 0);
        btn.setBackground(makeGlassPanelBg(bgColor, 18 * d, 0, 0));
        return btn;
    }

    private void runOcr(Bitmap bitmap) {
        int statusBarSkipPx = (int) (36 * getResources().getDisplayMetrics().density);
        TextRecognizer recognizer = TextRecognition.getClient(
                new ChineseTextRecognizerOptions.Builder().build());
        InputImage image = InputImage.fromBitmap(bitmap, 0);

        recognizer.process(image)
                .addOnSuccessListener(result -> {
                    synchronized (mlKitBlocks) {
                        mlKitBlocks.clear();
                        for (Text.TextBlock block : result.getTextBlocks()) {
                            Rect box = block.getBoundingBox();
                            if (box != null && box.bottom > statusBarSkipPx && !block.getText().trim().isEmpty()) {
                                mlKitBlocks.add(new OverlayView.TextBlockItem(block.getText().trim(), box));
                            }
                        }
                        overlayView.setTextBlocks(new ArrayList<>(mlKitBlocks));
                    }
                    runCyrillicOcr(bitmap, statusBarSkipPx);
                });
    }

    private void runCyrillicOcr(Bitmap bitmap, int statusBarSkipPx) {
        executor.execute(() -> {
            try {
                File tessDir = new File(getFilesDir(), "tessdata");
                if (!tessDir.exists()) tessDir.mkdirs();
                File trainedData = new File(tessDir, "rus.traineddata");
                if (!trainedData.exists()) {
                    try (InputStream in = getAssets().open("tessdata/rus.traineddata");
                         FileOutputStream out = new FileOutputStream(trainedData)) {
                        byte[] buf = new byte[8192];
                        int len;
                        while ((len = in.read(buf)) > 0) out.write(buf, 0, len);
                    }
                }

                TessBaseAPI tess = new TessBaseAPI();
                if (!tess.init(getFilesDir().getAbsolutePath(), "rus")) {
                    tess.recycle();
                    return;
                }
                tess.setImage(bitmap);
                tess.getUTF8Text();

                List<OverlayView.TextBlockItem> rusBlocks = new ArrayList<>();
                ResultIterator it = tess.getResultIterator();
                if (it != null) {
                    it.begin();
                    do {
                        float conf = it.confidence(TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE);
                        String line = it.getUTF8Text(TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE);
                        Rect rect = it.getBoundingRect(TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE);
                        // Принимаем кириллицу только при высокой уверенности, чтобы не портить английский текст
                        if (conf >= 75f && line != null && rect != null && rect.bottom > statusBarSkipPx) {
                            String trimmed = line.trim();
                            if (isCleanCyrillic(trimmed)) {
                                rusBlocks.add(new OverlayView.TextBlockItem(trimmed, rect));
                            }
                        }
                    } while (it.next(TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE));
                    it.delete();
                }
                tess.recycle();

                if (!rusBlocks.isEmpty()) {
                    List<OverlayView.TextBlockItem> merged = new ArrayList<>(rusBlocks);
                    synchronized (mlKitBlocks) {
                        for (OverlayView.TextBlockItem ml : mlKitBlocks) {
                            boolean overlapsRus = false;
                            for (OverlayView.TextBlockItem ru : rusBlocks) {
                                if (Rect.intersects(ml.bitmapRect, ru.bitmapRect)) {
                                    overlapsRus = true;
                                    break;
                                }
                            }
                            if (!overlapsRus) merged.add(ml);
                        }
                    }
                    runOnUiThread(() -> {
                        if (!overlayView.isShowTranslation()) {
                            overlayView.setTextBlocks(merged);
                        }
                    });
                }
            } catch (Exception ignored) {}
        });
    }

    private boolean isCleanCyrillic(String s) {
        if (s.length() < 2) return false;
        int cyr = 0, total = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c)) continue;
            total++;
            if ((c >= 'А' && c <= 'я') || c == 'Ё' || c == 'ё') cyr++;
        }
        return total > 0 && ((float) cyr / total) >= 0.65f;
    }

    private void toggleTranslation() {
        if (isTranslating) return;
        float d = getResources().getDisplayMetrics().density;

        if (overlayView.isShowTranslation()) {
            overlayView.setShowTranslation(false);
            translateCircleBg.setBackground(makeCircleBg(Color.parseColor("#24FFFFFF"), false, d));
            translateLabel.setText("ПЕРЕВОД");
            hintTextView.setText("Обведите объект или нажмите на текст");
            return;
        }

        // Для перевода всегда используем чистые блоки ML Kit (без искажений от русского Tesseract)
        List<OverlayView.TextBlockItem> blocks;
        synchronized (mlKitBlocks) {
            blocks = new ArrayList<>(mlKitBlocks);
        }
        if (blocks.isEmpty()) {
            Toast.makeText(this, "Текст на экране не найден", Toast.LENGTH_SHORT).show();
            return;
        }

        isTranslating = true;
        hintTextView.setText("Переводим экран...");
        translateCircleBg.setBackground(makeCircleBg(Color.parseColor("#4D4FC3F7"), true, d));

        executor.execute(() -> {
            batchTranslateToRussian(blocks);
            runOnUiThread(() -> {
                isTranslating = false;
                overlayView.setTextBlocks(blocks);
                translateLabel.setText("ОРИГИНАЛ");
                hintTextView.setText("Экран переведён • нажмите на блок для копирования");
                overlayView.setShowTranslation(true);
            });
        });
    }

    private void batchTranslateToRussian(List<OverlayView.TextBlockItem> blocks) {
        List<OverlayView.TextBlockItem> needTranslate = new ArrayList<>();
        StringBuilder joined = new StringBuilder();
        String sep = "\n###\n";

        for (OverlayView.TextBlockItem item : blocks) {
            if (item.translatedText == null) {
                if (needTranslate.size() > 0) joined.append(sep);
                joined.append(item.originalText.replace("\n", " "));
                needTranslate.add(item);
            }
        }
        if (needTranslate.isEmpty()) return;

        // 1 быстрый пакетный запрос вместо десятков отдельных
        String batchResult = translateSingleText(joined.toString());
        if (batchResult != null) {
            String[] parts = batchResult.split("\s*###\s*");
            if (parts.length == needTranslate.size()) {
                for (int i = 0; i < needTranslate.size(); i++) {
                    needTranslate.get(i).translatedText = parts[i].trim();
                }
                return;
            }
        }

        // Запасной вариант, если разделитель сбился
        for (OverlayView.TextBlockItem item : needTranslate) {
            String res = translateSingleText(item.originalText.replace("\n", " "));
            item.translatedText = res != null ? res : item.originalText;
        }
    }

    private String translateSingleText(String text) {
        try {
            String encoded = URLEncoder.encode(text, StandardCharsets.UTF_8.name());
            URL url = new URL("https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=ru&dt=t&q=" + encoded);
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(5000);
            conn.setRequestProperty("User-Agent", "Mozilla/5.0");

            try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) sb.append(line);

                JSONArray root = new JSONArray(sb.toString());
                JSONArray sentences = root.getJSONArray(0);
                StringBuilder translated = new StringBuilder();
                for (int i = 0; i < sentences.length(); i++) {
                    translated.append(sentences.getJSONArray(i).getString(0));
                }
                return translated.toString();
            }
        } catch (Exception e) {
            return null;
        }
    }

    private void copyToClipboard(String text) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("QuickLens", text));
            Toast.makeText(this, "Скопировано", Toast.LENGTH_SHORT).show();
        }
    }

    private void searchWeb(String query) {
        try {
            String url = "https://www.google.com/search?q=" + URLEncoder.encode(query, "UTF-8");
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            closeOverlay();
        } catch (Exception ignored) {}
    }

    private void searchImageDirectly(Bitmap cropped) {
        try {
            File file = new File(getCacheDir(), "crop.jpg");
            try (FileOutputStream fos = new FileOutputStream(file)) {
                cropped.compress(Bitmap.CompressFormat.JPEG, 92, fos);
            }
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".provider", file);

            String[] lensPackages = {
                "com.google.ar.lens",
                "com.google.android.googlequicksearchbox"
            };

            PackageManager pm = getPackageManager();
            for (String pkg : lensPackages) {
                Intent direct = new Intent(Intent.ACTION_SEND);
                direct.setType("image/jpeg");
                direct.putExtra(Intent.EXTRA_STREAM, uri);
                direct.setPackage(pkg);
                direct.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                if (direct.resolveActivity(pm) != null) {
                    grantUriPermission(pkg, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivity(direct);
                    closeOverlay();
                    return;
                }
            }

            Intent fallback = new Intent(Intent.ACTION_SEND);
            fallback.setType("image/jpeg");
            fallback.putExtra(Intent.EXTRA_STREAM, uri);
            fallback.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(Intent.createChooser(fallback, "Найти по фото"));
            closeOverlay();
        } catch (Exception e) {
            Toast.makeText(this, "Ошибка отправки фото", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        executor.shutdownNow();
    }
}
