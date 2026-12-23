package org.json;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/** Minimal RFC 8259 JSONObject stub supporting flat string-to-string maps for JVM tests. */
public class JSONObject {
    private final Map<String, String> map = new LinkedHashMap<>();

    public JSONObject(String text) {
        if (text == null) throw new IllegalArgumentException("null json");
        int[] idx = {0};
        skipWs(text, idx);
        expect(text, idx, '{');
        skipWs(text, idx);
        if (peek(text, idx) == '}') {
            idx[0]++;
            return;
        }
        while (true) {
            skipWs(text, idx);
            String k = readString(text, idx);
            skipWs(text, idx);
            expect(text, idx, ':');
            skipWs(text, idx);
            String v = readString(text, idx);
            map.put(k, v);
            skipWs(text, idx);
            char c = peek(text, idx);
            if (c == ',') {
                idx[0]++;
            } else if (c == '}') {
                idx[0]++;
                break;
            } else {
                throw new IllegalArgumentException("Unexpected char at " + idx[0] + ": " + c);
            }
        }
    }

    public Iterator<String> keys() {
        return map.keySet().iterator();
    }

    public String optString(String key, String fallback) {
        String v = map.get(key);
        return v == null ? fallback : v;
    }

    private static char peek(String s, int[] i) {
        if (i[0] >= s.length()) throw new IllegalArgumentException("Unexpected EOF");
        return s.charAt(i[0]);
    }

    private static void expect(String s, int[] i, char ch) {
        char got = peek(s, i);
        if (got != ch) throw new IllegalArgumentException("Expected " + ch + " got " + got + " at " + i[0]);
        i[0]++;
    }

    private static void skipWs(String s, int[] i) {
        while (i[0] < s.length()) {
            char c = s.charAt(i[0]);
            if (c == ' ' || c == '\t' || c == '\r' || c == '\n') i[0]++;
            else break;
        }
    }

    private static String readString(String s, int[] i) {
        expect(s, i, '"');
        StringBuilder sb = new StringBuilder();
        while (i[0] < s.length()) {
            char c = s.charAt(i[0]++);
            if (c == '"') return sb.toString();
            if (c == '\\') {
                char esc = s.charAt(i[0]++);
                switch (esc) {
                    case '"': sb.append('"'); break;
                    case '\\': sb.append('\\'); break;
                    case '/': sb.append('/'); break;
                    case 'b': sb.append('\b'); break;
                    case 'f': sb.append('\f'); break;
                    case 'n': sb.append('\n'); break;
                    case 'r': sb.append('\r'); break;
                    case 't': sb.append('\t'); break;
                    case 'u':
                        String hex = s.substring(i[0], i[0] + 4);
                        sb.append((char) Integer.parseInt(hex, 16));
                        i[0] += 4;
                        break;
                    default:
                        throw new IllegalArgumentException("Bad escape: \\" + esc);
                }
            } else {
                sb.append(c);
            }
        }
        throw new IllegalArgumentException("Unterminated string");
    }
}
