package com.unlimitade.sumonarif;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.text.InputType;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;

/**
 * Check window (6.1.3) — "فحص": the user enters one phone number, or
 * picks a .txt file with numbers (one per line), and the app checks
 * whether each number has accounts on WhatsApp, Instagram and Facebook,
 * showing YES/NO per service as each check finishes, with honest
 * progress (checking… / done / cannot check).
 *
 * HONESTY (see AccountCheck): only real checks. A service that cannot
 * be checked honestly shows "لا يمكن التحقق" — never a guessed YES/NO.
 *
 * Export: "حفظ النتائج" saves the results into SEPARATE plain .txt
 * files per service — فيسبوك.txt, واتساب.txt, انستغرام.txt — one number
 * per line, in Downloads/TAKER Vault/. A number with accounts on several
 * services goes into each matching file. Even a single-number check is
 * saved. New numbers are APPENDED without duplicating numbers already
 * in the file. The confirmation dialog shows how many numbers went into
 * each file and the exact path.
 *
 * File reading: only the file the user picks (ACTION_GET_CONTENT), never
 * anything else on the device.
 */
public class CheckActivity extends Activity {

    private static final String TAG = "TAKER_CHECK";
    private static final int REQ_PICK_FILE = 101;
    private static final int MAX_NUMBERS = 100;
    private static final int GREEN = 0xFF16A34A;
    private static final int RED = 0xFFB91C1C;

    private EditText input;
    private Button checkBtn;
    private Button pickBtn;
    private Button saveBtn;
    private TextView statusView;
    private LinearLayout resultsView;

    private volatile boolean running = false;
    private final List<Row> rows = new ArrayList<Row>();
    private final Map<String, Set<String>> yesByService =
            new LinkedHashMap<String, Set<String>>();

    private static class Row {
        String number;
        TextView wa;
        TextView ig;
        TextView fb;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = UiKit.screen(this);
        root.setBackgroundColor(Theme.bg(this));
        ScrollView sv = new ScrollView(this);
        sv.addView(root);
        setContentView(sv);

        root.addView(UiKit.title(this, Lang.get(this, "check_numbers")));
        root.addView(UiKit.label(this, Lang.get(this, "check_intro")));

        input = new EditText(this);
        input.setHint(Lang.get(this, "check_number_hint"));
        input.setInputType(InputType.TYPE_CLASS_PHONE);
        input.setTextColor(Theme.ink(this));
        input.setHintTextColor(Theme.gray(this));
        input.setTextSize(13);
        input.setBackground(UiKit.cardBg(this));
        input.setPadding(UiKit.dp(this, 10), UiKit.dp(this, 8),
                UiKit.dp(this, 10), UiKit.dp(this, 8));
        root.addView(input);

