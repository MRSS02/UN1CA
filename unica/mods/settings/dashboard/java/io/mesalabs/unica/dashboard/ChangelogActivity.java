// SPDX-License-Identifier: GPL-3.0-or-later
package io.mesalabs.unica.dashboard;

import android.app.Activity;
import android.os.Bundle;
import android.view.MenuItem;
import android.widget.LinearLayout;
import android.widget.TextView;
import io.mesalabs.unica.m3e.M3;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * UN1CA Settings > Changelog. Shows the changelog the recovery installer copied from the
 * ROM/OTA ZIP (make_rom -c) to /data; the newest installed ROM's changelog replaces older ones.
 * Format: line 1 title, line 2 subtitle, then section titles followed by "• " items.
 */
public final class ChangelogActivity extends Activity {
    static final String FILE = "/data/misc/unica_ota/staged/changelog.txt";
    private static final int LIMIT = 64 * 1024;
    private M3 m;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setTitle(Dash.str(this, "unica_changelog_title", "Changelog"));
        if (getActionBar() != null) getActionBar().setDisplayHomeAsUpEnabled(true);
        m = new M3(this);
        draw();
    }

    @Override protected void onResume() {
        super.onResume();
        if (m != null) m.applyWindow();
    }

    @Override public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) { finish(); return true; }
        return super.onOptionsItemSelected(item);
    }

    /** Reads the changelog, or null when none was installed yet or it cannot be read. */
    static String read() {
        File f = new File(FILE);
        if (!f.isFile() || f.length() == 0 || f.length() > LIMIT) return null;
        try (InputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
            String text = new String(out.toByteArray(), StandardCharsets.UTF_8).trim();
            return text.isEmpty() ? null : text;
        } catch (Exception unreadable) {
            return null;
        }
    }

    private void draw() {
        LinearLayout content = m.scaffold(Dash.str(this, "unica_changelog_title", "Changelog"), null);
        String text = read();
        if (text == null) {
            LinearLayout empty = m.card(m.sHigh, 28);
            content.addView(empty);
            empty.addView(m.text(Dash.str(this, "unica_changelog_empty_title", "No changelog yet"), 18, m.on, true));
            TextView body = m.text(Dash.str(this, "unica_changelog_empty_body",
                    "It appears after you install a UN1CA build that includes one."), 14, m.onVar, false);
            body.setPadding(0, m.dp(4), 0, 0);
            empty.addView(body);
            return;
        }
        String[] lines = text.split("\r?\n");
        // Title card: version and build/baseline line.
        LinearLayout hero = m.card(m.pc, 28);
        content.addView(hero);
        hero.addView(m.text(lines[0].trim(), 22, m.onPc, true));
        if (lines.length > 1 && !lines[1].trim().isEmpty() && !lines[1].trim().startsWith("•")) {
            TextView sub = m.text(lines[1].trim(), 14, m.onPc, false);
            sub.setPadding(0, m.dp(4), 0, 0);
            hero.addView(sub);
        }
        M3.Group group = null;
        for (int i = 2; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("•") || line.startsWith("-")) {
                String item = line.substring(1).trim();
                if (group == null) group = m.group(content);
                TextView row = m.text(item, 16, m.on, false);
                row.setPadding(m.dp(20), m.dp(14), m.dp(20), m.dp(14));
                row.setTextIsSelectable(true);
                group.add(row);
            } else {
                m.header(content, line);
                group = null;
            }
        }
    }
}
