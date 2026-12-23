package com.dsh.agzh;

import android.graphics.Rect;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Pure-Java screen classification, header/project detection, block extraction,
 * and conversation translation safety filter derived from {@link Snap}.
 */
public final class PageAnalyzer {
    public static final int PAGE_HOME = 1;
    public static final int PAGE_NEW_RUN = 2;
    public static final int PAGE_CONVERSATION = 3;
    public static final int PAGE_SETTINGS = 4;
    public static final int PAGE_GENERIC = 5;
    public static final int PAGE_SHEET = 6;
    public static final int PAGE_POPUP = 7;

    public static final Pattern TIME_PAT = Pattern.compile(
            "^\\d+\\s*(秒|秒钟|分钟|小时|天|周|个月|年).*|^(刚刚|刚刚前|now)$|^\\d+.*前$|^\\d+[smhdwy]$"
    );

    private static final String[] UI_STATUS_PREFIXES = {
            "Worked for ",
            "Thought for ",
            "Allow the agent to ",
            "Allow agent access to ",
            "Send input to command ",
            "Input Requested by ",
            "Working directory: ",
            "Permission: ",
            "Query: ",
            "Used ",
            "Showing first ",
            "Showing the first ",
            "Morning,",
            "Afternoon,",
            "Evening,",
            "Failed to ",
            "Remote Control ",
            "Device access was revoked",
            "Permission denied for ",
            "This computer ",
            "Sandbox port preview requires ",
            "Hosted remote agents are disabled",
            "Live Voice is not supported",
            "Your sign-in needs an update",
            "Voice is not available in your location",
            "Cloud is disabled:",
            "You can attach up to ",
            "Plugin is disabled",
            "Plugin requires setup",
            "Skill installed:",
            "Plugin installed:",
            "Signed in:"
    };

    private static final Set<String> UI_STATUS_EXACT = new HashSet<>();

    static {
        String[] exact = {
                "Thought",
                "Thinking",
                "Thinking…",
                "Thinking...",
                "Compacting",
                "Responding",
                "Running tool",
                "Model unavailable, retrying",
                "File Access Request",
                "Command Approval Required",
                "Command Input Required",
                "MCP Tool Approval",
                "Approval Required",
                "Input Requested",
                "Questions from Agent",
                "Administrator access (UAC)",
                "Run terminal command?",
                "Allow the agent to access this file?",
                "Allow agent access to this path?",
                "Allow this time",
                "Yes, allow this time",
                "Yes, always allow",
                "Always allow in this conversation",
                "Review or edit command before running",
                "Edit command before running...",
                "Provide stdin input for the running process",
                "Provide or confirm stdin input for the running process",
                "Enter stdin input...",
                "Select an option or write in your own answer",
                "Choose a permission scope or write in instructions to deny",
                "Tell the agent what to do instead...",
                "Tell the agent what to do instead…",
                "Approve this action or provide instructions to deny",
                "Optional reason if denying...",
                "Write your answer...",
                "The agent needs additional details to continue",
                "The skill is now available",
                "Its customizations are now available",
                "The conversation is still starting.",
                "No repositories",
                "Computer is offline.",
                "Computer is no longer available.",
                "Offline",
                "Paused",
                "Unavailable",
                "Disabled",
                "Canceled",
                "Operation canceled",
                "Revoked",
                "Removed",
                "Suspended"
        };
        Collections.addAll(UI_STATUS_EXACT, exact);
    }

    public static final class BlockRow {
        public final int kind;
        public final int top;
        public final String title;
        public final String time;
        public int bottom;
        public String label = "";
        public String clickAnchor = "";
        public String right = "";
        public boolean checked;
        public boolean chevron;
        public boolean icon;

        public BlockRow(int kind, int top, String title, String time) {
            this.kind = kind;
            this.top = top;
            this.title = title;
            this.time = time;
            this.label = title;
            this.clickAnchor = title;
        }
    }

    private PageAnalyzer() {}

