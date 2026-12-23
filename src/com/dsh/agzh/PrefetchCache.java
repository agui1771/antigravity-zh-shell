package com.dsh.agzh;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Pure-Java cache codec and overlap-aware window merger for prefetched conversation
 * and settings pages. Preserves multiline blocks (code blocks, stack traces) and
 * legitimate duplicate messages.
 */
public final class PrefetchCache {
    public static final String HEADER_V2 = "KEY2\t";
    public static final String HEADER_V1 = "KEY\t";

    public static final class Block {
        public final int kind;
        public final String raw;
        public final int top;

        public Block(int kind, String raw) {
            this(kind, raw, 0);
        }

        public Block(int kind, String raw, int top) {
            this.kind = kind;
            this.raw = raw == null ? "" : raw;
            this.top = top;
        }

        public boolean sameContent(Block other) {
            return other != null && this.kind == other.kind && this.raw.equals(other.raw);
        }
    }

    private PrefetchCache() {}

    public static String escape(String s) {
        if (s == null || s.isEmpty()) return "";
        StringBuilder sb = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default: sb.append(c); break;
            }
        }
        return sb.toString();
    }

    public static String unescape(String s) {
        if (s == null || s.isEmpty()) return "";
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char next = s.charAt(i + 1);
                switch (next) {
                    case '\\': sb.append('\\'); i++; break;
                    case 'n': sb.append('\n'); i++; break;
                    case 'r': sb.append('\r'); i++; break;
                    case 't': sb.append('\t'); i++; break;
                    default: sb.append(c); break;
                }
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    public static String serialize(String key, List<Block> blocks) {
        StringBuilder sb = new StringBuilder();
        sb.append(HEADER_V2).append(escape(normalizeKey(key))).append('\n');
        if (blocks != null) {
            for (Block b : blocks) {
                if (b == null || b.raw.isEmpty()) continue;
                sb.append(b.kind).append('\t').append(b.top).append('\t').append(escape(b.raw)).append('\n');
            }
        }
        return sb.toString();
    }

    public static List<Block> deserialize(String content, String expectedKey) {
        if (content == null || content.isEmpty()) return null;
        String[] lines = content.split("\n", -1);
        if (lines.length == 0) return null;
        String first = lines[0];
        boolean v2;
        String expectedNorm = normalizeKey(expectedKey);
        if (first.startsWith(HEADER_V2)) {
            v2 = true;
            String actual = unescape(first.substring(HEADER_V2.length()));
            if (!expectedNorm.equals(actual)) return null;
        } else if (first.startsWith(HEADER_V1)) {
            v2 = false;
            String actual = first.substring(HEADER_V1.length());
            if (!expectedNorm.equals(actual)) return null;
        } else {
            return null;
        }
        List<Block> out = new ArrayList<>();
        for (int i = 1; i < lines.length; i++) {
            String line = lines[i];
            if (line.isEmpty()) continue;
            String[] parts = line.split("\t", 3);
            try {
                if (parts.length >= 3) {
                    int kind = Integer.parseInt(parts[0]);
                    int top = 0;
                    try { top = Integer.parseInt(parts[1]); } catch (NumberFormatException ignored) {}
                    String raw = v2 ? unescape(parts[2]) : parts[2];
                    if (!raw.isEmpty()) out.add(new Block(kind, raw, top));
                } else if (parts.length == 2) {
                    int kind = Integer.parseInt(parts[0]);
                    String raw = v2 ? unescape(parts[1]) : parts[1];
                    if (!raw.isEmpty()) out.add(new Block(kind, raw, 0));
                }
            } catch (NumberFormatException ignored) {}
        }
        return out.isEmpty() ? null : out;
    }

    public static boolean saveToFile(File target, String key, List<Block> blocks) {
        if (target == null) return false;
        File parent = target.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        File tmp = new File(parent, target.getName() + ".tmp");
        FileOutputStream os = null;
        try {
            os = new FileOutputStream(tmp);
            os.write(serialize(key, blocks).getBytes(StandardCharsets.UTF_8));
            os.flush();
            os.close();
            os = null;
            if (!tmp.renameTo(target)) {
                if (target.exists()) target.delete();
                return tmp.renameTo(target);
            }
            return true;
        } catch (Throwable ignored) {
            if (tmp.exists()) tmp.delete();
            return false;
        } finally {
            if (os != null) {
                try { os.close(); } catch (Throwable ignored) {}
            }
        }
    }

    public static List<Block> loadFromFile(File target, String expectedKey) {
        if (target == null || !target.exists() || target.length() < 4) return null;
        BufferedReader br = null;
        try {
            br = new BufferedReader(new InputStreamReader(new FileInputStream(target), StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            String line;
            boolean first = true;
            while ((line = br.readLine()) != null) {
                if (!first) sb.append('\n');
                sb.append(line);
                first = false;
            }
            return deserialize(sb.toString(), expectedKey);
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (br != null) {
                try { br.close(); } catch (Throwable ignored) {}
            }
        }
    }

    /**
     * Merges a newly observed scrolled window into an existing block sequence.
     * Uses largest suffix-prefix overlap alignment so scrolled overlaps are not
     * duplicated while legitimate repeated messages elsewhere in the conversation
     * are preserved intact.
     */
    public static List<Block> mergePageWindow(List<Block> existing, List<Block> window) {
        List<Block> result = new ArrayList<>();
        if (existing != null) result.addAll(existing);
        if (window == null || window.isEmpty()) return result;
        if (result.isEmpty()) {
            result.addAll(window);
            return result;
        }

        // Fast path: if the entire window already appears contiguously at the tail.
        int maxOverlap = Math.min(result.size(), window.size());
        if (window.size() <= result.size()) {
            for (int start = result.size() - window.size(); start >= Math.max(0, result.size() - window.size() - 60); start--) {
                boolean allMatch = true;
                for (int j = 0; j < window.size(); j++) {
                    if (!result.get(start + j).sameContent(window.get(j))) {
                        allMatch = false;
                        break;
                    }
                }
                if (allMatch) {
                    return result;
                }
            }
        }

        int bestOverlap = 0;
        for (int len = maxOverlap; len >= 1; len--) {
            boolean match = true;
            int base = result.size() - len;
            for (int i = 0; i < len; i++) {
                if (!result.get(base + i).sameContent(window.get(i))) {
                    match = false;
                    break;
                }
            }
            if (match) {
                bestOverlap = len;
                break;
            }
        }

        for (int i = bestOverlap; i < window.size(); i++) {
            result.add(window.get(i));
        }
        return result;
    }

    private static String normalizeKey(String key) {
        if (key == null) return "";
        return key.replace("\n", " ").replace("\r", " ");
    }
}
