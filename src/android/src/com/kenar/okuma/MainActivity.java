package com.kenar.okuma;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.BroadcastReceiver;
import android.content.ContentValues;
import android.content.Context;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.speech.tts.Voice;
import java.util.Set;
import android.content.Intent;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.util.Base64;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.BufferedInputStream;
import java.io.FileInputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.concurrent.atomic.AtomicBoolean;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class MainActivity extends Activity {
    static final String HOST = "appassets.androidplatform.net";
    static final String BASE = "https://" + HOST + "/";
    static final int PICK = 7;

    WebView web;
    ValueCallback<Uri[]> fileCb;
    TextToSpeech tts;
    volatile String ttsState = "init";
    final List<Uri> incoming = new ArrayList<Uri>();
    final Map<String, Uri> served = new HashMap<String, Uri>();
    int inSeq = 0;
    final Handler ui = new Handler(Looper.getMainLooper());

    SharedPreferences prefs;
    String enginePkg = "";

    /* ---------- updates ---------- */
    static final String FEED = "https://raw.githubusercontent.com/blackwolf0133/kenar/main/update/latest.json";
    final AtomicBoolean busy = new AtomicBoolean(false);
    JSONObject lastFeed = null;
    File pendingApk = null;
    boolean waitingPermission = false;

    int myCode() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionCode; } catch (Exception e) { return 0; }
    }

    String myName() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { return "?"; }
    }

    long bundledBuild() {
        try {
            InputStream in = getAssets().open("www/build.txt");
            byte[] b = new byte[64];
            int n = in.read(b);
            in.close();
            return Long.parseLong(new String(b, 0, Math.max(0, n), "UTF-8").trim());
        } catch (Exception e) { return 0; }
    }

    File webRoot() { return new File(getFilesDir(), "web"); }

    File activeWeb() {
        String v = prefs.getString("web_ver", "");
        if (v.length() == 0) return null;
        File d = new File(webRoot(), v);
        return d.isDirectory() ? d : null;
    }

    long activeBuild() {
        long b = bundledBuild();
        File d = activeWeb();
        if (d != null) { try { b = Math.max(b, Long.parseLong(d.getName())); } catch (Exception e) { /* ignore */ } }
        return b;
    }

    static void rmrf(File f) {
        if (f == null || !f.exists()) return;
        File[] k = f.listFiles();
        if (k != null) for (File c : k) rmrf(c);
        f.delete();
    }

    /** Drop an over-the-air web bundle that is older than the one inside the APK, or one that failed to start twice. */
    void webStartupGuard() {
        String v = prefs.getString("web_ver", "");
        if (v.length() == 0) return;
        long ota = 0;
        try { ota = Long.parseLong(v); } catch (Exception e) { /* ignore */ }
        boolean trial = prefs.getBoolean("web_trial", false);
        int boots = prefs.getInt("web_boots", 0);
        if (ota <= bundledBuild() || activeWeb() == null || (trial && boots >= 1)) {
            prefs.edit().putString("web_ver", "").putBoolean("web_trial", false).putInt("web_boots", 0)
                .putBoolean("web_rolled_back", trial && boots >= 1).apply();
            rmrf(webRoot());
        } else if (trial) {
            prefs.edit().putInt("web_boots", boots + 1).apply();
        }
    }

    byte[] httpGet(String u, String progressTag) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setUseCaches(false);
        c.setRequestProperty("User-Agent", "KenarApp/" + myName());
        c.setRequestProperty("Cache-Control", "no-cache");
        if (c.getResponseCode() != 200) throw new Exception("HTTP " + c.getResponseCode());
        int len = c.getContentLength();
        InputStream in = new BufferedInputStream(c.getInputStream());
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream(len > 0 ? len : 65536);
        byte[] buf = new byte[32768];
        int n, got = 0, lastPct = -1;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
            got += n;
            if (progressTag != null && len > 0) {
                int pct = (int) (got * 100L / len);
                if (pct != lastPct && pct % 4 == 0) { lastPct = pct; js("window.kenarUpdate&&kenarUpdate({type:'progress',p:" + pct + "})"); }
            }
        }
        in.close();
        c.disconnect();
        return out.toByteArray();
    }

    static String sha256(byte[] b) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] d = md.digest(b);
        StringBuilder sb = new StringBuilder();
        for (byte x : d) sb.append(String.format("%02x", x));
        return sb.toString();
    }

    void emit(JSONObject o) { js("window.kenarUpdate&&kenarUpdate(" + o.toString() + ")"); }

    void emit(String type) {
        try { JSONObject o = new JSONObject(); o.put("type", type); emit(o); } catch (Exception e) { /* ignore */ }
    }

    void checkUpdatesNow(final boolean manual) {
        if (!manual) {
            if (!prefs.getBoolean("auto_update", true)) return;
            long last = prefs.getLong("last_check", 0);
            if (System.currentTimeMillis() - last < 4L * 3600 * 1000) return;
        }
        if (!busy.compareAndSet(false, true)) return;
        new Thread(new Runnable() {
            public void run() {
                try {
                    JSONObject f = new JSONObject(new String(httpGet(FEED + "?t=" + System.currentTimeMillis(), null), "UTF-8"));
                    lastFeed = f;
                    prefs.edit().putLong("last_check", System.currentTimeMillis()).apply();
                    JSONObject apk = f.optJSONObject("apk");
                    JSONObject web = f.optJSONObject("web");
                    int code = myCode();
                    boolean apkNew = apk != null && apk.optInt("versionCode", 0) > code;
                    boolean webNew = web != null && web.optLong("build", 0) > activeBuild() && web.optInt("minNative", 9999) <= code;
                    if (webNew) {
                        applyWeb(web);
                        JSONObject o = new JSONObject();
                        o.put("type", "web-ready");
                        o.put("notes", web.optJSONArray("notes"));
                        o.put("build", web.optLong("build"));
                        emit(o);
                    }
                    if (apkNew) {
                        JSONObject o = new JSONObject();
                        o.put("type", "apk");
                        o.put("versionName", apk.optString("versionName"));
                        o.put("notes", apk.optJSONArray("notes"));
                        o.put("size", apk.optLong("size"));
                        emit(o);
                    } else if (!webNew && manual) emit("none");
                } catch (Exception e) {
                    if (manual) emit("error");
                } finally {
                    busy.set(false);
                }
            }
        }).start();
    }

    void applyWeb(JSONObject web) throws Exception {
        byte[] zip = httpGet(web.getString("url"), null);
        if (!sha256(zip).equalsIgnoreCase(web.optString("sha256"))) throw new Exception("checksum");
        String ver = String.valueOf(web.getLong("build"));
        File tmp = new File(webRoot(), ver + ".tmp");
        rmrf(tmp);
        tmp.mkdirs();
        String canon = tmp.getCanonicalPath() + File.separator;
        ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(zip));
        ZipEntry e;
        byte[] buf = new byte[16384];
        int files = 0;
        while ((e = z.getNextEntry()) != null) {
            File out = new File(tmp, e.getName());
            if (!out.getCanonicalPath().startsWith(canon)) throw new Exception("zip path");
            if (e.isDirectory()) { out.mkdirs(); continue; }
            out.getParentFile().mkdirs();
            FileOutputStream o = new FileOutputStream(out);
            int n;
            while ((n = z.read(buf)) > 0) o.write(buf, 0, n);
            o.close();
            files++;
        }
        z.close();
        if (files == 0 || !new File(tmp, "index.html").exists()) { rmrf(tmp); throw new Exception("empty bundle"); }
        File dest = new File(webRoot(), ver);
        rmrf(dest);
        if (!tmp.renameTo(dest)) throw new Exception("rename");
        String old = prefs.getString("web_ver", "");
        prefs.edit().putString("web_ver", ver).putBoolean("web_trial", true).putInt("web_boots", 0).apply();
        if (old.length() > 0 && !old.equals(ver)) rmrf(new File(webRoot(), old));
    }

    File updatesDir() { File d = new File(getCacheDir(), "updates"); d.mkdirs(); return d; }

    void downloadApkNow() {
        if (!busy.compareAndSet(false, true)) return;
        new Thread(new Runnable() {
            public void run() {
                try {
                    JSONObject f = lastFeed;
                    if (f == null) f = new JSONObject(new String(httpGet(FEED + "?t=" + System.currentTimeMillis(), null), "UTF-8"));
                    JSONObject apk = f.getJSONObject("apk");
                    if (apk.optInt("versionCode", 0) <= myCode()) { emit("none"); return; }
                    byte[] b = httpGet(apk.getString("url"), "apk");
                    if (!sha256(b).equalsIgnoreCase(apk.optString("sha256"))) { emit("bad-file"); return; }
                    for (File old : updatesDir().listFiles()) old.delete();
                    File out = new File(updatesDir(), "Kenar-" + apk.optString("versionName", "yeni") + ".apk");
                    FileOutputStream o = new FileOutputStream(out);
                    o.write(b);
                    o.close();
                    pendingApk = out;
                    emit("apk-ready");
                    ui.post(new Runnable() { public void run() { installPending(); } });
                } catch (Exception e) {
                    emit("error");
                } finally {
                    busy.set(false);
                }
            }
        }).start();
    }

    boolean canInstall() {
        if (Build.VERSION.SDK_INT < 26) return true;
        try { return (Boolean) getPackageManager().getClass().getMethod("canRequestPackageInstalls").invoke(getPackageManager()); }
        catch (Exception e) { return true; }
    }

    void installPending() {
        if (pendingApk == null || !pendingApk.exists()) return;
        if (!canInstall()) {
            waitingPermission = true;
            emit("need-permission");
            try {
                Intent i = new Intent("android.settings.MANAGE_UNKNOWN_APP_SOURCES", Uri.parse("package:" + getPackageName()));
                startActivity(i);
            } catch (Exception e) { /* user opens it manually */ }
            return;
        }
        waitingPermission = false;
        try {
            Uri u = Uri.parse("content://com.kenar.okuma.files/u/" + Uri.encode(pendingApk.getName()));
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(u, "application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            emit("error");
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (waitingPermission && pendingApk != null) {
            if (canInstall()) installPending();
        }
    }
    int ttsGen = 0;
    boolean focusHeld = false, noisyReg = false;

    void initTts(String pkg) {
        final int g = ++ttsGen;
        if (tts != null) { try { tts.stop(); tts.shutdown(); } catch (Exception e) { /* ignore */ } }
        ttsState = "init";
        enginePkg = pkg == null ? "" : pkg;
        TextToSpeech.OnInitListener l = new TextToSpeech.OnInitListener() {
            public void onInit(int st) {
                if (g != ttsGen) return;
                TextToSpeech t = tts;
                if (st != TextToSpeech.SUCCESS || t == null) { ttsState = "none"; js("window.kenarTtsReady&&kenarTtsReady()"); return; }
                try {
                    t.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
                } catch (Exception e) { /* ignore */ }
                int r = t.setLanguage(new Locale("tr", "TR"));
                boolean any = trVoices().size() > 0;
                ttsState = ((r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) && !any) ? "nolang" : "ok";
                js("window.kenarTtsReady&&kenarTtsReady()");
            }
        };
        tts = enginePkg.length() > 0 ? new TextToSpeech(this, l, enginePkg) : new TextToSpeech(this, l);
        tts.setOnUtteranceProgressListener(new Prog());
    }

    boolean online() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkInfo ni = cm == null ? null : cm.getActiveNetworkInfo();
            return ni != null && ni.isConnected();
        } catch (Exception e) { return true; }
    }

    List<Voice> trVoices() {
        List<Voice> out = new ArrayList<Voice>();
        try {
            Set<Voice> vs = tts == null ? null : tts.getVoices();
            if (vs != null) for (Voice v : vs) {
                if (v == null || v.getLocale() == null) continue;
                String lang = v.getLocale().getLanguage();
                if ("tr".equalsIgnoreCase(lang) || "tur".equalsIgnoreCase(lang)) out.add(v);
            }
        } catch (Exception e) { /* engine without voice API */ }
        return out;
    }

    static boolean installed(Voice v) {
        Set<String> f = v.getFeatures();
        return f == null || !f.contains("notInstalled");
    }

    Voice findVoice(String name) {
        if (name == null || name.length() == 0) return null;
        for (Voice v : trVoices()) if (v.getName().equals(name)) return v;
        return null;
    }

    Voice bestVoice(boolean allowNet) {
        Voice b = null;
        int bs = Integer.MIN_VALUE;
        for (Voice v : trVoices()) {
            boolean net = v.isNetworkConnectionRequired();
            if (net && !allowNet) continue;
            if (!net && !installed(v)) continue;
            int sc = v.getQuality() + (net ? 40 : 0) - (v.getName().toLowerCase(Locale.ROOT).contains("language") ? 5 : 0);
            if (sc > bs) { bs = sc; b = v; }
        }
        return b;
    }

    String applyVoice(String name, float rate, float pitch) {
        TextToSpeech t = tts;
        boolean on = online();
        boolean forceLocal = "@local".equals(name);
        Voice v = forceLocal ? null : findVoice(name);
        if (v != null && v.isNetworkConnectionRequired() && !on) {
            Voice twin = findVoice(v.getName().replace("-network", "-local"));
            v = (twin != null && installed(twin)) ? twin : bestVoice(false);
        }
        if (v == null) v = bestVoice(on && !forceLocal);
        if (v == null) v = bestVoice(false);
        if (v != null) { try { t.setVoice(v); } catch (Exception e) { v = null; } }
        if (v == null) t.setLanguage(new Locale("tr", "TR"));
        t.setSpeechRate(Math.max(0.3f, Math.min(3f, rate)));
        t.setPitch(Math.max(0.5f, Math.min(2f, pitch)));
        return v != null ? v.getName() : "default";
    }

    void enqueue(String json) throws Exception {
        TextToSpeech t = tts;
        JSONArray a = new JSONArray(json);
        for (int k = 0; k < a.length(); k++) {
            JSONObject o = a.getJSONObject(k);
            String id = o.optString("id"), text = o.optString("t");
            if (text.length() > 3900) text = text.substring(0, 3900);
            if (text.trim().length() > 0) t.speak(text, TextToSpeech.QUEUE_ADD, new Bundle(), id);
            int pause = o.optInt("pause", 0);
            if (pause > 0) t.playSilentUtterance(pause, TextToSpeech.QUEUE_ADD, "s" + id);
        }
    }

    final AudioManager.OnAudioFocusChangeListener focusL = new AudioManager.OnAudioFocusChangeListener() {
        public void onAudioFocusChange(int c) {
            if (c == AudioManager.AUDIOFOCUS_LOSS || c == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                focusHeld = false;
                js("window.kenarTtsInterrupt&&kenarTtsInterrupt()");
            }
        }
    };

    final BroadcastReceiver noisy = new BroadcastReceiver() {
        public void onReceive(Context c, Intent i) { js("window.kenarTtsInterrupt&&kenarTtsInterrupt()"); }
    };

    void holdAudio(final boolean on) {
        ui.post(new Runnable() {
            public void run() {
                AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
                try {
                    if (on && !focusHeld && am != null) {
                        focusHeld = am.requestAudioFocus(focusL, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
                    } else if (!on && focusHeld && am != null) {
                        am.abandonAudioFocus(focusL);
                        focusHeld = false;
                    }
                    if (on && !noisyReg) { registerReceiver(noisy, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)); noisyReg = true; }
                    else if (!on && noisyReg) { unregisterReceiver(noisy); noisyReg = false; }
                } catch (Exception e) { /* ignore */ }
            }
        });
    }

    void startIntent(final Intent i, final Intent fallback) {
        ui.post(new Runnable() {
            public void run() {
                try { i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); startActivity(i); }
                catch (Exception e) {
                    try { if (fallback != null) { fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); startActivity(fallback); } }
                    catch (Exception e2) { Toast.makeText(MainActivity.this, "Açılamadı", Toast.LENGTH_SHORT).show(); }
                }
            }
        });
    }

    boolean isDark() {
        return (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        applyBars(isDark() ? "#0a2b2e" : "#0d3b3f", false);
        web = new WebView(this);
        web.setBackgroundColor(Color.parseColor(isDark() ? "#111416" : "#f6f6f3"));
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setTextZoom(100);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);
        s.setSupportMultipleWindows(false);
        s.setUserAgentString(s.getUserAgentString() + " KenarApp/1.0");
        web.addJavascriptInterface(new Bridge(), "KenarAndroid");
        web.setWebViewClient(new Client());
        web.setWebChromeClient(new Chrome());
        setContentView(web);

        prefs = getSharedPreferences("kenar", MODE_PRIVATE);
        webStartupGuard();
        initTts(prefs.getString("engine", ""));

        handleIntent(getIntent());
        web.loadUrl(BASE + "index.html");
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        if (handleIntent(i)) js("window.kenarCheckIncoming&&kenarCheckIncoming()");
    }

    boolean handleIntent(Intent i) {
        if (i == null) return false;
        Uri u = null;
        String a = i.getAction();
        try {
            if (Intent.ACTION_VIEW.equals(a)) u = i.getData();
            else if (Intent.ACTION_SEND.equals(a)) u = (Uri) i.getParcelableExtra(Intent.EXTRA_STREAM);
        } catch (Exception e) { u = null; }
        if (u == null) return false;
        synchronized (incoming) { incoming.add(u); }
        return true;
    }

    void js(final String code) {
        ui.post(new Runnable() {
            public void run() { if (web != null) web.evaluateJavascript(code, null); }
        });
    }

    void applyBars(String color, boolean light) {
        Window w = getWindow();
        w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        w.setStatusBarColor(Color.parseColor(color));
        boolean dark = isDark();
        w.setNavigationBarColor(Color.parseColor(dark ? "#111416" : "#f6f6f3"));
        View d = w.getDecorView();
        int f = d.getSystemUiVisibility();
        f = light ? (f | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR) : (f & ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        if (Build.VERSION.SDK_INT >= 26) f = dark ? (f & ~0x10) : (f | 0x10);
        d.setSystemUiVisibility(f);
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        if (web != null) web.setBackgroundColor(Color.parseColor(isDark() ? "#111416" : "#f6f6f3"));
        js("document.documentElement.dataset.theme='" + (isDark() ? "dark" : "light") + "';window.kenarBars&&kenarBars()");
    }

    @Override
    public void onBackPressed() {
        if (web == null) { super.onBackPressed(); return; }
        web.evaluateJavascript("(window.kenarBack&&kenarBack())?'1':'0'", new ValueCallback<String>() {
            public void onReceiveValue(String v) {
                if (v == null || !v.contains("1")) MainActivity.super.onBackPressed();
            }
        });
    }

    @Override
    protected void onPause() {
        js("window.kenarPause&&kenarPause()");
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        holdAudio(false);
        if (noisyReg) { try { unregisterReceiver(noisy); } catch (Exception e) { /* ignore */ } noisyReg = false; }
        if (tts != null) { tts.stop(); tts.shutdown(); tts = null; }
        if (web != null) { web.destroy(); web = null; }
        super.onDestroy();
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        if (req == PICK && fileCb != null) {
            Uri[] out = null;
            if (res == RESULT_OK && data != null) {
                ClipData cd = data.getClipData();
                if (cd != null && cd.getItemCount() > 0) {
                    out = new Uri[cd.getItemCount()];
                    for (int k = 0; k < cd.getItemCount(); k++) out[k] = cd.getItemAt(k).getUri();
                } else if (data.getData() != null) out = new Uri[]{data.getData()};
            }
            fileCb.onReceiveValue(out);
            fileCb = null;
            return;
        }
        super.onActivityResult(req, res, data);
    }

    String displayName(Uri u) {
        String n = null;
        try {
            Cursor c = getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null);
            if (c != null) { if (c.moveToFirst()) n = c.getString(0); c.close(); }
        } catch (Exception e) { n = null; }
        if (n == null) n = u.getLastPathSegment();
        if (n == null || n.length() == 0) n = "kitap.pdf";
        return n;
    }

    static String safe(String n) {
        n = n == null ? "kenar" : n.replaceAll("[\\\\/:*?\"<>|\\n\\r]", "_").trim();
        return n.length() == 0 ? "kenar" : n;
    }

    static String mime(String p) {
        String l = p.toLowerCase(Locale.ROOT);
        if (l.endsWith(".html")) return "text/html";
        if (l.endsWith(".mjs") || l.endsWith(".js")) return "text/javascript";
        if (l.endsWith(".css")) return "text/css";
        if (l.endsWith(".woff2")) return "font/woff2";
        if (l.endsWith(".woff")) return "font/woff";
        if (l.endsWith(".pdf")) return "application/pdf";
        if (l.endsWith(".png")) return "image/png";
        if (l.endsWith(".svg")) return "image/svg+xml";
        if (l.endsWith(".json")) return "application/json";
        return "application/octet-stream";
    }

    boolean saveTo(String name, String b64, String mime, boolean image) {
        try {
            byte[] data = Base64.decode(b64, Base64.DEFAULT);
            name = safe(name);
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues cv = new ContentValues();
                cv.put("_display_name", name);
                cv.put("mime_type", mime);
                cv.put("relative_path", image ? "Pictures/Kenar" : "Download/Kenar");
                cv.put("is_pending", 1);
                Uri coll = Uri.parse(image ? "content://media/external/images/media" : "content://media/external/downloads");
                Uri u = getContentResolver().insert(coll, cv);
                if (u == null) return false;
                OutputStream o = getContentResolver().openOutputStream(u);
                o.write(data);
                o.close();
                ContentValues done = new ContentValues();
                done.put("is_pending", 0);
                getContentResolver().update(u, done, null, null);
                return true;
            } else {
                File dir = getExternalFilesDir(image ? Environment.DIRECTORY_PICTURES : Environment.DIRECTORY_DOWNLOADS);
                if (dir == null) return false;
                dir.mkdirs();
                FileOutputStream o = new FileOutputStream(new File(dir, name));
                o.write(data);
                o.close();
                return true;
            }
        } catch (Exception e) {
            return false;
        }
    }

    void startChooser(final Intent i, final String title) {
        ui.post(new Runnable() {
            public void run() {
                try { startActivity(Intent.createChooser(i, title)); }
                catch (Exception e) { Toast.makeText(MainActivity.this, "Paylaşılamadı", Toast.LENGTH_SHORT).show(); }
            }
        });
    }

    class Bridge {
        @JavascriptInterface public boolean isDark() { return MainActivity.this.isDark(); }
        @JavascriptInterface public String platform() { return "android"; }
        @JavascriptInterface public String ttsStatus() { return ttsState; }

        @JavascriptInterface public String ttsInfo() {
            JSONObject o = new JSONObject();
            try {
                o.put("state", ttsState);
                o.put("online", online());
                TextToSpeech t = tts;
                String def = "";
                JSONArray eng = new JSONArray();
                boolean google = false;
                if (t != null) {
                    try { def = t.getDefaultEngine(); } catch (Exception e) { def = ""; }
                    for (TextToSpeech.EngineInfo e : t.getEngines()) {
                        JSONObject x = new JSONObject();
                        x.put("name", e.name);
                        x.put("label", e.label);
                        eng.put(x);
                        if ("com.google.android.tts".equals(e.name)) google = true;
                    }
                }
                o.put("engine", enginePkg.length() > 0 ? enginePkg : def);
                o.put("engines", eng);
                o.put("google", google);
                JSONArray vs = new JSONArray();
                if ("ok".equals(ttsState)) for (Voice v : trVoices()) {
                    JSONObject x = new JSONObject();
                    x.put("name", v.getName());
                    x.put("q", v.getQuality());
                    x.put("lat", v.getLatency());
                    x.put("net", v.isNetworkConnectionRequired());
                    x.put("inst", installed(v));
                    vs.put(x);
                }
                o.put("voices", vs);
            } catch (Exception e) { /* partial info */ }
            return o.toString();
        }

        @JavascriptInterface public String ttsPlay(String items, String voice, float rate, float pitch) {
            TextToSpeech t = tts;
            if (t == null || !"ok".equals(ttsState)) return "!" + ttsState;
            try {
                t.stop();
                String used = applyVoice(voice, rate, pitch);
                holdAudio(true);
                enqueue(items);
                return used;
            } catch (Exception e) { return "!none"; }
        }

        @JavascriptInterface public void ttsQueue(String items) {
            try { if (tts != null && "ok".equals(ttsState)) enqueue(items); } catch (Exception e) { /* ignore */ }
        }

        @JavascriptInterface public String ttsPreview(String voice, String text, float rate, float pitch) {
            TextToSpeech t = tts;
            if (t == null || !"ok".equals(ttsState)) return "!" + ttsState;
            String used = applyVoice(voice, rate, pitch);
            holdAudio(true);
            t.speak(text, TextToSpeech.QUEUE_FLUSH, new Bundle(), "pv");
            return used;
        }

        @JavascriptInterface public void ttsSetEngine(final String pkg) {
            prefs.edit().putString("engine", pkg == null ? "" : pkg).apply();
            ui.post(new Runnable() { public void run() { initTts(pkg); } });
        }

        @JavascriptInterface public void openTtsSettings() {
            startIntent(new Intent("com.android.settings.TTS_SETTINGS"), new Intent(android.provider.Settings.ACTION_SETTINGS));
        }

        @JavascriptInterface public void installVoice() {
            Intent i = new Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA);
            String e = enginePkg;
            if (e.length() == 0 && tts != null) { try { e = tts.getDefaultEngine(); } catch (Exception x) { e = ""; } }
            if (e != null && e.length() > 0) i.setPackage(e);
            startIntent(i, new Intent("com.android.settings.TTS_SETTINGS"));
        }

        @JavascriptInterface public void openGoogleTts() {
            startIntent(new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=com.google.android.tts")),
                new Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=com.google.android.tts")));
        }

        @JavascriptInterface public void ttsStop() { TextToSpeech t = tts; if (t != null) t.stop(); holdAudio(false); }

        @JavascriptInterface public String appInfo() {
            JSONObject o = new JSONObject();
            try {
                o.put("versionName", myName());
                o.put("versionCode", myCode());
                o.put("build", activeBuild());
                o.put("bundled", bundledBuild());
                o.put("auto", prefs.getBoolean("auto_update", true));
                o.put("lastCheck", prefs.getLong("last_check", 0));
                o.put("rolledBack", prefs.getBoolean("web_rolled_back", false));
                o.put("canInstall", canInstall());
            } catch (Exception e) { /* ignore */ }
            return o.toString();
        }

        @JavascriptInterface public void checkUpdates(boolean manual) { checkUpdatesNow(manual); }
        @JavascriptInterface public void downloadApk() { downloadApkNow(); }
        @JavascriptInterface public void installApk() { ui.post(new Runnable() { public void run() { installPending(); } }); }
        @JavascriptInterface public void setAutoUpdate(boolean on) { prefs.edit().putBoolean("auto_update", on).apply(); }

        @JavascriptInterface public void webBootOk() {
            if (prefs.getBoolean("web_trial", false)) prefs.edit().putBoolean("web_trial", false).putInt("web_boots", 0).apply();
            if (prefs.getBoolean("web_rolled_back", false)) prefs.edit().putBoolean("web_rolled_back", false).apply();
        }

        @JavascriptInterface public void reloadApp() {
            ui.post(new Runnable() { public void run() { if (web != null) { web.clearCache(false); web.loadUrl(BASE + "index.html"); } } });
        }

        @JavascriptInterface public void copyText(final String t) {
            ui.post(new Runnable() {
                public void run() {
                    ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Kenar", t));
                }
            });
        }

        @JavascriptInterface public boolean saveFile(String name, String b64, String mime) { return saveTo(name, b64, mime, false); }
        @JavascriptInterface public boolean saveImage(String name, String b64) { return saveTo(name, b64, "image/png", true); }

        @JavascriptInterface public void shareFile(String name, String b64, String mime, String text) {
            try {
                File dir = new File(getCacheDir(), "share");
                dir.mkdirs();
                String n = safe(name);
                FileOutputStream o = new FileOutputStream(new File(dir, n));
                o.write(Base64.decode(b64, Base64.DEFAULT));
                o.close();
                Uri u = Uri.parse("content://com.kenar.okuma.files/" + Uri.encode(n));
                Intent i = new Intent(Intent.ACTION_SEND);
                i.setType(mime);
                i.putExtra(Intent.EXTRA_STREAM, u);
                if (text != null && text.length() > 0) i.putExtra(Intent.EXTRA_TEXT, text);
                i.setClipData(ClipData.newRawUri("", u));
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startChooser(i, "Kartı paylaş");
            } catch (Exception e) {
                ui.post(new Runnable() {
                    public void run() { Toast.makeText(MainActivity.this, "Paylaşılamadı", Toast.LENGTH_SHORT).show(); }
                });
            }
        }

        @JavascriptInterface public void shareText(String text) {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("text/plain");
            i.putExtra(Intent.EXTRA_TEXT, text);
            startChooser(i, "Paylaş");
        }

        @JavascriptInterface public String takeIncoming() {
            JSONArray arr = new JSONArray();
            synchronized (incoming) {
                for (Uri u : incoming) {
                    String id = String.valueOf(++inSeq);
                    served.put(id, u);
                    try {
                        JSONObject o = new JSONObject();
                        o.put("url", BASE + "__in/" + id);
                        o.put("name", displayName(u));
                        arr.put(o);
                    } catch (Exception e) { /* skip */ }
                }
                incoming.clear();
            }
            return arr.toString();
        }

        @JavascriptInterface public void keepScreenOn(final boolean on) {
            ui.post(new Runnable() {
                public void run() {
                    if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                }
            });
        }

        @JavascriptInterface public void setBars(final String color, final boolean light) {
            ui.post(new Runnable() {
                public void run() { try { applyBars(color, light); } catch (Exception e) { /* ignore */ } }
            });
        }
    }

    class Prog extends UtteranceProgressListener {
        boolean ours(String id) { return id != null && id.length() > 0 && id.matches("[0-9]+"); }
        public void onStart(String id) { if (ours(id)) js("window.kenarTts&&kenarTts('" + id + "','start')"); }
        public void onDone(String id) { if (ours(id)) js("window.kenarTts&&kenarTts('" + id + "','done')"); }
        public void onError(String id) { onError(id, -1); }
        public void onError(String id, int code) { if (ours(id)) js("window.kenarTts&&kenarTts('" + id + "','error'," + code + ")"); }
        public void onStop(String id, boolean interrupted) { }
        public void onRangeStart(String id, int start, int end, int frame) {
            if (ours(id)) js("window.kenarTts&&kenarTts('" + id + "','word'," + start + "," + end + ")");
        }
    }

    class Client extends WebViewClient {
        WebResourceResponse resp(String m, InputStream in) {
            boolean text = m.startsWith("text/") || m.contains("json");
            WebResourceResponse r = new WebResourceResponse(m, text ? "utf-8" : null, in);
            Map<String, String> h = new HashMap<String, String>();
            h.put("Cache-Control", "no-cache");
            h.put("Access-Control-Allow-Origin", "*");
            r.setResponseHeaders(h);
            return r;
        }

        WebResourceResponse notFound() {
            return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", new HashMap<String, String>(), new ByteArrayInputStream(new byte[0]));
        }

        @Override
        public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest req) {
            Uri u = req.getUrl();
            if (!HOST.equals(u.getHost())) return null;
            String path = u.getPath();
            if (path == null || path.equals("/") || path.length() == 0) path = "/index.html";
            if (path.contains("..")) return notFound();
            try {
                if (path.startsWith("/__in/")) {
                    Uri src;
                    synchronized (incoming) { src = served.get(path.substring(6)); }
                    if (src == null) return notFound();
                    return resp("application/pdf", getContentResolver().openInputStream(src));
                }
                File ota = activeWeb();
                if (ota != null) {
                    File f = new File(ota, path.substring(1));
                    if (f.isFile() && f.getCanonicalPath().startsWith(ota.getCanonicalPath() + File.separator))
                        return resp(mime(path), new FileInputStream(f));
                }
                return resp(mime(path), getAssets().open("www" + path));
            } catch (Exception e) {
                return notFound();
            }
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView v, String url) {
            Uri u = Uri.parse(url);
            if (HOST.equals(u.getHost())) return false;
            try {
                Intent i = new Intent(Intent.ACTION_VIEW, u);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
            } catch (Exception e) {
                Toast.makeText(MainActivity.this, "Bağlantı açılamadı", Toast.LENGTH_SHORT).show();
            }
            return true;
        }

        @Override
        public void onPageFinished(WebView v, String url) {
            js("document.documentElement.dataset.theme='" + (isDark() ? "dark" : "light") + "';window.kenarBars&&kenarBars()");
        }
    }

    class Chrome extends WebChromeClient {
        @Override
        public boolean onShowFileChooser(WebView w, ValueCallback<Uri[]> cb, FileChooserParams p) {
            if (fileCb != null) fileCb.onReceiveValue(null);
            fileCb = cb;
            boolean pdf = false;
            String[] acc = p.getAcceptTypes();
            if (acc != null) for (String x : acc) if (x != null && x.contains("pdf")) pdf = true;
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType(pdf ? "application/pdf" : "*/*");
            if (p.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE) i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            try {
                startActivityForResult(i, PICK);
            } catch (Exception e) {
                fileCb = null;
                return false;
            }
            return true;
        }
    }
}
