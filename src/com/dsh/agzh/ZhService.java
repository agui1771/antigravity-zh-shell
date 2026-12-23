package com.dsh.agzh;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.accessibilityservice.GestureDescription;
import android.content.Context;
import android.graphics.Path;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.util.SparseArray;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.ArrayList;
import java.util.List;

/**
 * 中文壳的无障碍桥：读虚拟屏上正版的节点树，并把壳的操作映射成正版上的点击/输入/滚动。
 * v0.2.0 安全与稳定性加固：
 *  - 移除无权限保护的全局调试广播与外部存储转储
 *  - 修复 findLabel/findEditable/findScrollable 的 Use-After-Recycle 缺陷
 *  - 优先选取目标包最顶层/聚焦窗口（解决弹出菜单错读底层主窗口）
 *  - 返回操作仅作用于虚拟屏，绝不误触发物理主屏 MainActivity 退出
 */
public class ZhService extends AccessibilityService {
    private static final String TAG = "AgZh";
    public static final String TARGET = "com.google.android.apps.antigravity";
    public static volatile ZhService INSTANCE;
    public volatile long lastEventAt;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        INSTANCE = this;
        try {
            AccessibilityServiceInfo info = getServiceInfo();
            if (info != null) {
                info.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                        | AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
                        | AccessibilityEvent.TYPE_WINDOWS_CHANGED
                        | AccessibilityEvent.TYPE_VIEW_SCROLLED;
                info.feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC;
                info.flags = AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
                        | AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;
                info.notificationTimeout = 40;
                if (info.packageNames == null || info.packageNames.length == 0) {
                    info.packageNames = new String[]{TARGET};
                }
                setServiceInfo(info);
            }
        } catch (Throwable t) {
            Log.e(TAG, "setServiceInfo", t);
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) return;
        CharSequence pkg = event.getPackageName();
        if (pkg != null && !TARGET.contentEquals(pkg)) return;
        lastEventAt = System.currentTimeMillis();
    }

    @Override
    public void onInterrupt() {}

    @Override
    public void onDestroy() {
        if (INSTANCE == this) INSTANCE = null;
        super.onDestroy();
    }

    public static ZhService get() {
        return INSTANCE;
    }

    /** 在指定虚拟屏上点一下（手势注入）。 */
    public boolean tapDisplay(int x, int y, int displayId) {
        if (displayId <= 0) return false;
        try {
            Path p = new Path();
            p.moveTo(x, y);
            GestureDescription.Builder b = new GestureDescription.Builder();
            b.addStroke(new GestureDescription.StrokeDescription(p, 0, 60));
            if (Build.VERSION.SDK_INT >= 30) b.setDisplayId(displayId);
            boolean ok = dispatchGesture(b.build(), null, null);
            Log.i(TAG, "tap " + x + "," + y + " d" + displayId + " -> " + ok);
            return ok;
        } catch (Throwable t) {
            Log.e(TAG, "tapDisplay", t);
            return false;
        }
    }

    // ---------------- 读 ----------------

    private List<AccessibilityWindowInfo> allWindows() {
        List<AccessibilityWindowInfo> out = new ArrayList<>();
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                SparseArray<List<AccessibilityWindowInfo>> m = getWindowsOnAllDisplays();
                if (m != null) {
                    for (int i = 0; i < m.size(); i++) {
                        List<AccessibilityWindowInfo> l = m.valueAt(i);
                        if (l != null) out.addAll(l);
                    }
                }
            }
        } catch (Throwable ignored) {}
        if (out.isEmpty()) {
            try {
                List<AccessibilityWindowInfo> w = getWindows();
                if (w != null) out.addAll(w);
            } catch (Throwable ignored) {}
        }
        return out;
    }

    private static final class TargetWindow {
        final AccessibilityNodeInfo root;
        final int displayId;

        TargetWindow(AccessibilityNodeInfo root, int displayId) {
            this.root = root;
            this.displayId = displayId;
        }
    }

    private int windowDisplayId(AccessibilityWindowInfo w) {
        if (w == null) return -1;
        if (Build.VERSION.SDK_INT >= 30) {
            try { return w.getDisplayId(); } catch (Throwable ignored) {}
        }
        return -1;
    }

    private TargetWindow findTargetWindow() {
        AccessibilityNodeInfo bestRoot = null;
        int bestDisplayId = -1;
        int bestScore = Integer.MIN_VALUE;
        try {
            List<AccessibilityWindowInfo> wins = allWindows();
            for (AccessibilityWindowInfo w : wins) {
                AccessibilityNodeInfo r = null;
                try { r = w.getRoot(); } catch (Throwable ignored) {}
                if (r == null) continue;
                CharSequence p = null;
                try { p = r.getPackageName(); } catch (Throwable ignored) {}
                if (p == null || !TARGET.contentEquals(p)) {
                    safeRecycle(r);
                    continue;
                }
                int dispId = windowDisplayId(w);
                int layer = 0;
                boolean focused = false;
                boolean active = false;
                try { layer = w.getLayer(); } catch (Throwable ignored) {}
                try { focused = w.isFocused(); } catch (Throwable ignored) {}
                try { active = w.isActive(); } catch (Throwable ignored) {}
                // Prefer virtual display (>0), then focused/active window, then highest layer (popups/dialogs on top).
                int score = (dispId > 0 ? 100000 : 0)
                        + (focused ? 10000 : 0)
                        + (active ? 2000 : 0)
                        + Math.min(layer, 999);
                if (score > bestScore) {
                    safeRecycle(bestRoot);
                    bestRoot = r;
                    bestDisplayId = dispId;
                    bestScore = score;
                } else {
                    safeRecycle(r);
                }
            }
        } catch (Throwable ignored) {}
        return bestRoot != null ? new TargetWindow(bestRoot, bestDisplayId) : null;
    }

    private AccessibilityNodeInfo findTargetRoot() {
        TargetWindow tw = findTargetWindow();
        return tw != null ? tw.root : null;
    }

    public int getTargetDisplayId() {
        TargetWindow tw = findTargetWindow();
        if (tw == null) return -1;
        int disp = tw.displayId;
        safeRecycle(tw.root);
        return disp;
    }

    /** 拍一张正版当前界面的节点快照（虚拟屏上的窗口也能读到）。 */
    public Snap snapshot() {
        Snap s = new Snap();
        AccessibilityNodeInfo root = findTargetRoot();
        if (root == null) return s;
        s.hasTarget = true;
        try {
            walk(root, s, -1, 0);
        } catch (Throwable t) {
            Log.e(TAG, "snapshot", t);
        } finally {
            safeRecycle(root);
        }
        return s;
    }

    private void walk(AccessibilityNodeInfo n, Snap s, int parent, int depth) {
        if (n == null || depth > 80 || s.nodes.size() > 1200) return;
        int idx = s.nodes.size();
        Snap.N sn = new Snap.N();
        sn.parent = parent;
        sn.depth = depth;
        try {
            CharSequence t = n.getText();
            if (t != null) sn.text = t.toString();
            CharSequence d = n.getContentDescription();
            if (d != null) sn.desc = d.toString();
            CharSequence c = n.getClassName();
            if (c != null) sn.cls = c.toString();
            sn.clickable = n.isClickable();
            try { sn.checked = n.isChecked(); } catch (Throwable ignored) {}
            sn.editable = n.isEditable();
            sn.scrollable = n.isScrollable();
            n.getBoundsInScreen(sn.bounds);
        } catch (Throwable ignored) {}
        s.nodes.add(sn);
        int cnt = 0;
        try { cnt = n.getChildCount(); } catch (Throwable ignored) {}
        for (int i = 0; i < cnt; i++) {
            AccessibilityNodeInfo ch = null;
            try {
                ch = n.getChild(i);
                walk(ch, s, idx, depth + 1);
            } catch (Throwable ignored) {
            } finally {
                safeRecycle(ch);
            }
        }
    }

    // ---------------- 写（映射到正版） ----------------

    public boolean clickByLabel(String q) {
        if (q == null || q.isEmpty()) return false;
        AccessibilityNodeInfo root = findTargetRoot();
        if (root == null) return false;
        AccessibilityNodeInfo hit = null;
        try {
            hit = findLabel(root, q, true);
            if (hit == null) hit = findLabel(root, q, false);
            if (hit == null) return false;

            boolean ok = clickSelfOrAncestor(hit, root);
            if (!ok) {
                AccessibilityNodeInfo cur = hit;
                boolean ownsCur = false;
                for (int i = 0; i < 8 && cur != null && !ok; i++) {
                    ok = clickFirstActionable(cur, 0);
                    if (!ok) {
                        AccessibilityNodeInfo next = null;
                        try { next = cur.getParent(); } catch (Throwable ignored) {}
                        if (ownsCur && cur != root) safeRecycle(cur);
                        cur = next;
                        ownsCur = (next != null && next != root);
                    }
                }
                if (ownsCur && cur != root) safeRecycle(cur);
            }
            Log.i(TAG, "click -> " + ok);
            return ok;
        } catch (Throwable t) {
            Log.e(TAG, "clickByLabel", t);
            return false;
        } finally {
            if (hit != null && hit != root) safeRecycle(hit);
            safeRecycle(root);
        }
    }

    public boolean clickFirstMatching(String... labels) {
        if (labels == null) return false;
        for (String l : labels) {
            if (l != null && !l.isEmpty() && clickByLabel(l)) return true;
        }
        return false;
    }

    private boolean clickSelfOrAncestor(AccessibilityNodeInfo hit, AccessibilityNodeInfo root) {
        AccessibilityNodeInfo cur = hit;
        boolean ownsCur = false;
        try {
            for (int up = 0; cur != null && up < 8; up++) {
                boolean clickable = false;
                try { clickable = cur.isClickable(); } catch (Throwable ignored) {}
                if (clickable) {
                    return cur.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                }
                AccessibilityNodeInfo next = null;
                try { next = cur.getParent(); } catch (Throwable ignored) {}
                if (ownsCur && cur != root) safeRecycle(cur);
                cur = next;
                ownsCur = (next != null && next != root);
            }
            return false;
        } finally {
            if (ownsCur && cur != root) safeRecycle(cur);
        }
    }

    /** 在子树里找第一个可点/可勾的节点点一下（有些行容器本身不标 clickable）。 */
    private boolean clickFirstActionable(AccessibilityNodeInfo n, int depth) {
        if (n == null || depth > 12) return false;
        try {
            String cls = n.getClassName() == null ? "" : n.getClassName().toString();
            boolean actionable = n.isClickable() || n.isCheckable()
                    || cls.endsWith("RadioButton") || cls.endsWith("Button")
                    || cls.endsWith("Switch") || cls.endsWith("CheckBox");
            if (actionable && n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
            int cnt = 0;
            try { cnt = n.getChildCount(); } catch (Throwable ignored) {}
            for (int i = 0; i < cnt; i++) {
                AccessibilityNodeInfo c = null;
                try {
                    c = n.getChild(i);
                    if (clickFirstActionable(c, depth + 1)) return true;
                } catch (Throwable ignored) {
                } finally {
                    safeRecycle(c);
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    /** 当前屏找不到就来回滚着找，找到再点（壳里缓存的节点可能已不在正版当前屏）。 */
    public boolean clickLabelWithScroll(String q) {
        if (q == null || q.isEmpty()) return false;
        if (clickByLabel(q)) return true;
        for (int i = 0; i < 12; i++) {
            if (!scrollForward()) break;
            try { Thread.sleep(240); } catch (Exception ignored) {}
            if (clickByLabel(q)) return true;
        }
        for (int i = 0; i < 16; i++) {
            if (!scrollBackward()) break;
            try { Thread.sleep(240); } catch (Exception ignored) {}
            if (clickByLabel(q)) return true;
        }
        return false;
    }

    /** Returns a live (unrecycled) node matching {@code q}; caller owns recycling if != root. */
    private AccessibilityNodeInfo findLabel(AccessibilityNodeInfo n, String q, boolean exact) {
        if (n == null) return null;
        try {
            CharSequence tc = n.getText();
            CharSequence dc = n.getContentDescription();
            String t = tc == null ? "" : tc.toString();
            String d = dc == null ? "" : dc.toString();
            boolean hit = exact ? (t.equals(q) || d.equals(q))
                    : (t.contains(q) || d.contains(q));
            if (hit) return n;
            int cnt = 0;
            try { cnt = n.getChildCount(); } catch (Throwable ignored) {}
            for (int i = 0; i < cnt; i++) {
                AccessibilityNodeInfo c = null;
                AccessibilityNodeInfo r = null;
                try {
                    c = n.getChild(i);
                    r = findLabel(c, q, exact);
                    if (r != null) return r;
                } catch (Throwable ignored) {
                } finally {
                    // Only recycle child when we are NOT returning it (or a descendant? wait: c is only returned if r == c).
                    if (c != null && c != r) safeRecycle(c);
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    /** 把文字写进正版当前界面的输入框。 */
    public boolean setText(String s) {
        AccessibilityNodeInfo root = findTargetRoot();
        if (root == null) return false;
        AccessibilityNodeInfo e = null;
        try {
            e = findEditable(root);
            if (e == null) return false;
            Bundle b = new Bundle();
            b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, s);
            boolean ok = e.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
            Log.i(TAG, "setText -> " + ok);
            return ok;
        } catch (Throwable t) {
            Log.e(TAG, "setText", t);
            return false;
        } finally {
            if (e != null && e != root) safeRecycle(e);
            safeRecycle(root);
        }
    }

    private AccessibilityNodeInfo findEditable(AccessibilityNodeInfo n) {
        if (n == null) return null;
        try {
            if (n.isEditable()) return n;
            int cnt = 0;
            try { cnt = n.getChildCount(); } catch (Throwable ignored) {}
            for (int i = 0; i < cnt; i++) {
                AccessibilityNodeInfo c = null;
                AccessibilityNodeInfo hit = null;
                try {
                    c = n.getChild(i);
                    hit = findEditable(c);
                    if (hit != null) return hit;
                } catch (Throwable ignored) {
                } finally {
                    if (c != null && c != hit) safeRecycle(c);
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    public boolean scrollForward() {
        return scroll(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
    }

    public boolean scrollBackward() {
        return scroll(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
    }

    private boolean scroll(int action) {
        AccessibilityNodeInfo root = findTargetRoot();
        if (root == null) return false;
        AccessibilityNodeInfo s = null;
        try {
            s = findScrollable(root);
            if (s == null) return false;
            boolean ok = s.performAction(action);
            Log.i(TAG, "scroll -> " + ok);
            return ok;
        } catch (Throwable ignored) {
            return false;
        } finally {
            if (s != null && s != root) safeRecycle(s);
            safeRecycle(root);
        }
    }

    private AccessibilityNodeInfo findScrollable(AccessibilityNodeInfo n) {
        if (n == null) return null;
        try {
            if (n.isScrollable() && n.isVisibleToUser()) return n;
            int cnt = 0;
            try { cnt = n.getChildCount(); } catch (Throwable ignored) {}
            for (int i = 0; i < cnt; i++) {
                AccessibilityNodeInfo c = null;
                AccessibilityNodeInfo hit = null;
                try {
                    c = n.getChild(i);
                    hit = findScrollable(c);
                    if (hit != null) return hit;
                } catch (Throwable ignored) {
                } finally {
                    if (c != null && c != hit) safeRecycle(c);
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    /**
     * 安全返回操作：仅针对虚拟屏上的正版应用执行返回，绝不向物理主屏发送 GLOBAL_ACTION_BACK
     * （避免误退出壳界面 MainActivity）。
     */
    public boolean backOnVirtualDisplay(Context c) {
        // 1. 优先点击正版界面内的导航返回/关闭控件
        if (clickByLabel("Navigate up") || clickByLabel("Back") || clickByLabel("Close")) {
            return true;
        }
        // 2. 通过 Shizuku 向虚拟屏精准注入 KEYCODE_BACK (4)
        int dispId = getTargetDisplayId();
        if (dispId <= 0 && c != null) {
            dispId = Vsd.primaryDisplayId(c);
        }
        if (dispId > 0) {
            return Vsd.sendBackKey(dispId);
        }
        return false;
    }

    public boolean back() {
        return backOnVirtualDisplay(this);
    }

    private static void safeRecycle(AccessibilityNodeInfo node) {
        if (node == null) return;
        try { node.recycle(); } catch (Throwable ignored) {}
    }
}
