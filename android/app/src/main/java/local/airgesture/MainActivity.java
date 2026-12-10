package local.airgesture;

import android.Manifest;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Set;

/**
 * Control screen. The camera lives in {@link CameraGestureService}; this Activity
 * requests permissions, links to system accessibility settings, starts/stops the
 * foreground service, manages the gesture allow-list ({@link AppScope}) and mirrors
 * the service's volatile state. All visuals are code-built via {@link Ui}.
 */
public class MainActivity extends Activity {
    private static final int REQ_PERMISSIONS = 1001;
    private static final String TAG = "AirGestureUI";

    // API 33+ constant; kept as a literal so the app still builds/runs on minSdk 28.
    private static final String ACTION_ACCESSIBILITY_DETAILS =
            "android.settings.ACCESSIBILITY_DETAILS_SETTINGS";

    private final Handler handler = new Handler(Looper.getMainLooper());

    private AppScope appScope;
    private GateConfig gateConfig;
    private LinearLayout graceChipContainer;
    private LinearLayout a11yCard;
    private View a11yDot;
    private TextView a11yTitle;
    private TextView a11yHint;
    private Button toggleButton;
    private Button accessibilityButton;
    private TextView runtimeText;
    private TextView lastEventText;
    private LinearLayout allowedListContainer;

    private final Runnable refreshTask = new Runnable() {
        @Override
        public void run() {
            updateViews();
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        appScope = new AppScope(this);
        gateConfig = new GateConfig(this);
        requestRuntimePermissions();

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(Ui.PAGE_BG);
        int pad = Ui.dp(this, 18);
        page.setPadding(pad, Ui.dp(this, 28), pad, pad);

        // Header: app name + gesture legend chip.
        page.addView(Ui.title(this, getString(R.string.app_name), 23f), blockParams(0));
        TextView legend = Ui.body(this, getString(R.string.gesture_legend), 13f, Ui.TEXT_SUB);
        legend.setPadding(Ui.dp(this, 12), Ui.dp(this, 8), Ui.dp(this, 12), Ui.dp(this, 8));
        legend.setBackground(Ui.chip(this, Ui.PRIMARY_SOFT));
        legend.setTextColor(Ui.PRIMARY_DARK);
        LinearLayout.LayoutParams legendParams = blockParams(12);
        legendParams.width = ViewGroup.LayoutParams.WRAP_CONTENT;
        page.addView(legend, legendParams);

        page.addView(buildAccessibilityCard(), blockParams(16));
        page.addView(buildControlButtons(), blockParams(4));
        page.addView(buildAllowedAppsCard(), blockParams(16));
        page.addView(buildGraceCard(), blockParams(16));
        page.addView(buildStatusCard(R.string.label_runtime, runtimeTextHolder()), blockParams(12));
        page.addView(buildStatusCard(R.string.label_last_event, lastEventTextHolder()), blockParams(12));

        ScrollView scrollView = new ScrollView(this);
        scrollView.setBackgroundColor(Ui.PAGE_BG);
        scrollView.addView(page);
        setContentView(scrollView);
    }

    private View buildAccessibilityCard() {
        a11yCard = new LinearLayout(this);
        a11yCard.setOrientation(LinearLayout.HORIZONTAL);
        a11yCard.setGravity(Gravity.CENTER_VERTICAL);
        a11yCard.setPadding(Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 16));

        a11yDot = new View(this);
        LinearLayout.LayoutParams dotParams = new LinearLayout.LayoutParams(Ui.dp(this, 12), Ui.dp(this, 12));
        dotParams.rightMargin = Ui.dp(this, 12);
        a11yCard.addView(a11yDot, dotParams);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        a11yTitle = Ui.title(this, "", 16f);
        a11yHint = Ui.body(this, "", 12.5f, Ui.TEXT_SUB);
        texts.addView(a11yTitle);
        texts.addView(a11yHint);
        a11yCard.addView(texts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return a11yCard;
    }

    private View buildControlButtons() {
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);

        accessibilityButton = Ui.outlineButton(this, getString(R.string.btn_a11y_open));
        accessibilityButton.setOnClickListener(v -> openAccessibilitySettings());
        container.addView(accessibilityButton, blockParams(0));

        toggleButton = Ui.primaryButton(this, getString(R.string.btn_start));
        toggleButton.setOnClickListener(v -> toggleService());
        container.addView(toggleButton, blockParams(10));
        return container;
    }

    private View buildAllowedAppsCard() {
        LinearLayout card = baseCard();
        card.addView(Ui.title(this, getString(R.string.label_allowed_apps), 16f), blockParams(0));

        allowedListContainer = new LinearLayout(this);
        allowedListContainer.setOrientation(LinearLayout.VERTICAL);
        card.addView(allowedListContainer, blockParams(10));

        Button addApp = Ui.outlineButton(this, getString(R.string.btn_add_app));
        addApp.setOnClickListener(v -> startActivity(new Intent(this, AppPickerActivity.class)));
        card.addView(addApp, blockParams(12));
        return card;
    }