    public static int detect(Snap s) {
        if (s == null || s.nodes.isEmpty()) return PAGE_GENERIC;
        if (isPopup(s)) return PAGE_POPUP;
        if (sheetTop(s) >= 0) return PAGE_SHEET;
        if (s.findTextContaining("Ask anything, or start a run") != null) return PAGE_HOME;
        if (s.findTextStarting("New on ") != null) return PAGE_HOME;
        if (s.findText("All devices") != null) return PAGE_HOME;
        if (s.findText("What should we work on?") != null) return PAGE_NEW_RUN;
        if (s.findDesc("Send prompt") != null && s.findDesc("Close") != null) return PAGE_NEW_RUN;
        if (s.findText("Steer or ask") != null) return PAGE_CONVERSATION;
        if (s.findDesc("Back") != null && s.findDesc("More options") != null) return PAGE_CONVERSATION;
        if (s.findText("Settings") != null) return PAGE_SETTINGS;
        return PAGE_GENERIC;
    }

    public static boolean isPopup(Snap s) {
        return isPopup(s, 636, 1400);
    }

    public static boolean isPopup(Snap s, int displayW, int displayH) {
        if (s == null || s.nodes.isEmpty()) return false;
        Rect r = s.nodes.get(0).bounds;
        int w = r.width();
        int h = r.height();
        if (w <= 0 || h <= 0) return false;
        int dw = displayW > 0 ? displayW : 636;
        int dh = displayH > 0 ? displayH : 1400;
        // Scale-independent check: smaller than the full display in at least one dimension,
        // and clearly larger than a tiny icon/toast badge.
        boolean largeEnough = w >= dw * 10 / 100 && h >= dh * 4 / 100;
        boolean notFullScreen = w < dw * 94 / 100 && h < dh * 93 / 100;
        return largeEnough && notFullScreen;
    }

    public static int topLimit(Snap s) {
        Rect r = (s == null || s.nodes.isEmpty()) ? new Rect(0, 0, 636, 1400) : s.nodes.get(0).bounds;
        return r.top + r.height() * 110 / 1400;
    }

    public static int bottomLimit(Snap s) {
        Rect r = (s == null || s.nodes.isEmpty()) ? new Rect(0, 0, 636, 1400) : s.nodes.get(0).bounds;
        return r.top + r.height() * 1270 / 1400;
    }

    public static boolean insideScrollable(Snap s, int idx) {
        int cur = s.nodes.get(idx).parent;
        for (int k = 0; cur >= 0 && k < 80; k++) {
            if (s.nodes.get(cur).scrollable) return true;
            cur = s.nodes.get(cur).parent;
        }
        return false;
    }

    public static String headerTitle(Snap s) {
        if (s == null || s.nodes.isEmpty()) return null;
        int tLim = topLimit(s);
        int best = -1, bestTop = Integer.MAX_VALUE;
        for (int i = 0; i < s.nodes.size(); i++) {
            Snap.N n = s.nodes.get(i);
            if (n.text == null || n.text.trim().isEmpty()) continue;
            if (n.bounds.top < 0 || n.bounds.bottom > tLim + 12) continue;
            if (insideScrollable(s, i)) continue;
            String t = n.text.trim();
            if (t.equals("Steer or ask") || t.equals("引导或提问")) continue;
            if (TIME_PAT.matcher(t).matches()) continue;
            if (n.bounds.top < bestTop) {
                best = i;
                bestTop = n.bounds.top;
            }
        }
        return best >= 0 ? s.nodes.get(best).text.trim() : null;
    }

    public static int sheetTop(Snap s) {
        if (s == null || s.nodes.isEmpty()) return -1;
        Rect rootR = s.nodes.get(0).bounds;
        int w = rootR.width(), h = rootR.height();
        if (w <= 0 || h <= 0) return -1;
        for (Snap.N n : s.nodes) {
            if (n.desc == null || n.desc.isEmpty()) continue;
            String d = n.desc.toLowerCase();
            if (n.clickable && n.bounds.top <= rootR.top + 8
                    && n.bounds.bottom < rootR.bottom - h / 10
                    && n.bounds.width() >= w * 9 / 10
                    && n.bounds.height() > h / 20
                    && (d.contains("sheet") || d.contains("工作表"))) {
                return n.bounds.bottom;
            }
        }
        for (Snap.N n : s.nodes) {
            if (n.desc == null || n.desc.isEmpty()) continue;
            String d = n.desc;
            if (d.contains("拖动手柄") || d.toLowerCase().contains("drag handle")) {
                int cur = n.parent, top = n.bounds.top;
                for (int k = 0; cur >= 0 && k < 40; k++) {
                    Snap.N p = s.nodes.get(cur);
                    if (p.bounds.top < n.bounds.top && p.bounds.width() >= w * 8 / 10) {
                        top = p.bounds.top;
                        break;
                    }
                    cur = p.parent;
                }
                return top;
            }
        }
        return -1;
    }

