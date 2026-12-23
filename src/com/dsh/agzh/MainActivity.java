package com.dsh.agzh;

import android.app.Activity;
import android.content.ContentValues;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 中文壳：独立的前台界面，读虚拟屏上正版的节点树来画中文界面；
 * 每个按钮都映射成对正版对应节点的点击 / 输入 / 滚动。
 */
public class MainActivity extends Activity {
    private static final int INK = 0xFF1B1B1F;
    private static final int SUB = 0xFF77777C;
    private static final int PILL = 0xFFF1F1F4;
    private static final int BLUE = 0xFF1A73E8;
    private static final int LINE = 0xFFE4E4EA;
    private static final int CARD = 0xFFF6F6F8;

    private LinearLayout root;
    private final Handler h = new Handler(Looper.getMainLooper());
    private String lastSig = "";
    private String composerText = "";
    private EditText composer;
    private int pageShown = -1;
    private boolean destroyed = false;
    private long lastLaunch = 0;
    private long lastTargetAt = 0;
    private long noTargetSince = 0;
    private boolean launching = false;
    private long lastSnapshotAt = 0;
    private long lastSeenEvent = 0;
    private final java.util.concurrent.ExecutorService prepExec = java.util.concurrent.Executors.newSingleThreadExecutor();
    private volatile boolean prepPending = false;
    private long lastPrep = 0;
    private long lastKick = 0;
    private String setupShownHint = "";
    private String cacheKey = "";
    private boolean prefetching = false;
    private volatile int cacheVersion = 0;
    private int renderedPage = -1;
    private String renderedKey = "";
    private int renderedVersion = -1;
    private ScrollView pageScroll = null;
    private Typeface baseTypeface;
    private Bitmap underBitmap;
    private final List<CBlock> cache = new ArrayList<>();
    private static class CBlock {
        final int kind; final String raw; final int top;
        CBlock(int k, String r) { this(k, r, 0); }
        CBlock(int k, String r, int t) { kind = k; raw = r; top = t; }
    }
    private final Runnable captureTask = new Runnable() {
        @Override public void run() {
            try {
                if (root == null || root.getWidth() <= 0 || root.getHeight() <= 0) return;
                Bitmap bmp = Bitmap.createBitmap(root.getWidth(), root.getHeight(), Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(bmp);
                root.draw(c);
                java.io.File dir = getExternalFilesDir(null);
                if (dir == null) return;
                java.io.OutputStream os = new java.io.FileOutputStream(new java.io.File(dir, "shellview.png"));
                bmp.compress(Bitmap.CompressFormat.PNG, 90, os);
                os.close();
                bmp.recycle();
            } catch (Throwable t) { Log.e("AgZh", "capture", t); }
        }
    };
    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if (destroyed) return;
            try { tick(); } catch (Throwable t) { Log.e("AgZh", "tick", t); }
            h.postDelayed(this, 450);
        }
    };

    private static final Pattern TIME_PAT = Pattern.compile("^\\d+\\s*(秒|秒钟|分钟|小时|天|周|个月|年).*|^(刚刚|刚刚前|now)$|^\\d+.*前$");

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Window w = getWindow();
        w.setStatusBarColor(Color.WHITE);
        w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.WHITE);
        root.setPadding(0, dp(6), 0, 0);
        try {
            baseTypeface = Typeface.createFromAsset(getAssets(), "fonts/NotoSansSC-Regular.otf");
        } catch (Throwable t) {
            baseTypeface = Typeface.create("sans-serif", Typeface.NORMAL);
        }
        setContentView(root);
        try {
            IntentFilter flt = new IntentFilter("com.dsh.agzh.CAPTURE");
            if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(capReceiver, flt, Context.RECEIVER_EXPORTED);
            else registerReceiver(capReceiver, flt);
        } catch (Throwable ignored) {}
        h.post(poll);
    }

    private final BroadcastReceiver capReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context ctx, Intent it) {
            h.post(captureTask);
        }
    };

    /** 通过虚拟屏守护（本机 18241）把正版拉起到虚拟屏 0 号屏。 */
    private void autoLaunch() {
        long now = System.currentTimeMillis();
        if (launching || now - lastLaunch < 15000) return;
        lastLaunch = now;
        launching = true;
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    String token = Vsd.token(MainActivity.this);
                    int port = Vsd.port(MainActivity.this);
                    java.net.HttpURLConnection c = (java.net.HttpURLConnection)
                            new java.net.URL("http://127.0.0.1:" + port + "/launch").openConnection();
                    c.setConnectTimeout(1500);
                    c.setReadTimeout(2500);
                    c.setRequestMethod("POST");
                    c.setDoOutput(true);
                    c.setRequestProperty("x-token", token);
                    c.setRequestProperty("Content-Type", "application/json");
                    String body = "{\"pkg\":\"com.google.android.apps.antigravity\",\"act\":\".mobile.MobileMainActivity\",\"i\":0,\"wm\":5}";
                    c.getOutputStream().write(body.getBytes("UTF-8"));
                    int code = c.getResponseCode();
                    Log.i("AgZh", "launch->" + code);
                } catch (Throwable t) {
                    Log.e("AgZh", "launch", t);
                } finally {
                    launching = false;
                }
            }
        }).start();
    }

    @Override protected void onPause() { super.onPause(); Log.i("AgZh", "lifecycle onPause page=" + renderedPage); }
    @Override protected void onStop() { super.onStop(); Log.i("AgZh", "lifecycle onStop page=" + renderedPage); }
    @Override protected void onResume() { super.onResume(); Log.i("AgZh", "lifecycle onResume"); }

    @Override public void onBackPressed() {
        if (renderedPage == 0 || renderedPage == 1 || renderedPage == -1) {
            super.onBackPressed();
            return;
        }
        new Thread(new Runnable() { @Override public void run() {
            ZhService zh = ZhService.get();
            if (zh == null) return;
            if (renderedPage == 6 || renderedPage == 7) {
                if (!zh.clickByLabel("Close")) zh.back();
            } else {
                zh.back();
            }
        }}).start();
    }

    @Override
    protected void onDestroy() {
        Log.i("AgZh", "lifecycle onDestroy");
        destroyed = true;
        h.removeCallbacksAndMessages(null);
        try { prepExec.shutdownNow(); } catch (Throwable ignored) {}
        super.onDestroy();
    }

    // ---------------- 轮询正版界面 ----------------

    /** 后台准备：Shizuku 起守护 + 开无障碍（节流，避免在主线程阻塞）。 */
    private void prepAsync() {
        long now = System.currentTimeMillis();
        if (prepPending || now - lastPrep < 3000) return;
        prepPending = true;
        lastPrep = now;
        prepExec.execute(new Runnable() { @Override public void run() {
            try { Vsd.ensure(MainActivity.this); }
            catch (Throwable t) { Log.e("AgZh", "prep", t); }
            finally { prepPending = false; }
        }});
    }

    private void kickA11yAsync() {
        long now = System.currentTimeMillis();
        if (now - lastKick < 5000) return;
        lastKick = now;
        prepExec.execute(new Runnable() { @Override public void run() {
            try { Vsd.kickAccessibility(MainActivity.this); }
            catch (Throwable t) { Log.e("AgZh", "kickA11y", t); }
        }});
    }

    private void tick() {
        ZhService zh = ZhService.get();
        if (zh == null) {
            prepAsync();
            if (Vsd.healthy(this) && Vsd.isAccessibilityEnabled(this)) kickA11yAsync();
            String hint = Vsd.status(this) + " | " + (Vsd.lastMsg == null ? "" : Vsd.lastMsg);
            if (pageShown != 0 || !hint.equals(setupShownHint)) {
                setupShownHint = hint;
                showSetup();
            }
            return;
        }
        long now = System.currentTimeMillis();
        long ev = zh.lastEventAt;
        if (ev <= lastSeenEvent && now - lastSnapshotAt < 2500) return;
        lastSnapshotAt = now;
        lastSeenEvent = ev;
        Snap s = zh.snapshot();
        if (!s.hasTarget) {
            if (noTargetSince == 0) noTargetSince = now;
            long missing = now - noTargetSince;
            if (missing > 1200) prepAsync();
            if (missing > 4000 && Vsd.healthy(this)) autoLaunch();
            if (missing > 1500 && pageShown != -1) showNoTarget();
            return;
        }
        noTargetSince = 0;
        lastTargetAt = now;
        if (composer != null && composer.hasFocus()) return; // 打字时不重建
        String sig = s.signature();
        int pg = detect(s);
        if (pg == 6 || pg == 7) {
            if (!sig.equals(lastSig)) { lastSig = sig; render(s); }
            return;
        }
        if (pg == 3 || pg >= 4) {
            String key = pageKey(s, pg);
            boolean needRender = false;
            if (key.equals(cacheKey)) {
                if (!key.equals(renderedKey) || renderedVersion != cacheVersion) needRender = true;
                if (appendNewTexts(s, pg)) needRender = true;
            } else {
                if (!prefetching) startPrefetch(s, pg, key);
                if (pg != renderedPage || !key.equals(renderedKey)) needRender = true;
            }
            if (needRender) {
                lastSig = sig;
                render(s);
            }
            return;
        }
        if (sig.equals(lastSig)) return;
        lastSig = sig;
        render(s);
    }

    /** 正版当前屏上有壳缓存里没有的文字（比如流式新回复）就追加进缓存。 */
    private boolean appendNewTexts(Snap s, int page) {
        String key = pageKey(s, page);
        if (!key.equals(cacheKey)) return false;
        String title = (page == 3) ? key.substring(Math.min(2, key.length())) : "";
        List<Row> cur = extractBlocks(s, page, topLimit(s), bottomLimit(s), title);
        Set<String> have = new HashSet<>();
        synchronized (cache) {
            for (CBlock b : cache) have.add(b.raw);
            boolean added = false;
            for (Row r : cur) {
                if (have.add(r.title)) {
                    cache.add(new CBlock(r.kind, r.title, r.top));
                    added = true;
                }
            }
            if (added) { cacheVersion++; saveCache(key); }
            return added;
        }
    }

    // ---------------- 预存内容的本地缓存 ----------------

    private java.io.File cacheFileFor(String key) {
        java.io.File dir = new java.io.File(getFilesDir(), "prefetch");
        if (!dir.exists()) dir.mkdirs();
        String h;
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("MD5");
            byte[] d = md.digest(key.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            h = sb.toString();
        } catch (Throwable t) {
            h = Integer.toHexString(key.hashCode());
        }
        return new java.io.File(dir, h + ".txt");
    }

    private void saveCache(String key) {
        try {
            String k = key.replace("\n", " ");
            StringBuilder sb = new StringBuilder();
            sb.append("KEY\t").append(k).append('\n');
            synchronized (cache) {
                for (CBlock b : cache) {
                    if (b.raw == null || b.raw.length() == 0 || b.raw.indexOf('\n') >= 0) continue;
                    sb.append(b.kind).append('\t').append(b.top).append('\t').append(b.raw).append('\n');
                }
            }
            java.io.File f = cacheFileFor(key);
            java.io.File tmp = new java.io.File(f.getParentFile(), f.getName() + ".tmp");
            java.io.FileOutputStream os = new java.io.FileOutputStream(tmp);
            os.write(sb.toString().getBytes("UTF-8"));
            os.close();
            if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f); }
        } catch (Throwable t) {
            Log.e("AgZh", "saveCache", t);
        }
    }

    private boolean loadCache(String key) {
        try {
            java.io.File f = cacheFileFor(key);
            if (!f.exists() || f.length() < 4) return false;
            java.io.BufferedReader br = new java.io.BufferedReader(
                    new java.io.InputStreamReader(new java.io.FileInputStream(f), "UTF-8"));
            String first = br.readLine();
            if (first == null || !first.equals("KEY\t" + key.replace("\n", " "))) {
                br.close();
                return false;
            }
            List<CBlock> out = new ArrayList<>();
            String line;
            while ((line = br.readLine()) != null) {
                String[] parts = line.split("\t", 3);
                try {
                    if (parts.length >= 3) {
                        int kind = Integer.parseInt(parts[0]);
                        int top = 0;
                        try { top = Integer.parseInt(parts[1]); } catch (Throwable ignored) {}
                        if (parts[2].length() > 0) out.add(new CBlock(kind, parts[2], top));
                    } else if (parts.length == 2) {
                        int kind = Integer.parseInt(parts[0]);
                        if (parts[1].length() > 0) out.add(new CBlock(kind, parts[1], 0));
                    }
                } catch (Throwable ignored) {}
            }
            br.close();
            if (out.isEmpty()) return false;
            synchronized (cache) { cache.clear(); cache.addAll(out); }
            return true;
        } catch (Throwable t) {
            Log.e("AgZh", "loadCache", t);
            return false;
        }
    }

    private void showSetup() {
        pageShown = 0;
        lastSig = "";
        composer = null;
        root.removeAllViews();
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(28), dp(60), dp(28), dp(28));
        col.addView(tv("Antigravity 中文壳", 24, INK, true));
        TextView sub = tv("启动要两样：Shizuku（提供虚拟屏权限）和无障碍服务。点一键启动，壳会自己申请 Shizuku 授权、起虚拟屏守护、开无障碍，再把正版在后台拉起来。", 15, SUB, false);
        sub.setLineSpacing(dp(3), 1f);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sp.setMargins(0, dp(10), 0, dp(12));
        col.addView(sub, sp);
        String hint = Vsd.status(this) + ((Vsd.lastMsg == null || Vsd.lastMsg.length() == 0) ? "" : " · " + Vsd.lastMsg);
        TextView st = tv(hint, 14, SUB, false);
        st.setPadding(0, 0, 0, dp(16));
        col.addView(st);
        TextView b1 = bigBtn("一键启动");
        b1.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                lastPrep = 0; lastLaunch = 0; setupShownHint = "";
                prepAsync();
            }
        });
        col.addView(b1);
        col.addView(vspace(dp(10)));
        TextView b2 = bigBtn("打开 Shizuku");
        b2.setBackground(round(PILL, 999));
        b2.setTextColor(INK);
        b2.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    Intent it = getPackageManager().getLaunchIntentForPackage("moe.shizuku.privileged.api");
                    if (it != null) startActivity(it);
                } catch (Throwable ignored) {}
            }
        });
        col.addView(b2);
        col.addView(vspace(dp(10)));
        TextView b3 = bigBtn("打开无障碍设置");
        b3.setBackground(round(PILL, 999));
        b3.setTextColor(INK);
        b3.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); } catch (Throwable ignored) {}
            }
        });
        col.addView(b3);
        root.addView(col);
        h.postDelayed(captureTask, 120);
    }

    private void showNoTarget() {
        pageShown = -1;
        lastSig = "";
        composer = null;
        root.removeAllViews();
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(28), dp(60), dp(28), dp(28));
        col.addView(tv("正在拉起正版…", 22, INK, true));
        TextView sub = tv("壳正在通过 Shizuku 起虚拟屏守护，并把正版在后台拉起来，稍等一下。如果一直起不来，看状态提示（需要 Shizuku 服务在跑并已授权）。", 15, SUB, false);
        sub.setLineSpacing(dp(3), 1f);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sp.setMargins(0, dp(10), 0, dp(20));
        col.addView(sub, sp);
        TextView retry = bigBtn("重新拉起");
        retry.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { lastLaunch = 0; lastPrep = 0; prepAsync(); }
        });
        col.addView(retry);
        root.addView(col);
    }

    // ---------------- 渲染 ----------------

    private void render(Snap s) {
        int oldY = pageScroll != null ? pageScroll.getScrollY() : 0;
        int page = detect(s);
        String key = (page == 3 || page >= 4) ? pageKey(s, page) : "";
        boolean same = (page == renderedPage)
                && ((page != 3 && page < 4) || key.equals(renderedKey));
        if ((page == 6 || page == 7) && renderedPage != page) {
            try { underBitmap = snapshotRoot(); } catch (Throwable t) { Log.e("AgZh", "snapRoot", t); }
        }
        if (page != 6 && page != 3) {
            // 非对话页重新渲染前先释放底图，避免内存堆积
        }
        root.removeAllViews();
        composer = null;
        pageScroll = null;
        pageShown = page;
        Log.i("AgZh", "render page=" + page + " nodes=" + s.nodes.size() + " same=" + same + " y=" + oldY);
        try {
            if (page == 1) buildHome(s);
            else if (page == 2) buildNewRun(s);
            else if (page == 3) buildConversation(s);
            else if (page == 6) buildSheet(s);
            else if (page == 7) buildPopup(s);
            else buildGeneric(s);
        } catch (Throwable t) {
            Log.e("AgZh", "render", t);
        }
        renderedPage = page;
        renderedKey = key;
        renderedVersion = cacheVersion;
        if (pageScroll != null) {
            final ScrollView sc = pageScroll;
            final int target = same ? oldY : -1;
            sc.post(new Runnable() {
                @Override public void run() {
                    if (target > 0) sc.scrollTo(0, target);
                    else if (target == -1) sc.fullScroll(View.FOCUS_DOWN);
                }
            });
        }
        root.post(captureTask);
    }

    private int detect(Snap s) {
        if (isPopup(s)) return 7;
        if (sheetTop(s) >= 0) return 6;
        if (s.findTextContaining("Ask anything, or start a run") != null) return 1;
        if (s.findText("All devices") != null) return 1;
        if (s.findText("What should we work on?") != null) return 2;
        if (s.findDesc("Send prompt") != null && s.findDesc("Close") != null) return 2;
        if (s.findText("Steer or ask") != null) return 3;
        if (s.findDesc("Back") != null && s.findDesc("More options") != null) return 3;
        if (s.findText("Settings") != null) return 4;
        return 5;
    }

    // 虚拟屏 636x1400 中，顶栏 / 底栏的区域（按快照根节点比例换算）
    private int topLimit(Snap s) {
        Rect r = s.nodes.isEmpty() ? new Rect(0, 0, 636, 1400) : s.nodes.get(0).bounds;
        return r.top + r.height() * 110 / 1400;
    }
    private int bottomLimit(Snap s) {
        Rect r = s.nodes.isEmpty() ? new Rect(0, 0, 636, 1400) : s.nodes.get(0).bounds;
        return r.top + r.height() * 1270 / 1400;
    }

    /** 节点是否在某个可滚动容器里面（滚上来的正文不能当标题）。 */
    private boolean insideScrollable(Snap s, int idx) {
        int cur = s.nodes.get(idx).parent;
        while (cur >= 0) {
            if (s.nodes.get(cur).scrollable) return true;
            cur = s.nodes.get(cur).parent;
        }
        return false;
    }

    /** 当前页顶栏里的标题文字（排除滚动内容、时间戳等）；没有返回 null。 */
    private String headerTitle(Snap s) {
        int best = -1, bestTop = Integer.MAX_VALUE;
        for (int i = 0; i < s.nodes.size(); i++) {
            Snap.N n = s.nodes.get(i);
            if (n.text == null || n.text.trim().length() == 0) continue;
            if (n.bounds.top < 0 || n.bounds.bottom > 120) continue;
            if (insideScrollable(s, i)) continue;
            String t = n.text.trim();
            if (t.equals("Steer or ask") || t.equals("引导或提问")) continue;
            if (TIME_PAT.matcher(t).matches()) continue;
            if (n.bounds.top < bestTop) { best = i; bestTop = n.bounds.top; }
        }
        return best >= 0 ? s.nodes.get(best).text.trim() : null;
    }

    /** 底部工作表（bottom sheet）顶部 y 坐标；不是 sheet 返回 -1。 */
    private int sheetTop(Snap s) {
        if (s.nodes.isEmpty()) return -1;
        Rect rootR = s.nodes.get(0).bounds;
        int W = rootR.width(), H = rootR.height();
        if (W <= 0 || H <= 0) return -1;
        for (Snap.N n : s.nodes) {
            if (n.desc == null || n.desc.length() == 0) continue;
            String d = n.desc.toLowerCase();
            if (n.clickable && n.bounds.top <= rootR.top + 8
                    && n.bounds.bottom < rootR.bottom - H / 10
                    && n.bounds.width() >= W * 9 / 10
                    && n.bounds.height() > H / 20
                    && (d.contains("sheet") || d.contains("工作表"))) {
                return n.bounds.bottom;
            }
        }
        for (Snap.N n : s.nodes) {
            if (n.desc == null || n.desc.length() == 0) continue;
            String d = n.desc;
            if (d.contains("拖动手柄") || d.toLowerCase().contains("drag handle")) {
                int cur = n.parent, top = n.bounds.top;
                while (cur >= 0) {
                    Snap.N p = s.nodes.get(cur);
                    if (p.bounds.top < n.bounds.top && p.bounds.width() >= W * 8 / 10) {
                        top = p.bounds.top; break;
                    }
                    cur = p.parent;
                }
                return top;
            }
        }
        return -1;
    }

    // ---------------- 预存（抓多屏） ----------------

    private String pageKey(Snap s, int page) {
        if (page == 3) {
            String title = headerTitle(s);
            if (title == null || title.length() == 0) title = "对话";
            return "c:" + title;
        }
        if (page >= 4) {
            if (s.findText("Settings") != null) return "g:Settings";
            String t = headerTitle(s);
            if (t != null && t.length() > 0) return "g:" + t;
            return "g:" + page;
        }
        return "";
    }

    private String contentSig(Snap t) {
        StringBuilder sb = new StringBuilder();
        for (Snap.N n : t.nodes) {
            if (n.text != null && n.text.length() > 0) sb.append(n.text).append('|');
        }
        return sb.toString();
    }

    private void startPrefetch(final Snap base, final int page, final String key) {
        if (prefetching) return;
        prefetching = true;
        if (loadCache(key)) {
            cacheKey = key;
            prefetching = false;
            cacheVersion++;
            renderedVersion = -1;
            lastSig = "";
            lastSnapshotAt = 0;
            Log.i("AgZh", "prefetch hit local " + key);
            return;
        }
        final int tLim = topLimit(base), bLim = bottomLimit(base);
        final String title = (page == 3) ? key.substring(Math.min(2, key.length())) : "";
        new Thread(new Runnable() {
            @Override public void run() {
                List<CBlock> out = new ArrayList<>();
                try {
                    ZhService z = ZhService.get();
                    if (z != null) {
                        String prev = "";
                        for (int i = 0; i < 16; i++) {
                            Snap t = z.snapshot();
                            if (!t.hasTarget) break;
                            String cs = contentSig(t);
                            if (cs.equals(prev)) break;
                            prev = cs;
                            if (!z.scrollBackward()) break;
                            Thread.sleep(220);
                        }
                        Set<String> seen = new HashSet<>();
                        prev = "";
                        for (int p = 0; p < 16; p++) {
                            Snap t = z.snapshot();
                            if (!t.hasTarget) break;
                            String cs = contentSig(t);
                            if (cs.equals(prev)) break;
                            prev = cs;
                            for (Row r : extractBlocks(t, page, tLim, bLim, title)) {
                                if (seen.add(r.title)) out.add(new CBlock(r.kind, r.title, r.top));
                            }
                            if (!z.scrollForward()) break;
                            Thread.sleep(300);
                        }
                        // 回到顶部
                        prev = "";
                        for (int i = 0; i < 16; i++) {
                            Snap t = z.snapshot();
                            if (!t.hasTarget) break;
                            String cs = contentSig(t);
                            if (cs.equals(prev)) break;
                            prev = cs;
                            if (!z.scrollBackward()) break;
                            Thread.sleep(220);
                        }
                    }
                } catch (Throwable e) {
                    Log.e("AgZh", "prefetch", e);
                } finally {
                    synchronized (cache) {
                        cache.clear();
                        cache.addAll(out);
                    }
                    cacheKey = key;
                    saveCache(key);
                    prefetching = false;
                    h.post(new Runnable() {
                        @Override public void run() {
                            cacheVersion++;
                            renderedVersion = -1;
                            lastSig = "";
                            lastSnapshotAt = 0;
                        }
                    });
                }
            }
        }).start();
    }

    private List<Row> extractBlocks(Snap s, int page, int tLim, int bLim, String title) {
        List<Row> items = new ArrayList<>();
        Set<Integer> handledOwner = new HashSet<>();
        if (page == 3) {
            int rootW = s.nodes.isEmpty() ? 636 : s.nodes.get(0).bounds.width();
            for (int i = 0; i < s.nodes.size(); i++) {
                Snap.N n = s.nodes.get(i);
                String t = n.text;
                if (t == null || t.length() == 0) continue;
                if (n.bounds.top >= bLim || n.bounds.bottom <= 90) continue;
                if (t.equals("Steer or ask") || t.equals("引导或提问")) continue;
                if (t.equals(title)) continue;
                int owner = s.clickOwner(i);
                boolean userMsg = n.bounds.left >= rootW * 2 / 10
                        && n.bounds.right >= rootW * 8 / 10;
                int kind = userMsg ? 2 : (owner >= 0 ? 1 : 0);
                items.add(new Row(kind, n.bounds.top, t, owner >= 0 ? "1" : ""));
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
                        int cur = j; boolean inside = false;
                        while (cur >= 0) { if (cur == owner) { inside = true; break; } cur = s.nodes.get(cur).parent; }
                        if (!inside) break;
                        Snap.N m = s.nodes.get(j);
                        if (m.text != null && m.text.trim().length() > 0) {
                            if (label == null) label = m.text.trim();
                            else if (value == null) value = m.text.trim();
                        }
                    }
                    if (label == null || label.length() == 0) continue;
                    String raw = value != null ? label + "\u0001" + value : label;
                    items.add(new Row(1, n.bounds.top, raw, ""));
                } else if (n.text != null && n.text.length() > 0) {
                    items.add(new Row(0, n.bounds.top, n.text, ""));
                }
            }
        }
        Collections.sort(items, new Comparator<Row>() {
            @Override public int compare(Row a, Row b) { return a.top - b.top; }
        });
        return items;
    }

    // ---------------- 首页 ----------------

    private void buildHome(Snap s) {
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(16), dp(4), dp(12), dp(4));
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.antigravity_icon);
        top.addView(logo, new LinearLayout.LayoutParams(dp(34), dp(34)));
        top.addView(spacer());

        TextView chip = tv(zh("All devices") + "  ⌄", 15, INK, true);
        chip.setPadding(dp(14), dp(7), dp(12), dp(7));
        chip.setBackground(round(PILL, 999));
        click(chip, "All devices");
        top.addView(chip);
        top.addView(space(dp(8)));
        top.addView(iconView(R.drawable.gs_filter_list_vd_theme_24, INK, "View options"));
        top.addView(space(dp(8)));
        top.addView(iconView(R.drawable.gs_account_circle_vd_theme_24, INK, "Settings"));
        root.addView(top, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        if (s.findText("No Conversations") != null) {
            LinearLayout center = new LinearLayout(this);
            center.setOrientation(LinearLayout.VERTICAL);
            center.setGravity(Gravity.CENTER_HORIZONTAL);
            center.setPadding(dp(28), 0, dp(28), 0);
            center.addView(icon(R.drawable.gs_forum_vd_theme_24, 0xFF5F6368, 52));
            TextView nt = tv(zh("No Conversations"), 20, INK, true);
            nt.setGravity(Gravity.CENTER_HORIZONTAL);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            nlp.setMargins(0, dp(16), 0, dp(8));
            center.addView(nt, nlp);
            TextView nd = tv(zh("Start a new thread to begin working with Antigravity."), 15, SUB, false);
            nd.setGravity(Gravity.CENTER_HORIZONTAL);
            nd.setLineSpacing(dp(3), 1f);
            center.addView(nd, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            TextView nb = tv(zh("New Thread"), 16, Color.WHITE, true);
            nb.setGravity(Gravity.CENTER);
            nb.setPadding(dp(26), dp(13), dp(26), dp(13));
            nb.setBackground(round(BLUE, 999));
            click(nb, "New Thread");
            LinearLayout.LayoutParams nblp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            nblp.setMargins(0, dp(24), 0, 0);
            center.addView(nb, nblp);
            root.addView(center, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
            addHomeBottom();
            return;
        }

        ScrollView scroll = new MapScrollView(this);
        pageScroll = scroll;
        scroll.setFillViewport(true);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(16), dp(4), dp(16), dp(90));

        int tLim = topLimit(s), bLim = bottomLimit(s);
        List<Row> items = new ArrayList<>();
        Set<Integer> handledOwner = new HashSet<>();
        for (int i = 0; i < s.nodes.size(); i++) {
            Snap.N n = s.nodes.get(i);
            if (n.text == null || n.text.length() == 0) continue;
            if (n.bounds.top < tLim || n.bounds.bottom > bLim) continue;
            int owner = s.clickOwner(i);
            if (owner < 0) {
                items.add(new Row(0, n.bounds.top, n.text, n.text));
            } else if (handledOwner.add(owner)) {
                String title = s.labelOf(owner);
                if (title.contains("Ask anything")) continue;
                String time = "";
                for (int j = owner; j < s.nodes.size(); j++) {
                    Snap.N m = s.nodes.get(j);
                    int cur = j; boolean inside = false;
                    while (cur >= 0) { if (cur == owner) { inside = true; break; } cur = s.nodes.get(cur).parent; }
                    if (!inside) break;
                    if (m.text != null && m.text.length() > 0 && !m.text.equals(title) && TIME_PAT.matcher(m.text).matches()) {
                        time = m.text; break;
                    }
                }
                items.add(new Row(1, n.bounds.top, title, time));
            }
        }
        Collections.sort(items, new Comparator<Row>() {
            @Override public int compare(Row a, Row b) { return a.top - b.top; }
        });

        for (Row it : items) {
            if (it.kind == 0) {
                TextView hd = tv(zh(stripArrow(it.title)), 13, 0xFF5F6368, true);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                lp.setMargins(dp(4), dp(18), 0, dp(4));
                list.addView(hd, lp);
            } else {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(4), dp(13), dp(4), dp(13));
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                TextView tt = tv(zh(it.title), 17, INK, false);
                row.addView(tt, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
                if (it.time != null && it.time.length() > 0) {
                    row.addView(tv(zh(it.time), 13, SUB, false));
                }
                click(row, it.title);
                list.addView(row, rlp);
            }
        }

        scroll.addView(list, new FrameLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        addHomeBottom();
    }

    private void addHomeBottom() {
        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        bottom.setGravity(Gravity.CENTER_VERTICAL);
        bottom.setPadding(dp(16), dp(6), dp(16), dp(20));
        TextView ask = tv("＋  " + zh("Ask anything, or start a run"), 15, SUB, false);
        ask.setPadding(dp(18), dp(13), dp(14), dp(13));
        ask.setBackground(outline(999));
        click(ask, "Ask anything, or start a run");
        bottom.addView(ask, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        bottom.addView(space(dp(10)));
        bottom.addView(iconView(R.drawable.gs_search_vd_theme_24, INK, "Search"));
        root.addView(bottom);
    }

    // ---------------- 新对话 ----------------

    private void buildNewRun(Snap s) {
        FrameLayout page = new FrameLayout(this);
        GradientDrawable pageBg = new GradientDrawable();
        pageBg.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
        pageBg.setColors(new int[]{0xFFFFFFFF, 0xFFFFFFFF, 0xFFF4F8FE, 0xFFEDF4FD});
        page.setBackground(pageBg);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setPadding(dp(14), dp(12), dp(14), 0);
        top.addView(closeBtn());
        col.addView(top, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        col.addView(new View(this), new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(206)));

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.antigravity_icon);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(dp(64), dp(64));
        llp.gravity = Gravity.CENTER_HORIZONTAL;
        col.addView(logo, llp);

        String greeting = "";
        for (Snap.N n : s.nodes) {
            String t = n.text;
            if (t != null && (t.startsWith("Morning,") || t.startsWith("Afternoon,") || t.startsWith("Evening,"))) {
                greeting = t; break;
            }
        }
        if (greeting.length() == 0) greeting = "你好";
        TextView g = tv(zh(greeting), 30, INK, true);
        g.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        glp.setMargins(dp(20), dp(24), dp(20), 0);
        col.addView(g, glp);

        TextView sub = tv(zh("What should we work on?"), 16, 0xFF7C7C82, false);
        sub.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.setMargins(dp(20), dp(8), dp(20), 0);
        col.addView(sub, slp);

        col.addView(new View(this), new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        String projRaw = "No project";
        Snap.N pn = s.findText("No project");
        String projZh = zh("No project");

        LinearLayout projRow = new LinearLayout(this);
        projRow.setOrientation(LinearLayout.HORIZONTAL);
        projRow.setPadding(dp(17), 0, dp(17), dp(12));
        LinearLayout proj = new LinearLayout(this);
        proj.setOrientation(LinearLayout.HORIZONTAL);
        proj.setGravity(Gravity.CENTER_VERTICAL);
        proj.setPadding(dp(12), dp(8), dp(10), dp(8));
        GradientDrawable pbg = new GradientDrawable();
        pbg.setColor(Color.WHITE);
        pbg.setCornerRadius(dp(999));
        pbg.setStroke(dp(1), 0xFFE9E9EC);
        proj.setBackground(pbg);
        proj.addView(icon(R.drawable.ic_add, 0xFF6B6B70, 18));
        TextView pt = tv(projZh, 16, 0xFF55555A, false);
        LinearLayout.LayoutParams ptlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        ptlp.setMargins(dp(7), 0, dp(4), 0);
        proj.addView(pt, ptlp);
        proj.addView(icon(R.drawable.ic_dropdown, 0xFF8A8A8E, 16));
        clickSmart(proj, pn != null ? "No project" : "No project");
        projRow.addView(proj, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        col.addView(projRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // 输入卡片
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(4), dp(12), dp(4));
        GradientDrawable cbg = new GradientDrawable();
        cbg.setColor(Color.WHITE);
        cbg.setCornerRadius(dp(26));
        cbg.setStroke(dp(1), 0xFFE6E6E9);
        card.setBackground(cbg);
        card.setElevation(dp(2));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.setMargins(dp(16), 0, dp(16), dp(8));
        composer = new EditText(this);
        composer.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17); composer.setTypeface(baseTypeface);
        composer.setTextColor(INK);
        composer.setHintTextColor(0xFF9A9AA0);
        composer.setHint("问点什么…");
        composer.setBackground(null);
        composer.setPadding(0, 0, 0, 0);
        composer.setIncludeFontPadding(false);
        composer.setMinHeight(0);
        composer.setMinimumHeight(0);
        composer.setMinHeight(dp(41));
        composer.setGravity(Gravity.TOP | Gravity.START);
        composer.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        composer.setMinLines(1);
        composer.setMaxLines(4);
        composer.setText(composerText);
        card.addView(composer);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setMinimumHeight(dp(48));
        bar.addView(icon(R.drawable.ic_add, INK, 24));

        String modelDesc = null;
        Snap.N mn = s.findDescStarting("Model:");
        if (mn != null) modelDesc = mn.desc;
        String modelName = "模型", modelEffort = "";
        if (modelDesc != null) {
            String v = modelDesc.startsWith("Model:") ? modelDesc.substring(6).trim() : modelDesc;
            String zv = zh(v);
            int comma = zv.indexOf(',');
            if (comma > 0) {
                modelName = zv.substring(0, comma).trim();
                modelEffort = zh(zv.substring(comma + 1).trim());
            } else {
                modelName = zv;
            }
            if (modelName.startsWith("Gemini ")) modelName = modelName.substring(7).trim();
        }
        final String modelClick = modelDesc;
        LinearLayout mpill = new LinearLayout(this);
        mpill.setOrientation(LinearLayout.HORIZONTAL);
        mpill.setGravity(Gravity.CENTER_VERTICAL);
        mpill.setPadding(dp(9), dp(6), dp(10), dp(6));
        mpill.setBackground(round(0xFFF1F1F3, 999));
        SparkView sp = new SparkView(this);
        mpill.addView(sp, new LinearLayout.LayoutParams(dp(18), dp(18)));
        TextView mname = tv(modelName, 15, INK, false);
        mname.setSingleLine(true);
        mname.setEllipsize(TextUtils.TruncateAt.END);
        mname.setMaxWidth(dp(46));
        LinearLayout.LayoutParams mnlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        mnlp.setMargins(dp(6), 0, 0, 0);
        mpill.addView(mname, mnlp);
        if (modelEffort.length() > 0) {
            TextView meff = tv(modelEffort, 15, INK, false);
            LinearLayout.LayoutParams melp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            melp.setMargins(dp(6), 0, 0, 0);
            mpill.addView(meff, melp);
        }
        if (modelClick != null) click(mpill, modelClick);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        mlp.setMargins(dp(10), 0, 0, 0);
        bar.addView(mpill, mlp);
        bar.addView(spacer());
        bar.addView(icon(R.drawable.ic_shield, 0xFF6E6E73, 22));
        bar.addView(space(dp(14)));
        bar.addView(icon(R.drawable.ic_mic, INK, 23));
        bar.addView(space(dp(12)));
        bar.addView(sendCircle());
        card.addView(bar);

        col.addView(card, clp);
        page.addView(col, new FrameLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT));
        root.addView(page, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
    }

    private void sendCurrent() {
        if (composer == null) return;
        final String text = composer.getText().toString().trim();
        if (text.isEmpty()) return;
        composerText = "";
        composer.setText("");
        composer.clearFocus();
        new Thread(new Runnable() {
            @Override public void run() {
                ZhService zh = ZhService.get();
                if (zh == null) return;
                zh.setText(text);
                try { Thread.sleep(180); } catch (Exception ignored) {}
                for (int i = 0; i < 8; i++) {
                    if (zh.clickByLabel("Send prompt")) break;
                    try { Thread.sleep(150); } catch (Exception ignored) {}
                }
                h.post(new Runnable() { @Override public void run() {
                    cacheKey = "";
                    lastSig = "";
                    lastSnapshotAt = 0;
                }});
            }
        }).start();
    }

    // ---------------- 对话页 ----------------

    private void buildConversation(Snap s) {
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(12), dp(4), dp(12), dp(4));
        top.addView(iconView(R.drawable.ic_back, INK, "Back"));

        String title = headerTitle(s);
        if (title == null || title.length() == 0) title = "对话";
        TextView tt = tv(zh(title), 17, INK, true);
        tt.setSingleLine(true);
        tt.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        tlp.setMargins(dp(4), 0, dp(2), 0);
        top.addView(tt, tlp);
        top.addView(iconView(R.drawable.ic_more, INK, "More options"));
        root.addView(top, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        ScrollView scroll = new MapScrollView(this);
        pageScroll = scroll;
        scroll.setFillViewport(true);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(16), dp(4), dp(16), dp(16));

        String key = pageKey(s, 3);
        List<CBlock> items;
        synchronized (cache) { items = new ArrayList<>(cache); }
        if (!key.equals(cacheKey)) {
            TextView ld = tv("正在预存对话内容…", 14, SUB, false);
            ld.setGravity(Gravity.CENTER);
            list.addView(ld, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(120)));
        }
        String prev = null;
        boolean bullet = false;
        for (CBlock it : items) {
            String raw = it.raw;
            if (raw.equals(prev)) continue;
            prev = raw;
            if (raw.equals("•")) { bullet = true; continue; }
            String shown = zh(raw);
            if (bullet) { shown = "•  " + shown; bullet = false; }
            boolean small = TIME_PAT.matcher(raw).matches()
                    || raw.startsWith("Worked for ") || raw.startsWith("Thought for ") || raw.equals("Thought");
            if (it.kind == 2) {
                LinearLayout wrap = new LinearLayout(this);
                wrap.setOrientation(LinearLayout.HORIZONTAL);
                wrap.setGravity(Gravity.END);
                TextView bubble = tv(shown, 15, INK, false);
                bubble.setLineSpacing(dp(4), 1f);
                bubble.setPadding(dp(14), dp(10), dp(14), dp(10));
                bubble.setBackground(round(0xFFF1F2F4, 20));
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                blp.setMargins(dp(56), dp(6), 0, dp(10));
                wrap.addView(bubble, blp);
                list.addView(wrap, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            } else if (it.kind == 1) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(12), dp(9), dp(12), dp(9));
                row.setBackground(round(PILL, 12));
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                rlp.setMargins(0, dp(3), 0, dp(3));
                row.addView(tv("▸  " + shown, 13, SUB, false), new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
                row.addView(tv("›", 15, SUB, false));
                clickSmart(row, raw);
                list.addView(row, rlp);
            } else {
                TextView tvv = tv(shown, small ? 12 : 15, small ? SUB : INK, small);
                tvv.setLineSpacing(dp(4), 1f);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                lp.setMargins(0, small ? dp(2) : dp(8), 0, small ? dp(2) : dp(8));
                list.addView(tvv, lp);
            }
        }
        scroll.addView(list, new FrameLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        bottom.setGravity(Gravity.CENTER_VERTICAL);
        bottom.setPadding(dp(16), dp(6), dp(16), dp(18));
        LinearLayout pill = new LinearLayout(this);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setPadding(dp(10), dp(6), dp(8), dp(6));
        pill.setBackground(outline(999));
        ImageView add = icon(R.drawable.ic_add, INK, 22);
        click(add, "Add");
        pill.addView(add);
        pill.addView(space(dp(8)));
        composer = new EditText(this);
        composer.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15); composer.setTypeface(baseTypeface);
        composer.setTextColor(INK);
        composer.setHintTextColor(0xFF9A9AA0);
        composer.setHint("引导或提问");
        composer.setBackground(null);
        composer.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        composer.setMaxLines(4);
        composer.setText(composerText);
        composer.setPadding(0, 0, 0, 0);
        composer.setIncludeFontPadding(false);
        composer.setMinHeight(dp(36));
        pill.addView(composer, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        final ImageView mic = icon(R.drawable.ic_mic, INK, 22);
        click(mic, "Voice input");
        final ImageView send = sendCircle();
        send.setVisibility(View.GONE);
        composer.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence c, int s, int a, int b) {}
            @Override public void onTextChanged(CharSequence c, int s, int a, int b) {}
            @Override public void afterTextChanged(Editable e) {
                boolean has = e != null && e.toString().trim().length() > 0;
                mic.setVisibility(has ? View.GONE : View.VISIBLE);
                send.setVisibility(has ? View.VISIBLE : View.GONE);
            }
        });
        pill.addView(mic);
        pill.addView(send);
        bottom.addView(pill, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(bottom);
    }

    // ---------------- 弹出式菜单 ----------------

    private boolean isPopup(Snap s) {
        if (s.nodes.isEmpty()) return false;
        Rect r = s.nodes.get(0).bounds;
        return r.width() > 60 && r.width() < 600 && r.height() > 60 && r.height() < 1300;
    }

    private int iconForLabel(String raw) {
        if (raw == null) return R.drawable.ic_more;
        String l = raw.toLowerCase();
        if (l.contains("files")) return R.drawable.gs_stacks_vd_theme_24;
        if (l.contains("reconnect") || l.contains("refresh")) return R.drawable.gs_refresh_vd_theme_24;
        if (l.contains("rename")) return R.drawable.gs_edit_vd_theme_24;
        if (l.contains("unarchive")) return R.drawable.gs_unarchive_vd_theme_24;
        if (l.contains("archive")) return R.drawable.gs_archive_vd_theme_24;
        if (l.contains("pin") || l.contains("keep")) return R.drawable.gs_keep_vd_theme_24;
        if (l.contains("feedback")) return R.drawable.gs_feedback_vd_theme_24;
        if (l.contains("delete")) return R.drawable.gs_delete_vd_theme_24;
        if (l.contains("usage")) return R.drawable.gs_monitoring_vd_theme_24;
        if (l.contains("plugin")) return R.drawable.gs_extension_vd_theme_24;
        if (l.contains("notification")) return R.drawable.gs_notifications_vd_theme_24;
        if (l.contains("appearance")) return R.drawable.gs_contrast_vd_theme_24;
        if (l.contains("permission")) return R.drawable.gs_shield_vd_theme_24;
        if (l.contains("plan")) return R.drawable.gs_workspace_premium_vd_theme_24;
        if (l.contains("account") || l.contains("person")) return R.drawable.gs_account_circle_vd_theme_24;
        return 0;
    }

    private void buildPopup(Snap s) {
        Rect rootR = s.nodes.get(0).bounds;
        FrameLayout frame = new FrameLayout(this);
        if (underBitmap != null) {
            ImageView bg = new ImageView(this);
            bg.setImageBitmap(underBitmap);
            bg.setScaleType(ImageView.ScaleType.FIT_XY);
            frame.addView(bg, new FrameLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT));
        }
        frame.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                new Thread(new Runnable() { @Override public void run() {
                    ZhService zh = ZhService.get();
                    if (zh != null) zh.back();
                }}).start();
            }
        });

        List<Row> rows = new ArrayList<>();
        for (int i = 0; i < s.nodes.size(); i++) {
            Snap.N n = s.nodes.get(i);
            if (!n.clickable) continue;
            StringBuilder sb = new StringBuilder();
            for (int j = i; j < s.nodes.size(); j++) {
                int cur = j;
                boolean inside = false;
                while (cur >= 0) { if (cur == i) { inside = true; break; } cur = s.nodes.get(cur).parent; }
                if (!inside) break;
                Snap.N m = s.nodes.get(j);
                if (m.text != null && m.text.trim().length() > 0) {
                    if (sb.length() > 0) sb.append(' ');
                    sb.append(m.text.trim());
                }
            }
            if (sb.length() == 0) continue;
            Row r = new Row(1, n.bounds.top, sb.toString(), sb.toString());
            r.bottom = n.bounds.bottom;
            rows.add(r);
        }
        if (rows.isEmpty()) {
            for (Snap.N n : s.nodes) {
                if (n.text != null && n.text.trim().length() > 0)
                    rows.add(new Row(0, n.bounds.top, n.text.trim(), n.text.trim()));
            }
        }
        Collections.sort(rows, new Comparator<Row>() {
            @Override public int compare(Row a, Row b) { return a.top - b.top; }
        });

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable cbg = new GradientDrawable();
        cbg.setColor(Color.WHITE);
        cbg.setCornerRadius(dp(18));
        card.setBackground(cbg);
        card.setElevation(dp(10));
        card.setClipToOutline(true);
        int lastBottom = -1;
        for (Row r : rows) {
            if (lastBottom >= 0 && r.top - lastBottom > dp(6)) {
                View dv = new View(this);
                dv.setBackgroundColor(0xFFF0F0F0);
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, dp(1));
                dlp.setMargins(dp(16), 0, dp(16), 0);
                card.addView(dv, dlp);
            }
            boolean danger = r.label.toLowerCase().contains("delete");
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(20), 0, dp(16), 0);
            row.setMinimumHeight(dp(48));
            int icRes = iconForLabel(r.label);
            if (icRes != 0) {
                ImageView ic = icon(icRes, danger ? 0xFFD93025 : 0xFF4B4B50, 20);
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(20), dp(20));
                ilp.setMargins(0, 0, dp(14), 0);
                row.addView(ic, ilp);
            }
            row.addView(tv(zh(r.label), 16, danger ? 0xFFD93025 : INK, false),
                    new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            click(row, r.label);
            card.addView(row, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(48)));
            lastBottom = r.bottom > r.top ? r.bottom : r.top + dp(48);
        }

        int rw = root.getWidth() > 0 ? root.getWidth() : getResources().getDisplayMetrics().widthPixels;
        int rh = root.getHeight() > 0 ? root.getHeight() : getResources().getDisplayMetrics().heightPixels;
        float sx = rw / 636f, sy = rh / 1400f;
        int x = Math.round(rootR.left * sx);
        int y = Math.round(rootR.top * sy);
        int w = Math.round(rootR.width() * sx);
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(w, LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.setMargins(x, y, 0, 0);
        frame.addView(card, clp);
        root.addView(frame, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT));
    }

    // ---------------- 其它页面（设置等）通用映射 ----------------

    private void buildGeneric(Snap s) {
        FrameLayout top = new FrameLayout(this);
        top.setPadding(dp(8), dp(4), dp(8), dp(4));
        String title = null;
        if (s.findText("Settings") != null) title = "设置";
        if (title == null) {
            String ht = headerTitle(s);
            if (ht != null && ht.length() > 0) title = zh(ht);
        }
        if (title == null) title = "页面";
        TextView tt = tv(title, 18, INK, true);
        tt.setSingleLine(true);
        tt.setEllipsize(TextUtils.TruncateAt.END);
        tt.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        tlp.setMargins(dp(50), 0, dp(50), 0);
        top.addView(tt, tlp);
        boolean hasBack = s.findDesc("Back") != null;
        boolean hasClose = s.findDesc("Close") != null;
        if (hasBack) {
            ImageView b = iconView(R.drawable.ic_back, INK, "Back");
            FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(dp(40), dp(40));
            blp.gravity = Gravity.START | Gravity.CENTER_VERTICAL;
            top.addView(b, blp);
        } else if (hasClose) {
            ImageView x = iconView(R.drawable.ic_close, INK, "Close");
            FrameLayout.LayoutParams xlp = new FrameLayout.LayoutParams(dp(40), dp(40));
            xlp.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
            top.addView(x, xlp);
        }
        root.addView(top, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        ScrollView scroll = new MapScrollView(this);
        pageScroll = scroll;
        scroll.setFillViewport(true);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(16), dp(6), dp(16), dp(30));

        String key = pageKey(s, 5);
        List<CBlock> items;
        synchronized (cache) { items = new ArrayList<>(cache); }
        if (!key.equals(cacheKey)) {
            TextView ld = tv("正在预存页面内容…", 14, SUB, false);
            ld.setGravity(Gravity.CENTER);
            list.addView(ld, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(120)));
        }
        String prev = null;
        LinearLayout card = null;
        int lastTop = Integer.MIN_VALUE;
        for (CBlock it : items) {
            if (it.raw.equals(prev)) continue;
            prev = it.raw;
            if (it.kind == 1) {
                String label = it.raw, value = null;
                int sep = it.raw.indexOf('\u0001');
                if (sep >= 0) { label = it.raw.substring(0, sep); value = it.raw.substring(sep + 1); }
                if ("Upgrade".equals(label)) {
                    card = null; lastTop = Integer.MIN_VALUE;
                    TextView up = tv(zh(label), 16, Color.WHITE, true);
                    up.setGravity(Gravity.CENTER);
                    up.setPadding(dp(18), dp(12), dp(18), dp(12));
                    up.setBackground(round(BLUE, 999));
                    clickSmart(up, label);
                    LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                    ulp.setMargins(0, dp(6), 0, dp(12));
                    list.addView(up, ulp);
                    continue;
                }
                if (card == null || it.top - lastTop > dp(62)) {
                    card = new LinearLayout(this);
                    card.setOrientation(LinearLayout.VERTICAL);
                    GradientDrawable cbg = new GradientDrawable();
                    cbg.setColor(Color.WHITE);
                    cbg.setCornerRadius(dp(18));
                    cbg.setStroke(dp(1), 0xFFE9E9EC);
                    card.setBackground(cbg);
                    LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                    clp.setMargins(0, dp(8), 0, dp(8));
                    list.addView(card, clp);
                } else if (card.getChildCount() > 0) {
                    View dv = new View(this);
                    dv.setBackgroundColor(0xFFF2F2F2);
                    LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, dp(1));
                    dlp.setMargins(dp(16), 0, dp(16), 0);
                    card.addView(dv, dlp);
                }
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(16), 0, dp(16), 0);
                row.setMinimumHeight(dp(54));
                int icRes = iconForLabel(label);
                if (icRes == 0 && value != null && value.contains("@"))
                    icRes = R.drawable.gs_account_circle_vd_theme_24;
                if (icRes != 0) {
                    ImageView ic = icon(icRes, 0xFF4B4B50, 20);
                    LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(20), dp(20));
                    ilp.setMargins(0, 0, dp(12), 0);
                    row.addView(ic, ilp);
                }
                row.addView(tv(zh(label), 16, INK, false),
                        new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
                if (value != null && value.length() > 0) {
                    TextView vv = tv(zh(value), 15, 0xFF7C7C82, false);
                    LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                    vlp.setMargins(0, 0, dp(8), 0);
                    row.addView(vv, vlp);
                }
                row.addView(icon(R.drawable.ic_chevron_right, 0xFF9A9AA0, 18));
                clickSmart(row, label);
                card.addView(row, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, dp(54)));
                lastTop = it.top;
            } else {
                card = null; lastTop = Integer.MIN_VALUE;
                String shown = zh(it.raw);
                boolean header = shown.length() <= 24 && !shown.endsWith(".") && !shown.endsWith("。");
                TextView tvv = tv(shown, 13, header ? 0xFF5F6368 : SUB, header);
                tvv.setLineSpacing(dp(3), 1f);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                lp.setMargins(dp(12), header ? dp(18) : dp(6), dp(4), dp(6));
                list.addView(tvv, lp);
            }
        }
        scroll.addView(list, new FrameLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
    }

    // ---------------- 底部工作表（模型选择等非全屏页面） ----------------

    private Bitmap snapshotRoot() {
        if (root == null || root.getWidth() <= 0 || root.getHeight() <= 0) return null;
        Bitmap bmp = Bitmap.createBitmap(root.getWidth(), root.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        root.draw(c);
        return bmp;
    }

    private String sheetTitle(Snap s, int top) {
        Rect rootR = s.nodes.isEmpty() ? new Rect(0, 0, 636, 1400) : s.nodes.get(0).bounds;
        int best = -1, bestTop = Integer.MAX_VALUE;
        for (int i = 0; i < s.nodes.size(); i++) {
            Snap.N n = s.nodes.get(i);
            if (n.text == null || n.text.trim().length() == 0) continue;
            if (n.bounds.top < top || n.bounds.top > top + 190) continue;
            if (insideScrollable(s, i)) continue;
            if (Math.abs(n.bounds.centerX() - rootR.centerX()) > rootR.width() * 2 / 10) continue;
            if (n.bounds.top < bestTop) { best = i; bestTop = n.bounds.top; }
        }
        return best >= 0 ? s.nodes.get(best).text.trim() : null;
    }

    private List<Row> extractSheetRows(Snap s, int top) {
        List<Row> out = new ArrayList<>();
        Rect rootR = s.nodes.isEmpty() ? new Rect(0, 0, 636, 1400) : s.nodes.get(0).bounds;
        int contentIdx = -1;
        for (int i = 0; i < s.nodes.size(); i++) {
            Snap.N n = s.nodes.get(i);
            if (n.bounds.top >= top + 120 && n.bounds.bottom <= rootR.bottom + 4
                    && n.bounds.width() >= rootR.width() * 8 / 10
                    && n.bounds.height() > 20) {
                contentIdx = i; break;
            }
        }
        if (contentIdx >= 0) {
            collectSheet(s, contentIdx, out);
        } else {
            for (int i = 0; i < s.nodes.size(); i++) {
                Snap.N n = s.nodes.get(i);
                if (n.text == null || n.text.trim().length() == 0) continue;
                if (n.bounds.top < top + 60) continue;
                out.add(new Row(0, n.bounds.top, n.text.trim(), n.text.trim()));
            }
        }
        Collections.sort(out, new Comparator<Row>() {
            @Override public int compare(Row a, Row b) { return a.top - b.top; }
        });
        return out;
    }

    /** 把 sheet 内容里「可点的块」或「孤立的文字叶子」收成一行，可点块里的文字拆成 主文案/右侧值。 */
    private void collectSheet(Snap s, int idx, List<Row> out) {
        Snap.N n = s.nodes.get(idx);
        int rootW = s.nodes.isEmpty() ? 636 : s.nodes.get(0).bounds.width();
        boolean hasChild = false, hasChildText = false, hasBlockChild = false;
        for (int j = idx + 1; j < s.nodes.size(); j++) {
            int cur = j;
            boolean inside = false;
            while (cur >= 0) { if (cur == idx) { inside = true; break; } cur = s.nodes.get(cur).parent; }
            if (!inside) break;
            hasChild = true;
            Snap.N m = s.nodes.get(j);
            if (m.text != null && m.text.trim().length() > 0) hasChildText = true;
            if (m.clickable) hasBlockChild = true;
        }
        boolean isRow = n.clickable || (!hasBlockChild && hasChildText
                && n.bounds.width() >= rootW * 8 / 10
                && n.bounds.height() >= dp(34) && n.bounds.height() <= dp(66));
        if (isRow) {
            StringBuilder sb = new StringBuilder();
            String label = null, right = null, pct = null;
            boolean checked = false, icon = false;
            for (int j = idx; j < s.nodes.size(); j++) {
                int cur = j;
                boolean inside = false;
                while (cur >= 0) { if (cur == idx) { inside = true; break; } cur = s.nodes.get(cur).parent; }
                if (!inside) break;
                Snap.N m = s.nodes.get(j);
                if (m.checked) checked = true;
                if (m.text != null && m.text.trim().length() > 0) {
                    String t = m.text.trim();
                    if (label == null) label = t;
                    else if (t.matches("\\d+%")) pct = t;
                    else if (right == null) right = t;
                    if (sb.length() > 0) sb.append(' ');
                    sb.append(t);
                } else if (j > idx && m.cls != null && m.cls.endsWith(".View")
                        && m.bounds.width() > 0 && m.bounds.width() <= 60
                        && m.bounds.height() > 0 && m.bounds.height() <= 60
                        && m.bounds.right <= n.bounds.left + 84) {
                    icon = true;
                }
            }
            if (sb.length() == 0) return;
            Row r = new Row(1, n.bounds.top, sb.toString(), label != null ? label : sb.toString());
            r.bottom = n.bounds.bottom;
            r.label = label != null ? label : sb.toString();
            if (pct != null) r.right = pct;
            else if (right != null) { r.right = right; r.chevron = true; }
            r.checked = checked;
            r.icon = icon || (r.right != null && r.right.endsWith("%"));
            out.add(r);
            return;
        }
        if (!hasChild && n.text != null && n.text.trim().length() > 0) {
            if (n.text != null && n.text.trim().length() > 0)
                out.add(new Row(0, n.bounds.top, n.text.trim(), n.text.trim()));
            return;
        }
        if (!hasChildText) return;
        if (!hasChild) return;
        for (int j = idx + 1; j < s.nodes.size(); j++) {
            Snap.N m = s.nodes.get(j);
            if (m.parent == idx) collectSheet(s, j, out);
        }
    }

    private void buildSheet(Snap s) {
        int top = sheetTop(s);
        Rect rootR = s.nodes.isEmpty() ? new Rect(0, 0, 636, 1400) : s.nodes.get(0).bounds;
        if (rootR.height() <= 0) rootR.set(0, 0, 636, 1400);
        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(Color.WHITE);
        if (underBitmap != null) {
            ImageView bg = new ImageView(this);
            bg.setImageBitmap(underBitmap);
            bg.setScaleType(ImageView.ScaleType.FIT_XY);
            frame.addView(bg, new FrameLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT));
        }
        String scrimLabel = null;
        for (Snap.N n : s.nodes) {
            if (n.clickable && n.desc != null && n.bounds.top <= rootR.top + 8
                    && n.bounds.bottom < rootR.bottom - rootR.height() / 10
                    && n.bounds.width() >= rootR.width() * 9 / 10
                    && (n.desc.contains("工作表") || n.desc.toLowerCase().contains("sheet"))) {
                scrimLabel = n.desc; break;
            }
        }
        View scrim = new View(this);
        scrim.setBackgroundColor(0x4D000000);
        if (scrimLabel != null) {
            click(scrim, scrimLabel);
        } else {
            scrim.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    new Thread(new Runnable() { @Override public void run() {
                        ZhService zh = ZhService.get();
                        if (zh == null) return;
                        if (!zh.clickByLabel("Close")) zh.clickByLabel("Back");
                    }}).start();
                }
            });
        }
        frame.addView(scrim, new FrameLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT));

        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bgd = new GradientDrawable();
        bgd.setColor(0xFFFBFBFB);
        bgd.setCornerRadii(new float[]{dp(24), dp(24), dp(24), dp(24), 0, 0, 0, 0});
        sheet.setBackground(bgd);

        View handle = new View(this);
        handle.setBackground(round(0xFF8A8A8E, 999));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(dp(32), dp(3));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.setMargins(0, dp(22), 0, 0);
        sheet.addView(handle, hlp);

        String titleRaw = sheetTitle(s, top);
        FrameLayout hdr = new FrameLayout(this);
        if (titleRaw != null && titleRaw.length() > 0) {
            TextView tt = tv(zh(titleRaw), 20, INK, true);
            tt.setSingleLine(true);
            tt.setEllipsize(TextUtils.TruncateAt.END);
            tt.setGravity(Gravity.CENTER);
            FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
            tlp.setMargins(dp(60), 0, dp(60), 0);
            hdr.addView(tt, tlp);
        }
        boolean hasBack = s.findDesc("Back") != null;
        ImageView x = new ImageView(this);
        x.setImageResource(hasBack ? R.drawable.ic_back : R.drawable.ic_close);
        x.setColorFilter(INK);
        x.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        int xp = dp(14);
        x.setPadding(xp, xp, xp, xp);
        GradientDrawable xbg = new GradientDrawable();
        xbg.setColor(Color.WHITE);
        xbg.setShape(GradientDrawable.OVAL);
        xbg.setStroke(dp(1), 0xFFE6E6E9);
        x.setBackground(xbg);
        x.setContentDescription(hasBack ? "Back" : "Close");
        click(x, hasBack ? "Back" : "Close");
        FrameLayout.LayoutParams xlp = new FrameLayout.LayoutParams(dp(48), dp(48));
        xlp.gravity = (hasBack ? Gravity.START : Gravity.END) | Gravity.CENTER_VERTICAL;
        xlp.setMargins(hasBack ? dp(12) : 0, 0, hasBack ? 0 : dp(12), 0);
        hdr.addView(x, xlp);
        LinearLayout.LayoutParams hdrlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48));
        hdrlp.setMargins(0, dp(18), 0, 0);
        sheet.addView(hdr, hdrlp);

        View hdrLine = new View(this);
        hdrLine.setBackgroundColor(0xFFF0F0F1);
        sheet.addView(hdrLine, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1)));

        ScrollView sc = new MapScrollView(this);
        pageScroll = sc;
        sc.setFillViewport(true);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(16), dp(12), dp(16), dp(20));

        List<Row> rows = extractSheetRows(s, top);
        LinearLayout card = null;
        int lastBottom = Integer.MIN_VALUE;
        boolean firstCard = true;
        for (Row r : rows) {
            if (r.kind == 1) {
                if (card == null || r.top - lastBottom > dp(10)) {
                    card = new LinearLayout(this);
                    card.setOrientation(LinearLayout.VERTICAL);
                    GradientDrawable cbg = new GradientDrawable();
                    cbg.setColor(Color.WHITE);
                    cbg.setCornerRadius(dp(16));
                    card.setBackground(cbg);
                    card.setElevation(dp(1));
                    LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                    clp.setMargins(0, firstCard ? 0 : dp(14), 0, 0);
                    firstCard = false;
                    list.addView(card, clp);
                    lastBottom = r.bottom > r.top ? r.bottom : r.top + dp(48);
                } else {
                    View dv = new View(this);
                    dv.setBackgroundColor(0xFFF2F2F2);
                    LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, dp(1));
                    dlp.setMargins(dp(16), 0, dp(16), 0);
                    card.addView(dv, dlp);
                }
                addSheetRow(card, r);
                lastBottom = r.bottom > r.top ? r.bottom : r.top + dp(48);
            } else {
                card = null;
                lastBottom = Integer.MIN_VALUE;
                TextView tvv = tv(zh(r.title), 13, 0xFF69696B, false);
                tvv.setLineSpacing(dp(3), 1f);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                lp.setMargins(dp(16), dp(8), dp(4), dp(4));
                list.addView(tvv, lp);
            }
        }
        sc.addView(list, new FrameLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        sheet.addView(sc, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        int screenH = root.getHeight() > 0 ? root.getHeight() : getResources().getDisplayMetrics().heightPixels;
        float frac = (top - rootR.top) / (float) rootR.height();
        int sheetH = Math.max(dp(140), Math.round(dp(800) * (1f - frac)));
        if (sheetH > screenH) sheetH = screenH;
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, sheetH);
        slp.gravity = Gravity.BOTTOM;
        frame.addView(sheet, slp);
        root.addView(frame, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT));
    }

    private void addSheetRow(LinearLayout card, Row r) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), 0, dp(16), 0);
        boolean pct = r.right != null && r.right.endsWith("%");
        boolean twoLine = r.right != null && r.right.length() > 10 && !pct;
        int rowH = twoLine ? dp(68) : dp(47);
        row.setMinimumHeight(rowH);
        if (r.icon) {
            SparkView sp = new SparkView(this);
            LinearLayout.LayoutParams splp = new LinearLayout.LayoutParams(dp(20), dp(20));
            splp.setMargins(0, 0, dp(12), 0);
            row.addView(sp, splp);
        }
        if (twoLine) {
            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            TextView lab = tv(zh(r.label), 16, INK, false);
            lab.setSingleLine(true);
            lab.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(lab);
            TextView desc = tv(zh(r.right), 13, 0xFF6B6B70, false);
            desc.setLineSpacing(dp(2), 1f);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            dlp.setMargins(0, dp(2), 0, 0);
            texts.addView(desc, dlp);
            row.addView(texts, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            if (r.checked) row.addView(icon(R.drawable.ic_check, BLUE, 20));
            clickSmart(row, r.label);
            card.addView(row, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, rowH));
            return;
        }
        TextView lab = tv(zh(r.label), 16, INK, false);
        lab.setSingleLine(true);
        lab.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(lab, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        if (r.right != null && r.right.length() > 0) {
            TextView rv = tv(pct ? r.right : zh(r.right), pct ? 14 : 16,
                    pct ? 0xFF9A9AA0 : 0xFF6B6B70, false);
            LinearLayout.LayoutParams rvlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            if (r.checked) rvlp.setMargins(0, 0, dp(14), 0);
            row.addView(rv, rvlp);
        }
        if (r.checked) {
            row.addView(icon(R.drawable.ic_check, BLUE, 20));
        } else if (r.chevron) {
            row.addView(icon(R.drawable.ic_chevron_right, 0xFF8A8A8E, 18));
        }
        clickSmart(row, r.label);
        card.addView(row, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, rowH));
    }

    /** 普通 ScrollView：内容已经在壳里预存好了，滑动就是本地滚，不再等正版。 */
    private class MapScrollView extends ScrollView {
        MapScrollView(android.content.Context c) {
            super(c);
            setVerticalScrollBarEnabled(false);
        }
    }

    // ---------------- 小工具 ----------------

    private static class Row {
        final int kind; final int top; final String title; final String time;
        int bottom;
        String label = "";
        String right = "";
        boolean checked;
        boolean chevron;
        boolean icon;
        Row(int kind, int top, String title, String time) {
            this.kind = kind; this.top = top; this.title = title; this.time = time;
            this.label = title;
        }
    }

    private String stripArrow(String s) {
        if (s == null) return "";
        return s.replace("›", "").replace("⌄", "").trim();
    }

    private String zh(String en) {
        if (en == null) return "";
        String z = Dict.get(this).translate(en);
        if (z != null) return z;
        if (en.startsWith("Morning,")) return "早上好，" + en.substring(8).trim();
        if (en.startsWith("Afternoon,")) return "下午好，" + en.substring(10).trim();
        if (en.startsWith("Evening,")) return "晚上好，" + en.substring(8).trim();
        if (en.startsWith("Worked for ")) return "工作了 " + en.substring(11);
        if (en.startsWith("Thought for ")) return "思考了 " + en.substring(12);
        if (en.equals("Thought")) return "思考";
        return en;
    }

    private void click(View v, final String label) {
        v.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View x) {
                new Thread(new Runnable() {
                    @Override public void run() {
                        ZhService zh = ZhService.get();
                        if (zh != null) zh.clickByLabel(label);
                    }
                }).start();
            }
        });
    }

    /** 点了壳里的行：先直接点正版；正版当前这屏没有这个节点时，滚着找（纠正）。 */
    private void clickSmart(View v, final String label) {
        v.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View x) {
                new Thread(new Runnable() {
                    @Override public void run() {
                        ZhService zh = ZhService.get();
                        if (zh != null) zh.clickLabelWithScroll(label);
                    }
                }).start();
            }
        });
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private TextView tv(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s == null ? "" : s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(baseTypeface, bold ? Typeface.BOLD : Typeface.NORMAL);
        t.setIncludeFontPadding(false);
        return t;
    }

    private ImageView iconView(int res, int color, String desc) {
        ImageView iv = new ImageView(this);
        iv.setImageResource(res);
        iv.setColorFilter(color);
        iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        iv.setContentDescription(desc);
        iv.setBackground(round(PILL, 999));
        int p = dp(9);
        iv.setPadding(p, p, p, p);
        iv.setLayoutParams(new LinearLayout.LayoutParams(dp(40), dp(40)));
        click(iv, desc);
        return iv;
    }

    private ImageView sendBtn() {
        ImageView iv = new ImageView(this);
        iv.setImageResource(R.drawable.ic_up);
        iv.setColorFilter(Color.WHITE);
        iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        iv.setBackground(round(BLUE, 999));
        int p = dp(10);
        iv.setPadding(p, p, p, p);
        iv.setLayoutParams(new LinearLayout.LayoutParams(dp(42), dp(42)));
        iv.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { sendCurrent(); }
        });
        return iv;
    }

    /** 顶栏/弹层标题栏右上角的圆形关闭按钮（白底细描边）。 */
    private ImageView closeBtn() {
        ImageView iv = new ImageView(this);
        iv.setImageResource(R.drawable.ic_close);
        iv.setColorFilter(INK);
        iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        int p = dp(10);
        iv.setPadding(p, p, p, p);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.WHITE);
        bg.setShape(GradientDrawable.OVAL);
        bg.setStroke(dp(1), 0xFFE6E6E9);
        iv.setBackground(bg);
        iv.setContentDescription("Close");
        click(iv, "Close");
        iv.setLayoutParams(new LinearLayout.LayoutParams(dp(40), dp(40)));
        return iv;
    }

    /** 纯图标（无圆底、无点击监听），给卡片内部排版用。 */
    private ImageView icon(int res, int color, int sizeDp) {
        ImageView iv = new ImageView(this);
        iv.setImageResource(res);
        iv.setColorFilter(color);
        iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        iv.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        return iv;
    }

    private ImageView sendCircle() {
        ImageView iv = new ImageView(this);
        iv.setImageResource(R.drawable.ic_up);
        iv.setColorFilter(Color.WHITE);
        iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        int p = dp(9);
        iv.setPadding(p, p, p, p);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF1A73E8);
        bg.setShape(GradientDrawable.OVAL);
        iv.setBackground(bg);
        iv.setLayoutParams(new LinearLayout.LayoutParams(dp(38), dp(38)));
        iv.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { sendCurrent(); }
        });
        return iv;
    }

    private TextView bigBtn(String label) {
        TextView t = tv(label, 16, Color.WHITE, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(18), dp(14), dp(18), dp(14));
        t.setBackground(round(BLUE, 999));
        return t;
    }

    private GradientDrawable round(int fill, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private GradientDrawable outline(int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.WHITE);
        g.setCornerRadius(dp(radiusDp));
        g.setStroke(dp(1), LINE);
        return g;
    }

    private View space(int w) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(w, 1));
        return v;
    }

    private View vspace(int h) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, h));
        return v;
    }

    private View spacer() {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1f));
        return v;
    }
}
