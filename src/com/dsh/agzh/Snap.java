package com.dsh.agzh;

import android.graphics.Rect;

import java.util.ArrayList;
import java.util.List;

/** 正版界面的节点快照（无障碍树拍平）。 */
public class Snap {
    public static class N {
        public int parent = -1;
        public int depth;
        public String text = "";
        public String desc = "";
        public String cls = "";
        public boolean clickable;
        public boolean checked;
        public boolean editable;
        public boolean scrollable;
        public Rect bounds = new Rect();
    }

    public boolean hasTarget;
    public final List<N> nodes = new ArrayList<>();

    public N findText(String t) {
        for (N n : nodes) if (t.equals(n.text)) return n;
        return null;
    }

    public N findTextContaining(String t) {
        for (N n : nodes) if (n.text != null && n.text.contains(t)) return n;
        return null;
    }

    public N findTextStarting(String prefix) {
        for (N n : nodes) if (n.text != null && n.text.startsWith(prefix)) return n;
        return null;
    }

    public N findDesc(String d) {
        for (N n : nodes) if (d.equals(n.desc)) return n;
        return null;
    }

    public N findDescStarting(String d) {
        for (N n : nodes) if (n.desc != null && n.desc.startsWith(d)) return n;
        return null;
    }

    /** 最近的（可以是自己）可点击祖先下标；没有则 -1。 */
    public int clickOwner(int idx) {
        int cur = idx;
        for (int k = 0; cur >= 0 && k < 40; k++) {
            N n = nodes.get(cur);
            if (n.clickable) return cur;
            cur = n.parent;
        }
        return -1;
    }

    /** 取一个可点击节点及其子树里的第一个文字/描述。 */
    public String labelOf(int idx) {
        if (idx < 0 || idx >= nodes.size()) return "";
        N n = nodes.get(idx);
        if (n.text != null && n.text.length() > 0) return n.text;
        if (n.desc != null && n.desc.length() > 0) return n.desc;
        for (int i = idx + 1; i < nodes.size(); i++) {
            int cur = i;
            boolean inside = false;
            while (cur >= 0) {
                if (cur == idx) { inside = true; break; }
                cur = nodes.get(cur).parent;
            }
            if (!inside) break;
            N m = nodes.get(i);
            if (m.text != null && m.text.length() > 0) return m.text;
            if (m.desc != null && m.desc.length() > 0) return m.desc;
        }
        return "";
    }

    /** 一个节点下所有文字，用分隔符连起来（最多 80 字）。 */
    public String allTextOf(int idx) {
        StringBuilder sb = new StringBuilder();
        if (idx < 0 || idx >= nodes.size()) return "";
        for (int i = idx; i < nodes.size(); i++) {
            int cur = i;
            boolean inside = false;
            while (cur >= 0) {
                if (cur == idx) { inside = true; break; }
                cur = nodes.get(cur).parent;
            }
            if (!inside) break;
            N m = nodes.get(i);
            if (m.text != null && m.text.length() > 0) {
                if (sb.length() > 0) sb.append(' ');
                sb.append(m.text);
                if (sb.length() > 80) break;
            }
        }
        return sb.toString();
    }

    public String signature() {
        StringBuilder sb = new StringBuilder();
        sb.append(hasTarget ? "1" : "0");
        for (N n : nodes) {
            if (n.text.length() > 0 || n.desc.length() > 0 || n.editable) {
                sb.append('|').append(n.bounds.top).append(',').append(n.bounds.left)
                  .append(',').append(n.bounds.bottom).append(',').append(n.bounds.right)
                  .append(':').append(n.text).append(':').append(n.desc)
                  .append(n.editable ? ":E" : "");
            }
        }
        return sb.toString();
    }
}
