package com.quicklens.app;

import android.content.Context;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.common.model.DownloadConditions;
import com.google.mlkit.common.model.RemoteModelManager;
import com.google.mlkit.nl.translate.TranslateLanguage;
import com.google.mlkit.nl.translate.TranslateRemoteModel;
import com.google.mlkit.nl.translate.Translation;
import com.google.mlkit.nl.translate.Translator;
import com.google.mlkit.nl.translate.TranslatorOptions;
import org.json.JSONArray;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

public class TranslationHelper {

    private static final ConcurrentHashMap<String, String> TRANSLATION_CACHE = new ConcurrentHashMap<>();


    public static final String[] LANG_CODES = {
            "auto", "en", "zh", "de", "fr", "es", "ja", "ko", "tr", "ar"
    };

    public static final String[] LANG_NAMES = {
            "Авто (определять язык)",
            "Английский",
            "Китайский",
            "Немецкий",
            "Французский",
            "Испанский",
            "Японский",
            "Корейский",
            "Турецкий",
            "Арабский"
    };

    public static String getLangShortName(String code) {
        switch (code) {
            case "en": return "EN";
            case "zh": return "ZH";
            case "de": return "DE";
            case "fr": return "FR";
            case "es": return "ES";
            case "ja": return "JA";
            case "ko": return "KO";
            case "tr": return "TR";
            case "ar": return "AR";
            default: return "АВТО";
        }
    }

    public static boolean isOfflineModelReady(String mlKitLang) {
        try {
            RemoteModelManager mm = RemoteModelManager.getInstance();
            TranslateRemoteModel src = new TranslateRemoteModel.Builder(mlKitLang).build();
            TranslateRemoteModel ru = new TranslateRemoteModel.Builder(TranslateLanguage.RUSSIAN).build();
            Boolean hasSrc = Tasks.await(mm.isModelDownloaded(src));
            Boolean hasRu = Tasks.await(mm.isModelDownloaded(ru));
            return Boolean.TRUE.equals(hasSrc) && Boolean.TRUE.equals(hasRu);
        } catch (Exception e) {
            return false;
        }
    }

    public interface ModelCallback {
        void onComplete(boolean success, String message);
    }

    public static void downloadOfflineModel(String mlKitLang, ModelCallback cb) {
        RemoteModelManager mm = RemoteModelManager.getInstance();
        DownloadConditions cond = new DownloadConditions.Builder().build();
        TranslateRemoteModel ru = new TranslateRemoteModel.Builder(TranslateLanguage.RUSSIAN).build();
        TranslateRemoteModel src = new TranslateRemoteModel.Builder(mlKitLang).build();

        mm.download(ru, cond)
                .continueWithTask(t -> mm.download(src, cond))
                .addOnSuccessListener(v -> cb.onComplete(true, "Скачано"))
                .addOnFailureListener(e -> cb.onComplete(false, e.getMessage()));
    }

    public static void deleteOfflineModel(String mlKitLang, ModelCallback cb) {
        RemoteModelManager mm = RemoteModelManager.getInstance();
        TranslateRemoteModel src = new TranslateRemoteModel.Builder(mlKitLang).build();
        mm.deleteDownloadedModel(src)
                .addOnSuccessListener(v -> cb.onComplete(true, "Удалено"))
                .addOnFailureListener(e -> cb.onComplete(false, e.getMessage()));
    }

    public static void translateBlocks(Context ctx, List<OverlayView.TextBlockItem> blocks) {
        if (blocks == null || blocks.isEmpty()) return;
        String sourceLang = Prefs.getSourceLang(ctx);

        // 1. Сначала мгновенно заполняем из кэша те абзацы, которые уже переводились
        List<OverlayView.TextBlockItem> uncached = new ArrayList<>();
        for (OverlayView.TextBlockItem item : blocks) {
            String key = sourceLang + "|" + item.originalText.replace("\n", " ").trim();
            String cached = TRANSLATION_CACHE.get(key);
            if (cached != null) {
                item.translatedText = cached;
            } else {
                uncached.add(item);
            }
        }
        if (uncached.isEmpty()) return;

        boolean preferOffline = Prefs.isPreferOffline(ctx);
        String offlineLang = resolveOfflineLang(sourceLang, uncached);

        if (preferOffline) {
            if (offlineLang != null && isOfflineModelReady(offlineLang)) {
                if (translateBlocksOffline(offlineLang, uncached)) {
                    saveToCache(sourceLang, uncached);
                    return;
                }
            }
            if (batchTranslateOnline(sourceLang, uncached)) {
                saveToCache(sourceLang, uncached);
            }
        } else {
            if (batchTranslateOnline(sourceLang, uncached)) {
                saveToCache(sourceLang, uncached);
                return;
            }
            if (offlineLang != null && isOfflineModelReady(offlineLang)) {
                if (translateBlocksOffline(offlineLang, uncached)) {
                    saveToCache(sourceLang, uncached);
                }
            }
        }
    }

