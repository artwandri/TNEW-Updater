package app.tnew;

import java.util.regex.*;

/** Pure parsing/version logic, testable on a desktop JVM. */
public final class Itch {
    public static final class Upload { public String id, name, version; }

    public static String first(String regex, String s) {
        Matcher m = Pattern.compile(regex).matcher(s);
        return m.find() ? m.group(1) : null;
    }

    public static String csrf(String html) {
        String v = first("name=\"csrf_token\"\\s+value=\"([^\"]+)\"", html);
        if (v == null) v = first("value=\"([^\"]+)\"\\s+name=\"csrf_token\"", html);
        return v;
    }

    public static String version(String s) {
        if (s == null) return null;
        String v = first("[vV]\\s?(\\d+(?:\\.\\d+)*)", s);
        return v != null ? v : first("(\\d+(?:\\.\\d+)+)", s);
    }

    public static int compare(String a, String b) {
        String[] x = a.split("\\."), y = b.split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            long p = i < x.length ? Long.parseLong(x[i]) : 0;
            long q = i < y.length ? Long.parseLong(y[i]) : 0;
            if (p != q) return p < q ? -1 : 1;
        }
        return 0;
    }

    /** Highest-versioned APK listed on the page, or null. */
    public static Upload newest(String html) {
        Matcher m = Pattern.compile("data-upload_id=\"(\\d+)\"").matcher(html);
        Upload best = null;
        boolean found = m.find();
        while (found) {
            String id = m.group(1);
            int start = m.end();
            found = m.find();
            String block = html.substring(start, found ? m.start() : Math.min(html.length(), start + 3000));
            String name = first("(?i)title=\"([^\"]*\\.apk)\"", block);
            if (name == null) name = first("(?i)>\\s*([^<>\"]*\\.apk)\\s*<", block);
            if (name == null) continue;
            Upload u = new Upload();
            u.id = id; u.name = name; u.version = version(name);
            if (u.version == null) continue;
            if (best == null || compare(u.version, best.version) > 0) best = u;
        }
        return best;
    }
}
