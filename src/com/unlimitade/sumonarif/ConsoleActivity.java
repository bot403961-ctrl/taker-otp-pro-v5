package com.unlimitade.sumonarif;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Group 1 — live-ranges console (features 28, 29, 21).
 *
 * Full live-ranges list: fetches /api/services (public) + hit counts
 * from /api/console/logs (public) and lists ALL ranges for the chosen
 * service with their recent hit counts — not just the top 6 chips on
 * the main screen. Tapping a range stores its prefix in prefs key
 * "console_prefix", which MainActivity uses for "Get Number".
 *
 * Also on this screen:
 *  (29) a watch list of your own numbers (WatchStore) to watch
 *      for codes in the public feed. The manual range-prefix entry
 *      is GONE (6.1.4): ranges come only from the live list —
 *      tap one to use it. Nothing manual, everything automatic.
 *  (21) Auto Num — REMOVED in 6.1.4 (duplicate of the Agent
 *      auto-take rule; one place per setting = the Agent screen).
 *      MainActivity auto-takes a number when you have none only
 *      when that Agent rule is ON.
 *
 * No API key needed here: both endpoints are public.
 */
public class ConsoleActivity extends Activity {

    private static final String[] SERVICES = {"facebook", "whatsapp"};
    private static final String[] SERVICE_NAMES = {"Facebook", "WhatsApp"};

    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private ApiClient api;

    private int chosenService = 0;
    private Button[] serviceBtns = new Button[2];
    private TextView statusView;
    private TextView selectedView;
    private LinearLayout rangesBox;
    private LinearLayout watchBox;
    private EditText watchInput;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        api = new ApiClient();

        LinearLayout root = UiKit.screen(this);

        root.addView(UiKit.title(this, Lang.t("Live Ranges Console")));

        statusView = UiKit.label(this, Lang.t("Loading live ranges"));
        statusView.setPadding(0, UiKit.dp(this, 2),
                0, UiKit.dp(this, 6));
        root.addView(statusView);