    private static void saveToCache(String sourceLang, List<OverlayView.TextBlockItem> blocks) {
        if (TRANSLATION_CACHE.size() > 500) {
            TRANSLATION_CACHE.clear();
        }
        for (OverlayView.TextBlockItem item : blocks) {
            if (item.translatedText != null && !item.translatedText.trim().isEmpty()) {
                String key = sourceLang + "|" + item.originalText.replace("\n", " ").trim();
                TRANSLATION_CACHE.put(key, item.translatedText);
            }
        }
    }

    private static String resolveOfflineLang(String sourceLang, List<OverlayView.TextBlockItem> blocks) {
        if ("en".equals(sourceLang)) return TranslateLanguage.ENGLISH;
        if ("zh".equals(sourceLang)) return TranslateLanguage.CHINESE;
        if (!"auto".equals(sourceLang)) return null;

        int cjk = 0, latin = 0;
        for (OverlayView.TextBlockItem b : blocks) {
            String s = b.originalText;
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                if (c >= 0x4E00 && c <= 0x9FFF) cjk++;
                else if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')) latin++;
            }
        }
        if (cjk >= 3 && cjk >= latin) return TranslateLanguage.CHINESE;
        if (latin >= 4 && cjk == 0) return TranslateLanguage.ENGLISH;
        return null;
    }

    private static boolean translateBlocksOffline(String mlKitSourceLang, List<OverlayView.TextBlockItem> blocks) {
        TranslatorOptions options = new TranslatorOptions.Builder()
                .setSourceLanguage(mlKitSourceLang)
                .setTargetLanguage(TranslateLanguage.RUSSIAN)
                .build();
        Translator translator = Translation.getClient(options);
        try {
            for (OverlayView.TextBlockItem item : blocks) {
                if (item.translatedText == null) {
                    String clean = item.originalText.replace("\n", " ");
                    item.translatedText = Tasks.await(translator.translate(clean));
                }
            }
            return true;
        } catch (Exception e) {
            return false;
        } finally {
            translator.close();
        }
    }

    private static boolean batchTranslateOnline(String sourceLang, List<OverlayView.TextBlockItem> blocks) {
        List<OverlayView.TextBlockItem> needTranslate = new ArrayList<>();
        StringBuilder joined = new StringBuilder();
        String sep = "\n###\n";

        for (OverlayView.TextBlockItem item : blocks) {
            if (item.translatedText == null) {
                if (!needTranslate.isEmpty()) joined.append(sep);
                joined.append(item.originalText.replace("\n", " "));
                needTranslate.add(item);
            }
        }
        if (needTranslate.isEmpty()) return true;

        String sl = "zh".equals(sourceLang) ? "zh-CN" : sourceLang;
        String batchResult = translateSingleOnline(sl, joined.toString());
        if (batchResult != null) {
            String[] parts = batchResult.split("\\s*###\\s*");
            if (parts.length == needTranslate.size()) {
                for (int i = 0; i < needTranslate.size(); i++) {
                    needTranslate.get(i).translatedText = parts[i].trim();
                }
                return true;
            }
        }

        boolean anyOk = false;
        for (OverlayView.TextBlockItem item : needTranslate) {
            String res = translateSingleOnline(sl, item.originalText.replace("\n", " "));
            if (res != null) {
                item.translatedText = res;
                anyOk = true;
            }
        }
        return anyOk;
    }

    private static String translateSingleOnline(String sl, String text) {
        try {
            String encoded = URLEncoder.encode(text, StandardCharsets.UTF_8.name());
            URL url = new URL("https://translate.googleapis.com/translate_a/single?client=gtx&sl=" + sl + "&tl=ru&dt=t&q=" + encoded);
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(4500);
            conn.setReadTimeout(4500);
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
}