    private View buildGraceCard() {
        LinearLayout card = baseCard();
        card.addView(Ui.title(this, getString(R.string.label_grace), 16f), blockParams(0));
        TextView hint = Ui.body(this, getString(R.string.grace_hint), 12f, Ui.TEXT_SUB);
        card.addView(hint, blockParams(6));

        graceChipContainer = new LinearLayout(this);
        graceChipContainer.setOrientation(LinearLayout.VERTICAL);
        long[] presets = GateConfig.GRACE_PRESETS_MS;
        for (int rowStart = 0; rowStart < presets.length; rowStart += 4) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int i = rowStart; i < Math.min(rowStart + 4, presets.length); i++) {
                long presetMs = presets[i];
                Button chip = new Button(this);
                chip.setAllCaps(false);
                chip.setTextSize(12.5f);
                chip.setMinHeight(0);
                chip.setMinimumHeight(0);
                chip.setStateListAnimator(null);
                chip.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
                chip.setText(graceLabel(presetMs));
                chip.setTag(presetMs);
                chip.setOnClickListener(v -> {
                    gateConfig.setGraceMs((Long) v.getTag());
                    renderGraceChips();
                });
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                params.leftMargin = Ui.dp(this, 3);
                params.rightMargin = Ui.dp(this, 3);
                row.addView(chip, params);
            }
            graceChipContainer.addView(row, blockParams(8));
        }
        card.addView(graceChipContainer, blockParams(10));
        renderGraceChips();
        return card;
    }

    private void renderGraceChips() {
        if (graceChipContainer == null) {
            return;
        }
        long selected = gateConfig.graceMs();
        for (int r = 0; r < graceChipContainer.getChildCount(); r++) {
            LinearLayout row = (LinearLayout) graceChipContainer.getChildAt(r);
            for (int c = 0; c < row.getChildCount(); c++) {
                Button chip = (Button) row.getChildAt(c);
                boolean on = (Long) chip.getTag() == selected;
                chip.setTextColor(on ? 0xFFFFFFFF : Ui.TEXT_MAIN);
                chip.setBackground(on
                        ? Ui.rounded(this, Ui.PRIMARY, 8f)
                        : Ui.roundedStroke(this, Ui.CARD_BG, Ui.DIVIDER, 1f, 8f));
            }
        }
    }

    private String graceLabel(long ms) {
        if (ms == 0) {
            return getString(R.string.grace_immediate);
        }
        if (ms < 60_000L) {
            return getString(R.string.grace_seconds, ms / 1000L);
        }
        return getString(R.string.grace_minutes, ms / 60_000L);
    }

    private View buildStatusCard(int labelRes, TextView valueView) {
        LinearLayout card = baseCard();
        TextView label = Ui.body(this, getString(labelRes), 12f, Ui.TEXT_SUB);
        card.addView(label, blockParams(0));
        card.addView(valueView, blockParams(6));
        return card;
    }

    private TextView runtimeTextHolder() {
        runtimeText = monoBody("");
        return runtimeText;
    }

    private TextView lastEventTextHolder() {
        lastEventText = monoBody("");
        return lastEventText;
    }

    private TextView monoBody(String text) {
        TextView v = Ui.body(this, text, 13.5f, Ui.TEXT_MAIN);
        v.setTypeface(Typeface.MONOSPACE);
        return v;
    }

    private LinearLayout baseCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.card(this));
        int padding = Ui.dp(this, 16);
        card.setPadding(padding, padding, padding, padding);
        return card;
    }

    private void requestRuntimePermissions() {
        java.util.List<String> wanted = new java.util.ArrayList<>();
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            wanted.add(Manifest.permission.CAMERA);
        }
        // Android 13+ gates the foreground-service notification; the service still
        // runs without it, but asking keeps the ongoing notification visible.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            wanted.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        if (!wanted.isEmpty()) {
            requestPermissions(wanted.toArray(new String[0]), REQ_PERMISSIONS);
        }
    }

    private void toggleService() {
        Log.i(TAG, "toggle button clicked, running=" + CameraGestureService.running);
        if (CameraGestureService.running) {
            stopService(new Intent(this, CameraGestureService.class));
        } else {
            if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_PERMISSIONS);
                runtimeText.setText(R.string.permission_camera_required);
                return;
            }
            startForegroundService(new Intent(this, CameraGestureService.class));
        }
        updateViews();
    }

    /**
     * Open this service's accessibility details page (the one with the on/off
     * switch) so the user does not walk the generic menus. Only the public implicit
     * action is used: the explicit-component route needs the signature|installer
     * OPEN_ACCESSIBILITY_DETAILS_SETTINGS permission, which a normal app cannot hold.
     * On ColorOS 17 (Find X8s) the implicit action is also filtered to ANFE and the
     * "downloaded apps" list needs oplus.permission.settings.LAUNCH_FOR_EXPORT, so no
     * third-party app can go deeper than the generic accessibility page there; the
     * in-card hint then spells out the remaining taps. The switch itself can never be
     * toggled programmatically (secure setting). Falls back to generic settings when
     * the details action is unavailable (OEM-locked or pre-API-33 devices).
     */
    private void openAccessibilitySettings() {
        try {
            Intent details = new Intent(ACTION_ACCESSIBILITY_DETAILS)
                    .setData(Uri.fromParts("package", getPackageName(), null));
            startActivity(details);
            Log.i(TAG, "opened accessibility details via implicit action");
            return;
        } catch (Exception e) {
            Log.w(TAG, "details action unavailable, falling back to generic settings", e);
        }
        startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
    }

    /** Rebuild the allow-list rows; each row shows the app label and a remove pill. */
    private void renderAllowedApps() {
        allowedListContainer.removeAllViews();
        Set<String> packages = appScope.getPackages();
        if (packages.isEmpty()) {
            TextView empty = Ui.body(this, getString(R.string.allowed_empty), 13f, Ui.TEXT_SUB);
            allowedListContainer.addView(empty);
            return;
        }
        boolean first = true;
        for (String pkg : packages) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            if (!first) {
                View divider = new View(this);
                divider.setBackgroundColor(Ui.DIVIDER);
                LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, 1);
                dividerParams.bottomMargin = Ui.dp(this, 8);
                dividerParams.topMargin = Ui.dp(this, 8);
                allowedListContainer.addView(divider, dividerParams);
            }
            first = false;

            TextView name = Ui.body(this, appLabel(pkg), 15f, Ui.TEXT_MAIN);
            row.addView(name, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            Button remove = Ui.pillButton(this, getString(R.string.btn_remove),
                    Ui.DANGER_SOFT, Ui.DANGER);
            remove.setOnClickListener(v -> {
                appScope.remove(pkg);
                renderAllowedApps();
            });
            row.addView(remove);
            allowedListContainer.addView(row);
        }
    }

    private String appLabel(String packageName) {
        try {
            PackageManager pm = getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString();
        } catch (PackageManager.NameNotFoundException e) {
            return packageName; // uninstalled while still listed: show the raw package
        }
    }

    private boolean isAccessibilityEnabled() {
        AccessibilityManager manager =
                (AccessibilityManager) getSystemService(ACCESSIBILITY_SERVICE);
        String wanted = AirGestureAccessibilityService.class.getName();
        for (AccessibilityServiceInfo info :
                manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)) {
            if (info.getResolveInfo() != null && info.getResolveInfo().serviceInfo != null
                    && wanted.contentEquals(info.getResolveInfo().serviceInfo.name)) {
                return true;
            }
        }
        return false;
    }

    private void updateViews() {
        boolean a11y = isAccessibilityEnabled();
        a11yCard.setBackground(Ui.rounded(this, a11y ? Ui.SUCCESS_SOFT : Ui.DANGER_SOFT, 16f));
        a11yDot.setBackground(dot(a11y ? Ui.SUCCESS : Ui.DANGER));
        a11yTitle.setText(a11y ? R.string.a11y_status_on : R.string.a11y_status_off);
        a11yTitle.setTextColor(a11y ? Ui.SUCCESS : Ui.DANGER);
        a11yHint.setText(a11y ? R.string.a11y_status_hint_on : R.string.a11y_status_hint_off);
        accessibilityButton.setText(a11y ? R.string.btn_a11y_close : R.string.btn_a11y_open);

        boolean running = CameraGestureService.running;
        toggleButton.setText(running ? R.string.btn_stop : R.string.btn_start);
        toggleButton.setBackground(Ui.rounded(this,
                running ? Ui.DANGER : Ui.PRIMARY, 12f));
        runtimeText.setText(CameraGestureService.statusText);
        lastEventText.setText(CameraGestureService.lastEvent);
    }

    private GradientDrawable dot(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(color);
        return d;
    }

    @Override
    protected void onResume() {
        super.onResume();
        renderAllowedApps();
        renderGraceChips();
        updateViews();
        handler.post(refreshTask);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(refreshTask);
        super.onPause();
    }

    private LinearLayout.LayoutParams blockParams(int topMarginDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.topMargin = Ui.dp(this, topMarginDp);
        return params;
    }
}
