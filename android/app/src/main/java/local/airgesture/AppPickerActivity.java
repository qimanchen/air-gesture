package local.airgesture;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Lists every installed launcher app and toggles membership of the gesture
 * allow-list. Real packages come from PackageManager (no hard-coded list drives
 * availability); the four {@link AppScope#RECOMMENDED} apps are pinned to the top
 * when installed. Changes persist immediately and are read on the next gate
 * evaluation; the runtime injection gate is the only filter left. Visuals are
 * code-built via {@link Ui}.
 */
public class AppPickerActivity extends Activity {

    private static final class AppEntry {
        String packageName;
        String label;
        Drawable icon;
        boolean selected;
        int recommendedRank = -1; // -1 = not recommended, otherwise pin order
    }

    private final List<AppEntry> entries = new ArrayList<>();
    private AppScope appScope;
    private AppAdapter adapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        appScope = new AppScope(this);

        ListView listView = new ListView(this);
        listView.setBackgroundColor(Ui.PAGE_BG);
        listView.setCacheColorHint(0x00000000);
        listView.setDivider(new ColorDrawable(Ui.DIVIDER));
        listView.setDividerHeight(1);
        listView.setPadding(Ui.dp(AppPickerActivity.this, 12), 0, Ui.dp(AppPickerActivity.this, 12), 0);
        listView.setClipToPadding(false);
        listView.addHeaderView(buildHeader(), null, false);
        setContentView(listView);

        loadEntries();
        adapter = new AppAdapter();
        listView.setAdapter(adapter);
        listView.setOnItemClickListener((parent, view, position, id) -> {
            // Header occupies position 0; the adapter data starts at position 1.
            Object item = parent.getItemAtPosition(position);
            if (item instanceof AppEntry) {
                toggle((AppEntry) item);
            }
        });
    }

    private View buildHeader() {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(Ui.dp(AppPickerActivity.this, 6), Ui.dp(AppPickerActivity.this, 24), Ui.dp(AppPickerActivity.this, 6), Ui.dp(AppPickerActivity.this, 12));
        header.addView(Ui.title(this, getString(R.string.picker_title), 22f));
        TextView subtitle = Ui.body(this, getString(R.string.picker_subtitle), 13f, Ui.TEXT_SUB);
        LinearLayout.LayoutParams subParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subParams.topMargin = Ui.dp(AppPickerActivity.this, 6);
        header.addView(subtitle, subParams);
        return header;
    }

    private void loadEntries() {
        Set<String> allowed = appScope.getPackages();
        PackageManager pm = getPackageManager();
        Intent launcherIntent = new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> resolved = pm.queryIntentActivities(launcherIntent, 0);

        Set<String> seen = new HashSet<>();
        List<String> recommendedOrder = new ArrayList<>(AppScope.RECOMMENDED);
        for (ResolveInfo info : resolved) {
            String pkg = info.activityInfo.packageName;
            if (!seen.add(pkg)) {
                continue; // one row per app even with multiple launcher activities
            }
            AppEntry entry = new AppEntry();
            entry.packageName = pkg;
            entry.label = info.loadLabel(pm).toString();
            entry.icon = info.loadIcon(pm);
            entry.selected = allowed.contains(pkg);
            entry.recommendedRank = recommendedOrder.indexOf(pkg);
            entries.add(entry);
        }
        Collections.sort(entries, (a, b) -> {
            if (a.recommendedRank != b.recommendedRank) {
                if (a.recommendedRank < 0) {
                    return 1;
                }
                if (b.recommendedRank < 0) {
                    return -1;
                }
                return Integer.compare(a.recommendedRank, b.recommendedRank);
            }
            return a.label.compareToIgnoreCase(b.label);
        });
    }

    private void toggle(AppEntry entry) {
        if (entry.selected) {
            appScope.remove(entry.packageName);
            entry.selected = false;
        } else {
            appScope.add(entry.packageName);
            entry.selected = true;
        }
        adapter.notifyDataSetChanged();
    }

    private final class AppAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return entries.size();
        }

        @Override
        public Object getItem(int position) {
            return entries.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            AppEntry entry = entries.get(position);
            LinearLayout row = new LinearLayout(AppPickerActivity.this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            int pad = Ui.dp(AppPickerActivity.this, 12);
            row.setPadding(pad, pad, pad, pad);
            row.setBackground(Ui.rounded(AppPickerActivity.this,
                    entry.selected ? Ui.PRIMARY_SOFT : Ui.CARD_BG, 12f));
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowParams.bottomMargin = Ui.dp(AppPickerActivity.this, 8);
            row.setLayoutParams(rowParams);

            ImageView icon = new ImageView(AppPickerActivity.this);
            icon.setImageDrawable(entry.icon);
            LinearLayout.LayoutParams iconParams =
                    new LinearLayout.LayoutParams(Ui.dp(AppPickerActivity.this, 44), Ui.dp(AppPickerActivity.this, 44));
            iconParams.rightMargin = Ui.dp(AppPickerActivity.this, 12);
            row.addView(icon, iconParams);

            LinearLayout texts = new LinearLayout(AppPickerActivity.this);
            texts.setOrientation(LinearLayout.VERTICAL);

            LinearLayout titleRow = new LinearLayout(AppPickerActivity.this);
            titleRow.setOrientation(LinearLayout.HORIZONTAL);
            titleRow.setGravity(Gravity.CENTER_VERTICAL);
            TextView label = Ui.body(AppPickerActivity.this, entry.label, 16f, Ui.TEXT_MAIN);
            titleRow.addView(label);
            if (entry.recommendedRank >= 0) {
                TextView chip = Ui.body(AppPickerActivity.this,
                        getString(R.string.recommended_tag), 10.5f, Ui.PRIMARY_DARK);
                chip.setBackground(Ui.chip(AppPickerActivity.this, Ui.CARD_BG));
                chip.setPadding(Ui.dp(AppPickerActivity.this, 8), Ui.dp(AppPickerActivity.this, 2), Ui.dp(AppPickerActivity.this, 8), Ui.dp(AppPickerActivity.this, 2));
                LinearLayout.LayoutParams chipParams = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                chipParams.leftMargin = Ui.dp(AppPickerActivity.this, 8);
                titleRow.addView(chip, chipParams);
            }
            texts.addView(titleRow);

            TextView pkg = Ui.body(AppPickerActivity.this, entry.packageName, 11f, Ui.TEXT_SUB);
            texts.addView(pkg);
            row.addView(texts, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView check = Ui.body(AppPickerActivity.this, "✓", 20f, Ui.PRIMARY);
            check.setVisibility(entry.selected ? View.VISIBLE : View.INVISIBLE);
            row.addView(check);
            return row;
        }
    }
}
