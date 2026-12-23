package com.dsh.agzh;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 虚拟屏守护 vsd 的自举与安全管理：
 *  - 使用 Shizuku（uid 2000）在 /data/local/tmp/agzh-vsd (0700) 隔离目录部署 vs-daemon.dex (0400) 与 token (0600)
 *  - 拷贝完成后立即清除 App 外部目录临时文件，避免明文 token 与 DEX 长期残留
 *  - 使用 A11ySettingsHelper 按冒号精确管理 enabled_accessibility_services，不破坏其他无障碍服务
 *  - 缓存虚拟屏 displayId / 尺寸，提供定向虚拟屏 KEYCODE_BACK 注入与 /launch 封装
 */
public final class Vsd {
    static final String TAG = "AgZh";
    static final int DEFAULT_PORT = 18243;
    static final String PREF = "vsd";
    static final String SHELL_DIR = "/data/local/tmp/agzh-vsd";
    static final String SHELL_DEX = SHELL_DIR + "/vs-daemon.dex";
    static final String SHELL_TOKEN = SHELL_DIR + "/token";
    static final String SHELL_LOG = SHELL_DIR + "/vsd.log";
    static final String TARGET_PKG = "com.google.android.apps.antigravity";
    static final String TARGET_ACT = ".mobile.MobileMainActivity";

    private static final Pattern DISPLAY_ID_PAT = Pattern.compile("\"displayId\"\\s*:\\s*(\\d+)");
    private static final Pattern WIDTH_PAT = Pattern.compile("\"width\"\\s*:\\s*(\\d+)");
    private static final Pattern HEIGHT_PAT = Pattern.compile("\"height\"\\s*:\\s*(\\d+)");

    static volatile boolean busy = false;
    static volatile long lastTry = 0;
    static volatile long lastReq = 0;
    static volatile boolean waitingPermission = false;
    static volatile boolean permRequestedOnce = false;
    static volatile boolean listenerRegistered = false;
    static volatile String lastMsg = "";
    static volatile Object daemonProc = null;
    static volatile boolean cachedHealthy = false;
    static volatile int cachedDisplayId = -1;
    static volatile int cachedWidth = 636;
    static volatile int cachedHeight = 1400;

