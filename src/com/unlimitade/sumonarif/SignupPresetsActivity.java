package com.unlimitade.sumonarif;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Random;

/**
 * Signup presets + name lists + create-account settings
 * (group 2, v6.1.0) — MANUAL ONLY.
 *
 * (22) Signup presets: name, password, gender, country, proxy, range,
 *      custom numbers — each with a COPY button. The user pastes the
 *      values himself into the Facebook signup form.
 * (30) Built-in name lists: first + last names for Nepal, India,
 *      Bangladesh, Pakistan, Indonesia — tap a name to copy it.
 * (41) Create-account settings: the same stored fields (proxy, range,
 *      custom numbers) are the settings; nothing is auto-filled and
 *      nothing is sent anywhere.
 *
 * NOTHING here auto-fills, auto-clicks, or submits anything in a
 * WebView. There is no account creation in this screen — only text
 * the user copies and pastes himself.
 */
public class SignupPresetsActivity extends Activity {

    private static final String PREFS = "taker_tools_web";

    private static final String[] COUNTRIES = {
            Lang.t("Nepal"), Lang.t("India"), Lang.t("Bangladesh"), Lang.t("Pakistan"), Lang.t("Indonesia")};

    // Built-in first + last names, 8 each per country.
    private static final String[][] FIRST = {
            {"Aarav", "Bibek", "Sagar", "Ramesh", "Anish", "Dipesh", "Nabin", "Sujan"},
            {"Arjun", "Rohit", "Priya", "Ananya", "Vikram", "Neha", "Karan", "Sneha"},
            {"Tanvir", "Rafi", "Nusrat", "Farhana", "Arif", "Sadia", "Imran", "Tasnim"},
            {"Ahmed", "Ali", "Bilal", "Fatima", "Hassan", "Ayesha", "Usman", "Zainab"},
            {"Budi", "Agus", "Siti", "Dewi", "Andi", "Rina", "Joko", "Putri"}};
    private static final String[][] LAST = {
            {"Sharma", "Thapa", "Gurung", "Rai", "Tamang", "Magar", "Shrestha", "Karki"},
            {"Sharma", "Patel", "Kumar", "Singh", "Gupta", "Verma", "Mehta", "Iyer"},
            {"Rahman", "Ahmed", "Khan", "Hossain", "Islam", "Chowdhury", "Hasan", "Ali"},
            {"Khan", "Ahmed", "Malik", "Hussain", "Ali", "Raza", "Shah", "Qureshi"},
            {"Santoso", "Wijaya", "Prasetyo", "Rahmawati", "Saputra", "Gunawan", "Hartono", "Lestari"}};

