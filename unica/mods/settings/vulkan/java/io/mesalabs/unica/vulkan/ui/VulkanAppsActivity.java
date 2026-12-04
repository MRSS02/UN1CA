/* Copyright (c) 2026 Rezoss
 * SPDX-License-Identifier: GPL-3.0-or-later */
package io.mesalabs.unica.vulkan.ui;

import android.app.Activity;
import android.content.*;
import android.content.pm.*;
import android.database.ContentObserver;
import android.os.*;
import android.provider.Settings;
import android.text.*;
import android.view.*;
import android.widget.*;
import io.mesalabs.unica.m3e.M3;
import io.mesalabs.unica.vulkan.VulkanRules;
import io.mesalabs.unica.vulkan.NativeVulkan;
import java.text.Collator;
import java.util.*;
import java.util.concurrent.*;

/** Searchable per-user renderer eligibility; all installed packages are included. */
public final class VulkanAppsActivity extends Activity {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final List<App> apps = new ArrayList<>(), visible = new ArrayList<>();
    private final Set<String> busy = new HashSet<>();
    private Set<String> excluded = new TreeSet<>();
    private M3 kit;
    private TextView status, count;
    private EditText search;
    private Rows adapter;
    private boolean registered;
    private boolean supported;
    private int loadGeneration;
    private final ContentObserver observer = new ContentObserver(new Handler(Looper.getMainLooper())) {
        @Override public void onChange(boolean selfChange) { refresh(); }
    };
    private final BroadcastReceiver packageChanges = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) { loadApps(); }
    };
    private static final class App {
        final ApplicationInfo info;
        final String label, query;
        App(ApplicationInfo info, String label) {
            this.info = info; this.label = label;
            query = (label + " " + info.packageName).toLowerCase(Locale.ROOT);
        }
    }
    private int dp(int n) { return kit.dp(n); }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        kit = new M3(this); kit.applyWindow();
        supported = NativeVulkan.isSupported();
        if (getActionBar() != null) getActionBar().hide();
        getWindow().setDecorFitsSystemWindows(false);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(12), 0, dp(12), 0); setContentView(root);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            android.graphics.Insets ime = insets.getInsets(WindowInsets.Type.ime());
            view.setPadding(bars.left + dp(12), bars.top, bars.right + dp(12), Math.max(bars.bottom, ime.bottom));
            return insets;
        });
        LinearLayout toolbar = new LinearLayout(this); toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setMinimumHeight(dp(64));
        TextView back = kit.text(getResources().getConfiguration().getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? "›" : "‹", 36, kit.on, false);
        back.setGravity(Gravity.CENTER); back.setContentDescription("Navigate up"); back.setFocusable(true);
        back.setBackground(kit.pressable(kit.page, 24, false)); back.setOnClickListener(v -> finish());
        toolbar.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView title = kit.text("Vulkan apps", 24, kit.on, true); title.setAccessibilityHeading(true);
        toolbar.addView(title, new LinearLayout.LayoutParams(0, -2, 1)); root.addView(toolbar);
        status = kit.text("Loading apps…", 14, kit.onVar, false);
        status.setPadding(dp(12), dp(4), dp(12), dp(8)); root.addView(status);
        search = new EditText(this); search.setSingleLine(true); search.setTextSize(17);
        search.setTextColor(kit.on); search.setHintTextColor(kit.onVar);
        search.setHint("Search apps or package names"); search.setContentDescription("Search apps or package names");
        search.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
        search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        search.setPaddingRelative(dp(20), dp(12), dp(20), dp(12));
        search.setBackground(kit.pressable(kit.row, 24, false)); root.addView(search, new LinearLayout.LayoutParams(-1, -2));
        count = kit.text("", 13, kit.onVar, false); count.setPadding(dp(12), dp(12), dp(12), dp(8)); root.addView(count);
        ListView list = new ListView(this); list.setDivider(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
        list.setDividerHeight(dp(3)); list.setClipToPadding(false); list.setPadding(0, 0, 0, dp(16));
        adapter = new Rows(); list.setAdapter(adapter); root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        TextView empty = kit.text("No matching apps", 17, kit.onVar, false); empty.setGravity(Gravity.CENTER);
        root.addView(empty); list.setEmptyView(empty);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) { filter(); }
            public void afterTextChanged(Editable s) {}
        });
        if (state != null) search.setText(state.getString("query", ""));
        getContentResolver().registerContentObserver(Settings.Secure.getUriFor(VulkanRules.KEY), false, observer);
        IntentFilter filter = new IntentFilter(Intent.ACTION_PACKAGE_ADDED);
        filter.addAction(Intent.ACTION_PACKAGE_REMOVED); filter.addAction(Intent.ACTION_PACKAGE_CHANGED); filter.addDataScheme("package");
        registerReceiver(packageChanges, filter, Context.RECEIVER_NOT_EXPORTED); registered = true;
        refresh(); loadApps();
    }
    @Override protected void onResume() { super.onResume(); if (kit != null) { kit.applyWindow(); refresh(); } }
    @Override protected void onSaveInstanceState(Bundle state) { state.putString("query", search.getText().toString()); super.onSaveInstanceState(state); }
    @Override protected void onDestroy() {
        getContentResolver().unregisterContentObserver(observer);
        if (registered) unregisterReceiver(packageChanges);
        worker.shutdown(); super.onDestroy();
    }
    private void loadApps() {
        int generation = ++loadGeneration;
        worker.execute(() -> {
            List<App> loaded = new ArrayList<>(); String error = null;
            try {
                PackageManager pm = getPackageManager();
                for (ApplicationInfo info : pm.getInstalledApplications(PackageManager.MATCH_DISABLED_COMPONENTS)) {
                    if ((info.flags & ApplicationInfo.FLAG_INSTALLED) == 0) continue;
                    // "android" is the framework resource package, not an app
                    // process that can be restarted or given its own renderer.
                    if ("android".equals(info.packageName)) continue;
                    String label;
                    try { label = pm.getApplicationLabel(info).toString(); } catch (RuntimeException missing) { label = info.packageName; }
                    loaded.add(new App(info, label));
                }
                Collator sorter = Collator.getInstance();
                loaded.sort((a,b) -> { int c = sorter.compare(a.label,b.label); return c != 0 ? c : a.info.packageName.compareTo(b.info.packageName); });
            } catch (RuntimeException failure) { error = "Cannot load apps: " + failure.getMessage(); }
            final String failure = error;
            runOnUiThread(() -> {
                if (isDestroyed() || generation != loadGeneration) return;
                if (failure != null) { status.setText(failure); return; }
                apps.clear(); apps.addAll(loaded); refresh();
            });
        });
    }
    private boolean vulkanActive() {
        try { return "skiavk".equals(Class.forName("android.os.SystemProperties").getMethod("get", String.class).invoke(null, "debug.hwui.renderer")); }
        catch (ReflectiveOperationException error) { return false; }
    }
    private void refresh() {
        if (isDestroyed() || adapter == null) return;
        excluded = VulkanRules.parse(Settings.Secure.getString(getContentResolver(), VulkanRules.KEY));
        if (!supported) {
            status.setText("Per-app Vulkan control is unavailable for this firmware. Your saved choices are kept. The global Vulkan switch still works.");
            filter(); return;
        }
        status.setText((vulkanActive() ? "Uncheck an app to use OpenGL for its Android interface." : "Global Vulkan is off or awaiting restart. Your app choices are saved.")
                + " New apps are enabled by default. Changing a running app closes its processes; reopen it to apply. No phone reboot is needed. Apps sharing a process share its renderer. Apps may also use their own graphics engine or Samsung compatibility fallback.");
        filter();
    }
    private void filter() {
        if (adapter == null) return;
        String query = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        visible.clear(); int enabled = 0;
        for (App app : apps) {
            if (!excluded.contains(app.info.packageName)) enabled++;
            if (app.query.contains(query)) visible.add(app);
        }
        count.setText(visible.size() + " shown · " + enabled + " of " + apps.size() + " enabled");
        adapter.notifyDataSetChanged();
    }
    private void choose(App app, boolean enabled) {
        if (!busy.add(app.info.packageName)) return;
        try {
            synchronized (VulkanRules.class) {
                Set<String> saved = VulkanRules.parse(Settings.Secure.getString(getContentResolver(), VulkanRules.KEY));
                if (enabled) saved.remove(app.info.packageName); else saved.add(app.info.packageName);
                if (!Settings.Secure.putString(getContentResolver(), VulkanRules.KEY, VulkanRules.encode(saved))
                        || VulkanRules.enabled(Settings.Secure.getString(getContentResolver(), VulkanRules.KEY), app.info.packageName) != enabled)
                    throw new IllegalStateException("The app choice could not be saved");
            }
        } catch (RuntimeException error) {
            busy.remove(app.info.packageName); refresh();
            Toast.makeText(this, "Could not save: " + error.getMessage(), Toast.LENGTH_LONG).show(); return;
        }
        refresh();
        if (!vulkanActive()) { busy.remove(app.info.packageName); refresh(); return; }
        if (getPackageName().equals(app.info.packageName))
            Toast.makeText(this, "Saved. Settings will close to apply this choice.", Toast.LENGTH_LONG).show();
        worker.execute(() -> {
            String result;
            try { result = AppRestarter.apply(this, app.info); }
            catch (Exception error) { result = "Saved. Could not close the app; the choice applies after it restarts."; }
            final String message = result;
            runOnUiThread(() -> {
                busy.remove(app.info.packageName);
                if (isDestroyed()) return;
                refresh(); Toast.makeText(this, message, Toast.LENGTH_LONG).show();
            });
        });
    }
    private final class Rows extends BaseAdapter {
        public int getCount() { return visible.size(); }
        public App getItem(int position) { return visible.get(position); }
        public long getItemId(int position) { return position; }
        public View getView(int position, View recycled, ViewGroup parent) {
            App app = getItem(position);
            LinearLayout row = new LinearLayout(VulkanAppsActivity.this); row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(dp(80)); row.setPaddingRelative(dp(16), dp(12), dp(12), dp(12));
            row.setBackground(kit.pressable(kit.row, 20, false));
            ImageView icon = new ImageView(VulkanAppsActivity.this);
            try { icon.setImageDrawable(getPackageManager().getApplicationIcon(app.info)); } catch (RuntimeException missing) { icon.setImageDrawable(getPackageManager().getDefaultActivityIcon()); }
            row.addView(icon, new LinearLayout.LayoutParams(dp(40), dp(40)));
            LinearLayout words = new LinearLayout(VulkanAppsActivity.this); words.setOrientation(LinearLayout.VERTICAL);
            words.setPaddingRelative(dp(14), 0, dp(6), 0); words.addView(kit.text(app.label,17,kit.on,false));
            words.addView(kit.text(app.info.packageName,12,kit.onVar,false));
            words.addView(kit.text((app.info.flags & ApplicationInfo.FLAG_SYSTEM) != 0 ? "System app" : "User app",12,kit.onVar,false));
            row.addView(words, new LinearLayout.LayoutParams(0,-2,1));
            CheckBox check = new CheckBox(VulkanAppsActivity.this);
            check.setButtonTintList(android.content.res.ColorStateList.valueOf(kit.primary));
            check.setChecked(!excluded.contains(app.info.packageName)); check.setEnabled(!busy.contains(app.info.packageName));
            check.setEnabled(supported && !busy.contains(app.info.packageName));
            check.setContentDescription("Allow Vulkan for " + app.label);
            check.setOnCheckedChangeListener((button, checked) -> choose(app,checked));
            row.addView(check,new LinearLayout.LayoutParams(dp(48),dp(48)));
            row.setEnabled(check.isEnabled()); row.setAlpha(check.isEnabled()?1f:.5f);
            row.setOnClickListener(v -> { if(check.isEnabled()) check.performClick(); });
            return row;
        }
    }
}
