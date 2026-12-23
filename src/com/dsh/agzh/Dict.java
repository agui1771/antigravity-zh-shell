package com.dsh.agzh;

import android.content.Context;
import android.util.Log;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * English -> Chinese dictionary supporting exact strings, specificity-ordered
 * printf template rules (%s, %d, %1$s, %1$d), and ICU plural expressions
 * including nested named placeholders such as {shown}.
 */
public final class Dict {
    private static final String TAG = "AgZh";
    private static final int MAX_REGEX_INPUT_LEN = 600;
    private static final Pattern FMT = Pattern.compile("%(\\d+\\$)?[sd]");
    private static final Pattern PLURAL_1 = Pattern.compile("=1\\s*\\{((?:[^{}]|\\{[^{}]*\\})*)\\}");
    private static final Pattern PLURAL_OTHER = Pattern.compile("other\\s*\\{((?:[^{}]|\\{[^{}]*\\})*)\\}");
    private static final Pattern ICU_VAR = Pattern.compile("#|\\{([a-zA-Z0-9_]+)\\}");

    private static Dict inst;

    private final Map<String, String> exact = new HashMap<>();
    private final List<Rule> rules = new ArrayList<>();

    private static final class Rule {
        final String originalKey;
        final Pattern pattern;
        final int literalChars;
        final int placeholderCount;
        final int numericCount;
        final List<String> literals = new ArrayList<>(); // n + 1 literals
        final List<Integer> groups = new ArrayList<>();  // n group indices

        Rule(String originalKey, Pattern pattern, int literalChars, int placeholderCount, int numericCount) {
            this.originalKey = originalKey;
            this.pattern = pattern;
            this.literalChars = literalChars;
            this.placeholderCount = placeholderCount;
            this.numericCount = numericCount;
        }
    }

    public static synchronized Dict get(Context c) {
        if (inst == null) {
            inst = loadFromAssets(c.getApplicationContext());
        }
        return inst;
    }

