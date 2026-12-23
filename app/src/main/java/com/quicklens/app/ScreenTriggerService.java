package com.quicklens.app;

import android.accessibilityservice.AccessibilityService;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.HardwareBuffer;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.Display;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.core.content.FileProvider;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions;
import com.googlecode.tesseract.android.ResultIterator;
import com.googlecode.tesseract.android.TessBaseAPI;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ScreenTriggerService extends AccessibilityService {

    private WindowManager windowManager;
    private View centerZoneView;
    private View leftZoneView;
    private View rightZoneView;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService bgExecutor = Executors.newFixedThreadPool(2);

    // Статичный оверлей (прямо в сервисе — никогда не выкидывает из приложения!)
    private FrameLayout staticOverlayRoot;
    private OverlayView overlayView;
    private LinearLayout selectedTextBar;
    private TextView selectedTextPreview;
    private TextView hintTextView;
    private FrameLayout circleModeBg;
    private TextView translateLabel;
    private FrameLayout langPickerOverlay;
    private String currentSelectedText = "";
    private Bitmap staticScreenshot;
    private final List<OverlayView.TextBlockItem> mlKitBlocks = new ArrayList<>();

    // Живой перевод с прокруткой
    private boolean liveTranslateActive = false;
    private boolean liveCaptureInProgress = false;
    private long lastLiveCaptureMs = 0;
    private LiveTranslationView liveTranslationView;
    private LinearLayout liveControlPill;
    private WindowManager.LayoutParams livePillParams;

    private static final long LONG_PRESS_MS = 450;
    private static final float MOVE_CANCEL_DP = 18f;
    private static final long DOUBLE_PRESS_WINDOW_MS = 380;
    private static final long LIVE_DEBOUNCE_MS = 300;
    private static final long LIVE_MIN_INTERVAL_MS = 1050;

    private long lastVolUpTime = 0;
    private long lastVolDownTime = 0;
    private boolean volUpPressed = false;
    private boolean volDownPressed = false;

    private final Runnable liveCaptureRunnable = this::performLiveTranslateCapture;

    private final BroadcastReceiver serviceReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (Prefs.ACTION_RELOAD_SETTINGS.equals(action)) {
                updateAllTriggerZones();
            } else if (Prefs.ACTION_START_LIVE_TRANSLATE.equals(action)) {
                startLiveTranslateMode();
            } else if (Prefs.ACTION_STOP_LIVE_TRANSLATE.equals(action)) {
                stopLiveTranslateMode();
            }
        }
    };

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        IntentFilter filter = new IntentFilter();
        filter.addAction(Prefs.ACTION_RELOAD_SETTINGS);
        filter.addAction(Prefs.ACTION_START_LIVE_TRANSLATE);
        filter.addAction(Prefs.ACTION_STOP_LIVE_TRANSLATE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(serviceReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(serviceReceiver, filter);
        }
        updateAllTriggerZones();
    }

    private void safeRemoveView(View v) {
        if (v != null && windowManager != null) {
            try {
                windowManager.removeView(v);
            } catch (Exception ignored) {}
        }
    }

    private void updateAllTriggerZones() {
        safeRemoveView(centerZoneView); centerZoneView = null;
        safeRemoveView(leftZoneView); leftZoneView = null;
        safeRemoveView(rightZoneView); rightZoneView = null;

        boolean visible = Prefs.isZoneVisible(this);

        if (Prefs.isZoneEnabled(this)) {
            centerZoneView = createZoneView(
                    Prefs.getZoneWidthDp(this),
                    Prefs.getZoneHeightDp(this),
                    Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL,
                    visible ? Color.argb(105, 79, 195, 247) : Color.argb(1, 255, 255, 255),
                    this::triggerCapture,
                    true
            );
        }

        if (Prefs.isLeftEnabled(this)) {
            leftZoneView = createZoneView(
                    Prefs.getLeftWidthDp(this),
                    Prefs.getLeftHeightDp(this),
                    Gravity.BOTTOM | Gravity.START,
                    visible ? Color.argb(105, 76, 175, 80) : Color.argb(1, 255, 255, 255),
                    () -> launchAppByPackage(Prefs.getLeftPkg(this)),
                    false
            );
        }

        if (Prefs.isRightEnabled(this)) {
            rightZoneView = createZoneView(
                    Prefs.getRightWidthDp(this),
                    Prefs.getRightHeightDp(this),
                    Gravity.BOTTOM | Gravity.END,
                    visible ? Color.argb(105, 255, 152, 0) : Color.argb(1, 255, 255, 255),
                    () -> launchAppByPackage(Prefs.getRightPkg(this)),
                    false
            );
        }
    }

    private View createZoneView(int widthDp, int heightDp, int gravity, int bgColor, Runnable onLongPress, boolean isCenter) {
        float density = getResources().getDisplayMetrics().density;
        int widthPx = (int) (widthDp * density);
        int heightPx = (int) (heightDp * density);
        float cancelSlopPx = MOVE_CANCEL_DP * density;

        View view = new View(this);
        view.setBackgroundColor(bgColor);

        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                widthPx,
                heightPx,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
        );
        params.gravity = gravity;

        final float[] downPos = new float[2];
        final boolean[] triggered = new boolean[1];
        final boolean[] moved = new boolean[1];
        final Runnable task = () -> {
            triggered[0] = true;
            onLongPress.run();
        };

        view.setOnTouchListener((v, event) -> {
            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    triggered[0] = false;
                    moved[0] = false;
                    downPos[0] = event.getRawX();
                    downPos[1] = event.getRawY();
                    handler.postDelayed(task, LONG_PRESS_MS);
                    return true;

                case MotionEvent.ACTION_MOVE:
                    float dx = Math.abs(event.getRawX() - downPos[0]);
                    float dy = Math.abs(event.getRawY() - downPos[1]);
                    if (dx > cancelSlopPx || dy > cancelSlopPx) {
                        moved[0] = true;
                        handler.removeCallbacks(task);
                    }
                    return true;

                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    handler.removeCallbacks(task);
                    // Короткий тап по центральной зоне во время живого перевода — мгновенный выход
                    if (isCenter && liveTranslateActive && !triggered[0] && !moved[0]) {
                        vibrateShort();
                        stopLiveTranslateMode();
                        return true;
                    }
                    return triggered[0];
            }
            return false;
        });

        windowManager.addView(view, params);
        return view;
    }

    // ==================== СТАТИЧНЫЙ ОВЕРЛЕЙ (БЕЗ ACTIVITY) ====================

    private void showStaticOverlay(Bitmap screenshot) {
        closeStaticOverlay();
        staticScreenshot = screenshot;

        float d = getResources().getDisplayMetrics().density;

        staticOverlayRoot = new FrameLayout(this) {
            @Override
            public boolean dispatchKeyEvent(KeyEvent event) {
                if (event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
                    if (event.getAction() == KeyEvent.ACTION_UP) {
                        if (langPickerOverlay != null && langPickerOverlay.getVisibility() == View.VISIBLE) {
                            langPickerOverlay.setVisibility(View.GONE);
                        } else {
                            closeStaticOverlay();
                        }
                    }
                    return true;
                }
                return super.dispatchKeyEvent(event);
            }
        };
        staticOverlayRoot.setFocusableInTouchMode(true);

        overlayView = new OverlayView(this);
        overlayView.setScreenshot(screenshot);
        overlayView.setOnInteractionListener(new OverlayView.OnInteractionListener() {
            @Override
            public void onTextBlockTapped(OverlayView.TextBlockItem item) {
                currentSelectedText = item.originalText;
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

            @Override
            public void onBackGesture() {
                if (langPickerOverlay != null && langPickerOverlay.getVisibility() == View.VISIBLE) {
                    langPickerOverlay.setVisibility(View.GONE);
                } else {
                    closeStaticOverlay();
                }
            }
        });
        staticOverlayRoot.addView(overlayView);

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

        String langShort = TranslationHelper.getLangShortName(Prefs.getSourceLang(this));
        String trTitle = "auto".equals(Prefs.getSourceLang(this)) ? "ПЕРЕВОД" : "ПЕРЕВОД (" + langShort + ")";
        ActionCircle translateItem = makeCircleAction(R.drawable.ic_translate, trTitle, d, v -> {
            closeStaticOverlay();
            startLiveTranslateMode();
        });
        translateLabel = translateItem.label;
        translateItem.container.setOnLongClickListener(v -> {
            showInlineLanguagePicker(d);
            return true;
        });
        row.addView(translateItem.container);

        ActionCircle settingsItem = makeCircleAction(R.drawable.ic_settings, "НАСТРОЙКИ", d, v -> {
            closeStaticOverlay();
            Intent intent = new Intent(this, MainActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        });
        row.addView(settingsItem.container);

        ActionCircle closeItem = makeCircleAction(R.drawable.ic_close, "ЗАКРЫТЬ", d, v -> closeStaticOverlay());
        row.addView(closeItem.container);

        mainPanel.addView(row);
        bottomContainer.addView(mainPanel);
        staticOverlayRoot.addView(bottomContainer);

        // Встроенное меню выбора языка (работает поверх любого приложения без диалоговых ошибок)
        langPickerOverlay = new FrameLayout(this);
        langPickerOverlay.setBackgroundColor(Color.parseColor("#99000000"));
        langPickerOverlay.setVisibility(View.GONE);
        langPickerOverlay.setOnClickListener(v -> langPickerOverlay.setVisibility(View.GONE));
        staticOverlayRoot.addView(langPickerOverlay);

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
        );
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        lp.setFitInsetsTypes(0);

        windowManager.addView(staticOverlayRoot, lp);
        staticOverlayRoot.requestFocus();

        runStaticOcr(screenshot);
    }

    private void showInlineLanguagePicker(float d) {
        if (langPickerOverlay == null) return;
        langPickerOverlay.removeAllViews();

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(makeGlassPanelBg(Color.parseColor("#F019202D"), 22 * d, (int) (1.3f * d), Color.parseColor("#994FC3F7")));
        int p = (int) (18 * d);
        card.setPadding(p, p, p, p);
        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                (int) (290 * d),
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
        );
        card.setLayoutParams(cardLp);
        card.setOnClickListener(v -> {}); // не закрывать при тапе внутри

        TextView title = new TextView(this);
        title.setText("Язык оригинала");
        title.setTextColor(Color.WHITE);
        title.setTextSize(16.5f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(0, 0, 0, (int) (10 * d));
        card.addView(title);

        ScrollView scroll = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);

        String current = Prefs.getSourceLang(this);
        for (int i = 0; i < TranslationHelper.LANG_CODES.length; i++) {
            final String code = TranslationHelper.LANG_CODES[i];
            final String name = TranslationHelper.LANG_NAMES[i];
            boolean selected = code.equals(current);

            TextView item = new TextView(this);
            item.setText((selected ? "●  " : "○  ") + name);
            item.setTextColor(selected ? Color.parseColor("#4FC3F7") : Color.parseColor("#E2E8F0"));
            item.setTextSize(15);
            item.setPadding((int) (6 * d), (int) (10 * d), (int) (6 * d), (int) (10 * d));
            item.setOnClickListener(v -> {
                Prefs.setSourceLang(this, code);
                String shortName = TranslationHelper.getLangShortName(code);
                if (translateLabel != null) {
                    translateLabel.setText("auto".equals(code) ? "ПЕРЕВОД" : "ПЕРЕВОД (" + shortName + ")");
                }
                langPickerOverlay.setVisibility(View.GONE);
                Toast.makeText(this, "Язык: " + name, Toast.LENGTH_SHORT).show();
            });
            list.addView(item);
        }

        card.addView(scroll);
        langPickerOverlay.addView(card);
        langPickerOverlay.setVisibility(View.VISIBLE);
    }

    private void closeStaticOverlay() {
        safeRemoveView(staticOverlayRoot);
        staticOverlayRoot = null;
        overlayView = null;
        langPickerOverlay = null;
        if (staticScreenshot != null && !staticScreenshot.isRecycled()) {
            staticScreenshot.recycle();
            staticScreenshot = null;
        }
    }

    private void runStaticOcr(Bitmap bitmap) {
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
                        if (overlayView != null) {
                            overlayView.setTextBlocks(new ArrayList<>(mlKitBlocks));
                        }
                    }
                    runCyrillicOcr(bitmap, statusBarSkipPx);
                });
    }

    private void runCyrillicOcr(Bitmap bitmap, int statusBarSkipPx) {
        bgExecutor.execute(() -> {
            try {
                if (bitmap.isRecycled()) return;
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
                if (bitmap.isRecycled()) {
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
                    handler.post(() -> {
                        if (overlayView != null) overlayView.setTextBlocks(merged);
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

    private void copyToClipboard(String text) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("QuickLens", text));
            Toast.makeText(this, "Скопировано", Toast.LENGTH_SHORT).show();
        }
    }

    private void searchWeb(String query) {
        try {
            closeStaticOverlay();
            String url = "https://www.google.com/search?q=" + URLEncoder.encode(query, "UTF-8");
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception ignored) {}
    }

    private void searchImageDirectly(Bitmap cropped) {
        try {
            File file = new File(getCacheDir(), "crop.jpg");
            try (FileOutputStream fos = new FileOutputStream(file)) {
                cropped.compress(Bitmap.CompressFormat.JPEG, 92, fos);
            }
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".provider", file);
            closeStaticOverlay();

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
                    return;
                }
            }

            Intent fallback = new Intent(Intent.ACTION_SEND);
            fallback.setType("image/jpeg");
            fallback.putExtra(Intent.EXTRA_STREAM, uri);
            fallback.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            Intent chooser = Intent.createChooser(fallback, "Найти по фото");
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(chooser);
        } catch (Exception e) {
            Toast.makeText(this, "Ошибка отправки фото", Toast.LENGTH_SHORT).show();
        }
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
        label.setTextSize(9.2f);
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

    // ==================== ЖИВОЙ ПЕРЕВОД С ПРОКРУТКОЙ ====================

    private void startLiveTranslateMode() {
        stopLiveTranslateMode();
        liveTranslateActive = true;

        float d = getResources().getDisplayMetrics().density;

        liveTranslationView = new LiveTranslationView(this);
        WindowManager.LayoutParams overlayLp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
        );
        overlayLp.gravity = Gravity.TOP | Gravity.START;
        overlayLp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        overlayLp.setFitInsetsTypes(0);
        windowManager.addView(liveTranslationView, overlayLp);

        liveControlPill = new LinearLayout(this);
        liveControlPill.setOrientation(LinearLayout.HORIZONTAL);
        liveControlPill.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#E0161D28"));
        bg.setCornerRadius(22 * d);
        bg.setStroke((int) (1.2f * d), Color.parseColor("#994FC3F7"));
        liveControlPill.setBackground(bg);
        liveControlPill.setPadding((int) (12 * d), (int) (7 * d), (int) (10 * d), (int) (7 * d));

        TextView liveStatusText = new TextView(this);
        String langShort = TranslationHelper.getLangShortName(Prefs.getSourceLang(this));
        liveStatusText.setText(langShort);
        liveStatusText.setTextColor(Color.parseColor("#E2E8F0"));
        liveStatusText.setTextSize(12);
        liveStatusText.setTypeface(Typeface.DEFAULT_BOLD);
        liveControlPill.addView(liveStatusText);

        TextView btnStop = new TextView(this);
        btnStop.setText("  ✕");
        btnStop.setTextColor(Color.parseColor("#4FC3F7"));
        btnStop.setTextSize(15);
        btnStop.setTypeface(Typeface.DEFAULT_BOLD);
        liveControlPill.addView(btnStop);

        livePillParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
                PixelFormat.TRANSLUCENT
        );
        livePillParams.gravity = Gravity.BOTTOM | Gravity.END;
        livePillParams.x = (int) (14 * d);
        livePillParams.y = (int) (88 * d);

        final float[] startTouch = new float[2];
        final int[] startPos = new int[2];
        final boolean[] moved = new boolean[1];
        liveControlPill.setOnTouchListener((v, event) -> {
            switch (event.getAction()) {
                case MotionEvent.ACTION_OUTSIDE:
                    if (liveTranslateActive) {
                        if (liveTranslationView != null) liveTranslationView.clearBlocks();
                        scheduleLiveTranslateCapture(550);
                    }
                    return false;
                case MotionEvent.ACTION_DOWN:
                    startTouch[0] = event.getRawX();
                    startTouch[1] = event.getRawY();
                    startPos[0] = livePillParams.x;
                    startPos[1] = livePillParams.y;
                    moved[0] = false;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float dx = event.getRawX() - startTouch[0];
                    float dy = event.getRawY() - startTouch[1];
                    if (Math.hypot(dx, dy) > 10 * d) {
                        moved[0] = true;
                        livePillParams.x = Math.max(0, (int) (startPos[0] - dx));
                        livePillParams.y = Math.max(0, (int) (startPos[1] - dy));
                        try {
                            windowManager.updateViewLayout(liveControlPill, livePillParams);
                        } catch (Exception ignored) {}
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    if (!moved[0]) {
                        stopLiveTranslateMode();
                    }
                    return true;
            }
            return false;
        });

        windowManager.addView(liveControlPill, livePillParams);
        scheduleLiveTranslateCapture(120);
    }

    private void stopLiveTranslateMode() {
        liveTranslateActive = false;
        liveCaptureInProgress = false;
        handler.removeCallbacks(liveCaptureRunnable);
        safeRemoveView(liveTranslationView); liveTranslationView = null;
        safeRemoveView(liveControlPill); liveControlPill = null;
    }

    private void scheduleLiveTranslateCapture(long delayMs) {
        if (!liveTranslateActive) return;
        handler.removeCallbacks(liveCaptureRunnable);
        long now = SystemClock.uptimeMillis();
        long waitForCooldown = Math.max(0, (lastLiveCaptureMs + LIVE_MIN_INTERVAL_MS) - now);
        handler.postDelayed(liveCaptureRunnable, Math.max(delayMs, waitForCooldown));
    }

    private void performLiveTranslateCapture() {
        if (!liveTranslateActive || liveCaptureInProgress) return;
        liveCaptureInProgress = true;
        lastLiveCaptureMs = SystemClock.uptimeMillis();

        if (liveTranslationView != null) liveTranslationView.setVisibility(View.INVISIBLE);
        if (liveControlPill != null) liveControlPill.setVisibility(View.INVISIBLE);

        handler.postDelayed(() -> {
            if (!liveTranslateActive) {
                liveCaptureInProgress = false;
                return;
            }
            takeScreenshot(Display.DEFAULT_DISPLAY, getMainExecutor(), new TakeScreenshotCallback() {
                @Override
                public void onSuccess(@NonNull ScreenshotResult result) {
                    if (liveControlPill != null) liveControlPill.setVisibility(View.VISIBLE);
                    HardwareBuffer buffer = result.getHardwareBuffer();
                    Bitmap softBitmap = null;
                    try {
                        Bitmap hwBitmap = Bitmap.wrapHardwareBuffer(buffer, result.getColorSpace());
                        if (hwBitmap != null) {
                            softBitmap = hwBitmap.copy(Bitmap.Config.ARGB_8888, false);
                            hwBitmap.recycle();
                        }
                    } finally {
                        buffer.close();
                    }

                    if (softBitmap == null || !liveTranslateActive) {
                        liveCaptureInProgress = false;
                        return;
                    }
                    processLiveScreenshot(softBitmap);
                }

                @Override
                public void onFailure(int errorCode) {
                    liveCaptureInProgress = false;
                    if (liveControlPill != null) liveControlPill.setVisibility(View.VISIBLE);
                    if (liveTranslationView != null) liveTranslationView.setVisibility(View.VISIBLE);
                    if (liveTranslateActive && errorCode == AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT) {
                        scheduleLiveTranslateCapture(450);
                    }
                }
            });
        }, 70);
    }

    private boolean isGarbledCyrillicAsLatin(String text) {
        if (text == null || text.isEmpty()) return true;
        // 1. Уже есть кириллица — не трогаем
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if ((c >= 'А' && c <= 'я') || c == 'Ё' || c == 'ё') return true;
        }
        // 2. Цифра внутри слова между буквами (например, Coo6uecTB, Mapa3MH)
        for (int i = 1; i < text.length() - 1; i++) {
            char prev = text.charAt(i - 1);
            char cur = text.charAt(i);
            char next = text.charAt(i + 1);
            if (Character.isLetter(prev) && Character.isDigit(cur) && Character.isLetter(next)) {
                return true;
            }
        }
        // 3. Резкий переход строчная -> ЗАГЛАВНАЯ внутри короткого слова (например, cepBuc, Coo6uecTB)
        int weirdTransitions = 0;
        for (int i = 1; i < text.length(); i++) {
            char prev = text.charAt(i - 1);
            char cur = text.charAt(i);
            if (Character.isLowerCase(prev) && Character.isUpperCase(cur)) {
                weirdTransitions++;
            }
        }
        if (weirdTransitions >= 2) return true;
        if (weirdTransitions == 1 && text.length() <= 12 && !text.contains(" ")) return true;
        return false;
    }

    private boolean isSameOrUntranslated(String orig, String trans) {
        if (trans == null || trans.trim().isEmpty()) return true;
        String a = orig.replaceAll("[^\\p{L}\\p{N}]", "").toLowerCase();
        String b = trans.replaceAll("[^\\p{L}\\p{N}]", "").toLowerCase();
        if (a.isEmpty() || a.equals(b)) return true;
        // Если в «переводе» вообще нет кириллицы и нет цифр-единиц — скорее всего это имя/бренд или непереведённый мусор
        boolean hasCyr = false;
        for (int i = 0; i < b.length(); i++) {
            char c = b.charAt(i);
            if ((c >= 'а' && c <= 'я') || c == 'ё') {
                hasCyr = true;
                break;
            }
        }
        return !hasCyr;
    }

    private void collectCyrillicNodeRects(AccessibilityNodeInfo node, List<Rect> out) {
        if (node == null) return;
        CharSequence txt = node.getText();
        CharSequence desc = node.getContentDescription();
        String s = txt != null ? txt.toString() : (desc != null ? desc.toString() : null);
        if (s != null && !s.isEmpty()) {
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                if ((c >= 'А' && c <= 'я') || c == 'Ё' || c == 'ё') {
                    Rect r = new Rect();
                    node.getBoundsInScreen(r);
                    if (!r.isEmpty()) out.add(r);
                    break;
                }
            }
        }
        int count = node.getChildCount();
        for (int i = 0; i < count; i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) {
                collectCyrillicNodeRects(child, out);
                child.recycle();
            }
        }
    }

    private List<Rect> getCyrillicUiRects() {
        List<Rect> rects = new ArrayList<>();
        try {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root != null) {
                collectCyrillicNodeRects(root, rects);
                root.recycle();
            }
        } catch (Exception ignored) {}
        return rects;
    }

    private boolean overlapsAny(Rect box, List<Rect> rects) {
        for (Rect r : rects) {
            if (Rect.intersects(box, r)) return true;
        }
        return false;
    }

    private int sampleCleanBackground(Bitmap bmp, Rect r) {
        int w = bmp.getWidth();
        int h = bmp.getHeight();
        int x1 = Math.max(0, Math.min(w - 1, r.left - 4));
        int y1 = Math.max(0, Math.min(h - 1, r.top - 4));
        return bmp.getPixel(x1, y1);
    }

    private List<OverlayView.TextBlockItem> mergeParagraphBlocks(List<OverlayView.TextBlockItem> raw) {
        if (raw.size() <= 1) return raw;
        Collections.sort(raw, (a, b) -> Integer.compare(a.bitmapRect.top, b.bitmapRect.top));

        List<OverlayView.TextBlockItem> merged = new ArrayList<>();
        OverlayView.TextBlockItem current = raw.get(0);

        for (int i = 1; i < raw.size(); i++) {
            OverlayView.TextBlockItem next = raw.get(i);
            int verticalGap = next.bitmapRect.top - current.bitmapRect.bottom;
            int refHeight = Math.min(current.bitmapRect.height(), next.bitmapRect.height());
            int maxGap = Math.max(24, (int) (refHeight * 0.75f));

            boolean closeVertically = verticalGap >= -12 && verticalGap <= maxGap;
            int minW = Math.min(current.bitmapRect.width(), next.bitmapRect.width());
            int leftDiff = Math.abs(current.bitmapRect.left - next.bitmapRect.left);
            boolean sameColumn = leftDiff <= Math.max(40, (int) (minW * 0.25f));

            if (closeVertically && sameColumn) {
                Rect unionRect = new Rect(current.bitmapRect);
                unionRect.union(next.bitmapRect);
                current = new OverlayView.TextBlockItem(current.originalText + " " + next.originalText, unionRect);
            } else {
                merged.add(current);
                current = next;
            }
        }
        merged.add(current);
        return merged;
    }

    private void processLiveScreenshot(Bitmap bitmap) {
        int statusBarSkipPx = (int) (36 * getResources().getDisplayMetrics().density);
        final List<Rect> cyrillicUiRects = getCyrillicUiRects();
        TextRecognizer recognizer = TextRecognition.getClient(
                new ChineseTextRecognizerOptions.Builder().build());
        InputImage image = InputImage.fromBitmap(bitmap, 0);

        recognizer.process(image)
                .addOnSuccessListener(result -> {
                    List<OverlayView.TextBlockItem> blocks = new ArrayList<>();
                    for (Text.TextBlock block : result.getTextBlocks()) {
                        Rect box = block.getBoundingBox();
                        String txt = block.getText().trim();
                        if (box != null && box.bottom > statusBarSkipPx && !txt.isEmpty()
                                && !overlapsAny(box, cyrillicUiRects)
                                && !isGarbledCyrillicAsLatin(txt)) {
                            blocks.add(new OverlayView.TextBlockItem(txt, box));
                        }
                    }

                    List<OverlayView.TextBlockItem> finalBlocks = mergeParagraphBlocks(blocks);
                    if (finalBlocks.isEmpty() || !liveTranslateActive) {
                        bitmap.recycle();
                        liveCaptureInProgress = false;
                        if (liveTranslationView != null) {
                            liveTranslationView.clearBlocks();
                            liveTranslationView.setVisibility(View.VISIBLE);
                        }
                        return;
                    }

                    bgExecutor.execute(() -> {
                        TranslationHelper.translateBlocks(ScreenTriggerService.this, finalBlocks);
                        List<LiveTranslationView.LiveBlock> liveBlocks = new ArrayList<>();
                        int w = bitmap.getWidth();
                        int h = bitmap.getHeight();
                        for (OverlayView.TextBlockItem item : finalBlocks) {
                            if (isSameOrUntranslated(item.originalText, item.translatedText)) continue;
                            int bgColor = sampleCleanBackground(bitmap, item.bitmapRect);
                            liveBlocks.add(new LiveTranslationView.LiveBlock(item.translatedText, item.bitmapRect, bgColor));
                        }
                        bitmap.recycle();

                        handler.post(() -> {
                            liveCaptureInProgress = false;
                            if (liveTranslateActive && liveTranslationView != null) {
                                liveTranslationView.setBlocks(liveBlocks, w, h);
                                liveTranslationView.setVisibility(View.VISIBLE);
                            }
                        });
                    });
                })
                .addOnFailureListener(e -> {
                    bitmap.recycle();
                    liveCaptureInProgress = false;
                    if (liveTranslationView != null) liveTranslationView.setVisibility(View.VISIBLE);
                });
    }

    private void launchAppByPackage(String pkg) {
        if (pkg == null || pkg.isEmpty()) return;
        vibrateShort();
        Intent launch = getPackageManager().getLaunchIntentForPackage(pkg);
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(launch);
        }
    }

    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        int code = event.getKeyCode();

        if (liveTranslateActive && code == KeyEvent.KEYCODE_BACK) {
            if (event.getAction() == KeyEvent.ACTION_UP) {
                stopLiveTranslateMode();
            }
            return true;
        }

        if (code != KeyEvent.KEYCODE_VOLUME_UP && code != KeyEvent.KEYCODE_VOLUME_DOWN) {
            return super.onKeyEvent(event);
        }

        int action = event.getAction();
        long now = SystemClock.uptimeMillis();

        if (action == KeyEvent.ACTION_DOWN) {
            if (code == KeyEvent.KEYCODE_VOLUME_UP) volUpPressed = true;
            if (code == KeyEvent.KEYCODE_VOLUME_DOWN) volDownPressed = true;

            if (Prefs.isVolBoth(this) && volUpPressed && volDownPressed) {
                volUpPressed = false;
                volDownPressed = false;
                triggerCapture();
                return true;
            }

            if (code == KeyEvent.KEYCODE_VOLUME_UP && Prefs.isVolUpDouble(this)) {
                if (now - lastVolUpTime <= DOUBLE_PRESS_WINDOW_MS) {
                    lastVolUpTime = 0;
                    triggerCapture();
                    return true;
                }
                lastVolUpTime = now;
            }

            if (code == KeyEvent.KEYCODE_VOLUME_DOWN && Prefs.isVolDownDouble(this)) {
                if (now - lastVolDownTime <= DOUBLE_PRESS_WINDOW_MS) {
                    lastVolDownTime = 0;
                    triggerCapture();
                    return true;
                }
                lastVolDownTime = now;
            }
        } else if (action == KeyEvent.ACTION_UP) {
            if (code == KeyEvent.KEYCODE_VOLUME_UP) volUpPressed = false;
            if (code == KeyEvent.KEYCODE_VOLUME_DOWN) volDownPressed = false;
        }

        return super.onKeyEvent(event);
    }

    private void triggerCapture() {
        if (liveTranslateActive) {
            stopLiveTranslateMode();
        }
        vibrateShort();
        captureAndOpenOverlay();
    }

    private void vibrateShort() {
        Vibrator vibrator = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
        if (vibrator != null && vibrator.hasVibrator()) {
            vibrator.vibrate(VibrationEffect.createOneShot(35, VibrationEffect.DEFAULT_AMPLITUDE));
        }
    }

    private void captureAndOpenOverlay() {
        takeScreenshot(Display.DEFAULT_DISPLAY, getMainExecutor(), new TakeScreenshotCallback() {
            @Override
            public void onSuccess(@NonNull ScreenshotResult result) {
                HardwareBuffer buffer = result.getHardwareBuffer();
                try {
                    Bitmap hwBitmap = Bitmap.wrapHardwareBuffer(buffer, result.getColorSpace());
                    if (hwBitmap != null) {
                        Bitmap softBitmap = hwBitmap.copy(Bitmap.Config.ARGB_8888, false);
                        hwBitmap.recycle();
                        showStaticOverlay(softBitmap);
                    }
                } finally {
                    buffer.close();
                }
            }

            @Override
            public void onFailure(int errorCode) {}
        });
    }

    private boolean isMainPageScroll(AccessibilityEvent event) {
        // 1. Игнорируем горизонтальную прокрутку (баннеры, карусели)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            int dx = Math.abs(event.getScrollDeltaX());
            int dy = Math.abs(event.getScrollDeltaY());
            if (dx > 0 && dy == 0) return false;
        }

        // 2. Игнорируем ViewPager / ViewFlipper / HorizontalScrollView (авто-баннеры и бегущие строки)
        CharSequence cls = event.getClassName();
        if (cls != null) {
            String name = cls.toString();
            if (name.contains("ViewPager") || name.contains("HorizontalScrollView")
                    || name.contains("ViewFlipper") || name.contains("TextSwitcher")) {
                return false;
            }
        }

        // 3. Игнорируем мелкие виджеты (высота меньше 40% экрана)
        AccessibilityNodeInfo source = event.getSource();
        if (source != null) {
            try {
                Rect bounds = new Rect();
                source.getBoundsInScreen(bounds);
                int screenH = getResources().getDisplayMetrics().heightPixels;
                if (bounds.height() > 0 && bounds.height() < screenH * 0.40f) {
                    return false;
                }
            } finally {
                source.recycle();
            }
        }
        return true;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (!liveTranslateActive || event == null) return;
        CharSequence pkg = event.getPackageName();
        if (pkg != null && getPackageName().equals(pkg.toString())) return;

        int type = event.getEventType();
        if (type == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
            if (!isMainPageScroll(event)) return;
            if (liveTranslationView != null) liveTranslationView.clearBlocks();
            scheduleLiveTranslateCapture(LIVE_DEBOUNCE_MS);
        } else if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            if (liveTranslationView != null) liveTranslationView.clearBlocks();
            scheduleLiveTranslateCapture(LIVE_DEBOUNCE_MS);
        }
    }

    @Override
    public void onInterrupt() {}

    @Override
    public void onDestroy() {
        super.onDestroy();
        closeStaticOverlay();
        stopLiveTranslateMode();
        bgExecutor.shutdownNow();
        handler.removeCallbacksAndMessages(null);
        try {
            unregisterReceiver(serviceReceiver);
        } catch (Exception ignored) {}
        safeRemoveView(centerZoneView);
        safeRemoveView(leftZoneView);
        safeRemoveView(rightZoneView);
    }
}