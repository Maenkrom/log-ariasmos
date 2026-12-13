/*
 * Log-αριασμός — Το ρεύμα σου, με απλά λόγια.
 * © 2026 Nikos Koukounas. Με την επιφύλαξη παντός δικαιώματος.
 */
package gr.logariasmos.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.print.PageRange;
import android.print.PrintAttributes;
import android.print.PrintDocumentAdapter;
import android.print.PrintDocumentInfo;
import android.print.PrintManager;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import androidx.core.content.FileProvider;
import androidx.webkit.WebViewAssetLoader;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MainActivity extends Activity {
    private static final String APP_URL = "https://appassets.androidplatform.net/assets/index.html";
    private static final int REQ_FILES = 41;
    private WebView web;
    private ValueCallback<Uri[]> fileCallback;
    private boolean pageReady = false;
    private final List<String> pendingJs = new ArrayList<>();
    private long updateDownloadId = -1;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private File crashFile() { return new File(getFilesDir(), "last-crash.txt"); }

    private void installCrashLogger() {
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try (java.io.PrintWriter w = new java.io.PrintWriter(new java.io.FileWriter(crashFile()))) {
                w.println("Log-αριασμός " + BuildConfig.VERSION_NAME + " · Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ") · " + Build.MANUFACTURER + " " + Build.MODEL);
                e.printStackTrace(w);
            } catch (Exception ignored) { }
            if (prev != null) prev.uncaughtException(t, e);
        });
    }

    private void showLastCrash() {
        File f = crashFile();
        if (!f.exists()) return;
        String txt;
        try { txt = new String(java.nio.file.Files.readAllBytes(f.toPath()), "UTF-8"); } catch (Exception e) { txt = ""; }
        f.delete();
        final String report = txt.length() > 4000 ? txt.substring(0, 4000) : txt;
        new AlertDialog.Builder(this).setTitle("Η εφαρμογή έκλεισε απρόσμενα την προηγούμενη φορά")
                .setMessage("Αν θέλεις να διορθωθεί, πάτησε «Αντιγραφή» και στείλε το κείμενο. Δεν περιέχει δεδομένα λογαριασμών.\n\n" + report)
                .setPositiveButton("Αντιγραφή", (d, w) -> {
                    android.content.ClipboardManager cb = (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    cb.setPrimaryClip(android.content.ClipData.newPlainText("Log-αριασμός σφάλμα", report));
                    toast("Αντιγράφηκε.");
                })
                .setNegativeButton("Κλείσιμο", null).show();
    }

    private static final int REQ_PERMS = 52;

    /** First start: explain in plain Greek what each permission is for, then ask for the runtime ones. */
    private void showPermissionsIntro(boolean force) {
        SharedPreferences sp = getSharedPreferences("app", MODE_PRIVATE);
        if (!force && sp.getBoolean("permsIntroShown", false)) return;
        sp.edit().putBoolean("permsIntroShown", true).apply();
        String msg = "Για να δουλεύει σωστά, το Log-αριασμός χρειάζεται:\n\n"
                + "📄 Αρχεία: για να ανοίγεις τα PDF των λογαριασμών σου. Βλέπει μόνο όσα διαλέγεις εσύ κάθε φορά.\n\n"
                + "💾 Αποθήκευση: για να σώζει αντίγραφα ασφαλείας, Excel και αναφορές στις Λήψεις → Log-ariasmos.\n\n"
                + "🔔 Ειδοποιήσεις: για να βλέπεις την πρόοδο όταν κατεβαίνει μια ενημέρωση.\n\n"
                + "⬇️ Εγκατάσταση ενημερώσεων: για να εγκαθιστά μόνη της τη νέα έκδοση από το GitHub. Θα σου ζητηθεί την πρώτη φορά που θα υπάρξει ενημέρωση.\n\n"
                + "Τα δεδομένα σου μένουν μόνο σε αυτή τη συσκευή. Η εφαρμογή συνδέεται στο διαδίκτυο μόνο για να ελέγξει αν υπάρχει νέα έκδοση.";
        new AlertDialog.Builder(this).setTitle("Άδειες της εφαρμογής").setMessage(msg).setCancelable(false)
                .setPositiveButton("Συνέχεια", (d, w) -> requestRuntimePerms())
                .setNegativeButton("Όχι τώρα", null).show();
    }

    private void requestRuntimePerms() {
        List<String> need = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            need.add(android.Manifest.permission.POST_NOTIFICATIONS);
        if (Build.VERSION.SDK_INT <= 28 && checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            need.add(android.Manifest.permission.WRITE_EXTERNAL_STORAGE);
        if (Build.VERSION.SDK_INT <= 32 && checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            need.add(android.Manifest.permission.READ_EXTERNAL_STORAGE);
        if (!need.isEmpty()) requestPermissions(need.toArray(new String[0]), REQ_PERMS);
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        if (req != REQ_PERMS) return;
        for (int r : res) if (r != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            toast("Χωρίς κάποιες άδειες, ορισμένες λειτουργίες ίσως δεν δουλεύουν. Μπορείς να τις αλλάξεις από Ρυθμίσεις → Άδειες.");
            return;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        installCrashLogger();
        super.onCreate(savedInstanceState);
        web = new WebView(this);
        setContentView(web);

        final WebViewAssetLoader loader = new WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                .build();

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setTextZoom(100);

        web.addJavascriptInterface(new Bridge(), "LogAndroid");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                return loader.shouldInterceptRequest(request.getUrl());
            }
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri u = request.getUrl();
                if ("appassets.androidplatform.net".equals(u.getHost())) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception ignored) { }
                return true;
            }
            @Override
            public void onPageFinished(WebView view, String url) {
                pageReady = true;
                boolean first = markFirstRun();
                runJs("window.onAppStart&&window.onAppStart({firstRun:" + first + ",version:'" + BuildConfig.VERSION_NAME + "'})");
                for (String js : pendingJs) runJs(js);
                pendingJs.clear();
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = cb;
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                String[] types = params.getAcceptTypes();
                boolean json = false;
                for (String t : types) if (t != null && t.contains("json")) json = true;
                i.setType("*/*");
                i.putExtra(Intent.EXTRA_MIME_TYPES, json ? new String[]{"application/json", "application/octet-stream", "text/plain"} : new String[]{"application/pdf"});
                i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, params.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE);
                try { startActivityForResult(i, REQ_FILES); } catch (Exception e) { fileCallback = null; return false; }
                return true;
            }
        });

        if (savedInstanceState != null) web.restoreState(savedInstanceState);
        else web.loadUrl(APP_URL);

        handleIncoming(getIntent());
        try {
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(downloadDone, new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE), Context.RECEIVER_EXPORTED);
            else registerReceiver(downloadDone, new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE));
        } catch (Exception ignored) { }
        ui.post(this::showLastCrash);
        ui.postDelayed(() -> showPermissionsIntro(false), 600);
        ui.postDelayed(() -> { try { checkUpdate(false); } catch (Exception ignored) { } }, 4000);
    }

    @Override protected void onSaveInstanceState(Bundle out) { super.onSaveInstanceState(out); web.saveState(out); }
    @Override protected void onNewIntent(Intent intent) { super.onNewIntent(intent); handleIncoming(intent); }
    @Override protected void onDestroy() { try { unregisterReceiver(downloadDone); } catch (Exception ignored) { } super.onDestroy(); }
    @Override public void onBackPressed() {
        web.evaluateJavascript("(function(){var d=document.querySelector('dialog[open]');if(d){d.close();return 1}"
                + "var t=document.querySelector('.tab.on');if(t&&t.dataset.tab!=='dash'){document.querySelector('[data-tab=dash]').click();return 1}return 0})()",
                r -> { if (!"1".equals(r)) finish(); });
    }

    /** true the first time this install of this version starts (marker is excluded from backups). */
    private boolean markFirstRun() {
        File marker = new File(getNoBackupFilesDir(), "started-" + BuildConfig.VERSION_CODE);
        if (marker.exists()) return false;
        try { marker.createNewFile(); } catch (Exception ignored) { }
        File[] old = getNoBackupFilesDir().listFiles();
        boolean hadOlder = false;
        if (old != null) for (File f : old) if (f.getName().startsWith("started-") && !f.equals(marker)) { hadOlder = true; f.delete(); }
        // A normal in-app update keeps data silently; ask only on a fresh install that found data (e.g. restored from backup).
        return !hadOlder;
    }

    private void runJs(String js) {
        ui.post(() -> { if (pageReady) web.evaluateJavascript(js, null); else pendingJs.add(js); });
    }

    // ---------- files shared / opened from other apps ----------
    private void handleIncoming(Intent intent) {
        if (intent == null) return;
        List<Uri> uris = new ArrayList<>();
        String a = intent.getAction();
        if (Intent.ACTION_SEND.equals(a)) { Uri u = intent.getParcelableExtra(Intent.EXTRA_STREAM); if (u != null) uris.add(u); }
        else if (Intent.ACTION_SEND_MULTIPLE.equals(a)) { ArrayList<Uri> l = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM); if (l != null) uris.addAll(l); }
        else if (Intent.ACTION_VIEW.equals(a) && intent.getData() != null) uris.add(intent.getData());
        if (uris.isEmpty()) return;
        intent.setAction(null);
        sendFilesToPage(uris);
    }

    private void sendFilesToPage(List<Uri> uris) {
        new Thread(() -> {
            try {
                JSONArray arr = new JSONArray();
                for (Uri u : uris) {
                    JSONObject o = new JSONObject();
                    o.put("name", displayName(u));
                    String t = getContentResolver().getType(u);
                    o.put("type", t == null ? "" : t);
                    o.put("b64", Base64.encodeToString(readAll(u), Base64.NO_WRAP));
                    arr.put(o);
                }
                runJs("window.receiveFiles&&window.receiveFiles(" + arr.toString() + ")");
            } catch (Throwable e) { toast("Δεν άνοιξε το αρχείο: " + e.getClass().getSimpleName()); }
        }).start();
    }

    private String displayName(Uri u) {
        String n = null;
        try (Cursor c = getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) n = c.getString(0);
        } catch (Exception ignored) { }
        if (n == null) n = u.getLastPathSegment();
        return n == null ? "arxeio.pdf" : n;
    }

    private byte[] readAll(Uri u) throws Exception {
        try (InputStream in = getContentResolver().openInputStream(u); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] b = new byte[65536]; int r;
            while ((r = in.read(b)) > 0) out.write(b, 0, r);
            return out.toByteArray();
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_FILES || fileCallback == null) return;
        Uri[] result = null;
        if (res == RESULT_OK && data != null) {
            if (data.getClipData() != null) {
                int n = data.getClipData().getItemCount();
                result = new Uri[n];
                for (int i = 0; i < n; i++) result[i] = data.getClipData().getItemAt(i).getUri();
            } else if (data.getData() != null) result = new Uri[]{data.getData()};
        }
        // Read the chosen files here (reliable for content:// from Drive/Λήψεις) and hand them to the page,
        // instead of letting the WebView read them through <input type=file>.
        fileCallback.onReceiveValue(null);
        fileCallback = null;
        if (result != null && result.length > 0) {
            List<Uri> l = new ArrayList<>();
            for (Uri u : result) if (u != null) l.add(u);
            if (!l.isEmpty()) sendFilesToPage(l);
        }
    }

    private void toast(String m) { ui.post(() -> Toast.makeText(this, m, Toast.LENGTH_LONG).show()); }

    // ---------- JS bridge ----------
    private class Bridge {
        @JavascriptInterface public String version() { return BuildConfig.VERSION_NAME; }

        @JavascriptInterface public void saveFile(String name, String mime, String b64) {
            try {
                byte[] data = Base64.decode(b64, Base64.DEFAULT);
                ContentValues v = new ContentValues();
                v.put(MediaStore.Downloads.DISPLAY_NAME, name);
                v.put(MediaStore.Downloads.MIME_TYPE, mime);
                v.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Log-ariasmos");
                Uri uri = Build.VERSION.SDK_INT >= 29 ? getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v) : null;
                if (uri != null) {
                    try (OutputStream o = getContentResolver().openOutputStream(uri)) { o.write(data); }
                    toast("Αποθηκεύτηκε στις Λήψεις/Log-ariasmos: " + name);
                    return;
                }
                if (Build.VERSION.SDK_INT <= 28 && checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    File dl = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Log-ariasmos"); dl.mkdirs();
                    try (OutputStream o = new java.io.FileOutputStream(new File(dl, name))) { o.write(data); }
                    toast("Αποθηκεύτηκε στις Λήψεις/Log-ariasmos: " + name);
                    return;
                }
                // otherwise: share the file instead
                File dir = new File(getCacheDir(), "shared"); dir.mkdirs();
                File f = new File(dir, name);
                try (OutputStream o = new java.io.FileOutputStream(f)) { o.write(data); }
                Uri cu = FileProvider.getUriForFile(MainActivity.this, getPackageName() + ".files", f);
                Intent s = new Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, cu).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(s, "Αποθήκευση / αποστολή"));
            } catch (Exception e) { toast("Δεν αποθηκεύτηκε: " + e.getMessage()); }
        }

        @JavascriptInterface public void print(String title) { ui.post(() -> doPrint(title)); }

        @JavascriptInterface public void checkUpdate(boolean manual) { ui.post(() -> MainActivity.this.checkUpdate(manual)); }
        @JavascriptInterface public void permissions() { ui.post(() -> showPermissionsIntro(true)); }
    }

    private void doPrint(String title) {
        PrintManager pm = (PrintManager) getSystemService(Context.PRINT_SERVICE);
        final PrintDocumentAdapter inner = web.createPrintDocumentAdapter(title);
        PrintDocumentAdapter wrap = new PrintDocumentAdapter() {
            @Override public void onStart() { inner.onStart(); }
            @Override public void onLayout(PrintAttributes o, PrintAttributes n, CancellationSignal c, LayoutResultCallback cb, Bundle e) { inner.onLayout(o, n, c, cb, e); }
            @Override public void onWrite(PageRange[] p, ParcelFileDescriptor d, CancellationSignal c, WriteResultCallback cb) { inner.onWrite(p, d, c, cb); }
            @Override public void onFinish() { inner.onFinish(); runJs("window.onNativePrintDone&&window.onNativePrintDone()"); }
        };
        pm.print(title, wrap, new PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build());
    }

    // ---------- self-update from GitHub Releases ----------
    private void checkUpdate(boolean manual) {
        if (BuildConfig.UPDATE_REPO.contains("OWNER")) { if (manual) toast("Οι ενημερώσεις δεν έχουν ρυθμιστεί σε αυτή την έκδοση."); return; }
        if (!manual && !online()) return;
        new Thread(() -> {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL("https://api.github.com/repos/" + BuildConfig.UPDATE_REPO + "/releases/latest").openConnection();
                c.setRequestProperty("Accept", "application/vnd.github+json");
                c.setRequestProperty("User-Agent", "Log-ariasmos-app");
                c.setConnectTimeout(8000); c.setReadTimeout(8000);
                if (c.getResponseCode() != 200) { if (manual) toast("Δεν βρέθηκε έκδοση για ενημέρωση."); return; }
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                try (InputStream in = c.getInputStream()) { byte[] b = new byte[8192]; int r; while ((r = in.read(b)) > 0) out.write(b, 0, r); }
                JSONObject rel = new JSONObject(out.toString("UTF-8"));
                String tag = rel.optString("tag_name", "");
                Matcher m = Pattern.compile("(\\d+)$").matcher(tag);
                int remote = m.find() ? Integer.parseInt(m.group(1)) : 0;
                String apk = null;
                JSONArray assets = rel.optJSONArray("assets");
                if (assets != null) for (int i = 0; i < assets.length(); i++) {
                    JSONObject as = assets.getJSONObject(i);
                    if (as.optString("name").endsWith(".apk")) { apk = as.optString("browser_download_url"); break; }
                }
                if (remote <= BuildConfig.VERSION_CODE || apk == null) { if (manual) toast("Έχεις την πιο πρόσφατη έκδοση (" + BuildConfig.VERSION_NAME + ")."); return; }
                final String url = apk, notes = rel.optString("body", "");
                ui.post(() -> new AlertDialog.Builder(this)
                        .setTitle("Νέα έκδοση " + tag.replaceFirst("^v", ""))
                        .setMessage("Υπάρχει νεότερη έκδοση του Log-αριασμός. Τα δεδομένα σου θα κρατηθούν.\n\n" + (notes.length() > 600 ? notes.substring(0, 600) + "…" : notes))
                        .setPositiveButton("Ενημέρωση", (d, w) -> downloadUpdate(url, tag))
                        .setNegativeButton("Αργότερα", null).show());
            } catch (Exception e) { if (manual) toast("Δεν έγινε έλεγχος: χωρίς σύνδεση;"); }
        }).start();
    }

    private boolean online() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkCapabilities nc = cm.getNetworkCapabilities(cm.getActiveNetwork());
            return nc != null && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch (Exception e) { return true; }
    }

    private void downloadUpdate(String url, String tag) {
        if (!getPackageManager().canRequestPackageInstalls()) {
            new AlertDialog.Builder(this).setTitle("Χρειάζεται μία άδεια")
                    .setMessage("Για να εγκαθιστά μόνη της τις ενημερώσεις, επίτρεψε στο Log-αριασμός την «Εγκατάσταση άγνωστων εφαρμογών». Μετά πάτησε ξανά «Ενημέρωση».")
                    .setPositiveButton("Άνοιγμα ρυθμίσεων", (d, w) -> startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName()))))
                    .setNegativeButton("Άκυρο", null).show();
            return;
        }
        File dir = new File(getExternalFilesDir(null), "updates"); dir.mkdirs();
        File[] old = dir.listFiles(); if (old != null) for (File f : old) f.delete();
        DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
        DownloadManager.Request r = new DownloadManager.Request(Uri.parse(url))
                .setTitle("Log-αριασμός " + tag)
                .setDescription("Λήψη ενημέρωσης")
                .setMimeType("application/vnd.android.package-archive")
                .setDestinationUri(Uri.fromFile(new File(dir, "log-ariasmos.apk")))
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE);
        updateDownloadId = dm.enqueue(r);
        toast("Λήψη ενημέρωσης…");
    }

    private final BroadcastReceiver downloadDone = new BroadcastReceiver() {
        @Override public void onReceive(Context ctx, Intent intent) {
            long id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1);
            if (id != updateDownloadId) return;
            File f = new File(new File(getExternalFilesDir(null), "updates"), "log-ariasmos.apk");
            if (!f.exists()) { toast("Η λήψη απέτυχε."); return; }
            Uri u = FileProvider.getUriForFile(MainActivity.this, getPackageName() + ".files", f);
            Intent i = new Intent(Intent.ACTION_VIEW).setDataAndType(u, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        }
    };
}