    private Vsd() {}

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREF, 0);
    }

    public static int port(Context c) {
        return prefs(c).getInt("port", DEFAULT_PORT);
    }

    public static int displayWidth() {
        return cachedWidth > 0 ? cachedWidth : 636;
    }

    public static int displayHeight() {
        return cachedHeight > 0 ? cachedHeight : 1400;
    }

    public static int primaryDisplayId(Context c) {
        if (cachedDisplayId > 0) return cachedDisplayId;
        if (Looper.myLooper() == Looper.getMainLooper()) return cachedDisplayId;
        String resp = get(c, "/list");
        parseListMeta(resp);
        return cachedDisplayId;
    }

    private static void parseListMeta(String json) {
        if (json == null || json.isEmpty()) return;
        try {
            Matcher dm = DISPLAY_ID_PAT.matcher(json);
            if (dm.find()) cachedDisplayId = Integer.parseInt(dm.group(1));
            Matcher wm = WIDTH_PAT.matcher(json);
            if (wm.find()) cachedWidth = Integer.parseInt(wm.group(1));
            Matcher hm = HEIGHT_PAT.matcher(json);
            if (hm.find()) cachedHeight = Integer.parseInt(hm.group(1));
        } catch (Throwable ignored) {}
    }

    public static String token(Context c) {
        SharedPreferences p = prefs(c);
        String t = p.getString("token", "");
        if (t.length() < 16) {
            byte[] b = new byte[16];
            new SecureRandom().nextBytes(b);
            StringBuilder sb = new StringBuilder(32);
            for (byte x : b) sb.append(String.format("%02x", x));
            t = sb.toString();
            p.edit().putString("token", t).apply();
        }
        return t;
    }

    static String shq(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }

    static File dexFile(Context c) {
        return new File(c.getExternalFilesDir(null), "vs-daemon.dex");
    }

    static File tokenFile(Context c) {
        return new File(c.getExternalFilesDir(null), "vsd-token");
    }

    static void copyDex(Context c) throws Exception {
        File f = dexFile(c);
        InputStream is = null;
        OutputStream os = null;
        try {
            is = c.getAssets().open("vsd/vs-daemon.dex");
            os = new FileOutputStream(f);
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) > 0) os.write(buf, 0, n);
            os.flush();
            f.setReadable(true, false);
            Log.i(TAG, "vsd dex staged bytes=" + f.length());
        } finally {
            if (os != null) try { os.close(); } catch (Throwable ignored) {}
            if (is != null) try { is.close(); } catch (Throwable ignored) {}
        }
    }

    static void writeToken(Context c) throws Exception {
        File f = tokenFile(c);
        FileOutputStream os = null;
        try {
            os = new FileOutputStream(f);
            os.write((token(c) + "\n").getBytes(StandardCharsets.UTF_8));
            os.flush();
            f.setReadable(true, false);
        } finally {
            if (os != null) try { os.close(); } catch (Throwable ignored) {}
        }
    }

    private static void cleanupStagingFiles(Context c) {
        try {
            File df = dexFile(c);
            if (df.exists()) df.delete();
        } catch (Throwable ignored) {}
        try {
            File tf = tokenFile(c);
            if (tf.exists()) tf.delete();
        } catch (Throwable ignored) {}
    }

    public static boolean healthy(Context c) {
        if (Looper.myLooper() == Looper.getMainLooper()) return cachedHealthy;
        String resp = get(c, "/list");
        boolean ok = resp != null;
        if (ok) parseListMeta(resp);
        cachedHealthy = ok;
        return ok;
    }

    static String get(Context c, String path) {
        HttpURLConnection con = null;
        InputStream is = null;
        try {
            con = (HttpURLConnection) new URL("http://127.0.0.1:" + port(c) + path).openConnection();
            con.setConnectTimeout(700);
            con.setReadTimeout(700);
            con.setRequestProperty("x-token", token(c));
            int code = con.getResponseCode();
            if (code != 200) {
                Log.w(TAG, "vsd http " + path + " code=" + code);
                return null;
            }
            is = con.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[2048];
            int n;
            while ((n = is.read(buf)) > 0) bo.write(buf, 0, n);
            return new String(bo.toByteArray(), StandardCharsets.UTF_8);
        } catch (Throwable t) {
            Log.w(TAG, "vsd http " + path + " err=" + t);
            return null;
        } finally {
            if (is != null) try { is.close(); } catch (Throwable ignored) {}
            if (con != null) con.disconnect();
        }
    }

    /** 启动正版 Antigravity 到虚拟屏 slot 0。仅允许启动官方目标包名。 */
    public static boolean launchTarget(Context c) {
        HttpURLConnection con = null;
        OutputStream os = null;
        try {
            con = (HttpURLConnection) new URL("http://127.0.0.1:" + port(c) + "/launch").openConnection();
            con.setConnectTimeout(1500);
            con.setReadTimeout(2500);
            con.setRequestMethod("POST");
            con.setDoOutput(true);
            con.setRequestProperty("x-token", token(c));
            con.setRequestProperty("Content-Type", "application/json");
            String body = "{\"pkg\":\"" + TARGET_PKG + "\",\"act\":\"" + TARGET_ACT + "\",\"i\":0,\"wm\":5}";
            os = con.getOutputStream();
            os.write(body.getBytes(StandardCharsets.UTF_8));
            os.flush();
            os.close();
            os = null;
            int code = con.getResponseCode();
            Log.i(TAG, "launch->" + code);
            return code == 200;
        } catch (Throwable t) {
            Log.e(TAG, "launch", t);
            return false;
        } finally {
            if (os != null) try { os.close(); } catch (Throwable ignored) {}
            if (con != null) con.disconnect();
        }
    }

    /** 通过 Shizuku 向指定虚拟屏注入 KEYCODE_BACK (4)。严禁对物理主屏 displayId <= 0 调用。 */
    public static boolean sendBackKey(int displayId) {
        if (displayId <= 0) return false;
        try {
            if (!shizukuBinderAlive() || !shizukuGranted()) return false;
            shellWait("input -d " + displayId + " keyevent 4");
            Log.i(TAG, "backKey d" + displayId);
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "sendBackKey", t);
            return false;
        }
    }

    static Class<?> shizukuClass() throws ClassNotFoundException {
        return Class.forName("rikka.shizuku.Shizuku");
    }

    public static boolean shizukuBinderAlive() {
        try {
            Object r = shizukuClass().getMethod("pingBinder").invoke(null);
            return Boolean.TRUE.equals(r);
        } catch (Throwable t) {
            return false;
        }
    }

    static synchronized void resetPermissionRequest() {
        long now = System.currentTimeMillis();
        // 允许用户在拒绝回调后或等待超时(60s)后重试，但不要丢弃仍在途请求的状态。
        if (waitingPermission && now - lastReq < 60000) return;
        waitingPermission = false;
        permRequestedOnce = false;
        lastReq = 0;
    }

    static synchronized void ensurePermissionListener() {
        if (listenerRegistered) return;
        try {
            Class<?> shizuku = shizukuClass();
            Class<?> listenerCls = Class.forName("rikka.shizuku.Shizuku$OnRequestPermissionResultListener");
            Object proxy = java.lang.reflect.Proxy.newProxyInstance(
                    listenerCls.getClassLoader(),
                    new Class<?>[]{listenerCls},
                    new java.lang.reflect.InvocationHandler() {
                        @Override
                        public Object invoke(Object p, Method m, Object[] args) {
                            String name = m.getName();
                            if (m.getDeclaringClass() == Object.class) {
                                if ("equals".equals(name)) {
                                    return p == (args == null ? null : args[0]);
                                }
                                if ("hashCode".equals(name)) {
                                    return System.identityHashCode(p);
                                }
                                if ("toString".equals(name)) {
                                    return "ShizukuPermissionResultListener";
                                }
                            }
                            if ("onRequestPermissionResult".equals(name) && args != null && args.length >= 2) {
                                int code = args[0] instanceof Integer ? (Integer) args[0] : -1;
                                int result = args[1] instanceof Integer ? (Integer) args[1] : -1;
                                waitingPermission = false;
                                Log.i(TAG, "vsd permCallback code=" + code + " result=" + result);
                                if (result == PackageManager.PERMISSION_GRANTED) {
                                    lastMsg = "Shizuku 已授权，正在启动守护…";
                                    lastTry = 0;
                                } else {
                                    lastMsg = "Shizuku 授权被拒绝，请点「一键启动」重试";
                                }
                            }
                            return null;
                        }
                    });
            shizuku.getMethod("addRequestPermissionResultListener", listenerCls).invoke(null, proxy);
            listenerRegistered = true;
            Log.i(TAG, "vsd permListener registered");
        } catch (Throwable t) {
            Log.w(TAG, "permListener register err=" + t);
        }
    }

    static boolean shizukuGranted() {
        try {
            Object r = shizukuClass().getMethod("checkSelfPermission").invoke(null);
            boolean ok = r instanceof Integer && ((Integer) r) == PackageManager.PERMISSION_GRANTED;
            if (!ok) {
                Log.w(TAG, "vsd checkSelfPermission=" + r);
            }
            return ok;
        } catch (Throwable t) {
            Log.w(TAG, "vsd checkSelfPermission err=" + t);
            return false;
        }
    }

    static synchronized void requestShizuku() {
        ensurePermissionListener();
        if (waitingPermission || permRequestedOnce) return;
        lastReq = System.currentTimeMillis();
        waitingPermission = true;
        permRequestedOnce = true;
        try {
            shizukuClass().getMethod("requestPermission", int.class).invoke(null, 7361);
            Log.i(TAG, "vsd requestPermission");
        } catch (Throwable t) {
            waitingPermission = false;
            permRequestedOnce = false;
            Log.w(TAG, "requestPermission", t);
        }
    }

    static Object shell(String cmd) throws Exception {
        Object binder = shizukuClass().getMethod("getBinder").invoke(null);
        Class<?> stub = Class.forName("moe.shizuku.server.IShizukuService$Stub");
        Object svc = stub.getMethod("asInterface", android.os.IBinder.class).invoke(null, binder);
        Method m = svc.getClass().getMethod("newProcess",
                String[].class, String[].class, String.class);
        return m.invoke(svc, new String[]{"/system/bin/sh", "-c", cmd}, null, "/data/local/tmp");
    }

    static void shellWait(String cmd) throws Exception {
        Object rp = shell(cmd);
        if (rp == null) return;
        try {
            rp.getClass().getMethod("waitFor").invoke(rp);
        } catch (Throwable t) {
            for (int i = 0; i < 100; i++) {
                try {
                    Object a = rp.getClass().getMethod("alive").invoke(rp);
                    if (!Boolean.TRUE.equals(a)) return;
                } catch (Throwable ignored) {}
                Thread.sleep(50);
            }
        }
    }

    public static boolean isAccessibilityEnabled(Context c) {
        try {
            String v = Settings.Secure.getString(c.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            return A11ySettingsHelper.containsService(v, c.getPackageName(), ZhService.class.getName());
        } catch (Throwable t) {
            return false;
        }
    }

    static boolean enableAccessibility(Context c) {
        try {
            if (!shizukuBinderAlive() || !shizukuGranted()) return false;
            String cur = Settings.Secure.getString(c.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            String updated = A11ySettingsHelper.addService(cur, c.getPackageName(), ZhService.class.getName());
            shellWait("settings put secure enabled_accessibility_services " + shq(updated)
                    + "; settings put secure accessibility_enabled 1");
            Log.i(TAG, "vsd a11y enabled");
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "enableA11y", t);
            return false;
        }
    }

    static boolean kickAccessibility(Context c) {
        try {
            if (!shizukuBinderAlive() || !shizukuGranted()) return false;
            String cur = Settings.Secure.getString(c.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (A11ySettingsHelper.containsService(cur, c.getPackageName(), ZhService.class.getName())) {
                String without = A11ySettingsHelper.removeService(cur, c.getPackageName(), ZhService.class.getName());
                shellWait("settings put secure enabled_accessibility_services " + shq(without));
                Thread.sleep(400);
            }
            String full = A11ySettingsHelper.addService(cur, c.getPackageName(), ZhService.class.getName());
            shellWait("settings put secure enabled_accessibility_services " + shq(full)
                    + "; settings put secure accessibility_enabled 1");
            Log.i(TAG, "vsd a11y kick");
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "kickA11y", t);
            return false;
        }
    }

    static boolean startDaemon(Context c) {
        try {
            if (!shizukuBinderAlive()) {
                lastMsg = "Shizuku 服务没有在跑（去 Shizuku App 里激活一次）";
                return false;
            }
            if (!shizukuGranted()) {
                lastMsg = "等待 Shizuku 授权…";
                requestShizuku();
                return false;
            }
            copyDex(c);
            writeToken(c);
            // 单独执行 pkill，避免与后续启动命令同处一个 sh -c 导致自杀。
            shellWait("pkill -f 'dsh[.]VsDaemon' >/dev/null 2>&1");
            // 使用 0700 隔离目录并立即收紧权限（dex 0400 只读，兼容 Android 14+ 只读 DEX 限制；token 0600）。
            String stageDex = shq(dexFile(c).getAbsolutePath());
            String stageToken = shq(tokenFile(c).getAbsolutePath());
            shellWait("rm -rf " + SHELL_DIR
                    + " && mkdir -m 700 " + SHELL_DIR
                    + " && cp " + stageDex + " " + SHELL_DEX
                    + " && cp " + stageToken + " " + SHELL_TOKEN
                    + " && chmod 400 " + SHELL_DEX
                    + " && chmod 600 " + SHELL_TOKEN);
            Object rp = shell("umask 077; export CLASSPATH=" + SHELL_DEX + "; "
                    + "nohup app_process /system/bin dsh.VsDaemon " + port(c) + " " + SHELL_TOKEN
                    + " >>" + SHELL_LOG + " 2>&1 </dev/null & wait");
            daemonProc = rp;
            boolean alive = false;
            try { alive = Boolean.TRUE.equals(rp.getClass().getMethod("alive").invoke(rp)); } catch (Throwable ignored) {}
            Log.i(TAG, "vsd spawn held alive=" + alive);
            lastMsg = "正在启动虚拟屏守护…";
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "startDaemon", t);
            lastMsg = "启动守护失败：" + t;
            return false;
        } finally {
            // 拷贝入隔离目录后立即清除外部目录中的明文 token 与临时 dex。
            cleanupStagingFiles(c);
        }
    }

    /** 起守护 → 等健康 → 开无障碍。可从任意后台线程调，内部节流。 */
    public static boolean ensure(Context c) {
        if (healthy(c)) {
            if (!isAccessibilityEnabled(c)) enableAccessibility(c);
            lastMsg = "";
            return true;
        }
        long now = System.currentTimeMillis();
        if (busy || now - lastTry < 2500) return false;
        busy = true;
        lastTry = now;
        boolean ok = false;
        try {
            if (startDaemon(c)) {
                for (int i = 0; i < 20; i++) {
                    try { Thread.sleep(500); } catch (Throwable ignored) {}
                    if (healthy(c)) { ok = true; break; }
                }
                if (!ok) lastMsg = "守护启动超时（" + SHELL_LOG + "）";
            }
            if (ok) {
                enableAccessibility(c);
                lastMsg = "";
            }
        } finally {
            busy = false;
        }
        Log.i(TAG, "vsd ensure ok=" + ok + " msg=" + lastMsg);
        return ok;
    }

    public static String status(Context c) {
        if (healthy(c)) return "虚拟屏守护已就绪";
        if (!shizukuBinderAlive()) return "还没有可用的 Shizuku 服务";
        if (!shizukuGranted()) return "等待 Shizuku 授权";
        return "正在启动虚拟屏守护…";
    }
}