    public static String pageKey(Snap s, int page) {
        if (page == PAGE_CONVERSATION) {
            String title = headerTitle(s);
            if (title == null || title.isEmpty()) title = "对话";
            return "c:" + title;
        }
        if (page >= PAGE_SETTINGS) {
            if (s.findText("Settings") != null) return "g:Settings";
            String t = headerTitle(s);
            if (t != null && !t.isEmpty()) return "g:" + t;
            return "g:" + page;
        }
        return "";
    }

    /**
     * Dynamically finds the project selector pill text on the New Run page.
     * Falls back to "No project" if the pill cannot be located.
     */
    public static String findCurrentProjectLabel(Snap s) {
        if (s == null || s.nodes.isEmpty()) return "No project";
        if (s.findText("No project") != null) return "No project";
        Rect rootR = s.nodes.get(0).bounds;
        int h = rootR.height() > 0 ? rootR.height() : 1400;
        int w = rootR.width() > 0 ? rootR.width() : 636;
        // Locate composer boundary (editable node or "Ask anything" / prompt area)
        int composerTop = rootR.top + h * 75 / 100;
        for (Snap.N n : s.nodes) {
            if (n.editable && n.bounds.top > rootR.top + h * 40 / 100) {
                composerTop = n.bounds.top;
                break;
            }
        }
        int bestIdx = -1;
        int bestTop = -1;
        for (int i = 0; i < s.nodes.size(); i++) {
            Snap.N n = s.nodes.get(i);
            if (!n.clickable) continue;
            if (n.bounds.bottom <= composerTop + 8 && n.bounds.top >= composerTop - h * 15 / 100
                    && n.bounds.left < w / 2 && n.bounds.width() > w / 10 && n.bounds.width() < w * 8 / 10) {
                String label = s.labelOf(i);
                if (label != null && !label.trim().isEmpty()
                        && !label.equals("Close") && !label.equals("What should we work on?")
                        && !label.startsWith("Model:")) {
                    if (n.bounds.top > bestTop) {
                        bestTop = n.bounds.top;
                        bestIdx = i;
                    }
                }
            }
        }
        if (bestIdx >= 0) {
            String l = s.labelOf(bestIdx).trim();
            if (!l.isEmpty()) return l;
        }
        return "No project";
    }

    /** Finds the Home screen bottom "new run" button label ("New on <device>" or "Ask anything, or start a run"). */
    public static String findHomeNewButtonLabel(Snap s) {
        if (s == null) return "Ask anything, or start a run";
        Snap.N n = s.findTextStarting("New on ");
        if (n != null && n.text != null && !n.text.trim().isEmpty()) return n.text.trim();
        n = s.findTextContaining("Ask anything, or start a run");
        if (n != null && n.text != null && !n.text.trim().isEmpty()) return n.text.trim();
        return "Ask anything, or start a run";
    }

    /** Finds the Home screen top device-selector pill label (e.g. "admin-fie..." or "All devices"). */
    public static String findHomeDeviceLabel(Snap s) {
        if (s == null || s.nodes.isEmpty()) return "All devices";
        if (s.findText("All devices") != null) return "All devices";
        Rect rootR = s.nodes.get(0).bounds;
        int w = rootR.width() > 0 ? rootR.width() : 636;
        int tLim = topLimit(s);
        for (int i = 0; i < s.nodes.size(); i++) {
            Snap.N n = s.nodes.get(i);
            if (!n.clickable) continue;
            if (n.bounds.top >= rootR.top && n.bounds.bottom <= tLim + 24
                    && n.bounds.left > w / 10 && n.bounds.right < w * 75 / 100
                    && n.bounds.width() > w / 6) {
                String label = s.labelOf(i);
                if (label != null && !label.trim().isEmpty()
                        && !label.equals("View options") && !label.equals("Settings")) {
                    return label.trim();
                }
            }
        }
        return "All devices";
    }

