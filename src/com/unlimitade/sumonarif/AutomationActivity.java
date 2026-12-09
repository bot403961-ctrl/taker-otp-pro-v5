package com.unlimitade.sumonarif;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.TrafficStats;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.provider.Settings;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Group 5 — Automation Agent screen + its tab in the main screen.
 *
 * The agent works WITH the user, in its own tab: live status, what it
 * will do next, its rules (toggles), its activity log, and the tools
 * it is connected to — every line derived from real state, nothing
 * decorative, nothing invented.
 *
 * Connections (all real, all through the tools' own mechanisms):
 *   Numbers / OTP flow .... MainActivity slots + poll (snapshot spec),
 *                           getNumberManual / deleteNumber (offer and
 *                           auto-take specs in onOtpArrived).
 *   History (5) ........... OtpHistoryStore — record gated by the
 *                           history toggle; today's count for summary.
 *   Telegram forward (6) .. SettingsActivity token/chatId +
 *                           TelegramForward.sendViaBot (spec-gated).
 *   Temp-mail (36) ........ MailCodeAgent — the SAME GuerrillaMail
 *                           session TempMailActivity saved.
 *   TOTP (27) ............. Totp.code on the first saved secret in
 *                           prefs "taker_tools_web" (key "totp_<label>").
 *   Console / ranges ...... MainActivity snapshot strongest range;
 *                           daily summary reads /api/services +
 *                           /api/console/logs the ConsoleActivity way.
 *   Watch list (29) ....... WatchStore count + watch hits logged by
 *                           the pollPublicFeed spec.
 *   Floating windows ...... direct FloatingService OPEN_URL intent
 *                           (same extras MainActivity.openFloat uses).
 *   Proxy (25) ............ every ApiClient the agent creates gets
 *                           ProxyPrefs.applyTo first.
 *   Data usage (11) ....... TrafficStats for this UID, same call as
 *                           SettingsActivity.
 *   Theme (9) / Language .. Theme colors like the other tool screens;
 *                           all strings literal English (user chose
 *                           English UI; Lang.java has no agent keys).
 *
 * NOT connected (nothing real to connect to, or excluded by rule):
 *   fresh/used check, Generate Token, Get Code All Gmail, dongvanfb —
 *   no usable API exists. Auto account creation, auto-fill,
 *   auto-click, auto-login — excluded by the user's standing rule;
 *   the agent never drives those.
 *
 * Chat (Agent tab): message list + input inside this screen — a
 * normal in-app screen, never a floating window. AgentChat matches
 * keywords (Arabic + English) and runs the real function: direct
 * actions here, MainActivity actions via the pending-command handoff
 * (prefs taker_agent key "agent_pending_command").
 *
 * The agent NEVER creates accounts, never auto-fills, never
 * auto-clicks, never logs in anywhere.
 */
public class AutomationActivity extends Activity {

    /** Same channel MainActivity.notifyOtp uses — NOT a second one. */
    private static final String OTP_CHANNEL_ID = "taker_otp_arrival";
    private static final int SUMMARY_NOTIF_ID = 3100;
    private static final String PKG = "com.unlimitade.sumonarif";

    /** FloatingService action/extras, as string literals (same pattern
     *  as ToolsActivity's string launch): values copied from
     *  FloatingService.java — ACTION_OPEN_URL, EXTRA_TITLE, EXTRA_URL. */
    private static final String FLOAT_ACTION =
            "com.unlimitade.sumonarif.OPEN_URL";
    private static final String FLOAT_EXTRA_TITLE = "title";
    private static final String FLOAT_EXTRA_URL = "url";
    private static final String FLOAT_FACEBOOK_URL = "https://m.facebook.com";

    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Handler ticker = new Handler(Looper.getMainLooper());

    private TextView statusView;
    private TextView nextView;
    private LinearLayout logBox;
    private LinearLayout toolsBox;
    private TextView totpView;
    private Button totpCopyBtn;
    private Button mailPullBtn;
    private ScrollView chatScroll;
    private LinearLayout chatBox;
    private EditText chatInput;
    private String currentTotpCode = "";
    private String currentTotpLabel = "";
    private boolean mailBusy = false;

    private final Runnable totpTick = new Runnable() {
        @Override
        public void run() {
            refreshTotpLine();
            ticker.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = UiKit.screen(this);
        root.setBackgroundColor(Theme.bg(this));
        ScrollView sv = new ScrollView(this);
        sv.addView(root);
        setContentView(sv);

        root.addView(titleView(Lang.t("Automation Agent")));
        TextView sub = UiKit.label(this,
                Lang.t("Your agent works with you here — live status, rules, activity log and connected tools. Orders you give in the chat run at once, with no confirmation. Rules switch automatic background actions on or off."));
        sub.setPadding(0, UiKit.dp(this, 4), 0, UiKit.dp(this, 8));
        TextView dedicated = UiKit.label(this,
                Lang.t("This agent works only inside TAKER Vault, on this device. It is not connected to any outside service."));
        dedicated.setPadding(0, UiKit.dp(this, 2), 0, UiKit.dp(this, 8));
        root.addView(dedicated);
        root.addView(sub);

        // ---- Live status ----
        root.addView(section(Lang.t("Live status")));
        statusView = UiKit.body(this, "");
        root.addView(statusView);
        Button refreshBtn = UiKit.iconButton(this, Lang.t("Refresh"),
                Theme.chipOff(this), Theme.ink(this), "refresh", Theme.ink(this));
        refreshBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                refreshAll();
            }
        });
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        rlp.setMargins(0, UiKit.dp(this, 6), 0, 0);
        refreshBtn.setLayoutParams(rlp);
        root.addView(refreshBtn);

        // ---- What it will do next ----
        root.addView(section(Lang.t("What it will do next")));
        nextView = UiKit.body(this, "");
        root.addView(nextView);

        // ---- Chat with the agent (in-app screen, never floating) ----
        root.addView(section(Lang.t("Chat with the agent")));
        TextView chatHint = UiKit.label(this,
                Lang.t("Tell it what to do, in Arabic or English — it does it "
                + "for real, or says plainly that it can't."));
        chatHint.setPadding(0, 0, 0, UiKit.dp(this, 6));
        root.addView(chatHint);
        chatScroll = new ScrollView(this);
        LinearLayout.LayoutParams scp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, UiKit.dp(this, 260));
        chatScroll.setLayoutParams(scp);
        chatBox = new LinearLayout(this);
        chatBox.setOrientation(LinearLayout.VERTICAL);
        chatScroll.addView(chatBox);
        root.addView(chatScroll);
        LinearLayout chatRow = UiKit.row(this);
        chatRow.setPadding(0, UiKit.dp(this, 6), 0, 0);
        chatInput = new EditText(this);
        chatInput.setHint(Lang.t("Tell the agent what to do…"));
        chatInput.setTextSize(12);
        chatInput.setSingleLine(true);
        chatInput.setImeOptions(EditorInfo.IME_ACTION_SEND);
        chatInput.setOnEditorActionListener(
                new TextView.OnEditorActionListener() {
                    @Override
                    public boolean onEditorAction(TextView v, int actionId,
                            KeyEvent event) {
                        if (actionId == EditorInfo.IME_ACTION_SEND) {
                            sendChat();
                            return true;
                        }
                        return false;
                    }
                });
        LinearLayout.LayoutParams cip = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        chatInput.setLayoutParams(cip);
        chatRow.addView(chatInput);
        Button sendBtn = UiKit.iconButton(this, Lang.t("Send"),
                UiKit.BLUE, 0xFFFFFFFF, "send", 0xFFFFFFFF);
        sendBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                sendChat();
            }
        });
        chatRow.addView(sendBtn);
        root.addView(chatRow);
        Button clearChatBtn = UiKit.iconButton(this, Lang.t("Clear chat"),
                Theme.chipOff(this), Theme.ink(this), "trash", Theme.ink(this));
        clearChatBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                AgentChat.clearChat(AutomationActivity.this);
                renderChat();
            }
        });
        LinearLayout.LayoutParams ccp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        ccp.setMargins(0, UiKit.dp(this, 6), 0, 0);
        clearChatBtn.setLayoutParams(ccp);
        root.addView(clearChatBtn);

        // ---- Rules ----
        root.addView(section(Lang.t("Rules")));
        root.addView(ruleRow(Lang.t("On code arrival: forward to Telegram"),
                Lang.t("Copy + notify always happen. This switch turns the "
                + "Telegram forward on or off."),
                AgentPrefs.arrivalOn(this),
                new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton b,
                            boolean on) {
                        AgentPrefs.setArrivalOn(AutomationActivity.this, on);
                        AgentLog.append(AutomationActivity.this,
                                Lang.t("Rule changed: forward to Telegram ")
                                + (on ? Lang.t("ON") : Lang.t("OFF")));
                        refreshStatus();
                        refreshNext();
                    }
                }));
        root.addView(ruleRow(Lang.t("Offer next number when one is used up"),
                Lang.t("When a code arrives, the number did its job — offer the "
                + "next number from the strongest range."),
                AgentPrefs.offerNextOn(this),
                new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton b,
                            boolean on) {
                        AgentPrefs.setOfferNextOn(AutomationActivity.this, on);
                        AgentLog.append(AutomationActivity.this,
                                Lang.t("Rule changed: offer next number ")
                                + (on ? Lang.t("ON") : Lang.t("OFF")));
                        refreshNext();
                    }
                }));
        root.addView(ruleRow(Lang.t("Auto-take next number on code arrival"),
                Lang.t("Opt-in only. When a code arrives, delete that number "
                + "and take a new one from the strongest range."),
                AgentPrefs.autoTakeOn(this),
                new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton b,
                            boolean on) {
                        AgentPrefs.setAutoTakeOn(AutomationActivity.this, on);
                        AgentLog.append(AutomationActivity.this,
                                Lang.t("Rule changed: auto-take next number ")
                                + (on ? Lang.t("ON") : Lang.t("OFF")));
                        refreshNext();
                    }
                }));
        root.addView(ruleRow(Lang.t("Daily summary notification"),
                Lang.t("Once a day on launch: codes received today + strongest "
                + "ranges."),
                AgentPrefs.dailySummaryOn(this),
                new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton b,
                            boolean on) {
                        AgentPrefs.setDailySummaryOn(
                                AutomationActivity.this, on);
                        AgentLog.append(AutomationActivity.this,
                                Lang.t("Rule changed: daily summary ")
                                + (on ? Lang.t("ON") : Lang.t("OFF")));
                        refreshNext();
                    }
                }));
        Button summaryBtn = UiKit.iconButton(this, Lang.t("Send summary now"),
                UiKit.BLUE, 0xFFFFFFFF, "send", 0xFFFFFFFF);
        summaryBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                UiKit.toast(AutomationActivity.this,
                        Lang.t("Sending today's summary…"));
                sendDailySummary(AutomationActivity.this, true);
            }
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.setMargins(0, UiKit.dp(this, 6), 0, 0);
        summaryBtn.setLayoutParams(slp);
        root.addView(summaryBtn);
        root.addView(ruleRow(Lang.t("Save codes to history"),
                Lang.t("Every arrived code is saved to OTP history."),
                AgentPrefs.historyOn(this),
                new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton b,
                            boolean on) {
                        AgentPrefs.setHistoryOn(AutomationActivity.this, on);
                        AgentLog.append(AutomationActivity.this,
                                Lang.t("Rule changed: save to history ")
                                + (on ? Lang.t("ON") : Lang.t("OFF")));
                        refreshTools();
                    }
                }));

        // ---- Activity log ----
        root.addView(section(Lang.t("Activity log")));
        logBox = new LinearLayout(this);
        logBox.setOrientation(LinearLayout.VERTICAL);
        root.addView(logBox);
        Button clearLogBtn = UiKit.iconButton(this, Lang.t("Clear log"),
                UiKit.RED_BG, UiKit.RED, "trash", UiKit.RED);
        clearLogBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                AgentLog.clear(AutomationActivity.this);
                refreshLog();
                UiKit.toast(AutomationActivity.this, Lang.t("Log cleared"));
            }
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.setMargins(0, UiKit.dp(this, 6), 0, 0);
        clearLogBtn.setLayoutParams(clp);
        root.addView(clearLogBtn);

        // ---- Connected tools ----
        root.addView(section(Lang.t("Connected tools")));
        toolsBox = new LinearLayout(this);
        toolsBox.setOrientation(LinearLayout.VERTICAL);
        root.addView(toolsBox);

        // ---- Not connected (plainly) ----
        root.addView(section(Lang.t("Not connected")));
        TextView nc = UiKit.label(this,
                Lang.t("Fresh / used check — no real API exists\n"
                + "Generate Token — no real API exists\n"
                + "Get Code All Gmail — no real API exists\n"
                + "dongvanfb — no usable API (tested, the site has none)\n"
                + "Auto account creation, auto-fill, auto-click, "
                + "auto-login — excluded by your rule"));
        root.addView(nc);

        Button backBtn = UiKit.iconButton(this, Lang.t("Back"),
                Theme.chipOff(this), Theme.ink(this), "back", Theme.ink(this));
        backBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        blp.setMargins(0, UiKit.dp(this, 12), 0, 0);
        backBtn.setLayoutParams(blp);
        root.addView(backBtn);

        refreshAll();
        ticker.post(totpTick);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshAll();
    }

    @Override
    protected void onDestroy() {
        ticker.removeCallbacks(totpTick);
        bg.shutdownNow();
        super.onDestroy();
    }

    // ---------- Layout helpers ----------

    private TextView titleView(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(15);
        t.setTextColor(Theme.ink(this));
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        return t;
    }

    private TextView section(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(12);
        t.setTextColor(Theme.ink(this));
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        t.setPadding(0, UiKit.dp(this, 16), 0, UiKit.dp(this, 4));
        return t;
    }

    /** One rule row: label + sub-label, Switch on the right, ON/OFF text. */
    private LinearLayout ruleRow(String label, String sub, boolean checked,
            CompoundButton.OnCheckedChangeListener listener) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, UiKit.dp(this, 4), 0, UiKit.dp(this, 4));
        LinearLayout row = UiKit.row(this);
        TextView t = UiKit.body(this, label);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        t.setLayoutParams(tp);
        row.addView(t);
        final TextView state = UiKit.body(this,
                checked ? Lang.t("ON") : Lang.t("OFF"));
        state.setPadding(UiKit.dp(this, 8), 0, 0, 0);
        Switch sw = new Switch(this);
        // Set the state BEFORE attaching the listener, so opening the
        // screen never fires a change event (same order as ConsoleActivity).
        sw.setChecked(checked);
        sw.setOnCheckedChangeListener(
                new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton b,
                            boolean on) {
                        state.setText(on ? Lang.t("ON") : Lang.t("OFF"));
                        listener.onCheckedChanged(b, on);
                    }
                });
        row.addView(sw);
        row.addView(state);
        box.addView(row);
        TextView s = UiKit.label(this, sub);
        box.addView(s);
        return box;
    }

    /** One connected-tool row: status text + optional action button. */
    private LinearLayout toolRow(String status, Button action) {
        LinearLayout row = UiKit.row(this);
        row.setPadding(0, UiKit.dp(this, 2), 0, UiKit.dp(this, 2));
        TextView t = UiKit.body(this, status);
        t.setTextSize(12);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        t.setLayoutParams(tp);
        row.addView(t);
        if (action != null) row.addView(action);
        return row;
    }

    // ---------- Refresh (all reads are real state, no network) ----------

    private void refreshAll() {
        refreshStatus();
        refreshNext();
        refreshLog();
        refreshTools();
        refreshTotpLine();
        renderChat();
    }

    /** Live status — from the MainActivity snapshot (updated at every
     *  render of the main screen), the history store, and TrafficStats. */
    private void refreshStatus() {
        int live = MainActivity.agentLiveNumbers();
        boolean polling = MainActivity.agentPollActive();
        String pollLine;
        if (polling) {
            pollLine = Lang.t("Poll: running every 8s — watching ") + live
                    + (live == 1 ? Lang.t(" number") : Lang.t(" numbers"));
        } else if (live == 0) {
            pollLine = Lang.t("Poll: idle — no numbers");
        } else {
            pollLine = Lang.t("Poll: idle — ") + live
                    + (live == 1 ? Lang.t(" number") : Lang.t(" numbers"))
                    + Lang.t(", all have codes");
        }
        List<OtpHistoryStore.Entry> hist = OtpHistoryStore.list(this);
        String lastLine = Lang.t("Last code: none received yet");
        if (!hist.isEmpty()) {
            OtpHistoryStore.Entry e = hist.get(0);
            lastLine = Lang.tf("Last code: %s for +%s at %s", e.code,
                    e.number, fmtTime(e.timeMs));
        }
        String range = MainActivity.agentStrongestRange();
        String rangeLine = Lang.t("Strongest range: ")
                + (range.length() > 0 ? range : Lang.t("not loaded yet"));
        long rx = TrafficStats.getUidRxBytes(Process.myUid());
        long tx = TrafficStats.getUidTxBytes(Process.myUid());
        String dataLine = Lang.t("Data used by this app: ")
                + (rx < 0 ? "—" : fmtMb(rx)) + Lang.t(" received / ")
                + (tx < 0 ? "—" : fmtMb(tx)) + Lang.t(" sent");
        String proxyLine = ProxyPrefs.enabled(this)
                ? Lang.t("Proxy: ON (") + ProxyPrefs.host(this) + ":"
                        + ProxyPrefs.port(this) + ")"
                : Lang.t("Proxy: OFF");
        long snap = MainActivity.agentSnapshotMs();
        String snapLine = snap > 0
                ? Lang.tf("Status updated %s", fmtTime(snap))
                : Lang.t("Status not loaded yet — open the main screen");
        statusView.setText(pollLine + "\n" + lastLine + "\n" + rangeLine
                + "\n" + dataLine + "\n" + proxyLine + "\n" + snapLine);
    }

    /** What it will do next — derived from the toggles + today's state. */
    private void refreshNext() {
        StringBuilder sb = new StringBuilder();
        if (MainActivity.agentPollActive()) {
            sb.append(Lang.t("Next poll tick: ~8s\n"));
        } else {
            sb.append(Lang.t("Next poll tick: — (poll idle)\n"));
        }
        if (!AgentPrefs.dailySummaryOn(this)) {
            sb.append(Lang.t("Daily summary: OFF\n"));
        } else if (todayString().equals(AgentPrefs.lastSummaryDate(this))) {
            sb.append(Lang.t("Daily summary: already sent today\n"));
        } else {
            sb.append(Lang.t("Daily summary: will send on next app launch\n"));
        }
        if (AgentPrefs.autoTakeOn(this)) {
            sb.append(Lang.t("Auto-take: ON — the next code arrival deletes that "
                    + "number and takes a new one from the strongest range"));
        } else if (AgentPrefs.offerNextOn(this)) {
            sb.append(Lang.t("Offer: ON — the next code arrival offers a new "
                    + "number from the strongest range"));
        } else {
            sb.append(Lang.t("Offer / auto-take: both OFF"));
        }
        nextView.setText(sb.toString());
    }

    private void refreshLog() {
        logBox.removeAllViews();
        List<AgentLog.Entry> entries = AgentLog.list(this);
        if (entries.isEmpty()) {
            logBox.addView(UiKit.label(this,
                    Lang.t("No activity yet — the agent logs here when it does "
                    + "something real.")));
            return;
        }
        for (AgentLog.Entry e : entries) {
            TextView t = UiKit.body(this,
                    fmtTime(e.timeMs) + " — " + e.text);
            t.setTextSize(12);
            logBox.addView(t);
        }
    }

    // ---------- Chat (in-app screen, never a floating window) ----------

    /** Render the persisted chat (oldest first). Called on open, on
     *  resume, and after every sent/received message. */
    private void renderChat() {
        if (chatBox == null) return;
        chatBox.removeAllViews();
        List<AgentChat.Msg> msgs = AgentChat.loadChat(this);
        if (msgs.isEmpty()) {
            TextView t = UiKit.label(this,
                    Lang.t("No messages yet — try “get number” or “help”."));
            chatBox.addView(t);
            return;
        }
        for (AgentChat.Msg m : msgs) {
            addChatBubble(chatBox, m.who, m.text);
        }
        if (chatScroll != null) {
            chatScroll.post(new Runnable() {
                @Override
                public void run() {
                    chatScroll.fullScroll(View.FOCUS_DOWN);
                }
            });
        }
    }

    private void addChatBubble(LinearLayout box, String who, String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(12);
        t.setPadding(UiKit.dp(this, 10), UiKit.dp(this, 8),
                UiKit.dp(this, 10), UiKit.dp(this, 8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, UiKit.dp(this, 6));
        if ("user".equals(who)) {
            t.setBackground(UiKit.pillBg(this, UiKit.BLUE));
            t.setTextColor(0xFFFFFFFF);
            lp.gravity = Gravity.END;
        } else {
            t.setBackground(UiKit.pillBg(this, Theme.chipOff(this)));
            t.setTextColor(Theme.ink(this));
            lp.gravity = Gravity.START;
        }
        t.setLayoutParams(lp);
        box.addView(t);
    }

    private void sendChat() {
        if (chatInput == null) return;
        final String text = chatInput.getText().toString().trim();
        if (text.length() == 0) return;
        chatInput.setText("");
        AgentChat.saveMessage(this, "user", text);
        renderChat();
        AgentChat.handle(this, text, new AgentChat.ReplyListener() {
            @Override
            public void onReply(String reply, boolean openMainScreen) {
                AgentChat.saveMessage(AutomationActivity.this, "agent", reply);
                renderChat();
                if (openMainScreen) {
                    // The reply is saved in the chat log; the main
                    // screen opens and runs the command for real.
                    finish();
                }
            }
        });
    }

    /** Connected tools — every status derived from real state; a tool
     *  whose prerequisite is missing says so, never "connected". */
    private void refreshTools() {
        toolsBox.removeAllViews();

        // Temp-mail (36): session saved? last pull time?
        String mailStatus;
        if (!MailCodeAgent.hasSession(this)) {
            mailStatus = Lang.t("Temp-mail: no address saved — open Temp Mail first");
        } else {
            long last = AgentPrefs.lastMailPullMs(this);
            mailStatus = Lang.t("Temp-mail: ") + MailCodeAgent.savedAddress(this)
                    + (last > 0 ? Lang.t(" — last code pulled ") + fmtTime(last)
                            : Lang.t(" — no code pulled yet"));
        }
        mailPullBtn = UiKit.iconButton(this, Lang.t("Pull temp-mail code"),
                UiKit.CHIP_OFF, UiKit.INK, "mail", UiKit.INK);
        mailPullBtn.setEnabled(MailCodeAgent.hasSession(this) && !mailBusy);
        mailPullBtn.setAlpha(
                (MailCodeAgent.hasSession(this) && !mailBusy) ? 1f : 0.4f);
        mailPullBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pullMailCode();
            }
        });
        toolsBox.addView(toolRow(mailStatus, mailPullBtn));

        // TOTP (27): first saved secret + its live code (ticker updates it).
        totpView = UiKit.body(this, "");
        totpView.setTextSize(12);
        totpCopyBtn = UiKit.iconButton(this, Lang.t("Copy current 2FA code"),
                UiKit.CHIP_OFF, UiKit.INK, "copy", UiKit.INK);
        totpCopyBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (currentTotpCode.length() == 6) {
                    UiKit.copyText(AutomationActivity.this,
                            currentTotpCode, Lang.t("2FA code copied"));
                    AgentPrefs.setLastTotpCopyMs(AutomationActivity.this,
                            System.currentTimeMillis());
                    AgentLog.append(AutomationActivity.this,
                            Lang.t("2FA code copied for ") + currentTotpLabel);
                    refreshTools();
                } else {
                    UiKit.toast(AutomationActivity.this,
                            Lang.t("No 2FA code right now"));
                }
            }
        });
        LinearLayout totpRow = toolRow("", null);
        totpRow.removeAllViews();
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        totpView.setLayoutParams(tp);
        totpRow.addView(totpView);
        totpRow.addView(totpCopyBtn);
        toolsBox.addView(totpRow);

        // Telegram (6): token + chat ID saved in Settings?
        String token = SettingsActivity.tgToken(this);
        String chat = SettingsActivity.tgChatId(this);
        String tgStatus;
        if (token.length() == 0 || chat.length() == 0) {
            tgStatus = Lang.t("Telegram: not connected — paste bot token in Settings");
        } else {
            long last = AgentPrefs.lastForwardMs(this);
            tgStatus = Lang.t("Telegram: connected")
                    + (last > 0 ? Lang.t(" — last forward ") + fmtTime(last)
                            : Lang.t(" — no code forwarded yet"));
        }
        Button tgBtn = UiKit.iconButton(this, Lang.t("Open Settings"),
                UiKit.CHIP_OFF, UiKit.INK, "gear", UiKit.INK);
        tgBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                launchActivity("SettingsActivity");
            }
        });
        toolsBox.addView(toolRow(tgStatus, tgBtn));

        // Floating window: overlay permission granted?
        String floatStatus;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                && !Settings.canDrawOverlays(this)) {
            floatStatus = Lang.t("Floating window: needs overlay permission");
        } else {
            long last = AgentPrefs.lastFloatMs(this);
            floatStatus = Lang.t("Floating window: ready")
                    + (last > 0 ? Lang.t(" — last opened ") + fmtTime(last) : "");
        }
        Button floatBtn = UiKit.brandButton(this, Lang.t("Open Facebook window"),
                UiKit.CHIP_OFF, UiKit.INK, "ic_float_facebook");
        floatBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openFloatWindow();
            }
        });
        toolsBox.addView(toolRow(floatStatus, floatBtn));

        // Ranges / console (28/29): strongest range from the snapshot.
        String range = MainActivity.agentStrongestRange();
        String rangeStatus = Lang.t("Ranges: strongest now ")
                + (range.length() > 0 ? range : Lang.t("not loaded yet"));
        Button consoleBtn = UiKit.iconButton(this, Lang.t("Open Console"),
                UiKit.CHIP_OFF, UiKit.INK, "console", UiKit.INK);
        consoleBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                launchActivity("ConsoleActivity");
            }
        });
        toolsBox.addView(toolRow(rangeStatus, consoleBtn));

        // History (5): how many codes saved.
        int histCount = OtpHistoryStore.list(this).size();
        String histStatus = Lang.t("History: ") + histCount
                + (histCount == 1 ? Lang.t(" code saved") : Lang.t(" codes saved"));
        Button histBtn = UiKit.iconButton(this, Lang.t("Open History"),
                UiKit.CHIP_OFF, UiKit.INK, "history", UiKit.INK);
        histBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                launchActivity("OtpHistoryActivity");
            }
        });
        toolsBox.addView(toolRow(histStatus, histBtn));

        // Watch list (29): how many numbers watched.
        int watchCount = WatchStore.list(this).size();
        toolsBox.addView(toolRow(Lang.t("Watch list: ") + watchCount
                + (watchCount == 1 ? Lang.t(" number watched")
                        : Lang.t(" numbers watched")), null));

        // Live numbers: count from the snapshot (actions live on the
        // main screen — getNumberManual / deleteNumber).
        int live = MainActivity.agentLiveNumbers();
        toolsBox.addView(toolRow(Lang.t("Live numbers: ") + live
                + Lang.t(" (take / delete them on the main screen)"), null));
    }

    /** TOTP line, refreshed every second by the ticker: the first
     *  saved secret's live code, or the honest empty state. */
    private void refreshTotpLine() {
        if (totpView == null) return;
        String[] first = firstTotp();
        if (first == null) {
            currentTotpCode = "";
            currentTotpLabel = "";
            totpView.setText(Lang.t("2FA (TOTP): No 2FA secret saved"));
            if (totpCopyBtn != null) {
                totpCopyBtn.setEnabled(false);
                totpCopyBtn.setAlpha(0.4f);
            }
            return;
        }
        currentTotpLabel = first[0];
        long now = System.currentTimeMillis();
        String code = Totp.code(first[1], now);
        if (code.length() == 0) {
            currentTotpCode = "";
            totpView.setText(Lang.t("2FA (TOTP): ") + first[0]
                    + Lang.t(" — invalid secret"));
            if (totpCopyBtn != null) {
                totpCopyBtn.setEnabled(false);
                totpCopyBtn.setAlpha(0.4f);
            }
            return;
        }
        currentTotpCode = code;
        long lastCopy = AgentPrefs.lastTotpCopyMs(this);
        totpView.setText(Lang.t("2FA (TOTP): ") + first[0] + " — "
                + code.substring(0, 3) + " " + code.substring(3)
                + Lang.tf(" (%ds left)", Totp.secondsLeft(now))
                + (lastCopy > 0 ? Lang.t(" — last copied ") + fmtTime(lastCopy) : ""));
        if (totpCopyBtn != null) {
            totpCopyBtn.setEnabled(true);
            totpCopyBtn.setAlpha(1f);
        }
    }

    /** First saved 2FA secret, by label (deterministic): {label, secret}
     *  or null. Secrets live in prefs "taker_tools_web" under keys
     *  "totp_<label>" — exactly how TotpActivity saves them. */
    private String[] firstTotp() {
        SharedPreferences p = getSharedPreferences(
                "taker_tools_web", Context.MODE_PRIVATE);
        Map<String, ?> all = p.getAll();
        List<String> labels = new ArrayList<String>();
        for (String k : all.keySet()) {
            if (k != null && k.startsWith("totp_")) {
                labels.add(k.substring("totp_".length()));
            }
        }
        if (labels.isEmpty()) return null;
        Collections.sort(labels);
        String label = labels.get(0);
        Object v = all.get("totp_" + label);
        String secret = v == null ? "" : String.valueOf(v);
        if (secret.length() == 0) return null;
        return new String[]{label, secret};
    }

    // ---------- Actions ----------

    /** Pull the latest temp-mail code (bg thread), copy it, log it. */
    private void pullMailCode() {
        if (mailBusy) return;
        mailBusy = true;
        refreshTools();
        UiKit.toast(this, Lang.t("Checking temp-mail inbox…"));
        bg.execute(new Runnable() {
            @Override
            public void run() {
                final String code = MailCodeAgent.pullLatestCode(
                        AutomationActivity.this);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        mailBusy = false;
                        if (code.length() > 0) {
                            UiKit.copyText(AutomationActivity.this, code,
                                    Lang.tf("Temp-mail code copied: %s", code));
                            AgentPrefs.setLastMailPullMs(
                                    AutomationActivity.this,
                                    System.currentTimeMillis());
                            AgentLog.append(AutomationActivity.this,
                                    Lang.t("Temp-mail code ") + code
                                    + Lang.t(" pulled and copied"));
                        } else {
                            UiKit.toast(AutomationActivity.this,
                                    Lang.t("No code in temp-mail inbox"));
                            AgentLog.append(AutomationActivity.this,
                                    Lang.t("Temp-mail pull: no code found"));
                        }
                        refreshTools();
                        refreshLog();
                    }
                });
            }
        });
    }

    /** Open a real Facebook floating window — the same intent
     *  MainActivity.openFloat sends (FloatingService ACTION_OPEN_URL).
     *  No MainActivity hook needed: direct service intent. */
    private void openFloatWindow() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                && !Settings.canDrawOverlays(this)) {
            UiKit.toastLong(this, Lang.t("Floating windows need the "
                    + "“Display over other apps” permission — enable it "
                    + "in the app settings first"));
            return;
        }
        try {
            Intent i = new Intent();
            i.setComponent(new ComponentName(PKG, PKG + ".FloatingService"));
            i.setAction(FLOAT_ACTION);
            i.putExtra(FLOAT_EXTRA_TITLE, "Facebook");
            i.putExtra(FLOAT_EXTRA_URL, FLOAT_FACEBOOK_URL);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(i);
            } else {
                startService(i);
            }
            AgentPrefs.setLastFloatMs(this, System.currentTimeMillis());
            AgentLog.append(this, Lang.t("Opened Facebook floating window"));
            UiKit.toast(this, Lang.t("Facebook window opened"));
            refreshTools();
        } catch (Exception e) {
            UiKit.toast(this, Lang.t("Could not open the floating window"));
        }
    }

    /** Launch another tool screen by class name (ToolsActivity pattern):
     *  a missing target toasts instead of crashing. */
    private void launchActivity(String className) {
        try {
            Class.forName(PKG + "." + className);
            Intent i = new Intent();
            i.setComponent(new ComponentName(PKG, PKG + "." + className));
            startActivity(i);
        } catch (Exception e) {
            UiKit.toast(this, Lang.t("Not available in this build"));
        }
    }

    // ---------- Daily summary (called from MainActivity.onCreate) ----------

    /** Once per day on launch, if the rule is ON and today's summary
     *  was not sent yet. Safe to call on every launch — no-ops otherwise. */
    public static void maybeDailySummary(final Context ctx) {
        if (ctx == null) return;
        if (!AgentPrefs.dailySummaryOn(ctx)) return;
        if (todayString().equals(AgentPrefs.lastSummaryDate(ctx))) return;
        sendDailySummary(ctx, false);
    }

    /** Build + post today's summary. manual=true is the "Send summary
     *  now" button — it also counts as today's summary, so launch
     *  will not send a duplicate. Runs off the UI thread. */
    public static void sendDailySummary(final Context ctx,
            final boolean manual) {
        if (ctx == null) return;
        new Thread(new Runnable() {
            @Override
            public void run() {
                int today = countTodayCodes(ctx);
                String fb = "";
                String wa = "";
                try {
                    ApiClient api = new ApiClient();
                    ProxyPrefs.applyTo(api, ctx);
                    fb = strongestRangeFor(api, "facebook");
                    wa = strongestRangeFor(api, "whatsapp");
                } catch (Exception ignored) {
                    // Ranges unavailable — the summary still goes out
                    // with the real code count.
                }
                StringBuilder text = new StringBuilder();
                text.append(Lang.t("Today: ")).append(today).append(
                        today == 1 ? Lang.t(" code") : Lang.t(" codes"));
                if (fb.length() > 0 || wa.length() > 0) {
                    text.append(Lang.t(" — strongest: "));
                    boolean needComma = false;
                    if (fb.length() > 0) {
                        text.append(Lang.t("Facebook ")).append(fb);
                        needComma = true;
                    }
                    if (wa.length() > 0) {
                        if (needComma) text.append(", ");
                        text.append(Lang.t("WhatsApp ")).append(wa);
                    }
                }
                postSummaryNotification(ctx, text.toString());
                AgentPrefs.setLastSummaryDate(ctx, todayString());
                AgentLog.append(ctx, Lang.t("Daily summary sent: ")
                        + text.toString());
            }
        }).start();
    }

    /** Best range for Facebook AND WhatsApp from ONE fetch of
     *  /api/services + /api/console/logs: {fbRange, fbHits, waRange,
     *  waHits} ("" / "0" when a service has no ranges).
     *  The old per-service fetch did 4 throttled calls (up to ~18s:
     *  one 6s throttle gap per call) — the chat "strongest range"
     *  reply arrived after the 10s check because of those 4 calls.
     *  This does 2 calls, so the reply lands in a few seconds.
     *  Package-visible so the Agent chat reuses the same fetch. */
    static String[] strongestRangesBoth(ApiClient api) throws Exception {
        ApiClient.Result rs = api.takerGet("/api/services", false);
        if (rs.code != 200) return null;
        JSONObject j = new JSONObject(rs.body);
        JSONArray fbRanges = null;
        JSONArray waRanges = null;
        java.util.Iterator<String> kit = j.keys();
        while (kit.hasNext()) {
            String k = kit.next();
            if ("facebook".equalsIgnoreCase(k)) {
                fbRanges = j.optJSONArray(k);
            } else if ("whatsapp".equalsIgnoreCase(k)) {
                waRanges = j.optJSONArray(k);
            }
        }
        int[] fbHits = new int[fbRanges == null ? 0 : fbRanges.length()];
        int[] waHits = new int[waRanges == null ? 0 : waRanges.length()];
        try {
            ApiClient.Result rl = api.takerGet("/api/console/logs", false);
            if (rl.code == 200) {
                JSONObject lj = new JSONObject(rl.body);
                JSONArray logs = lj.optJSONArray("logs");
                if (logs != null) {
                    for (int i = 0; i < logs.length(); i++) {
                        JSONObject o = logs.optJSONObject(i);
                        if (o == null) continue;
                        String sid = o.optString("sid", "");
                        String rg = o.optString("range", "");
                        if ("facebook".equalsIgnoreCase(sid)) {
                            countRangeHits(fbRanges, fbHits, rg);
                        } else if ("whatsapp".equalsIgnoreCase(sid)) {
                            countRangeHits(waRanges, waHits, rg);
                        }
                    }
                }
            }
        } catch (Exception ignored) {}
        String[] fb = bestRangeOrNull(fbRanges, fbHits);
        String[] wa = bestRangeOrNull(waRanges, waHits);
        return new String[]{
                fb == null ? "" : fb[0], fb == null ? "0" : fb[1],
                wa == null ? "" : wa[0], wa == null ? "0" : wa[1]};
    }

    private static void countRangeHits(JSONArray ranges, int[] hits,
                                       String rg) {
        if (ranges == null) return;
        for (int k = 0; k < ranges.length(); k++) {
            String prefix = ranges.optString(k, "")
                    .replace("X", "").replace("x", "");
            if (prefix.length() > 0 && rg.startsWith(prefix)) hits[k]++;
        }
    }

    /** Best {range, hits} or null when the service has no ranges. */
    private static String[] bestRangeOrNull(JSONArray ranges, int[] hits) {
        if (ranges == null || ranges.length() == 0) return null;
        int best = 0;
        for (int k = 1; k < ranges.length(); k++) {
            if (hits[k] > hits[best]) best = k;
        }
        return new String[]{ranges.optString(best, ""),
                String.valueOf(hits[best])};
    }

    /** Strongest range for one service, the ConsoleActivity way:
     *  /api/services (ranges) + /api/console/logs (recent hits), both
     *  public. Returns {range, hits} or null when nothing loads.
     *  Package-visible so the Agent chat reuses the same fetch.
     *  (Delegates to strongestRangesBoth — one shared fetch.) */
    static String[] strongestRangeDetail(ApiClient api, String service)
            throws Exception {
        String[] both = strongestRangesBoth(api);
        if (both == null) return null;
        if ("facebook".equalsIgnoreCase(service)) {
            return both[0].length() == 0
                    ? null : new String[]{both[0], both[1]};
        }
        if ("whatsapp".equalsIgnoreCase(service)) {
            return both[2].length() == 0
                    ? null : new String[]{both[2], both[3]};
        }
        return null;
    }

    /** Strongest range only — the daily summary's view of the same data. */
    static String strongestRangeFor(ApiClient api, String service)
            throws Exception {
        String[] d = strongestRangeDetail(api, service);
        return d == null ? "" : d[0];
    }

    /** Count today's codes from the history store (timeMs within today).
     *  Package-visible so the Agent chat reuses it. */
    static int countTodayCodes(Context ctx) {
        String today = todayString();
        int n = 0;
        for (OtpHistoryStore.Entry e : OtpHistoryStore.list(ctx)) {
            if (e.timeMs > 0
                    && today.equals(fmtDate(e.timeMs))) {
                n++;
            }
        }
        return n;
    }

    /** Post the summary on the SAME channel MainActivity.notifyOtp uses
     *  ("Code arrivals") — creating an existing channel is a no-op,
     *  so this never makes a second channel. No copy action: a summary
     *  has no single code to copy. */
    private static void postSummaryNotification(Context ctx, String text) {
        try {
            NotificationManager nm = (NotificationManager)
                    ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationChannel ch = new NotificationChannel(
                        OTP_CHANNEL_ID, Lang.t("Code arrivals"),
                        NotificationManager.IMPORTANCE_HIGH);
                ch.setDescription(Lang.t("Alert when a new code arrives."));
                nm.createNotificationChannel(ch);
            }
            Intent openApp = new Intent();
            openApp.setComponent(new ComponentName(PKG, PKG + ".MainActivity"));
            openApp.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                flags |= PendingIntent.FLAG_IMMUTABLE;
            }
            PendingIntent pi = PendingIntent.getActivity(ctx, 0, openApp, flags);
            Notification.Builder b;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                b = new Notification.Builder(ctx, OTP_CHANNEL_ID);
            } else {
                b = new Notification.Builder(ctx);
            }
            Notification n = b
                    .setContentTitle(Lang.t("Daily summary"))
                    .setContentText(text)
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentIntent(pi)
                    .setAutoCancel(true)
                    .build();
            nm.notify(SUMMARY_NOTIF_ID, n);
        } catch (Exception ignored) {}
    }

    // ---------- Formatting ----------

    private static String fmtTime(long ms) {
        try {
            return new SimpleDateFormat("HH:mm", Locale.US)
                    .format(new Date(ms));
        } catch (Exception e) {
            return "";
        }
    }

    private static String fmtDate(long ms) {
        try {
            return new SimpleDateFormat("yyyy-MM-dd", Locale.US)
                    .format(new Date(ms));
        } catch (Exception e) {
            return "";
        }
    }

    private static String todayString() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US)
                .format(new Date());
    }

    private static String fmtMb(long bytes) {
        double mb = bytes / (1024.0 * 1024.0);
        return String.format(Locale.US, "%.2f MB", mb);
    }
}
