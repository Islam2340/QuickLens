package com.quicklens.app;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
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
    private Button btnTranslate;
    private String currentSelectedText = "";
    private final ExecutorService executor = Executors.newFixedThreadPool(2);
    private final List<OverlayView.TextBlockItem> mlKitBlocks = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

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
            finish();
            return;
        }

        buildUi(screenshot);
        runOcr(screenshot);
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
        bottomLp.bottomMargin = (int) (28 * d);
        bottomLp.leftMargin = (int) (16 * d);
        bottomLp.rightMargin = (int) (16 * d);
        bottomContainer.setLayoutParams(bottomLp);

        selectedTextBar = new LinearLayout(this);
        selectedTextBar.setOrientation(LinearLayout.VERTICAL);
        selectedTextBar.setBackground(makePillBg(Color.argb(230, 28, 28, 30), 18 * d));
        int p = (int) (12 * d);
        selectedTextBar.setPadding(p, p, p, p);
        selectedTextBar.setVisibility(View.GONE);

        selectedTextPreview = new TextView(this);
        selectedTextPreview.setTextColor(Color.WHITE);
        selectedTextPreview.setMaxLines(3);
        selectedTextBar.addView(selectedTextPreview);

        LinearLayout textActions = new LinearLayout(this);
        textActions.setOrientation(LinearLayout.HORIZONTAL);
        Button btnCopy = makeActionButton("Копировать");
        btnCopy.setOnClickListener(v -> copyToClipboard(currentSelectedText));
        Button btnSearchText = makeActionButton("Найти в Google");
        btnSearchText.setOnClickListener(v -> searchWeb(currentSelectedText));
        textActions.addView(btnCopy);
        textActions.addView(btnSearchText);
        selectedTextBar.addView(textActions);

        LinearLayout.LayoutParams selLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        selLp.bottomMargin = (int) (10 * d);
        selectedTextBar.setLayoutParams(selLp);
        bottomContainer.addView(selectedTextBar);

        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setOrientation(LinearLayout.HORIZONTAL);
        toolbar.setGravity(Gravity.CENTER);
        toolbar.setBackground(makePillBg(Color.argb(220, 20, 20, 22), 28 * d));
        toolbar.setPadding((int) (12 * d), (int) (6 * d), (int) (12 * d), (int) (6 * d));

        btnTranslate = makeActionButton("Перевести");
        btnTranslate.setOnClickListener(v -> toggleTranslation());

        Button btnSettings = makeActionButton("Настройки");
        btnSettings.setOnClickListener(v -> {
            startActivity(new Intent(this, MainActivity.class));
            finish();
        });

        Button btnClose = makeActionButton("Закрыть");
        btnClose.setOnClickListener(v -> finish());

        toolbar.addView(btnTranslate);
        toolbar.addView(btnSettings);
        toolbar.addView(btnClose);
        bottomContainer.addView(toolbar);

        root.addView(bottomContainer);
        setContentView(root);
    }

    private Button makeActionButton(String title) {
        Button btn = new Button(this);
        btn.setText(title);
        btn.setAllCaps(false);
        btn.setTextColor(Color.WHITE);
        btn.setBackgroundColor(Color.TRANSPARENT);
        return btn;
    }

    private GradientDrawable makePillBg(int color, float radius) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(radius);
        return bg;
    }

    private void runOcr(Bitmap bitmap) {
        // 1. ML Kit (латиница + китайский)
        TextRecognizer recognizer = TextRecognition.getClient(
                new ChineseTextRecognizerOptions.Builder().build());
        InputImage image = InputImage.fromBitmap(bitmap, 0);

        recognizer.process(image)
                .addOnSuccessListener(result -> {
                    synchronized (mlKitBlocks) {
                        mlKitBlocks.clear();
                        for (Text.TextBlock block : result.getTextBlocks()) {
                            if (block.getBoundingBox() != null && !block.getText().trim().isEmpty()) {
                                mlKitBlocks.add(new OverlayView.TextBlockItem(block.getText(), block.getBoundingBox()));
                            }
                        }
                        overlayView.setTextBlocks(new ArrayList<>(mlKitBlocks));
                    }
                    // 2. Tesseract (кириллица) поверх/в дополнение
                    runCyrillicOcr(bitmap);
                });
    }

    private void runCyrillicOcr(Bitmap bitmap) {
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
                        String line = it.getUTF8Text(TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE);
                        Rect rect = it.getBoundingRect(TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE);
                        if (line != null && rect != null) {
                            String trimmed = line.trim();
                            if (!trimmed.isEmpty() && containsCyrillic(trimmed)) {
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
                    runOnUiThread(() -> overlayView.setTextBlocks(merged));
                }
            } catch (Exception ignored) {}
        });
    }

    private boolean containsCyrillic(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c >= 'А' && c <= 'я') || c == 'Ё' || c == 'ё') return true;
        }
        return false;
    }

    private void toggleTranslation() {
        if (overlayView.isShowTranslation()) {
            overlayView.setShowTranslation(false);
            btnTranslate.setText("Перевести");
            return;
        }

        List<OverlayView.TextBlockItem> blocks = overlayView.getTextBlocks();
        if (blocks.isEmpty()) {
            Toast.makeText(this, "Текст на экране не найден", Toast.LENGTH_SHORT).show();
            return;
        }

        btnTranslate.setText("Перевод...");
        btnTranslate.setEnabled(false);

        executor.execute(() -> {
            for (OverlayView.TextBlockItem item : blocks) {
                if (item.translatedText == null) {
                    item.translatedText = translateToRussian(item.originalText);
                }
            }
            runOnUiThread(() -> {
                btnTranslate.setEnabled(true);
                btnTranslate.setText("Оригинал");
                overlayView.setShowTranslation(true);
            });
        });
    }

    private String translateToRussian(String text) {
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
            return text;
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
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
            finish();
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
                direct.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                if (direct.resolveActivity(pm) != null) {
                    grantUriPermission(pkg, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivity(direct);
                    finish();
                    return;
                }
            }

            // Запасной вариант, если Google Lens / Google не установлены
            Intent fallback = new Intent(Intent.ACTION_SEND);
            fallback.setType("image/jpeg");
            fallback.putExtra(Intent.EXTRA_STREAM, uri);
            fallback.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(fallback, "Найти по фото"));
            finish();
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