    private SharedPreferences prefs;
    private EditText nameField;
    private EditText passField;
    private EditText countryField;
    private EditText proxyField;
    private EditText rangeField;
    private EditText numbersField;
    private TextView statusView;
    private LinearLayout namesList;
    private Button[] countryBtns = new Button[COUNTRIES.length];
    private Button maleBtn;
    private Button femaleBtn;
    private int chosenCountry = 0;
    private final Random random = new Random();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);

        ScrollView scroll = new ScrollView(this);
        LinearLayout root = UiKit.screen(this);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        scroll.addView(root);

        root.addView(UiKit.title(this, Lang.t("Signup Presets")));

        statusView = UiKit.label(this,
                Lang.t("Copy only — paste the values yourself into the signup form"));
        statusView.setPadding(0, UiKit.dp(this, 4), 0, UiKit.dp(this, 8));
        root.addView(statusView);

        // ---------- (22)/(41) Preset fields, each with a Copy button ----------
        nameField = addField(root, Lang.t("Full name"), "preset_name");
        passField = addField(root, Lang.t("Password"), "preset_password");

        root.addView(UiKit.label(this, Lang.t("Gender")));
        LinearLayout genderRow = UiKit.row(this);
        genderRow.setPadding(0, UiKit.dp(this, 4), 0, UiKit.dp(this, 8));
        maleBtn = UiKit.iconButton(this, Lang.t("Male"), UiKit.CHIP_OFF, UiKit.INK, "user", UiKit.INK);
        maleBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setGender("Male");
            }
        });
        femaleBtn = UiKit.iconButton(this, Lang.t("Female"), UiKit.CHIP_OFF, UiKit.INK, "user", UiKit.INK);
        femaleBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setGender("Female");
            }
        });
        UiKit.addWeighted(genderRow, maleBtn, this);
        UiKit.addWeighted(genderRow, femaleBtn, this);
        root.addView(genderRow);
        paintGender();

        countryField = addField(root, Lang.t("Country"), "preset_country");
        proxyField = addField(root, Lang.t("Proxy (host:port)"), "preset_proxy");
        rangeField = addField(root, Lang.t("Range"), "preset_range");
        numbersField = addField(root, Lang.t("Custom numbers"), "preset_numbers");

        // ---------- (30) Built-in name lists ----------
        root.addView(UiKit.label(this, Lang.t("Name lists — tap a name to copy it")));
        LinearLayout cRowA = UiKit.row(this);
        cRowA.setPadding(0, UiKit.dp(this, 4), 0, UiKit.dp(this, 4));
        LinearLayout cRowB = UiKit.row(this);
        cRowB.setPadding(0, 0, 0, UiKit.dp(this, 4));
        for (int i = 0; i < COUNTRIES.length; i++) {
            final int idx = i;
            Button b = UiKit.iconButton(this, COUNTRIES[i],
                    UiKit.CHIP_OFF, UiKit.INK, "globe", UiKit.INK);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    chosenCountry = idx;
                    paintCountries();
                    buildNames();
                }
            });
            countryBtns[i] = b;
            UiKit.addWeighted(i < 3 ? cRowA : cRowB, b, this);
        }
        root.addView(cRowA);
        root.addView(cRowB);

        Button randomBtn = UiKit.iconButton(this, Lang.t("Copy Random Name"),
                UiKit.BLUE, 0xFFFFFFFF, "copy", 0xFFFFFFFF);
        randomBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String n = randomName();
                UiKit.copyText(SignupPresetsActivity.this, n, Lang.t("Copied: ") + n);
            }
        });
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        rlp.setMargins(0, UiKit.dp(this, 4), 0, UiKit.dp(this, 4));
        randomBtn.setLayoutParams(rlp);
        root.addView(randomBtn);

        namesList = new LinearLayout(this);
        namesList.setOrientation(LinearLayout.VERTICAL);
        root.addView(namesList);

        setContentView(scroll);
        paintCountries();
        buildNames();
    }

    @Override
    protected void onPause() {
        saveAll();
        super.onPause();
    }

    /** One labelled field + a Copy button, restored from prefs. */
    private EditText addField(LinearLayout root, String label, String key) {
        root.addView(UiKit.label(this, label));
        LinearLayout row = UiKit.row(this);
        row.setPadding(0, UiKit.dp(this, 4), 0, UiKit.dp(this, 8));
        final EditText f = new EditText(this);
        f.setTextSize(12);
        f.setText(prefs.getString(key, ""));
        f.setTag(key);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        f.setLayoutParams(flp);
        row.addView(f);
        Button copyBtn = UiKit.iconButton(this, Lang.t("Copy"),
                UiKit.CHIP_OFF, UiKit.INK, "copy", UiKit.INK);
        copyBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String val = f.getText().toString().trim();
                if (val.length() == 0) {
                    UiKit.toast(SignupPresetsActivity.this, Lang.t("Nothing to copy — type it first"));
                    return;
                }
                saveAll();
                UiKit.copyText(SignupPresetsActivity.this, val, Lang.t("Copied"));
            }
        });
        row.addView(copyBtn);
        root.addView(row);
        return f;
    }

    private void saveAll() {
        prefs.edit()
                .putString("preset_name", nameField.getText().toString())
                .putString("preset_password", passField.getText().toString())
                .putString("preset_country", countryField.getText().toString())
                .putString("preset_proxy", proxyField.getText().toString())
                .putString("preset_range", rangeField.getText().toString())
                .putString("preset_numbers", numbersField.getText().toString())
                .apply();
    }

    private void setGender(String g) {
        prefs.edit().putString("preset_gender", g).apply();
        paintGender();
        statusView.setText(Lang.tf("Gender saved: %s — copy it yourself when needed", g));
    }

    private void paintGender() {
        String g = prefs.getString("preset_gender", "");
        maleBtn.setBackground("Male".equals(g)
                ? UiKit.pillBg(this, UiKit.BLUE)
                : UiKit.pillBg(this, UiKit.CHIP_OFF));
        maleBtn.setTextColor("Male".equals(g) ? 0xFFFFFFFF : UiKit.INK);
        femaleBtn.setBackground("Female".equals(g)
                ? UiKit.pillBg(this, UiKit.BLUE)
                : UiKit.pillBg(this, UiKit.CHIP_OFF));
        femaleBtn.setTextColor("Female".equals(g) ? 0xFFFFFFFF : UiKit.INK);
        UiKit.setIcon(maleBtn, this, "user",
                "Male".equals(g) ? 0xFFFFFFFF : UiKit.INK);
        UiKit.setIcon(femaleBtn, this, "user",
                "Female".equals(g) ? 0xFFFFFFFF : UiKit.INK);
    }

    private void paintCountries() {
        for (int i = 0; i < COUNTRIES.length; i++) {
            boolean sel = (i == chosenCountry);
            countryBtns[i].setBackground(sel
                    ? UiKit.pillBg(this, UiKit.BLUE)
                    : UiKit.pillBg(this, UiKit.CHIP_OFF));
            countryBtns[i].setTextColor(sel ? 0xFFFFFFFF : UiKit.INK);
            UiKit.setIcon(countryBtns[i], this, "globe",
                    sel ? 0xFFFFFFFF : UiKit.INK);
        }
    }

    private String fullName(int country, int i) {
        return FIRST[country][i] + " " + LAST[country][i];
    }

    private String randomName() {
        int i = random.nextInt(FIRST[chosenCountry].length);
        int j = random.nextInt(LAST[chosenCountry].length);
        return FIRST[chosenCountry][i] + " " + LAST[chosenCountry][j];
    }

    /** 8 full names for the chosen country, each a tap-to-copy button. */
    private void buildNames() {
        namesList.removeAllViews();
        for (int i = 0; i < FIRST[chosenCountry].length; i++) {
            final String n = fullName(chosenCountry, i);
            Button b = UiKit.iconButton(this, n, 0xFFFFFFFF, UiKit.INK, "copy", UiKit.INK);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    UiKit.copyText(SignupPresetsActivity.this, n, Lang.t("Copied: ") + n);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, UiKit.dp(this, 2), 0, UiKit.dp(this, 2));
            b.setLayoutParams(lp);
            namesList.addView(b);
        }
    }
}