        // Service selector.
        LinearLayout svcRow = UiKit.row(this);
        svcRow.setPadding(0, 0, 0, UiKit.dp(this, 6));
        for (int i = 0; i < 2; i++) {
            final int idx = i;
            String brand = i == 0 ? "ic_float_facebook" : "ic_float_whatsapp";
            Button b = UiKit.brandButton(this, Lang.t(SERVICE_NAMES[i]),
                    0, UiKit.INK, brand);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (chosenService != idx) {
                        chosenService = idx;
                        paintServices();
                        loadRanges();
                    }
                }
            });
            serviceBtns[i] = b;
            UiKit.addWeighted(svcRow, b, this);
        }
        root.addView(svcRow);
        paintServices();

        selectedView = UiKit.label(this, Lang.t("No range selected"));
        selectedView.setPadding(0, 0, 0, UiKit.dp(this, 6));
        root.addView(selectedView);
        refreshSelectedLabel();

        // 6.1.4: NO Auto Num switch here — the one auto-take rule
        // lives ONLY on the Agent screen (one place per setting).
        // MainActivity takes a number when you have none only when
        // that Agent rule is ON.

        // (29) Watch list — your own numbers to watch for codes.
        TextView watchLabel = UiKit.label(this,
                Lang.t("Watch list — paste your own numbers to watch for codes"));
        watchLabel.setPadding(0, 0, 0, UiKit.dp(this, 4));
        root.addView(watchLabel);
        LinearLayout watchRow = UiKit.row(this);
        watchRow.setPadding(0, 0, 0, UiKit.dp(this, 6));
        watchInput = new EditText(this);
        watchInput.setHint(Lang.t("Number, e.g. 23674328041"));
        watchInput.setTextSize(10);
        watchInput.setInputType(
                android.text.InputType.TYPE_CLASS_NUMBER);
        watchInput.setSingleLine(true);
        LinearLayout.LayoutParams wip = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        watchInput.setLayoutParams(wip);
        watchRow.addView(watchInput);
        Button watchBtn = UiKit.iconButton(this, Lang.t("Watch"),
                UiKit.CHIP_OFF, UiKit.INK, "eye", UiKit.INK);
        watchBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String n = watchInput.getText().toString().trim();
                if (n.length() == 0) {
                    UiKit.toast(ConsoleActivity.this,
                            Lang.t("Type a number first"));
                    return;
                }
                WatchStore.add(ConsoleActivity.this, n);
                watchInput.setText("");
                renderWatchList();
                UiKit.toast(ConsoleActivity.this,
                        Lang.tf("Watching +%s", n));
            }
        });
        watchRow.addView(watchBtn);
        root.addView(watchRow);

        watchBox = new LinearLayout(this);
        watchBox.setOrientation(LinearLayout.VERTICAL);
        root.addView(watchBox);
        renderWatchList();

        // (28) Full live-ranges list, inside a scroll view.
        TextView rangesLabel = UiKit.label(this,
                Lang.t("All live ranges — tap one to use it for Get Number"));
        rangesLabel.setPadding(0, UiKit.dp(this, 6), 0, UiKit.dp(this, 4));
        root.addView(rangesLabel);
        ScrollView scroll = new ScrollView(this);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0, 1f);
        scroll.setLayoutParams(slp);
        rangesBox = new LinearLayout(this);
        rangesBox.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(rangesBox);
        root.addView(scroll);

        setContentView(root);
        loadRanges();
    }

    @Override
    protected void onDestroy() {
        bg.shutdownNow();
        super.onDestroy();
    }

    private void paintServices() {
        for (int i = 0; i < 2; i++) {
            boolean sel = (i == chosenService);
            serviceBtns[i].setBackground(sel
                    ? UiKit.pillBg(this, UiKit.BLUE)
                    : UiKit.flatBg(this));
            serviceBtns[i].setTextColor(sel ? 0xFFFFFFFF : UiKit.INK);
        }
    }

    private void refreshSelectedLabel() {
        final String p = NumTools.consolePrefix(this);
        ui.post(new Runnable() {
            @Override
            public void run() {
                selectedView.setText(p.length() > 0
                        ? Lang.tf("Selected range: %s", p)
                        : Lang.t("No range selected"));
            }
        });
    }

    private void renderWatchList() {
        watchBox.removeAllViews();
        List<String> watched = WatchStore.list(this);
        if (watched.isEmpty()) {
            TextView t = UiKit.label(this, Lang.t("Watch list is empty"));
            watchBox.addView(t);
            return;
        }
        for (final String n : watched) {
            LinearLayout row = UiKit.row(this);
            row.setPadding(0, 0, 0, UiKit.dp(this, 4));
            TextView t = UiKit.body(this, "+" + n);
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            t.setLayoutParams(tp);
            row.addView(t);
            Button rm = UiKit.iconButton(this, Lang.t("Remove"),
                    UiKit.RED_BG, UiKit.RED, "trash", UiKit.RED);
            rm.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    WatchStore.remove(ConsoleActivity.this, n);
                    renderWatchList();
                }
            });
            row.addView(rm);
            watchBox.addView(row);
        }
    }

    private static String stripX(String range) {
        return range.replace("X", "").replace("x", "");
    }

    /** Fetch /api/services + /api/console/logs (both public) and list
     *  EVERY range for the chosen service with its recent hit count,
     *  best first. */
    private void loadRanges() {
        final String svc = SERVICES[chosenService];
        setStatus(Lang.tf("Loading live ranges for %s",
                Lang.t(SERVICE_NAMES[chosenService])));
        bg.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    ApiClient.Result rs =
                            api.takerGet("/api/services", false);
                    if (rs.code != 200) {
                        setStatus(Lang.tf("Could not load ranges (error %d)",
                                rs.code));
                        return;
                    }
                    JSONObject j = new JSONObject(rs.body);
                    JSONArray ranges = null;
                    java.util.Iterator<String> kit = j.keys();
                    while (kit.hasNext()) {
                        String k = kit.next();
                        if (svc.equalsIgnoreCase(k)) {
                            ranges = j.optJSONArray(k);
                            break;
                        }
                    }
                    if (ranges == null || ranges.length() == 0) {
                        showRanges(new String[0], new int[0]);
                        setStatus(Lang.tf("No ranges for %s right now",
                                Lang.t(SERVICE_NAMES[chosenService])));
                        return;
                    }
                    int[] hits = new int[ranges.length()];
                    try {
                        ApiClient.Result rl =
                                api.takerGet("/api/console/logs", false);
                        if (rl.code == 200) {
                            JSONObject lj = new JSONObject(rl.body);
                            JSONArray logs = lj.optJSONArray("logs");
                            if (logs != null) {
                                for (int i = 0; i < logs.length(); i++) {
                                    JSONObject o = logs.optJSONObject(i);
                                    if (o == null) continue;
                                    if (!svc.equalsIgnoreCase(
                                            o.optString("sid", ""))) continue;
                                    String rg = o.optString("range", "");
                                    for (int k = 0; k < ranges.length(); k++) {
                                        String prefix = stripX(
                                                ranges.optString(k, ""));
                                        if (prefix.length() > 0
                                                && rg.startsWith(prefix)) {
                                            hits[k]++;
                                        }
                                    }
                                }
                            }
                        }
                    } catch (Exception ignored) {}
                    String[] lr = new String[ranges.length()];
                    for (int k = 0; k < ranges.length(); k++) {
                        lr[k] = ranges.optString(k, "");
                    }
                    showRanges(lr, hits);
                    setStatus(Lang.tf("%d live ranges for %s — tap one to use it",
                            lr.length, Lang.t(SERVICE_NAMES[chosenService])));
                } catch (Exception e) {
                    String m = e.getMessage();
                    setStatus(Lang.t("Could not reach the server — ")
                            + (m == null || m.length() == 0
                                    ? e.getClass().getSimpleName() : m));
                }
            }
        });
    }

    private void showRanges(final String[] ranges, final int[] hits) {
        ui.post(new Runnable() {
            @Override
            public void run() {
                rangesBox.removeAllViews();
                if (ranges.length == 0) {
                    TextView t = UiKit.label(ConsoleActivity.this,
                            Lang.t("No ranges for this service right now"));
                    rangesBox.addView(t);
                    return;
                }
                // Order by recent hits, best first.
                Integer[] order = new Integer[ranges.length];
                for (int i = 0; i < order.length; i++) order[i] = i;
                for (int i = 0; i < order.length; i++) {
                    for (int j = i + 1; j < order.length; j++) {
                        if (hits[order[j]] > hits[order[i]]) {
                            int tmp = order[i];
                            order[i] = order[j];
                            order[j] = tmp;
                        }
                    }
                }
                for (int k = 0; k < order.length; k++) {
                    final String range = ranges[order[k]];
                    final int hitCount = hits[order[k]];
                    final String prefix = stripX(range);
                    // 6.1.4: the row carries the range's country flag
                    // (plain flag when unknown) — never a network icon.
                    String flag = Flags.flagForPrefix(prefix);
                    if (flag.length() == 0) flag = "\uD83C\uDFF3";
                    Button b = UiKit.pillButton(ConsoleActivity.this,
                            flag + " " + range + "  —  " + hitCount
                            + Lang.t(" recent hits"),
                            UiKit.CHIP_OFF, UiKit.INK);
                    b.setTextSize(10);
                    LinearLayout.LayoutParams lp =
                            new LinearLayout.LayoutParams(
                                    LinearLayout.LayoutParams.MATCH_PARENT,
                                    LinearLayout.LayoutParams.WRAP_CONTENT);
                    lp.setMargins(0, 0, 0, UiKit.dp(ConsoleActivity.this, 4));
                    b.setLayoutParams(lp);
                    b.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            NumTools.setConsolePrefix(
                                    ConsoleActivity.this, prefix);
                            refreshSelectedLabel();
                            UiKit.toast(ConsoleActivity.this,
                                    Lang.tf("Range selected: %s — Get Number will use it",
                                            range));
                        }
                    });
                    rangesBox.addView(b);
                }
            }
        });
    }

    private void setStatus(final String msg) {
        ui.post(new Runnable() {
            @Override
            public void run() {
                statusView.setText(msg);
            }
        });
    }
}
