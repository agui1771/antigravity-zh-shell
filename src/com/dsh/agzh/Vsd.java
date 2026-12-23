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
import java.security.SecureRandom;

/**
 * 虚拟屏守护 vsd 的自举：
 *  - 用 Shizuku（uid 2000）把 vs-daemon.dex 起成 app_process 进程（默认 18243）
 *  - token 由本 App 生成，落在 App 外部文件目录，token/端口同时存在 SharedPreferences
 *  - 顺手用 shell 把本 App 的无障碍服务加进 enabled_accessibility_services
 * 这样不再依赖 Tdsh 预先起好的 18241 或写死的 token。
 */
public final class Vsd {
    static final String TAG = "AgZh";
    static final int DEFAULT_PORT = 18243;
    static final String PREF = "vsd";
    static final String SHELL_DEX = "/data/local/tmp/agzh-vsd.dex";
    static final String SHELL_TOKEN = "/data/local/tmp/agzh-vsd.token";
    static final String SHELL_LOG = "/data/local/tmp/agzh-vsd.log";

    static volatile boolean busy = false;
    static volatile long lastTry = 0;
    static volatile long lastReq = 0;
    static volatile String lastMsg = "";
    static volatile Object daemonProc = null;
    // 主线程不能做网络请求；主线程只读这个缓存，真实探测都在后台线程里做。
    static volatile boolean cachedHealthy = false;