    /**
     * Dynamically finds the optional device selector pill shown next to the project pill
     * above the composer on the New Run screen. Returns null if only one pill is present.
     */
    public static String findNewRunDeviceLabel(Snap s) {
        if (s == null || s.nodes.isEmpty()) return null;
        Rect rootR = s.nodes.get(0).bounds;
        int h = rootR.height() > 0 ? rootR.height() : 1400;
        int w = rootR.width() > 0 ? rootR.width() : 636;
        int composerTop = rootR.top + h * 75 / 100;
        for (Snap.N n : s.nodes) {
            if (n.editable && n.bounds.top > rootR.top + h * 30 / 100) {
                composerTop = n.bounds.top;
                break;
            }
        }
        List<int[]> pills = new ArrayList<>();
        for (int i = 0; i < s.nodes.size(); i++) {
            Snap.N n = s.nodes.get(i);
            if (!n.clickable) continue;
            if (n.bounds.bottom <= composerTop + 8 && n.bounds.top >= composerTop - h * 18 / 100
                    && n.bounds.width() > w / 10 && n.bounds.width() < w * 65 / 100) {
                String label = s.labelOf(i);
                if (label != null && !label.trim().isEmpty()
                        && !label.equals("Close") && !label.equals("What should we work on?")
                        && !label.startsWith("Model:")) {
                    pills.add(new int[]{i, n.bounds.left});
                }
            }
        }
        if (pills.size() < 2) return null;
        Collections.sort(pills, new Comparator<int[]>() {
            @Override public int compare(int[] a, int[] b) { return Integer.compare(a[1], b[1]); }
        });
        String leftLabel = s.labelOf(pills.get(0)[0]);
        return leftLabel == null || leftLabel.trim().isEmpty() ? null : leftLabel.trim();
    }

    /**
     * Finds the first matching accessibility description/text in {@link Snap}
     * from a list of candidate prefixes/substrings (case-insensitive).
     */
    public static String findActionLabel(Snap s, String... keywords) {
        if (s == null || keywords == null) return null;
        for (String kw : keywords) {
            String low = kw.toLowerCase();
            for (Snap.N n : s.nodes) {
                if (n.desc != null && n.desc.toLowerCase().contains(low)) {
                    return n.desc;
                }
            }
            for (Snap.N n : s.nodes) {
                if (n.text != null && n.text.toLowerCase().contains(low)) {
                    return n.text;
                }
            }
        }
        return null;
    }

    /**
     * Returns true when a conversation block should be passed through the UI dictionary.
     * User messages (kind == 2) are never translated; clickable controls (kind == 1)
     * are translated unless they look like file paths/commands; plain body text (kind == 0)
     * is only translated when it matches known UI status/approval/time patterns, preventing
     * accidental translation of code snippets and English assistant replies.
     */
    public static boolean shouldTranslateConversationText(int kind, String raw) {
        if (raw == null) return false;
        String t = raw.trim();
        if (t.isEmpty()) return false;
        if (kind == 2) return false; // User message bubble: never translate
        if (kind == 1) {
            return !looksLikeCodeOrPath(t);
        }
        // kind == 0: plain non-clickable block in conversation
        if (TIME_PAT.matcher(t).matches()) return true;
        if (UI_STATUS_EXACT.contains(t)) return true;
        for (String prefix : UI_STATUS_PREFIXES) {
            if (t.startsWith(prefix)) return true;
        }
        // Step/plural/summary status lines emitted by Antigravity UI
        if (t.matches("^\\d+/\\d+ steps?.*")
                || t.matches("^\\d+ background tasks?$")
                || t.matches("^\\d+ steps? (skipped|in progress)$")
                || t.matches("^\\d+ subagents? (running|needs? approval)$")
                || t.matches("^Thought \\(\\d+ steps?\\)$")
                || t.matches("^.+ · \\d+ failed$")) {
            return true;
        }
        return false;
    }

    public static boolean looksLikeCodeOrPath(String s) {
        if (s == null || s.isEmpty()) return false;
        if (s.indexOf('\n') >= 0 && (s.contains("{") || s.contains(";") || s.contains("def ") || s.contains("function "))) {
            return true;
        }
        if (s.startsWith("/") || s.startsWith("./") || s.startsWith("../") || s.startsWith("http://") || s.startsWith("https://")) {
            return true;
        }
        if (s.matches("^[A-Za-z]:\\\\.*")) return true;
        return false;
    }

