package com.dsh.agzh;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.accessibilityservice.GestureDescription;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Rect;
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
 * 不画任何悬浮层。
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
                        | AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED;
                info.feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC;
                info.flags = AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
                info.notificationTimeout = 50;
                if (info.packageNames == null || info.packageNames.length == 0) {
                    info.packageNames = new String[]{TARGET};
                }
                setServiceInfo(info);
            }
        } catch (Throwable t) { Log.e(TAG, "setServiceInfo", t); }
        try {
            IntentFilter f = new IntentFilter("com.dsh.agzh.DEBUG");
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(debugReceiver, f, Context.RECEIVER_EXPORTED);
            else registerReceiver(debugReceiver, f);
        } catch (Throwable t) { Log.e(TAG, "registerReceiver", t); }
    }

    /** 调试用：am broadcast -a com.dsh.agzh.DEBUG --es name send --es q 文字 */
    private final BroadcastReceiver debugReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context ctx, Intent it) {
            final String name = it.getStringExtra("name");
            final String q = it.getStringExtra("q");
            final int x = it.getIntExtra("x", -1);
            final int y = it.getIntExtra("y", -1);
            final int disp = it.getIntExtra("display", 5);
            new Thread(new Runnable() { @Override public void run() {
                if ("send".equals(name) && q != null) {
                    boolean ok1 = setText(q);
                    try { Thread.sleep(250); } catch (Exception ignored) {}
                    boolean ok2 = false;
                    for (int i = 0; i < 8; i++) {
                        if (clickByLabel("Send prompt")) { ok2 = true; break; }
                        try { Thread.sleep(150); } catch (Exception ignored) {}
                    }
                    Log.i(TAG, "debug send setText=" + ok1 + " click=" + ok2);
                } else if ("click".equals(name) && q != null) {
                    clickByLabel(q);
                } else if ("clicksmart".equals(name) && q != null) {
                    clickLabelWithScroll(q);
                } else if ("back".equals(name)) {
                    back();
                } else if ("scroll".equals(name)) {
                    if ("up".equals(q)) scrollBackward(); else scrollForward();
                } else if ("dump".equals(name)) {
                    dumpAll();
                } else if ("tap".equals(name) && x >= 0 && y >= 0) {
                    tapDisplay(x, y, disp);
                }
            }}).start();
        }
    };

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        lastEventAt = System.currentTimeMillis();
    }

    @Override
    public void onInterrupt() {}

    @Override
    public void onDestroy() {
        if (INSTANCE == this) INSTANCE = null;
        super.onDestroy();
    }

    public static ZhService get() { return INSTANCE; }

    /** 在指定虚拟屏上点一下（手势注入）。 */
    public boolean tapDisplay(int x, int y, int displayId) {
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

    /** 调试：把所有屏、所有窗口的树，连同窗口信息写进 app 外部文件。 */
    private void dumpAll() {
        StringBuilder sb = new StringBuilder();
        try {
            List<AccessibilityWindowInfo> wins = allWindows();
            sb.append("windows=").append(wins.size()).append("\n");
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                SparseArray<List<AccessibilityWindowInfo>> dm = getWindowsOnAllDisplays();
                if (dm != null) for (int i = 0; i < dm.size(); i++) {
                    List<AccessibilityWindowInfo> l = dm.valueAt(i);
                    sb.append("  displayKey=").append(dm.keyAt(i)).append(" count=")
                      .append(l == null ? -1 : l.size());
                    if (l != null) for (AccessibilityWindowInfo x : l) sb.append(" [").append(x.getId()).append("/").append(x.getType()).append("/").append(x.getLayer()).append("]");
                    sb.append("\n");
                }
            }
            try {
                AccessibilityNodeInfo ar = getRootInActiveWindow();
                sb.append("activeRootPkg=").append(ar == null ? "null" : ar.getPackageName()).append("\n");
                if (ar != null) try { ar.recycle(); } catch (Throwable ignored) {}
                List<AccessibilityWindowInfo> cur = getWindows();
                sb.append("getWindows=").append(cur == null ? "null" : cur.size()).append("\n");
                if (cur != null) for (AccessibilityWindowInfo cw : cur) {
                    Rect cb = new Rect(); cw.getBoundsInScreen(cb);
                    sb.append("  cur id=").append(cw.getId()).append(" type=").append(cw.getType())
                      .append(" bounds=").append(cb.toShortString()).append(" title=").append(cw.getTitle()).append("\n");
                }
            } catch (Throwable t) { sb.append("diagErr ").append(t).append("\n"); }
            for (AccessibilityWindowInfo w : wins) {
                Rect wb = new Rect();
                w.getBoundsInScreen(wb);
                sb.append("== WIN type=").append(w.getType())
                  .append(" id=").append(w.getId())
                  .append(" layer=").append(w.getLayer())
                  .append(" bounds=").append(wb.toShortString())
                  .append(" active=").append(w.isActive())
                  .append(" focused=").append(w.isFocused())
                  .append(" title=").append(w.getTitle()).append("\n");
                AccessibilityNodeInfo r = null;
                try { r = w.getRoot(); } catch (Throwable ignored) {}
                if (r == null) { sb.append("   (no root)\n"); continue; }
                CharSequence p = r.getPackageName();
                sb.append("   pkg=").append(p).append("\n");
                if (p != null && TARGET.contentEquals(p)) walkDump(r, sb, 0);
                try { r.recycle(); } catch (Throwable ignored) {}
            }
        } catch (Throwable t) {
            sb.append("ERR ").append(t).append("\n");
        }
        try {
            java.io.File dir = getExternalFilesDir(null);
            java.io.File f = new java.io.File(dir, "snapdump.txt");
            java.io.FileOutputStream os = new java.io.FileOutputStream(f);
            os.write(sb.toString().getBytes("UTF-8"));
            os.close();
            Log.i(TAG, "dump -> " + f);
        } catch (Throwable t) {
            Log.e(TAG, "dump", t);
        }
    }

    private void walkDump(AccessibilityNodeInfo n, StringBuilder sb, int depth) {
        if (n == null || depth > 80) return;
        for (int i = 0; i < depth; i++) sb.append("  ");
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        sb.append(r.toShortString())
          .append(" ").append(n.getClassName())
          .append(n.isClickable() ? " C" : "")
          .append(n.isChecked() ? " K" : "")
          .append(n.isScrollable() ? " S" : "")
          .append(n.isEditable() ? " E" : "")
          .append(" text=").append(n.getText())
          .append(" desc=").append(n.getContentDescription())
          .append("\n");
        int cnt = 0;
        try { cnt = n.getChildCount(); } catch (Throwable ignored) {}
        for (int i = 0; i < cnt; i++) {
            AccessibilityNodeInfo c = null;
            try { c = n.getChild(i); walkDump(c, sb, depth + 1); }
            catch (Throwable ignored) {}
            finally { if (c != null) try { c.recycle(); } catch (Throwable ignored) {} }
        }
    }

    // ---------------- 读 ----------------

    private List<AccessibilityWindowInfo> allWindows() {
        List<AccessibilityWindowInfo> out = new ArrayList<>();
        try {
            if (android.os.Build.VERSION.SDK_INT >= 33) {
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

    private AccessibilityNodeInfo findTargetRoot() {
        try {
            List<AccessibilityWindowInfo> wins = allWindows();
            if (wins == null) return null;
            for (AccessibilityWindowInfo w : wins) {
                AccessibilityNodeInfo r = null;
                try { r = w.getRoot(); } catch (Throwable ignored) {}
                if (r == null) continue;
                CharSequence p = r.getPackageName();
                if (p != null && TARGET.contentEquals(p)) return r;
                try { r.recycle(); } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
        return null;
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
            try { root.recycle(); } catch (Throwable ignored) {}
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
            Rect r = new Rect();
            n.getBoundsInScreen(r);
            sn.bounds = r;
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
                if (ch != null) try { ch.recycle(); } catch (Throwable ignored) {}
            }
        }
    }

    // ---------------- 写（映射到正版） ----------------

    public boolean clickByLabel(String q) {
        if (q == null || q.length() == 0) return false;
        AccessibilityNodeInfo root = findTargetRoot();
        if (root == null) return false;
        try {
            AccessibilityNodeInfo hit = findLabel(root, q, true);
            if (hit == null) hit = findLabel(root, q, false);
            if (hit == null) return false;
            AccessibilityNodeInfo cur = hit;
            int up = 0;
            while (cur != null && !cur.isClickable() && up < 8) {
                cur = cur.getParent();
                up++;
            }
            boolean ok = cur != null && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            if (!ok) {
                AccessibilityNodeInfo a = hit;
                for (int i = 0; i < 8 && a != null && !ok; i++) {
                    ok = clickFirstActionable(a, 0);
                    if (!ok) a = a.getParent();
                }
            }
            Log.i(TAG, "click [" + q + "] -> " + ok);
            return ok;
        } catch (Throwable t) {
            Log.e(TAG, "clickByLabel", t);
            return false;
        } finally {
            try { root.recycle(); } catch (Throwable ignored) {}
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
                    if (c != null) try { c.recycle(); } catch (Throwable ignored) {}
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    /** 当前屏找不到就来回滚着找，找到再点（壳里缓存的节点可能已不在正版当前屏）。 */
    public boolean clickLabelWithScroll(String q) {
        if (q == null || q.length() == 0) return false;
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

    private AccessibilityNodeInfo findLabel(AccessibilityNodeInfo n, String q, boolean exact) {
        if (n == null) return null;
        try {
            String t = n.getText() == null ? "" : n.getText().toString();
            String d = n.getContentDescription() == null ? "" : n.getContentDescription().toString();
            boolean hit = exact ? (t.equals(q) || d.equals(q))
                    : (t.contains(q) || d.contains(q));
            if (hit) return n;
            for (int i = 0; i < n.getChildCount(); i++) {
                AccessibilityNodeInfo c = null;
                try {
                    c = n.getChild(i);
                    AccessibilityNodeInfo r = findLabel(c, q, exact);
                    if (r != null) return r;
                } catch (Throwable ignored) {
                } finally {
                    if (c != null) try { c.recycle(); } catch (Throwable ignored) {}
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    /** 把文字写进正版当前界面的输入框。 */
    public boolean setText(String s) {
        AccessibilityNodeInfo root = findTargetRoot();
        if (root == null) return false;
        try {
            AccessibilityNodeInfo e = findEditable(root);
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
            try { root.recycle(); } catch (Throwable ignored) {}
        }
    }

    private AccessibilityNodeInfo findEditable(AccessibilityNodeInfo n) {
        if (n == null) return null;
        try {
            if (n.isEditable()) return n;
            for (int i = 0; i < n.getChildCount(); i++) {
                AccessibilityNodeInfo c = null;
                try {
                    c = n.getChild(i);
                    AccessibilityNodeInfo hit = findEditable(c);
                    if (hit != null) return hit;
                } catch (Throwable ignored) {
                } finally {
                    if (c != null) try { c.recycle(); } catch (Throwable ignored) {}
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
        try {
            AccessibilityNodeInfo s = findScrollable(root);
            if (s == null) return false;
            boolean ok = s.performAction(action);
            Log.i(TAG, "scroll -> " + ok);
            return ok;
        } catch (Throwable ignored) {
            return false;
        } finally {
            try { root.recycle(); } catch (Throwable ignored) {}
        }
    }

    private AccessibilityNodeInfo findScrollable(AccessibilityNodeInfo n) {
        if (n == null) return null;
        try {
            if (n.isScrollable() && n.isVisibleToUser()) return n;
            for (int i = 0; i < n.getChildCount(); i++) {
                AccessibilityNodeInfo c = null;
                try {
                    c = n.getChild(i);
                    AccessibilityNodeInfo hit = findScrollable(c);
                    if (hit != null) return hit;
                } catch (Throwable ignored) {
                } finally {
                    if (c != null) try { c.recycle(); } catch (Throwable ignored) {}
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    public boolean back() {
        try { return performGlobalAction(GLOBAL_ACTION_BACK); } catch (Throwable ignored) { return false; }
    }
}
