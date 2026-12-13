package com.inkleaf.notes;

import android.app.Activity;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;

/** A PDF from the library. Reading only for now; writing on it comes with the next step. */
public final class ReaderActivity extends Activity {
    private PdfView viewer;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        String path = getIntent().getStringExtra("path");
        if (path == null) {
            finish();
            return;
        }
        File file = new File(path);
        viewer = new PdfView(this, file);

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(Ui.bar(this));
        bar.setPadding(Ui.dp(this, 6), 0, Ui.dp(this, 16), 0);
        Ui.IconButton back = new Ui.IconButton(this, Ui.Icon.BACK);
        back.setOnClickListener(v -> finish());
        bar.addView(back, new LinearLayout.LayoutParams(Ui.dp(this, 46), Ui.dp(this, 44)));
        TextView title = Ui.text(this, file.getName().replaceAll("(?i)\\.pdf$", ""), 17, Ui.TEXT, true);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setPadding(Ui.dp(this, 6), 0, Ui.dp(this, 6), 0);
        bar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        bar.addView(Ui.text(this, "Reading only for now", 12, Ui.DIM, false));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BACKGROUND);
        root.addView(bar, new LinearLayout.LayoutParams(-1, Ui.dp(this, 56)));
        root.addView(viewer, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        Ui.testTurn(this);
    }

    @Override
    protected void onDestroy() {
        if (viewer != null) viewer.close();
        super.onDestroy();
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (viewer != null && level >= TRIM_MEMORY_RUNNING_LOW) viewer.dropCache();
    }
}
