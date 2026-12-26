package app.tnew;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.net.*;
import org.json.JSONObject;

public class Main extends Activity {
    static final String PAGE = "https://thugbabysef.itch.io/theneverendingwar";
    static final String KNOWN_PKG = "com.sef.THEWARRR";
    static final String RESULT = "app.tnew.RESULT";
    static final int GREEN = Color.rgb(34, 160, 70), GRAY = Color.rgb(110, 110, 110), BLUE = Color.rgb(40, 90, 200);

    static Main screen;          // current activity, for background thread updates
    static boolean busy;
    static String status;        // shown on the main button while working
    static long lastCheck;
    static boolean newest;       // last check says the installed game is current
    static final int INSTALL = 0, UPDATE = 1, CHECK = 2;
    TextView note;

    Button main, auto;
    SharedPreferences prefs;
    final Handler ui = new Handler(Looper.getMainLooper());

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        screen = this;
        prefs = getSharedPreferences("s", 0);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackgroundColor(Color.rgb(20, 20, 20));
        main = button(box);
        auto = button(box);
        auto.setText("Auto-Update");
        note = new TextView(this);
        note.setText("The newest version already installed");
        note.setTextColor(GREEN);
        note.setTextSize(20);
        note.setGravity(Gravity.CENTER);
        box.addView(note);
        main.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            if (busy) return;
            String pkg = gamePackage();
            if (pkg != null) uninstall(pkg); else run(INSTALL);
        }});
        auto.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            boolean on = !prefs.getBoolean("auto", false);
            prefs.edit().putBoolean("auto", on).apply();
            refresh();
            if (on && !busy && gamePackage() != null) run(UPDATE);
        }});
        setContentView(box);
        handle(getIntent());
    }

    Button button(LinearLayout box) {
        Button b = new Button(this);
        b.setTextColor(Color.WHITE);
        b.setTextSize(24);
        b.setAllCaps(false);
        float d = getResources().getDisplayMetrics().density;
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams((int) (320 * d), (int) (90 * d));
        p.setMargins(0, (int) (12 * d), 0, (int) (12 * d));
        box.addView(b, p);
        return b;
    }

    void paint(Button b, int color) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(24);
        b.setBackground(g);
    }

    void refresh() {
        boolean installed = gamePackage() != null;
        main.setText(busy ? status : installed ? "Uninstall" : "Install");
        paint(main, BLUE);
        paint(auto, prefs.getBoolean("auto", false) ? GREEN : GRAY);
        note.setVisibility(installed && newest && !busy ? View.VISIBLE : View.INVISIBLE);
        if (busy) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    @Override protected void onResume() {
        super.onResume();
        screen = this;
        refresh();
        if (!busy && gamePackage() != null && SystemClock.elapsedRealtime() - lastCheck > 120000)
            run(prefs.getBoolean("auto", false) ? UPDATE : CHECK);
    }

    // ---------- installed game ----------
    PackageInfo info(String pkg) {
        try { return pkg == null ? null : getPackageManager().getPackageInfo(pkg, 0); }
        catch (PackageManager.NameNotFoundException e) { return null; }
    }

    String gamePackage() {
        String saved = prefs.getString("pkg", null);
        if (info(saved) != null) return saved;
        if (info(KNOWN_PKG) != null) return KNOWN_PKG;
        PackageManager pm = getPackageManager();
        for (ApplicationInfo a : pm.getInstalledApplications(0)) {
            if ((a.flags & ApplicationInfo.FLAG_SYSTEM) != 0 || a.packageName.equals(getPackageName())) continue;
            String n = String.valueOf(a.loadLabel(pm)).toLowerCase().replaceAll("[^a-z]", "");
            if (n.contains("neverendingwar") || n.equals("tnew") || n.equals("thewarrr")) return a.packageName;
        }
        return null;
    }

    String installedVersion(PackageInfo p) {
        // Trust what this app installed, unless the game was changed by something else since.
        if (p.packageName.equals(prefs.getString("pkg", null)) && p.lastUpdateTime == prefs.getLong("time", -1))
            return prefs.getString("ver", null);
        return Itch.version(p.versionName);
    }

    void record(String pkg, String ver) {
        PackageInfo p = info(pkg);
        if (p != null) prefs.edit().putString("pkg", pkg).putString("ver", ver).putLong("time", p.lastUpdateTime).apply();
    }

    // ---------- check + download ----------
    void run(final int mode) {
        busy = true;
        newest = false;
        status = "Checking...";
        lastCheck = SystemClock.elapsedRealtime();
        refresh();
        new Thread() { public void run() {
            try { work(mode); }
            catch (Exception e) { done("Failed: " + e.getMessage()); }
        }}.start();
    }

    void work(int mode) throws Exception {
        if (CookieHandler.getDefault() == null) CookieHandler.setDefault(new CookieManager());
        String html = text(PAGE, null);
        String csrf = Itch.csrf(html);
        Itch.Upload up = Itch.newest(html);
        String key = null;
        if (up == null && csrf != null) { // itch sometimes puts the files behind a download page
            String url = new JSONObject(text(PAGE + "/download_url", "csrf_token=" + enc(csrf))).getString("url");
            html = text(url, null);
            key = Itch.first("/download/([^/?#]+)", url);
            up = Itch.newest(html);
            if (Itch.csrf(html) != null) csrf = Itch.csrf(html);
        }
        if (up == null || csrf == null) throw new IOException("no APK found on page");

        String pkg = gamePackage();
        PackageInfo have = info(pkg);
        if (mode != INSTALL) {
            if (have == null) { done(null); return; }
            String v = installedVersion(have);
            if (v != null && Itch.compare(up.version, v) <= 0) { newest = true; done(null); return; } // keep yours
            if (mode == CHECK) { done(null); return; } // auto-update is off
        }

        String q = key == null ? "?source=view_game&as_props=1" : "?source=game_download&key=" + enc(key);
        String link = new JSONObject(text(PAGE + "/file/" + up.id + q, "csrf_token=" + enc(csrf))).getString("url");
        File apk = new File(getCacheDir(), "game.apk");
        try {
            download(link, apk, up.version);
            PackageInfo next = getPackageManager().getPackageArchiveInfo(apk.getPath(), 0);
            if (next == null) throw new IOException("bad APK file");
            if (have != null && !next.packageName.equals(have.packageName))
                throw new IOException("package name changed to " + next.packageName);
            PackageInfo same = info(next.packageName);
            if (same != null && next.versionCode < same.versionCode) { // never downgrade
                record(next.packageName, up.version);
                newest = true;
                done(null);
                return;
            }
            prefs.edit().putString("pendingPkg", next.packageName).putString("pendingVer", up.version).apply();
            say("Installing " + up.version + "...");
            install(apk, next.packageName);
        } finally {
            apk.delete();
        }
    }

    static String enc(String s) throws Exception { return URLEncoder.encode(s, "UTF-8"); }

    HttpURLConnection open(String url, String post) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(20000);
        c.setReadTimeout(30000);
        c.setUseCaches(false);
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Android) TNEWUpdater/1.0");
        c.setRequestProperty("Cache-Control", "no-cache");
        if (post != null) {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            c.setRequestProperty("X-Requested-With", "XMLHttpRequest");
            c.getOutputStream().write(post.getBytes("UTF-8"));
        }
        if (c.getResponseCode() != 200) throw new IOException("itch.io error " + c.getResponseCode());
        return c;
    }

    String text(String url, String post) throws Exception {
        InputStream in = open(url, post).getInputStream();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] b = new byte[16384];
        for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
        in.close();
        return out.toString("UTF-8");
    }

    void download(String url, File to, String ver) throws Exception {
        HttpURLConnection c = open(url, null);
        long total = c.getContentLength(), got = 0;
        int shown = -1;
        InputStream in = c.getInputStream();
        OutputStream out = new FileOutputStream(to);
        try {
            byte[] b = new byte[65536];
            for (int n; (n = in.read(b)) > 0; ) {
                out.write(b, 0, n);
                got += n;
                int pct = total > 0 ? (int) (got * 100 / total) : (int) (got >> 20);
                if (pct != shown) { shown = pct; say("Downloading " + ver + "  " + pct + (total > 0 ? "%" : " MB")); }
            }
        } finally { out.close(); in.close(); }
        if (total > 0 && got != total) throw new IOException("download cut off");
    }

    // ---------- install / uninstall ----------
    IntentSender callback(int id) {
        Intent i = new Intent(this, Main.class).setAction(RESULT);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? 0x02000000 : 0); // MUTABLE
        return PendingIntent.getActivity(getApplicationContext(), id, i, flags).getIntentSender();
    }

    void install(File apk, String pkg) throws Exception {
        PackageInstaller pi = getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        p.setAppPackageName(pkg);
        if (Build.VERSION.SDK_INT >= 31) // silent update when Android allows it
            p.getClass().getMethod("setRequireUserAction", int.class).invoke(p, 2);
        int id = pi.createSession(p);
        PackageInstaller.Session s = pi.openSession(id);
        try {
            InputStream in = new FileInputStream(apk);
            OutputStream out = s.openWrite("game", 0, apk.length());
            byte[] b = new byte[65536];
            for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
            s.fsync(out);
            out.close();
            in.close();
            s.commit(callback(1));
        } catch (Exception e) {
            s.abandon();
            throw e;
        } finally { s.close(); }
    }

    void uninstall(String pkg) {
        prefs.edit().remove("pendingPkg").apply();
        newest = false;
        getPackageManager().getPackageInstaller().uninstall(pkg, callback(2));
    }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); handle(i); }

    void handle(Intent i) {
        if (i == null || !RESULT.equals(i.getAction())) return;
        int s = i.getIntExtra(PackageInstaller.EXTRA_STATUS, -999);
        if (s == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent ask = (Intent) i.getParcelableExtra(Intent.EXTRA_INTENT);
            busy = false; // the system dialog has it now
            lastCheck = SystemClock.elapsedRealtime();
            if (ask != null) startActivity(ask);
        } else if (s == PackageInstaller.STATUS_SUCCESS) {
            String pkg = prefs.getString("pendingPkg", null), ver = prefs.getString("pendingVer", null);
            if (pkg != null) { record(pkg, ver); newest = true; }
            prefs.edit().remove("pendingPkg").apply();
            busy = false;
        } else {
            busy = false;
            if (s == PackageInstaller.STATUS_FAILURE_CONFLICT || s == PackageInstaller.STATUS_FAILURE_INCOMPATIBLE)
                toast("Can't update in place (signature or device mismatch). Your game was not touched.");
            else if (s != PackageInstaller.STATUS_FAILURE_ABORTED)
                toast("Failed: " + i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
        }
        refresh();
    }

    // ---------- UI from background ----------
    void say(final String s) {
        ui.post(new Runnable() { public void run() { status = s; screen.refresh(); } });
    }

    void done(final String msg) {
        ui.post(new Runnable() { public void run() {
            busy = false;
            lastCheck = SystemClock.elapsedRealtime();
            if (msg != null) screen.toast(msg);
            screen.refresh();
        }});
    }

    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}