        LinearLayout btnRow = UiKit.row(this);
        btnRow.setGravity(Gravity.CENTER_HORIZONTAL);
        checkBtn = UiKit.pillButton(this, Lang.get(this, "check_start"),
                UiKit.BLUE, 0xFFFFFFFF);
        checkBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                checkSingle();
            }
        });
        pickBtn = UiKit.pillButton(this, Lang.get(this, "check_pick_file"),
                Theme.chipOff(this), Theme.ink(this));
        pickBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickFile();
            }
        });
        btnRow.addView(checkBtn);
        btnRow.addView(pickBtn);
        root.addView(btnRow);
        root.addView(UiKit.label(this, Lang.get(this, "check_file_hint")));

        statusView = UiKit.body(this, Lang.get(this, "check_ready"));
        root.addView(statusView);

        resultsView = new LinearLayout(this);
        resultsView.setOrientation(LinearLayout.VERTICAL);
        root.addView(resultsView);

        saveBtn = UiKit.pillButton(this, Lang.get(this, "check_save"),
                UiKit.BLUE, 0xFFFFFFFF);
        saveBtn.setEnabled(false);
        saveBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveResults();
            }
        });
        LinearLayout saveRow = UiKit.row(this);
        saveRow.setGravity(Gravity.CENTER_HORIZONTAL);
        saveRow.addView(saveBtn);
        root.addView(saveRow);

        Button backBtn = UiKit.iconButton(this, Lang.get(this, "back"),
                Theme.chipOff(this), Theme.ink(this), "back", Theme.ink(this));
        backBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, UiKit.dp(this, 12), 0, 0);
        backBtn.setLayoutParams(lp);
        root.addView(backBtn);
    }

    // ---------- single number ----------

    private void checkSingle() {
        String n = AccountCheck.normalize(input.getText().toString());
        if (n.length() == 0) {
            UiKit.toast(this, Lang.get(this, "check_invalid"));
            return;
        }
        List<String> one = new ArrayList<String>();
        one.add(n);
        runChecks(one);
    }

    // ---------- .txt file ----------

    private void pickFile() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("text/*");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(
                    Intent.createChooser(i, Lang.get(this, "check_pick_file")),
                    REQ_PICK_FILE);
        } catch (Exception e) {
            UiKit.toast(this, Lang.get(this, "check_pick_failed"));
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode,
            Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_PICK_FILE || resultCode != RESULT_OK
                || data == null || data.getData() == null) {
            return;
        }
        List<String> numbers = readNumbersFile(data.getData());
        if (numbers.isEmpty()) {
            UiKit.toast(this, Lang.get(this, "check_empty_file"));
            return;
        }
        UiKit.toast(this, String.format(
                Lang.get(this, "check_loaded"), numbers.size()));
        runChecks(numbers);
    }

    /** Reads the user-picked .txt file: one number per line, deduped,
     *  capped at MAX_NUMBERS. */
    private List<String> readNumbersFile(Uri uri) {
        LinkedHashSet<String> out = new LinkedHashSet<String>();
        try {
            InputStream in = getContentResolver().openInputStream(uri);
            if (in == null) return new ArrayList<String>();
            BufferedReader r = new BufferedReader(
                    new InputStreamReader(in, "UTF-8"));
            String line;
            while ((line = r.readLine()) != null
                    && out.size() < MAX_NUMBERS) {
                String n = AccountCheck.normalize(line);
                if (n.length() > 0) out.add(n);
            }
            r.close();
        } catch (Exception e) {
            Log.w(TAG, "read file failed", e);
        }
        return new ArrayList<String>(out);
    }

    // ---------- checks (background thread, UI updates posted) ----------

    private void runChecks(final List<String> numbers) {
        if (running) return;
        running = true;
        checkBtn.setEnabled(false);
        pickBtn.setEnabled(false);
        saveBtn.setEnabled(false);
        resultsView.removeAllViews();
        rows.clear();
        yesByService.clear();
        yesByService.put("whatsapp", new LinkedHashSet<String>());
        yesByService.put("instagram", new LinkedHashSet<String>());
        yesByService.put("facebook", new LinkedHashSet<String>());
        setStatus(String.format(Lang.get(this, "check_progress"),
                0, numbers.size()));
        new Thread(new Runnable() {
            @Override
            public void run() {
                for (int i = 0; i < numbers.size(); i++) {
                    final String number = numbers.get(i);
                    final int idx = i;
                    // Build the row on the UI thread, wait for it so the
                    // status cells exist before the checks post updates.
                    final Row row = new Row();
                    row.number = number;
                    rows.add(row);
                    final CountDownLatch latch = new CountDownLatch(1);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            resultsView.addView(buildRow(row));
                            setStatus(String.format(
                                    Lang.get(CheckActivity.this,
                                            "check_progress"),
                                    idx + 1, numbers.size()));
                            latch.countDown();
                        }
                    });
                    try {
                        latch.await();
                    } catch (InterruptedException ignored) {
                    }
                    int wa = AccountCheck.checkWhatsApp(
                            CheckActivity.this, number);
                    setRowState(row, "whatsapp", wa);
                    if (wa == AccountCheck.YES) {
                        yesByService.get("whatsapp").add(number);
                    }
                    int fb = AccountCheck.checkFacebook(
                            CheckActivity.this, number);
                    setRowState(row, "facebook", fb);
                    if (fb == AccountCheck.YES) {
                        yesByService.get("facebook").add(number);
                    }
                    int ig = AccountCheck.checkInstagram(number);
                    setRowState(row, "instagram", ig);
                    if (ig == AccountCheck.YES) {
                        yesByService.get("instagram").add(number);
                    }
                    try {
                        Thread.sleep(400);
                    } catch (InterruptedException ignored) {
                    }
                }
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        running = false;
                        checkBtn.setEnabled(true);
                        pickBtn.setEnabled(true);
                        saveBtn.setEnabled(true);
                        setStatus(Lang.get(CheckActivity.this,
                                "check_done"));
                    }
                });
            }
        }).start();
    }

    private View buildRow(Row row) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(UiKit.cardBg(this));
        card.setPadding(UiKit.dp(this, 10), UiKit.dp(this, 8),
                UiKit.dp(this, 10), UiKit.dp(this, 8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, UiKit.dp(this, 6));
        card.setLayoutParams(lp);

        TextView num = new TextView(this);
        num.setText("+" + row.number);
        num.setTextSize(13);
        num.setTextColor(Theme.ink(this));
        num.setTypeface(null, android.graphics.Typeface.BOLD);
        card.addView(num);

        LinearLayout cells = UiKit.row(this);
        row.wa = cell(cells, "WhatsApp");
        row.ig = cell(cells, "Instagram");
        row.fb = cell(cells, "Facebook");
        card.addView(cells);
        return card;
    }

    private TextView cell(LinearLayout row, String service) {
        TextView tv = new TextView(this);
        tv.setText(service + ": " + Lang.get(this, "check_checking"));
        tv.setTextSize(11);
        tv.setTextColor(Theme.gray(this));
        UiKit.addWeighted(row, tv, this);
        return tv;
    }

    private void setRowState(final Row row, final String service,
            final int state) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                TextView tv = "whatsapp".equals(service) ? row.wa
                        : "instagram".equals(service) ? row.ig : row.fb;
                if (tv == null) return;
                String svc = "whatsapp".equals(service) ? "WhatsApp"
                        : "instagram".equals(service) ? "Instagram"
                        : "Facebook";
                tv.setText(svc + ": " + stateText(state));
                tv.setTextColor(stateColor(state));
            }
        });
    }

    private String stateText(int state) {
        switch (state) {
            case AccountCheck.YES:
                return "\u2713 " + Lang.get(this, "check_has_account");
            case AccountCheck.NO:
                return "\u2717 " + Lang.get(this, "check_no_account");
            case AccountCheck.CHECKING:
                return Lang.get(this, "check_checking");
            default:
                return Lang.get(this, "check_cannot");
        }
    }

    private int stateColor(int state) {
        switch (state) {
            case AccountCheck.YES:
                return GREEN;
            case AccountCheck.NO:
                return RED;
            default:
                return Theme.gray(this);
        }
    }

    private void setStatus(final String s) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (statusView != null) statusView.setText(s);
            }
        });
    }

    // ---------- export: one .txt per service ----------

    private void saveResults() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final StringBuilder msg = new StringBuilder();
                int total = 0;
                String[] services = {"facebook", "whatsapp", "instagram"};
                String[] files = {"\u0641\u064a\u0633\u0628\u0648\u0643.txt",
                        "\u0648\u0627\u062a\u0633\u0627\u0628\u0628.txt",
                        "\u0627\u0646\u0633\u062a\u063a\u0631\u0627\u0645.txt"};
                String[] names = {"Facebook", "WhatsApp", "Instagram"};
                for (int i = 0; i < services.length; i++) {
                    Set<String> set = yesByService.get(services[i]);
                    if (set == null || set.isEmpty()) continue;
                    String path = exportService(files[i], set);
                    if (path != null) {
                        total += set.size();
                        msg.append(String.format(
                                Lang.get(CheckActivity.this,
                                        "check_saved_line"),
                                names[i], set.size(), path)).append("\n");
                    }
                }
                final String body = total == 0
                        ? Lang.get(CheckActivity.this, "check_no_results")
                        : msg.toString().trim();
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        UiKit.dialogBuilder(CheckActivity.this)
                                .setTitle(Lang.get(CheckActivity.this,
                                        "check_saved_title"))
                                .setMessage(body)
                                .setPositiveButton(
                                        Lang.get(CheckActivity.this, "ok"),
                                        null)
                                .show();
                    }
                });
            }
        }).start();
    }

    /** Appends the numbers to Downloads/TAKER Vault/<fileName>, without
     *  duplicating numbers already in the file. Returns the display
     *  path, or null on failure. MediaStore on API 29+, the app's own
     *  Downloads folder below that. */
    private String exportService(String fileName, Set<String> numbers) {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                return exportMediaStore(fileName, numbers);
            }
            return exportExternalDir(fileName, numbers);
        } catch (Exception e) {
            Log.w(TAG, "export failed " + fileName, e);
            return null;
        }
    }

    private String exportMediaStore(String fileName, Set<String> numbers)
            throws Exception {
        ContentResolver cr = getContentResolver();
        Uri uri = findDownload(cr, fileName);
        LinkedHashSet<String> merged = new LinkedHashSet<String>();
        if (uri != null) {
            InputStream in = cr.openInputStream(uri);
            if (in != null) {
                BufferedReader r = new BufferedReader(
                        new InputStreamReader(in, "UTF-8"));
                String line;
                while ((line = r.readLine()) != null) {
                    line = line.trim();
                    if (!line.isEmpty()) merged.add(line);
                }
                r.close();
            }
        }
        merged.addAll(numbers);
        StringBuilder sb = new StringBuilder();
        for (String n : merged) sb.append(n).append("\n");
        if (uri == null) {
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.Downloads.DISPLAY_NAME, fileName);
            cv.put(MediaStore.Downloads.MIME_TYPE, "text/plain");
            cv.put(MediaStore.Downloads.RELATIVE_PATH,
                    "Download/TAKER Vault/");
            uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
            if (uri == null) return null;
        }
        OutputStream out = cr.openOutputStream(uri, "wt");
        if (out == null) return null;
        out.write(sb.toString().getBytes("UTF-8"));
        out.close();
        return "Download/TAKER Vault/" + fileName;
    }

    private Uri findDownload(ContentResolver cr, String fileName) {
        try {
            Cursor c = cr.query(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    new String[]{MediaStore.Downloads._ID},
                    MediaStore.Downloads.DISPLAY_NAME + "=? AND "
                            + MediaStore.Downloads.RELATIVE_PATH + "=?",
                    new String[]{fileName, "Download/TAKER Vault/"},
                    null);
            if (c == null) return null;
            Uri uri = null;
            if (c.moveToFirst()) {
                uri = ContentUris.withAppendedId(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                        c.getLong(0));
            }
            c.close();
            return uri;
        } catch (Exception e) {
            return null;
        }
    }

    private String exportExternalDir(String fileName, Set<String> numbers)
            throws Exception {
        File dir = new File(
                getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS),
                "TAKER Vault");
        if (!dir.exists()) dir.mkdirs();
        File f = new File(dir, fileName);
        LinkedHashSet<String> merged = new LinkedHashSet<String>();
        if (f.exists()) {
            BufferedReader r = new BufferedReader(new InputStreamReader(
                    new FileInputStream(f), "UTF-8"));
            String line;
            while ((line = r.readLine()) != null) {
                line = line.trim();
                if (!line.isEmpty()) merged.add(line);
            }
            r.close();
        }
        merged.addAll(numbers);
        StringBuilder sb = new StringBuilder();
        for (String n : merged) sb.append(n).append("\n");
        FileOutputStream out = new FileOutputStream(f, false);
        out.write(sb.toString().getBytes("UTF-8"));
        out.close();
        return "Android/data/com.unlimitade.sumonarif/files/Download/"
                + "TAKER Vault/" + fileName;
    }
}
