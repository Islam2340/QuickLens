package com.quicklens.app;

import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;

public class MainActivity extends AppCompatActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setGravity(Gravity.CENTER);
        int pad = (int) (24 * getResources().getDisplayMetrics().density);
        layout.setPadding(pad, pad, pad, pad);

        TextView info = new TextView(this);
        info.setTextSize(16);
        info.setText(
            "QuickLens готов к работе.\n\n" +
            "1. Нажмите кнопку ниже и включите службу «QuickLens» в Спец. возможностях.\n" +
            "2. В настройках приложения включите «Автозапуск» и «Фоновая работа без ограничений».\n" +
            "3. Удерживайте палец 0.5 сек внизу по центру экрана в любом приложении."
        );
        layout.addView(info);

        Button btn = new Button(this);
        btn.setText("Открыть Специальные возможности");
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.topMargin = pad;
        btn.setLayoutParams(lp);
        btn.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        layout.addView(btn);

        setContentView(layout);
    }
}
