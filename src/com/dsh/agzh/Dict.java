package com.dsh.agzh;

import android.content.Context;
import android.util.Log;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** English -> Chinese dictionary built from the app's translated string resources. */
public final class Dict {
    private static final String TAG = "AgZh";
    private static Dict inst;

    private final Map<String, String> exact = new HashMap<>();
    private final List<Rule> rules = new ArrayList<>();

    private static final class Rule {
        Pattern pattern;
        final List<String> literals = new ArrayList<>(); // n+1 literals
        final List<Integer> groups = new ArrayList<>();   // n group indices
    }

    public static synchronized Dict get(Context c) {
        if (inst == null) inst = new Dict(c.getApplicationContext());
        return inst;
    }

    private Dict(Context c) {
        try {
            InputStream is = c.getAssets().open("dict.json");
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) > 0) bo.write(buf, 0, n);
            is.close();
            JSONObject o = new JSONObject(new String(bo.toByteArray(), "UTF-8"));
            Iterator<String> it = o.keys();
            while (it.hasNext()) {
                String en = it.next();
                String zh = o.optString(en, "");
                if (en.isEmpty() || zh.isEmpty() || en.equals(zh)) continue;
                addEntry(en, zh);
            }
            Log.i(TAG, "dict loaded: exact=" + exact.size() + " rules=" + rules.size());
        } catch (Exception e) {
            Log.e(TAG, "dict load failed", e);
        }
    }

    private void addEntry(String en, String zh) {
        if (en.indexOf("plural") >= 0 && en.indexOf('{') >= 0) {
            addPlural(en, zh);
        } else if (en.indexOf('%') >= 0) {
            addTemplate(en, zh);
        } else {
            exact.put(en, zh);
        }
    }

    private static final Pattern FMT = Pattern.compile("%(\\d+\\$)?[sd]");

    /** Add a template rule for strings with %1$s / %1$d / %s placeholders. */
    private void addTemplate(String en, String zh) {
        Matcher em = FMT.matcher(en);
        Matcher zm = FMT.matcher(zh);
        StringBuilder regex = new StringBuilder("^");
        Map<String, Integer> keyToGroup = new HashMap<>();
        int last = 0, group = 1, auto = 1;
        boolean ok = true;
        while (em.find()) {
            regex.append(Pattern.quote(en.substring(last, em.start())));
            String tok = em.group();
            boolean num = tok.endsWith("d");
            String key;
            if (em.group(1) != null) key = em.group(1); else key = "auto" + (auto++);
            keyToGroup.put(key, group);
            regex.append(num ? "(\\d+)" : "(.+?)");
            group++;
            last = em.end();
        }
        regex.append(Pattern.quote(en.substring(last))).append("$");
        if (!ok) return;

        Rule r = new Rule();
        r.pattern = Pattern.compile(regex.toString());
        // Build literal / group interleave from zh.
        int zlast = 0, zauto = 1;
        while (zm.find()) {
            r.literals.add(zh.substring(zlast, zm.start()));
            String tok = zm.group();
            String key;
            if (zm.group(1) != null) key = zm.group(1); else key = "auto" + (zauto++);
            Integer g = keyToGroup.get(key);
            if (g == null) return; // placeholder mismatch, drop rule
            r.groups.add(g);
            zlast = zm.end();
        }
        r.literals.add(zh.substring(zlast));
        rules.add(r);
    }

    private static final Pattern PLURAL_1 = Pattern.compile("=1\\s*\\{([^{}]*)\\}");
    private static final Pattern PLURAL_OTHER = Pattern.compile("other\\s*\\{([^{}]*)\\}");

    /** Add rules for ICU plural strings, matching the resolved runtime text. */
    private void addPlural(String en, String zh) {
        Matcher e1 = PLURAL_1.matcher(en), eo = PLURAL_OTHER.matcher(en);
        Matcher z1 = PLURAL_1.matcher(zh), zo = PLURAL_OTHER.matcher(zh);
        if (!e1.find() || !eo.find() || !z1.find() || !zo.find()) return;
        String enOne = e1.group(1), enOther = eo.group(1);
        String zhOne = z1.group(1), zhOther = zo.group(1);
        if (enOne.indexOf('{') < 0 && zhOne.indexOf('{') < 0) exact.put(enOne, zhOne);
        if (enOther.indexOf('{') >= 0 || zhOther.indexOf('{') >= 0) return;
        if (enOther.indexOf('#') < 0 || zhOther.indexOf('#') < 0) return;
        // split on '#'
        String[] ep = enOther.split("#", -1);
        StringBuilder regex = new StringBuilder("^");
        for (int i = 0; i < ep.length; i++) {
            if (i > 0) regex.append("(\\d+)");
            regex.append(Pattern.quote(ep[i]));
        }
        regex.append("$");
        Rule r = new Rule();
        r.pattern = Pattern.compile(regex.toString());
        String[] zp = zhOther.split("#", -1);
        r.literals.add(zp[0]);
        for (int i = 1; i < zp.length; i++) {
            r.groups.add(i);
            r.literals.add(zp[i]);
        }
        rules.add(r);
    }

    /** Returns Chinese text for the given English UI text, or null when unknown. */
    public String translate(String raw) {
        if (raw == null) return null;
        String t = raw.trim();
        if (t.isEmpty()) return null;
        String z = exact.get(t);
        if (z != null) return z;
        for (Rule r : rules) {
            Matcher m;
            try { m = r.pattern.matcher(t); } catch (Exception e) { continue; }
            if (m.matches()) {
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < r.literals.size(); i++) {
                    sb.append(r.literals.get(i));
                    if (i < r.groups.size()) {
                        int g = r.groups.get(i);
                        if (g >= 1 && g <= m.groupCount()) {
                            String v = m.group(g);
                            sb.append(v == null ? "" : v);
                        }
                    }
                }
                return sb.toString();
            }
        }
        return null;
    }
}