    public static List<BlockRow> extractBlocks(Snap s, int page, int tLim, int bLim, String title) {
        List<BlockRow> items = new ArrayList<>();
        if (s == null || s.nodes.isEmpty()) return items;
        Set<Integer> handledOwner = new HashSet<>();
        if (page == PAGE_CONVERSATION) {
            int rootW = s.nodes.get(0).bounds.width();
            if (rootW <= 0) rootW = 636;
            int headerCut = Math.max(90, s.nodes.get(0).bounds.top + s.nodes.get(0).bounds.height() * 90 / 1400);
            for (int i = 0; i < s.nodes.size(); i++) {
                Snap.N n = s.nodes.get(i);
                String t = n.text;
                if (t == null || t.isEmpty()) continue;
                if (n.bounds.top >= bLim || n.bounds.bottom <= headerCut) continue;
                if (t.equals("Steer or ask") || t.equals("引导或提问")) continue;
                if (t.equals(title)) continue;
                int owner = s.clickOwner(i);
                boolean userMsg = n.bounds.left >= rootW * 2 / 10
                        && n.bounds.right >= rootW * 8 / 10;
                int kind = userMsg ? 2 : (owner >= 0 ? 1 : 0);
                items.add(new BlockRow(kind, n.bounds.top, t, owner >= 0 ? "1" : ""));
            }
        } else {
            for (int i = 0; i < s.nodes.size(); i++) {
                Snap.N n = s.nodes.get(i);
                if (n.bounds.top < tLim || n.bounds.bottom > bLim) continue;
                int owner = s.clickOwner(i);
                if (owner >= 0) {
                    if (!handledOwner.add(owner)) continue;
                    String label = null, value = null;
                    for (int j = owner; j < s.nodes.size(); j++) {
                        int cur = j;
                        boolean inside = false;
                        while (cur >= 0) {
                            if (cur == owner) { inside = true; break; }
                            cur = s.nodes.get(cur).parent;
                        }
                        if (!inside) break;
                        Snap.N m = s.nodes.get(j);
                        if (m.text != null && !m.text.trim().isEmpty()) {
                            if (label == null) label = m.text.trim();
                            else if (value == null) value = m.text.trim();
                        }
                    }
                    if (label == null || label.isEmpty()) continue;
                    String raw = value != null ? label + "\u0001" + value : label;
                    items.add(new BlockRow(1, n.bounds.top, raw, ""));
                } else if (n.text != null && !n.text.isEmpty()) {
                    items.add(new BlockRow(0, n.bounds.top, n.text, ""));
                }
            }
        }
        Collections.sort(items, new Comparator<BlockRow>() {
            @Override public int compare(BlockRow a, BlockRow b) { return a.top - b.top; }
        });
        return items;
    }

    /** Extracts clickable rows from a popup window, keeping the first child text as clickAnchor. */
    public static List<BlockRow> extractPopupRows(Snap s) {
        List<BlockRow> rows = new ArrayList<>();
        if (s == null || s.nodes.isEmpty()) return rows;
        for (int i = 0; i < s.nodes.size(); i++) {
            Snap.N n = s.nodes.get(i);
            if (!n.clickable) continue;
            StringBuilder sb = new StringBuilder();
            String firstAnchor = null;
            for (int j = i; j < s.nodes.size(); j++) {
                int cur = j;
                boolean inside = false;
                while (cur >= 0) {
                    if (cur == i) { inside = true; break; }
                    cur = s.nodes.get(cur).parent;
                }
                if (!inside) break;
                Snap.N m = s.nodes.get(j);
                if (m.text != null) {
                    String mt = m.text.trim();
                    if (!mt.isEmpty()) {
                        if (firstAnchor == null) firstAnchor = mt;
                        if (sb.length() > 0) sb.append(' ');
                        sb.append(mt);
                    }
                }
            }
            if (sb.length() == 0) {
                if (n.desc != null && !n.desc.trim().isEmpty()) {
                    String d = n.desc.trim();
                    BlockRow r = new BlockRow(1, n.bounds.top, d, d);
                    r.bottom = n.bounds.bottom;
                    r.clickAnchor = d;
                    rows.add(r);
                }
                continue;
            }
            BlockRow r = new BlockRow(1, n.bounds.top, sb.toString(), sb.toString());
            r.bottom = n.bounds.bottom;
            r.clickAnchor = firstAnchor != null ? firstAnchor : sb.toString();
            rows.add(r);
        }
        if (rows.isEmpty()) {
            for (Snap.N n : s.nodes) {
                if (n.text != null && !n.text.trim().isEmpty()) {
                    String t = n.text.trim();
                    BlockRow r = new BlockRow(0, n.bounds.top, t, t);
                    r.clickAnchor = t;
                    rows.add(r);
                }
            }
        }
        Collections.sort(rows, new Comparator<BlockRow>() {
            @Override public int compare(BlockRow a, BlockRow b) { return a.top - b.top; }
        });
        return rows;
    }
}