    private Vsd() {}

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREF, 0);
    }

    public static int port(Context c) {
        return prefs(c).getInt("port", DEFAULT_PORT);
    }

    public static String token(Context c) {
        SharedPreferences p = prefs(c);
        String t = p.getString("token", "");
        if (t.length() < 16) {
            byte[] b = new byte[16];
            new SecureRandom().nextBytes(b);
            StringBuilder sb = new StringBuilder();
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
        InputStream is = c.getAssets().open("vsd/vs-daemon.dex");
        OutputStream os = new FileOutputStream(f);
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) > 0) os.write(buf, 0, n);
        os.close();
        is.close();
        f.setReadable(true, false);
        Log.i(TAG, "vsd dex " + f.length() + " -> " + f.getAbsolutePath());
    }

    static void writeToken(Context c) throws Exception {
        File f = tokenFile(c);
        FileOutputStream os = new FileOutputStream(f);
        os.write((token(c) + "\n").getBytes("UTF-8"));
        os.close();
        f.setReadable(true, false);
    }

    public static boolean healthy(Context c) {
        if (Looper.myLooper() == Looper.getMainLooper()) return cachedHealthy;
        boolean ok = get(c, "/list") != null;
        cachedHealthy = ok;
        return ok;
    }

    static String get(Context c, String path) {
        HttpURLConnection con = null;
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
            InputStream is = con.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[2048];
            int n;
            while ((n = is.read(buf)) > 0) bo.write(buf, 0, n);
            is.close();
            return new String(bo.toByteArray(), "UTF-8");
        } catch (Throwable t) {
            Log.w(TAG, "vsd http " + path + " err=" + t);
            return null;
        } finally {
            if (con != null) con.disconnect();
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

    static boolean shizukuGranted() {
        try {
            Object r = shizukuClass().getMethod("checkSelfPermission").invoke(null);
            return r instanceof Integer && ((Integer) r) == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    static void requestShizuku() {
        long now = System.currentTimeMillis();
        if (now - lastReq < 8000) return;
        lastReq = now;
        try {
            shizukuClass().getMethod("requestPermission", int.class).invoke(null, 7361);
            Log.i(TAG, "vsd requestPermission");
        } catch (Throwable t) {
            Log.w(TAG, "requestPermission", t);
        }
    }

    /**
     * 让 Shizuku 以 shell 身份跑一条命令：直接调 IShizukuService.newProcess。
     * （这个 SDK 版本里 Shizuku.newProcess 是 private，只能拿 getBinder() 走 AIDL。）
     */
    static Object shell(String cmd) throws Exception {
        Object binder = shizukuClass().getMethod("getBinder").invoke(null);
        Class<?> stub = Class.forName("moe.shizuku.server.IShizukuService$Stub");
        Object svc = stub.getMethod("asInterface", android.os.IBinder.class).invoke(null, binder);
        Method m = svc.getClass().getMethod("newProcess",
                String[].class, String[].class, String.class);
        return m.invoke(svc, new String[]{"/system/bin/sh", "-c", cmd}, null, "/data/local/tmp");
    }

    /** 跑一条短命令并等它结束（pkill / cp 用；不等待会和后面的启动赛跑）。 */
    static void shellWait(String cmd) throws Exception {
        Object rp = shell(cmd);
        if (rp == null) return;
        try {
            rp.getClass().getMethod("waitFor").invoke(rp);
        } catch (Throwable t) {
            // 个别版本没有 waitFor 代理：退化成轮询 alive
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
            if (v == null) return false;
            String comp = c.getPackageName() + "/" + ZhService.class.getName();
            return v.contains(comp);
        } catch (Throwable t) {
            return false;
        }
    }

    static boolean enableAccessibility(Context c) {
        try {
            if (!shizukuBinderAlive() || !shizukuGranted()) return false;
            String cur = Settings.Secure.getString(c.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (cur == null || "null".equals(cur)) cur = "";
            String comp = c.getPackageName() + "/" + ZhService.class.getName();
            if (!cur.contains(comp)) {
                cur = cur.length() == 0 ? comp : cur + ":" + comp;
            }
            shell("settings put secure enabled_accessibility_services " + shq(cur)
                    + "; settings put secure accessibility_enabled 1");
            Log.i(TAG, "vsd a11y enabled");
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "enableA11y", t);
            return false;
        }
    }

    /**
     * 服务已经在 enabled_accessibility_services 里，但被 force-stop/覆盖安装后系统不会重新绑定。
     * 写一次"先去掉再加回来"逼系统重新 bind。调用方应只在 ZhService 没连上时节流调用。
     */
    static boolean kickAccessibility(Context c) {
        try {
            if (!shizukuBinderAlive() || !shizukuGranted()) return false;
            String cur = Settings.Secure.getString(c.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (cur == null || "null".equals(cur)) cur = "";
            String comp = c.getPackageName() + "/" + ZhService.class.getName();
            if (cur.contains(comp)) {
                String without = cur.replace(comp, "");
                while (without.endsWith(":") || without.endsWith(" ")) without = without.substring(0, without.length() - 1);
                while (without.startsWith(":") || without.startsWith(" ")) without = without.substring(1);
                while (without.contains("::")) without = without.replace("::", ":");
                shell("settings put secure enabled_accessibility_services " + shq(without));
                Thread.sleep(500);
            }
            String full = cur.contains(comp) ? cur : (cur.length() == 0 ? comp : cur + ":" + comp);
            shell("settings put secure enabled_accessibility_services " + shq(full)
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
            // 注意：pkill 必须单独一条命令跑。要是和后面的 app_process 写在同一条 sh -c 里，
            // 这条 shell 自己的命令行也含 "dsh.VsDaemon"，会被自己 pkill 掉（实测踩过）。
            shellWait("pkill -f 'dsh[.]VsDaemon' >/dev/null 2>&1");
            // 先把 dex/token 拷进 /data/local/tmp
            shellWait("cp " + shq(dexFile(c).getAbsolutePath()) + " " + SHELL_DEX + "; "
                    + "cp " + shq(tokenFile(c).getAbsolutePath()) + " " + SHELL_TOKEN);
            // 关键：远端 shell 一退出，Shizuku 会把它的子进程一起带走。所以让这条 shell
            // 用 wait 守着 vsd（vsd 死则 shell 退），并把 IRemoteProcess 一直攥在静态字段里。
            Object rp = shell("export CLASSPATH=" + SHELL_DEX + "; "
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
        }
    }

    /** 起守护 → 等健康 → 开无障碍。可从任意后台线程调，内部节流。 */
    public static boolean ensure(Context c) {
        if (healthy(c)) {
            // 守护已在跑也不能直接返回：force-stop/覆盖安装后，系统会把本服务从
            // enabled_accessibility_services 里去掉；这里必须顺手把它加回来。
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
                if (!ok) lastMsg = "守护启动超时（/data/local/tmp/agzh-vsd.log）";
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
