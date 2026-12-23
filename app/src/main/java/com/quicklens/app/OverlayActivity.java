package com.quicklens.app;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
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
import org.json.JSONArray;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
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
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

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
                shareImageForSearch(croppedBitmap);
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

        Button btnClose = makeActionButton("Закрыть");
        btnClose.setOnClickListener(v -> finish());

        toolbar.addView(btnTranslate);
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
        TextRecognizer recognizer = TextRecognition.getClient(
                new ChineseTextRecognizerOptions.Builder().build());
        InputImage image = InputImage.fromBitmap(bitmap, 0);

        recognizer.process(image)
                .addOnSuccessListener(result -> {
                    List<OverlayView.TextBlockItem> items = new ArrayList<>();
                    for (Text.TextBlock block : result.getTextBlocks()) {
                        if (block.getBoundingBox() != null && !block.getText().trim().isEmpty()) {
                            items.add(new OverlayView.TextBlockItem(block.getText(), block.getBoundingBox()));
                        }
                    }
                    overlayView.setTextBlocks(items);
                });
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

    private void shareImageForSearch(Bitmap cropped) {
        try {
            File file = new File(getCacheDir(), "crop.jpg");
            try (FileOutputStream fos = new FileOutputStream(file)) {
                cropped.compress(Bitmap.CompressFormat.JPEG, 92, fos);
            }
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".provider", file);
            Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType("image/jpeg");
            intent.putExtra(Intent.EXTRA_STREAM, uri);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(intent, "Найти по фото (Google Объектив / Яндекс)"));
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
