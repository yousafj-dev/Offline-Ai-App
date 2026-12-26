package com.developerteam.offlineai;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {
    // Qwen2.5-0.5B-Instruct GGUF Q4_K_M, Apache 2.0, 491,400,032 bytes (verified 26 Dec 2026)
    static final String MODEL_URL = "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/9217f5db79a29953eb74d5343926648285ec7e67/qwen2.5-0.5b-instruct-q4_k_m.gguf";
    static final String MODEL_NAME = "qwen2.5-0.5b-instruct-q4_k_m.gguf";
    static final long MODEL_SIZE = 491400032L;
    // SHA-256 from Hugging Face LFS metadata, verified 26 Dec 2026. Model file is only
    // loaded if its hash matches exactly — protects against a changed/corrupt download.
    static final String MODEL_SHA256 = "74a4da8c9fdbcd15bd1f6d01d621410d31c6fc00986f5eb687824e7b93d7a9db";

    LlamaBridge bridge = new LlamaBridge();
    boolean modelLoaded = false;
    List<String[]> history = new ArrayList<>(); // [role, text]
    LinearLayout chatBox;
    ScrollView scroll;
    EditText input;
    TextView status;
    Button sendBtn;

    File modelFile() { return new File(getFilesDir(), MODEL_NAME); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#0B0F1A"));
        root.setPadding(28, 36, 28, 28);

        TextView title = tv("Offline AI", 26, "#FFFFFF", true);
        root.addView(title);
        status = tv("100% offline • No account • No ads", 13, "#8FE3C0", false);
        root.addView(status);
        root.addView(tv("AI jawab galat bhi ho sakta hai. Ahem maloomat khud check karein. "
            + "Har jawab ke neeche Report ka option hai.", 12, "#9AA7C2", false));

        LinearLayout btns = new LinearLayout(this);
        Button modelBtn = btn("Model Store");
        modelBtn.setOnClickListener(v -> showModelStore());
        Button privacyBtn = btn("Privacy");
        privacyBtn.setOnClickListener(v -> showPrivacy());
        btns.addView(modelBtn); btns.addView(privacyBtn);
        root.addView(btns);

        scroll = new ScrollView(this);
        chatBox = new LinearLayout(this);
        chatBox.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(chatBox);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout row = new LinearLayout(this);
        input = new EditText(this);
        input.setHint("Sawal likhein…");
        input.setTextColor(Color.WHITE);
        input.setHintTextColor(Color.GRAY);
        row.addView(input, new LinearLayout.LayoutParams(0, -2, 1));
        sendBtn = btn("Send");
        sendBtn.setOnClickListener(v -> send());
        row.addView(sendBtn);
        root.addView(row);
        setContentView(root);

        if (modelFile().exists() && modelFile().length() == MODEL_SIZE) loadModel();
        else addMsg("ai", "Pehle Model Store se Lite model download karein (491 MB, Wi-Fi behtar hai). "
            + "Us ke baad chat baghair internet chalegi.");
    }

    TextView tv(String s, int sp, String color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(sp); t.setTextColor(Color.parseColor(color));
        if (bold) t.setTypeface(null, android.graphics.Typeface.BOLD);
        t.setPadding(0, 6, 0, 6);
        return t;
    }
    Button btn(String s) { Button b = new Button(this); b.setText(s); return b; }

    TextView addMsg(String role, String text) {
        boolean me = role.equals("user");
        TextView t = tv((me ? "Aap: " : "AI: ") + text, 16, me ? "#BFD4FF" : "#FFFFFF", false);
        t.setGravity(me ? Gravity.END : Gravity.START);
        chatBox.addView(t);
        if (!me) addReportButton(text);
        scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
        return t;
    }

    void addReportButton(String aiText) {
        Button rep = btn("⚑ Report this response");
        rep.setTextSize(11);
        rep.setOnClickListener(v -> report(aiText));
        chatBox.addView(rep);
        scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
    }

    void report(String aiText) {
        String[] reasons = {"Offensive / harmful", "Wrong information", "Unsafe advice", "Other"};
        new AlertDialog.Builder(this).setTitle("Report AI response")
            .setItems(reasons, (d, w) -> {
                try (FileWriter fw = new FileWriter(new File(getFilesDir(), "reports.txt"), true)) {
                    fw.write(System.currentTimeMillis() + " | " + reasons[w] + " | " + aiText + "\n");
                } catch (Exception ignored) {}
                Toast.makeText(this, "Report save ho gayi. Shukriya.", Toast.LENGTH_LONG).show();
            }).show();
    }

    void showPrivacy() {
        new AlertDialog.Builder(this).setTitle("Privacy Policy")
            .setMessage("Offline AI koi data collect nahi karti. Chat, reports aur model sirf aap ke phone par rehte hain. "
                + "Internet sirf ek dafa model file download karne ke liye istemal hota hai (Hugging Face se). "
                + "Koi account, ads, analytics ya tracking nahi hai. App delete karne se saara data delete ho jata hai.\n\n"
                + "Developer: Developer Team (Shahzada Yousaf)")
            .setPositiveButton("OK", null).show();
    }

    void showModelStore() {
        boolean have = modelFile().exists() && modelFile().length() == MODEL_SIZE;
        new AlertDialog.Builder(this).setTitle("Model Store")
            .setMessage("Lite Model — Qwen2.5 0.5B (Q4)\nSize: 491 MB • RAM: 4 GB phone ke liye best fit\n"
                + "License: Apache 2.0\n" + (have ? "Status: Download ho chuka hai ✓" : "Status: Download nahi hua"))
            .setPositiveButton(have ? "Load model" : "Download (491 MB)", (d, w) -> {
                if (have) loadModel(); else downloadModel();
            })
            .setNegativeButton("Band karein", null).show();
    }

    void downloadModel() {
        status.setText("Model download ho raha hai…");
        new Thread(() -> {
            File part = new File(getFilesDir(), MODEL_NAME + ".part");
            String lastError = "";
            for (int attempt = 1; attempt <= 20; attempt++) {
                try {
                    long done = part.exists() ? part.length() : 0;
                    if (done == MODEL_SIZE) break;
                    HttpURLConnection c = (HttpURLConnection) new URL(MODEL_URL).openConnection();
                    c.setConnectTimeout(30000);
                    c.setReadTimeout(60000);
                    c.setRequestProperty("User-Agent", "OfflineAI/1.0 Android");
                    if (done > 0) c.setRequestProperty("Range", "bytes=" + done + "-");
                    c.connect();
                    int code = c.getResponseCode();
                    boolean resume = code == 206;
                    if (code != 200 && code != 206) throw new java.io.IOException("Server jawab: " + code);
                    if (!resume) done = 0;
                    try (InputStream in = c.getInputStream();
                         FileOutputStream out = new FileOutputStream(part, resume)) {
                        byte[] buf = new byte[65536]; int n;
                        while ((n = in.read(buf)) > 0) {
                            out.write(buf, 0, n); done += n;
                            long pct = done * 100 / MODEL_SIZE;
                            runOnUiThread(() -> status.setText("Download: " + pct + "%"));
                        }
                    }
                    if (part.length() == MODEL_SIZE) break;
                    lastError = "connection ruk gaya";
                } catch (Exception e) {
                    lastError = String.valueOf(e.getMessage());
                }
                final int a = attempt;
                runOnUiThread(() -> status.setText("Net ruka, dobara try " + a + "/20 — download wahi se aage barhega…"));
                try { Thread.sleep(3000); } catch (InterruptedException ignored) {}
            }
            if (part.length() == MODEL_SIZE && sha256Matches(part) && part.renameTo(modelFile())) {
                runOnUiThread(this::loadModel);
            } else {
                final String err = lastError;
                if (part.length() == MODEL_SIZE) part.delete(); // hash mismatch: never keep/load it
                runOnUiThread(() -> status.setText("Download check fail (" + err + ") — Model Store se dobara try karein."));
            }
        }).start();
    }

    boolean sha256Matches(File f) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            try (InputStream in = new FileInputStream(f)) {
                byte[] buf = new byte[65536]; int n;
                while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            }
            StringBuilder hex = new StringBuilder();
            for (byte b : md.digest()) hex.append(String.format("%02x", b));
            return MODEL_SHA256.equals(hex.toString());
        } catch (Exception e) { return false; }
    }

    void loadModel() {
        status.setText("Model load ho raha hai…");
        new Thread(() -> {
            boolean ok = sha256Matches(modelFile()) && bridge.nativeLoad(modelFile().getAbsolutePath(), bestThreads());
            modelLoaded = ok;
            runOnUiThread(() -> {
                status.setText(ok ? "Model ready hai — ab offline chat karein ✓" : "Model load nahi hua");
                if (ok) addMsg("ai", "Assalam o Alaikum! Main offline AI hoon. Sawal poochein.");
            });
        }).start();
    }

    // Count the phone's fast (big) cores; generation is memory-bound, so cap at 6.
    int bestThreads() {
        int cores = Runtime.getRuntime().availableProcessors();
        try {
            long maxFreq = 0; long[] freqs = new long[cores];
            for (int i = 0; i < cores; i++) {
                try (BufferedReader r = new BufferedReader(new FileReader(
                        "/sys/devices/system/cpu/cpu" + i + "/cpufreq/cpuinfo_max_freq"))) {
                    freqs[i] = Long.parseLong(r.readLine().trim());
                    if (freqs[i] > maxFreq) maxFreq = freqs[i];
                }
            }
            int big = 0;
            for (long f : freqs) if (f >= maxFreq * 0.8) big++;
            if (big >= 2) return Math.min(big, 6);
        } catch (Exception ignored) {}
        return Math.max(2, Math.min(cores, 4));
    }

    void send() {
        String q = input.getText().toString().trim();
        if (q.isEmpty()) return;
        if (!modelLoaded) { Toast.makeText(this, "Pehle model download/load karein", Toast.LENGTH_LONG).show(); return; }
        input.setText("");
        addMsg("user", q);
        history.add(new String[]{"user", q});
        while (history.size() > 6) history.remove(0); // short memory = faster prompt, fits 1024 ctx
        sendBtn.setEnabled(false);
        status.setText("AI likh raha hai…");
        TextView aiView = tv("AI: ", 16, "#FFFFFF", false);
        chatBox.addView(aiView);
        scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
        StringBuilder streamed = new StringBuilder();
        new Thread(() -> {
            StringBuilder p = new StringBuilder();
            p.append("<|im_start|>system\nYou are helpful. Reply in the user's language.<|im_end|>\n");
            for (String[] h : history)
                p.append("<|im_start|>").append(h[0]).append("\n").append(h[1]).append("<|im_end|>\n");
            p.append("<|im_start|>assistant\n");
            String ans = bridge.nativeGenerate(p.toString(), 256, piece -> {
                synchronized (streamed) { streamed.append(piece); }
                runOnUiThread(() -> {
                    synchronized (streamed) { aiView.setText("AI: " + streamed); }
                    scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
                });
            });
            if (ans == null || ans.trim().isEmpty()) ans = "(Jawab nahi ban saka, dobara try karein)";
            history.add(new String[]{"assistant", ans.trim()});
            String fin = ans.trim();
            runOnUiThread(() -> {
                aiView.setText("AI: " + fin);
                addReportButton(fin);
                sendBtn.setEnabled(true);
                status.setText("Model ready hai ✓");
            });
        }).start();
    }
}
