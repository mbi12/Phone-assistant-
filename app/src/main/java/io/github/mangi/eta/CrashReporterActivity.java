package io.github.mangi.eta;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Pure Android-framework crash reporter running in dedicated process (:crash)
 * so Android 10 startup errors can be read even if Compose/Miuix/Kotlin init fails.
 */
public final class CrashReporterActivity extends Activity {
    public static final String EXTRA_REPORT = "crash_report";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String extra = getIntent() != null ? getIntent().getStringExtra(EXTRA_REPORT) : null;
        final String report = (extra != null && !extra.isEmpty())
            ? extra
            : "No crash report payload received.";

        int pad = dp(16);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#121212"));
        root.setPadding(pad, dp(40), pad, pad);

        TextView title = new TextView(this);
        title.setText("Eta Crashed on Startup");
        title.setTextColor(Color.parseColor("#FF6B6B"));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        TextView hint = new TextView(this);
        hint.setText("Tap COPY below or screenshot the top of the error text so it can be fixed.");
        hint.setTextColor(Color.parseColor("#CCCCCC"));
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        hint.setPadding(0, dp(6), 0, dp(12));
        root.addView(hint);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setGravity(Gravity.START);
        Button copyBtn = new Button(this);
        copyBtn.setText("Copy Error");
        copyBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("Eta Crash Report", report));
                    Toast.makeText(CrashReporterActivity.this, "Copied to clipboard", Toast.LENGTH_SHORT).show();
                }
            }
        });
        buttons.addView(copyBtn);
        Button closeBtn = new Button(this);
        closeBtn.setText("Close");
        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        buttons.addView(closeBtn);
        root.addView(buttons);

        ScrollView scroll = new ScrollView(this);
        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            0,
            1f
        );
        scrollLp.topMargin = dp(12);
        scroll.setLayoutParams(scrollLp);
        scroll.setBackgroundColor(Color.parseColor("#1E1E1E"));
        scroll.setPadding(dp(12), dp(12), dp(12), dp(12));

        TextView body = new TextView(this);
        body.setText(report);
        body.setTextColor(Color.parseColor("#F1F1F1"));
        body.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        body.setTypeface(Typeface.MONOSPACE);
        body.setTextIsSelectable(true);
        scroll.addView(body);
        root.addView(scroll);

        setContentView(root);
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value,
            getResources().getDisplayMetrics()
        ));
    }
}