    private static Dict loadFromAssets(Context c) {
        InputStream is = null;
        try {
            is = c.getAssets().open("dict.json");
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) > 0) bo.write(buf, 0, n);
            Dict d = fromJson(new String(bo.toByteArray(), StandardCharsets.UTF_8));
            Log.i(TAG, "dict loaded: exact=" + d.exactCount() + " rules=" + d.ruleCount());
            return d;
        } catch (Exception e) {
            Log.e(TAG, "dict load failed", e);
            return new Dict();
        } finally {
            if (is != null) {
                try { is.close(); } catch (Throwable ignored) {}
            }
        }
    }

    /** Pure-Java factory usable from JVM unit tests without an Android Context. */
    public static Dict fromJson(String jsonText) throws Exception {
        Dict d = new Dict();
        if (jsonText == null || jsonText.trim().isEmpty()) return d;
        JSONObject o = new JSONObject(jsonText);
        Iterator<String> it = o.keys();
        while (it.hasNext()) {
            String en = it.next();
            String zh = o.optString(en, "");
            if (en == null || zh == null) continue;
            String trimmedEn = en.trim();
            if (trimmedEn.isEmpty() || zh.isEmpty() || trimmedEn.equals(zh.trim())) continue;
            d.addEntry(trimmedEn, zh);
        }
        d.sortRules();
        return d;
    }

    private Dict() {}

    public int exactCount() {
        return exact.size();
    }

    public int ruleCount() {
        return rules.size();
    }

    private void addEntry(String en, String zh) {
        if (en.indexOf("plural") >= 0 && en.indexOf('{') >= 0) {
            addPlural(en, zh);
        } else if (en.indexOf('%') >= 0 && FMT.matcher(en).find()) {
            addTemplate(en, zh);
        } else {
            exact.put(en, zh);
        }
    }

    /**
     * Sorts template/plural rules so more specific rules always match first:
     * 1) more static literal characters
     * 2) more placeholders
     * 3) more numeric-constrained placeholders (%d / #)
     * 4) deterministic lexical tie-break
     */
    private void sortRules() {
        Collections.sort(rules, new Comparator<Rule>() {
            @Override
            public int compare(Rule a, Rule b) {
                if (b.literalChars != a.literalChars) return Integer.compare(b.literalChars, a.literalChars);
                if (b.placeholderCount != a.placeholderCount) return Integer.compare(b.placeholderCount, a.placeholderCount);
                if (b.numericCount != a.numericCount) return Integer.compare(b.numericCount, a.numericCount);
                return a.originalKey.compareTo(b.originalKey);
            }
        });
    }

    private void addTemplate(String en, String zh) {
        Matcher em = FMT.matcher(en);
        Matcher zm = FMT.matcher(zh);
        StringBuilder regex = new StringBuilder("^");
        Map<String, Integer> keyToGroup = new HashMap<>();
        int last = 0, group = 1, auto = 1;
        int literalChars = 0, numericCount = 0;

        while (em.find()) {
            String lit = en.substring(last, em.start());
            literalChars += lit.length();
            regex.append(Pattern.quote(lit));
            String tok = em.group();
            boolean num = tok.endsWith("d");
            String key = em.group(1) != null ? em.group(1) : "auto" + (auto++);
            keyToGroup.put(key, group);
            if (num) {
                regex.append("(\\d+)");
                numericCount++;
            } else {
                regex.append("(.+?)");
            }
            group++;
            last = em.end();
        }
        String tail = en.substring(last);
        literalChars += tail.length();
        regex.append(Pattern.quote(tail)).append("$");

        Rule r = new Rule(en, Pattern.compile(regex.toString()), literalChars, group - 1, numericCount);
        int zlast = 0, zauto = 1;
        while (zm.find()) {
            r.literals.add(zh.substring(zlast, zm.start()));
            String key = zm.group(1) != null ? zm.group(1) : "auto" + (zauto++);
            Integer g = keyToGroup.get(key);
            if (g == null) return; // Placeholder mismatch: drop rule safely
            r.groups.add(g);
            zlast = zm.end();
        }
        r.literals.add(zh.substring(zlast));
        rules.add(r);
    }

    private void addPlural(String en, String zh) {
        Matcher e1 = PLURAL_1.matcher(en), eo = PLURAL_OTHER.matcher(en);
        Matcher z1 = PLURAL_1.matcher(zh), zo = PLURAL_OTHER.matcher(zh);
        if (!e1.find() || !eo.find() || !z1.find() || !zo.find()) return;

        addIcuBranch(en + "#1", e1.group(1), z1.group(1), false);
        addIcuBranch(en + "#other", eo.group(1), zo.group(1), true);
    }

    private void addIcuBranch(String ruleKey, String enBody, String zhBody, boolean expectHash) {
        if (enBody == null || zhBody == null) return;
        boolean hasVar = ICU_VAR.matcher(enBody).find() || ICU_VAR.matcher(zhBody).find();
        if (!expectHash && !hasVar) {
            exact.put(enBody.trim(), zhBody);
            return;
        }
        if (expectHash && enBody.indexOf('#') < 0) return;

        Matcher em = ICU_VAR.matcher(enBody);
        StringBuilder regex = new StringBuilder("^");
        Map<String, Integer> varToGroup = new HashMap<>();
        int last = 0, group = 1, literalChars = 0, numericCount = 0;

        while (em.find()) {
            String lit = enBody.substring(last, em.start());
            literalChars += lit.length();
            regex.append(Pattern.quote(lit));
            String named = em.group(1);
            if (named == null) {
                // '#' numeric plural count
                varToGroup.put("#", group);
                regex.append("(\\d+)");
                numericCount++;
            } else {
                varToGroup.put(named, group);
                regex.append("(.+?)");
            }
            group++;
            last = em.end();
        }
        String tail = enBody.substring(last);
        literalChars += tail.length();
        regex.append(Pattern.quote(tail)).append("$");

        if (group == 1) {
            exact.put(enBody.trim(), zhBody);
            return;
        }

        Rule r = new Rule(ruleKey, Pattern.compile(regex.toString()), literalChars, group - 1, numericCount);
        Matcher zm = ICU_VAR.matcher(zhBody);
        int zlast = 0;
        while (zm.find()) {
            r.literals.add(zhBody.substring(zlast, zm.start()));
            String varKey = zm.group(1) == null ? "#" : zm.group(1);
            Integer g = varToGroup.get(varKey);
            if (g == null) return; // Placeholder mismatch: drop branch safely
            r.groups.add(g);
            zlast = zm.end();
        }
        r.literals.add(zhBody.substring(zlast));
        rules.add(r);
    }

    /** Returns Chinese text for the given English UI text, or null when unknown. */
    public String translate(String raw) {
        if (raw == null) return null;
        String t = raw.trim();
        if (t.isEmpty()) return null;

        String z = exact.get(t);
        if (z != null) return z;

        // Try normalized curly apostrophe / ellipsis forms on exact lookup.
        String norm = normalizePunct(t);
        if (!norm.equals(t)) {
            z = exact.get(norm);
            if (z != null) return z;
        }

        if (t.length() > MAX_REGEX_INPUT_LEN) return null;

        for (Rule r : rules) {
            Matcher m;
            try {
                m = r.pattern.matcher(t);
            } catch (Exception e) {
                continue;
            }
            if (m.matches()) {
                return renderRule(r, m);
            }
        }
        if (!norm.equals(t)) {
            for (Rule r : rules) {
                Matcher m;
                try {
                    m = r.pattern.matcher(norm);
                } catch (Exception e) {
                    continue;
                }
                if (m.matches()) {
                    return renderRule(r, m);
                }
            }
        }
        return null;
    }

    private static String renderRule(Rule r, Matcher m) {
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

    private static String normalizePunct(String s) {
        return s.replace('\u2019', '\'')
                .replace('\u2018', '\'')
                .replace("...", "\u2026");
    }
}
