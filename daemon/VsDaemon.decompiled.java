package dsh;

import android.app.ActivityOptions;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.util.Log;
import java.io.BufferedReader;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.Socket;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/* JADX INFO: loaded from: /storage/emulated/0/dsh/tmp/vsd-inspect/vs.dex */
public class VsDaemon {
    static final String DEFAULT_TOKEN_FILE = "/data/local/tmp/dsh-vsd/.shd-token";
    static final int OWNFOCUS = 16384;
    static final int OWN_CONTENT = 8;
    static int PORT = 18241;
    static final int[][] SPEC;
    static final String TAG = "DSH-TRUSTED";
    static final int TOUCH = 64;
    static final int TRUSTED = 1024;
    static HandlerThread ht;
    static Slot[] slots;
    static final int[][] BASE = {new int[]{1272, 2800, 560}, new int[]{2800, 1272, 560}};
    static volatile String TOKEN = null;
    static volatile boolean DENY_ALL = false;

    static {
        int[][] iArr = {new int[]{636, 1400, 280}, new int[]{1400, 636, 280}};
        SPEC = iArr;
        slots = new Slot[iArr.length];
    }

    static class Slot {
        int dpi;
        int h;
        byte[] jpeg;
        ImageReader reader;
        VirtualDisplay vd;
        int w;
        int id = -1;
        volatile int frames = 0;
        int jpegFrame = -1;
        int jpegW = -1;
        final Object lock = new Object();
        Image held = null;

        Slot() {
        }
    }

    static Context shellCtx() throws Exception {
        Class<?> cls = Class.forName("android.app.ActivityThread");
        return ((Context) cls.getMethod("getSystemContext", null).invoke(cls.getMethod("systemMain", null).invoke(null, null), null)).createPackageContext("com.android.shell", 0);
    }

    static void attach(final Slot slot, ImageReader imageReader) {
        imageReader.setOnImageAvailableListener(new ImageReader.OnImageAvailableListener() { // from class: dsh.VsDaemon.1
            /* JADX WARN: Bottom block not found for handler: all -> 0x002b */
            @Override // android.media.ImageReader.OnImageAvailableListener
            /*
                Code decompiled incorrectly, please refer to instructions dump.
                To view partially-correct add '--show-bad-code' argument
            */
            public void onImageAvailable(android.media.ImageReader r7) {
                /*
                    r6 = this;
                    r0 = 0
                    android.media.Image r7 = r7.acquireLatestImage()     // Catch: java.lang.Throwable -> L2d
                    if (r7 != 0) goto L8
                    return
                L8:
                    dsh.VsDaemon$Slot r1 = r1     // Catch: java.lang.Throwable -> L2b
                    java.lang.Object r1 = r1.lock     // Catch: java.lang.Throwable -> L2b
                    monitor-enter(r1)     // Catch: java.lang.Throwable -> L2b
                    dsh.VsDaemon$Slot r2 = r1     // Catch: java.lang.Throwable -> L28
                    android.media.Image r2 = r2.held     // Catch: java.lang.Throwable -> L28
                    dsh.VsDaemon$Slot r3 = r1     // Catch: java.lang.Throwable -> L28
                    r3.held = r7     // Catch: java.lang.Throwable -> L28
                    dsh.VsDaemon$Slot r3 = r1     // Catch: java.lang.Throwable -> L28
                    int r4 = r3.frames     // Catch: java.lang.Throwable -> L28
                    int r4 = r4 + 1
                    r3.frames = r4     // Catch: java.lang.Throwable -> L28
                    dsh.VsDaemon$Slot r3 = r1     // Catch: java.lang.Throwable -> L28
                    r3.jpeg = r0     // Catch: java.lang.Throwable -> L28
                    monitor-exit(r1)     // Catch: java.lang.Throwable -> L28
                    if (r2 == 0) goto L3d
                    r2.close()     // Catch: java.lang.Throwable -> L3d
                    goto L3d
                L28:
                    r0 = move-exception
                    monitor-exit(r1)     // Catch: java.lang.Throwable -> L28
                    throw r0     // Catch: java.lang.Throwable -> L2b
                L2b:
                    r0 = move-exception
                    goto L31
                L2d:
                    r7 = move-exception
                    r5 = r0
                    r0 = r7
                    r7 = r5
                L31:
                    java.lang.String r1 = "DSH-TRUSTED"
                    java.lang.String r2 = "frame"
                    android.util.Log.w(r1, r2, r0)
                    if (r7 == 0) goto L3d
                    r7.close()     // Catch: java.lang.Throwable -> L3d
                L3d:
                    return
                */
                throw new UnsupportedOperationException("Method not decompiled: dsh.VsDaemon.AnonymousClass1.onImageAvailable(android.media.ImageReader):void");
            }
        }, new Handler(ht.getLooper()));
    }

    /*  JADX ERROR: Type inference failed
        jadx.core.utils.exceptions.JadxOverflowException: Type inference error: updates count limit reached with updateSeq = 4051. Try increasing type updates limit count.
        	at jadx.core.utils.ErrorsCounter.addError(ErrorsCounter.java:59)
        	at jadx.core.utils.ErrorsCounter.error(ErrorsCounter.java:31)
        	at jadx.core.dex.attributes.nodes.NotificationAttrNode.addError(NotificationAttrNode.java:19)
        	at jadx.core.dex.visitors.typeinference.TypeInferenceVisitor.visit(TypeInferenceVisitor.java:79)
        */
    static byte[] encode(dsh.VsDaemon.Slot r21, int r22, boolean r23, int r24, int r25, int r26, int r27) {
        /*
            Method dump skipped, instruction units count: 405
            To view this dump add '--comments-level debug' option
        */
        throw new UnsupportedOperationException("Method not decompiled: dsh.VsDaemon.encode(dsh.VsDaemon$Slot, int, boolean, int, int, int, int):byte[]");
    }

    static byte[] jpeg(Slot slot, int i) {
        return encode(slot, i, false, 0, 0, 0, 0);
    }

    static String q(String str, String str2) {
        int iIndexOf = str.indexOf(63);
        if (iIndexOf < 0) {
            return null;
        }
        for (String str3 : str.substring(iIndexOf + 1).split("&")) {
            int iIndexOf2 = str3.indexOf(61);
            if (iIndexOf2 > 0 && str3.substring(0, iIndexOf2).equals(str2)) {
                return str3.substring(iIndexOf2 + 1);
            }
        }
        return null;
    }

    static int qi(String str, String str2, int i) {
        String strQ = q(str, str2);
        if (strQ == null) {
            return i;
        }
        try {
            return Integer.parseInt(strQ.trim());
        } catch (Throwable unused) {
            return i;
        }
    }

    static boolean isPng(String str) {
        String strQ = q(str, "fmt");
        return strQ != null && "png".equalsIgnoreCase(strQ.trim());
    }

    static String listJson() {
        StringBuilder sb = new StringBuilder("[");
        int i = 0;
        while (true) {
            Slot[] slotArr = slots;
            if (i >= slotArr.length) {
                sb.append("]");
                return sb.toString();
            }
            Slot slot = slotArr[i];
            if (slot != null) {
                if (sb.length() > 1) {
                    sb.append(",");
                }
                sb.append("{\"i\":");
                sb.append(i);
                sb.append(",\"displayId\":");
                sb.append(slot.id);
                sb.append(",\"width\":");
                sb.append(slot.w);
                sb.append(",\"height\":");
                sb.append(slot.h);
                sb.append(",\"frames\":");
                sb.append(slot.frames);
                sb.append(",\"trusted\":true}");
            }
            i++;
        }
    }

    static String js(String str, String str2) {
        try {
            Matcher matcher = Pattern.compile("\"" + str2 + "\"\\s*:\\s*\"([^\"]*)\"").matcher(str);
            if (matcher.find()) {
                return matcher.group(1);
            }
            return null;
        } catch (Throwable unused) {
            return null;
        }
    }

    static int jn(String str, String str2, int i) {
        try {
            Matcher matcher = Pattern.compile("\"" + str2 + "\"\\s*:\\s*(-?[0-9]+)").matcher(str);
            return matcher.find() ? Integer.parseInt(matcher.group(1)) : i;
        } catch (Throwable unused) {
            return i;
        }
    }

    static byte[] doRes(String str) {
        int i;
        try {
            int iJn = jn(str, "i", 0);
            String strJs = js(str, "level");
            if (iJn >= 0 && iJn < slots.length) {
                if (strJs == null) {
                    strJs = "half";
                }
                if ("full".equals(strJs)) {
                    i = 1;
                } else {
                    i = "quarter".equals(strJs) ? 4 : 2;
                }
                int[] iArr = BASE[iJn];
                return doResize("{\"i\":" + iJn + ",\"width\":" + (iArr[0] / i) + ",\"height\":" + (iArr[1] / i) + ",\"dpi\":" + (iArr[2] / i) + "}", null);
            }
            return "{\"ok\":false,\"error\":\"bad i\"}".getBytes();
        } catch (Throwable th) {
            return ("{\"ok\":false,\"error\":\"" + th + "\"}").getBytes();
        }
    }

    static byte[] doResize(String str, Context context) {
        try {
            int iJn = jn(str, "i", -1);
            int iJn2 = jn(str, "width", 0);
            int iJn3 = jn(str, "height", 0);
            int iJn4 = jn(str, "dpi", 0);
            if (iJn >= 0) {
                Slot[] slotArr = slots;
                if (iJn < slotArr.length) {
                    Slot slot = slotArr[iJn];
                    if (slot == null) {
                        return "{\"ok\":false,\"error\":\"no slot\"}".getBytes();
                    }
                    if (iJn2 > 0 && iJn3 > 0) {
                        if (iJn4 <= 0) {
                            iJn4 = slot.dpi;
                        }
                        ImageReader imageReaderNewInstance = ImageReader.newInstance(iJn2, iJn3, 1, 3);
                        attach(slot, imageReaderNewInstance);
                        ImageReader imageReader = slot.reader;
                        synchronized (slot.lock) {
                            if (slot.held != null) {
                                try {
                                    slot.held.close();
                                } catch (Throwable unused) {
                                }
                                slot.held = null;
                            }
                            slot.jpeg = null;
                        }
                        slot.reader = imageReaderNewInstance;
                        slot.w = iJn2;
                        slot.h = iJn3;
                        slot.dpi = iJn4;
                        slot.vd.setSurface(imageReaderNewInstance.getSurface());
                        slot.vd.resize(iJn2, iJn3, iJn4);
                        if (imageReader != null) {
                            try {
                                Thread.sleep(200L);
                                imageReader.close();
                            } catch (Throwable unused2) {
                            }
                        }
                        return ("{\"ok\":true,\"i\":" + iJn + ",\"displayId\":" + slot.id + ",\"width\":" + iJn2 + ",\"height\":" + iJn3 + ",\"dpi\":" + iJn4 + "}").getBytes();
                    }
                    return "{\"ok\":false,\"error\":\"w/h required\"}".getBytes();
                }
            }
            return "{\"ok\":false,\"error\":\"bad i\"}".getBytes();
        } catch (Throwable th) {
            return ("{\"ok\":false,\"error\":\"" + th + "\"}").getBytes();
        }
    }

    static byte[] doLaunch(String str, Context context) {
        try {
            String strJs = js(str, "pkg");
            String strJs2 = js(str, "act");
            if ("com.dshmobile.probe".equals(strJs)) {
                return "{\"ok\":false,\"error\":\"refused: host app must never be launched on a virtual display\"}".getBytes();
            }
            int iJn = jn(str, "i", 0);
            int iJn2 = jn(str, "wm", 5);
            if (iJn < 0 || iJn >= slots.length) {
                iJn = 0;
            }
            Slot slot = slots[iJn];
            if (slot == null) {
                return "{\"ok\":false,\"error\":\"no slot\"}".getBytes();
            }
            Intent intent = new Intent();
            if (strJs2 == null || strJs2.length() <= 0) {
                intent.setPackage(strJs);
                intent.setAction("android.intent.action.MAIN");
                intent.addCategory("android.intent.category.LAUNCHER");
            } else {
                if (strJs2.charAt(0) == '.') {
                    strJs2 = strJs + strJs2;
                }
                intent.setComponent(new ComponentName(strJs, strJs2));
            }
            intent.addFlags(402653184);
            ActivityOptions activityOptionsMakeBasic = ActivityOptions.makeBasic();
            try {
                ActivityOptions.class.getMethod("setLaunchDisplayId", Integer.TYPE).invoke(activityOptionsMakeBasic, Integer.valueOf(slot.id));
            } catch (Throwable unused) {
            }
            try {
                ActivityOptions.class.getMethod("setLaunchWindowingMode", Integer.TYPE).invoke(activityOptionsMakeBasic, Integer.valueOf(iJn2));
            } catch (Throwable unused2) {
            }
            try {
                context.startActivity(intent, activityOptionsMakeBasic.toBundle());
            } catch (SecurityException unused3) {
                PendingIntent.getActivity(context, 0, intent, 335544320, activityOptionsMakeBasic.toBundle()).send();
            }
            return ("{\"ok\":true,\"pkg\":\"" + strJs + "\",\"i\":" + iJn + ",\"displayId\":" + slot.id + ",\"wm\":" + iJn2 + "}").getBytes("UTF-8");
        } catch (Throwable th) {
            return ("{\"ok\":false,\"error\":\"" + th + "\"}").getBytes();
        }
    }

    static void loadToken(String str) {
        try {
            BufferedReader bufferedReader = new BufferedReader(new InputStreamReader(new FileInputStream(str), "UTF-8"));
            String line = bufferedReader.readLine();
            bufferedReader.close();
            if (line != null) {
                line = line.trim();
            }
            if (line == null || line.length() <= OWN_CONTENT) {
                DENY_ALL = true;
                System.out.println("VSD_TOKEN bad file=" + str + " -> DENY ALL (403)");
            } else {
                TOKEN = line;
                DENY_ALL = false;
                System.out.println("VSD_TOKEN ok file=" + str + " len=" + line.length());
            }
        } catch (Throwable th) {
            DENY_ALL = true;
            System.out.println("VSD_TOKEN_ERR " + th + " file=" + str + " -> DENY ALL (403)");
        }
        System.out.flush();
    }

    static String headerToken(String str) {
        if (str != null && str.toLowerCase().startsWith("x-token:")) {
            return str.substring(OWN_CONTENT).trim();
        }
        return null;
    }

    /* JADX WARN: Code duplicated, block: B:105:0x01e4 A[PHI: r4
      0x01e4: PHI (r4v18 byte[]) = (r4v16 byte[]), (r4v21 byte[]) binds: [B:117:0x0230, B:103:0x01e1] A[DONT_GENERATE, DONT_INLINE]] */
    /* JADX WARN: Code duplicated, block: B:120:0x0252 A[Catch: all -> 0x02bc, TryCatch #4 {all -> 0x02bc, blocks: (B:3:0x0006, B:6:0x0022, B:9:0x002a, B:13:0x0035, B:16:0x003d, B:19:0x004c, B:21:0x0052, B:23:0x0058, B:25:0x0064, B:26:0x0072, B:29:0x007a, B:35:0x008b, B:37:0x0090, B:40:0x0099, B:41:0x009b, B:43:0x00a2, B:46:0x00aa, B:48:0x00ae, B:51:0x00b8, B:53:0x00c0, B:55:0x00c8, B:57:0x00d0, B:59:0x00d8, B:60:0x00dc, B:62:0x00ea, B:64:0x00f1, B:67:0x00fb, B:122:0x025a, B:68:0x0101, B:70:0x0109, B:71:0x010f, B:73:0x0117, B:74:0x011d, B:76:0x0125, B:80:0x0133, B:82:0x0138, B:85:0x013e, B:87:0x0146, B:88:0x018e, B:91:0x019e, B:93:0x01a4, B:100:0x01c3, B:102:0x01db, B:107:0x01e9, B:109:0x01f1, B:111:0x0213, B:114:0x021f, B:116:0x022b, B:113:0x0218, B:119:0x0233, B:120:0x0252, B:125:0x028c), top: B:147:0x0006 }] */
    static void handle(Socket socket, Context context) {
        String str;
        int i;
        byte[] bytes;
        byte[] bytes2;
        byte[] bArrEncode;
        int i2;
        try {
            socket.setSoTimeout(30000);
            BufferedReader bufferedReader = new BufferedReader(new InputStreamReader(socket.getInputStream()));
            String line = bufferedReader.readLine();
            String strSubstring = "/";
            String str2 = (line == null || line.length() < 5) ? "/" : line.split(" ")[1];
            String upperCase = (line == null || line.length() < 3) ? "GET" : line.split(" ")[0].toUpperCase();
            String str3 = null;
            int i3 = 0;
            while (true) {
                String line2 = bufferedReader.readLine();
                if (line2 == null || line2.length() <= 0) {
                    break;
                }
                if (line2.toLowerCase().startsWith("content-length:")) {
                    i3 = Integer.parseInt(line2.substring(15).trim());
                }
                String strHeaderToken = headerToken(line2);
                if (strHeaderToken != null) {
                    str3 = strHeaderToken;
                }
            }
            if (!"POST".equals(upperCase) || i3 <= 0 || i3 >= 200000) {
                str = "";
            } else {
                char[] cArr = new char[i3];
                int i4 = 0;
                while (i4 < i3) {
                    int i5 = bufferedReader.read(cArr, i4, i3 - i4);
                    if (i5 < 0) {
                        break;
                    } else {
                        i4 += i5;
                    }
                }
                str = new String(cArr, 0, i4);
            }
            if (!DENY_ALL && TOKEN != null && TOKEN.equals(str3)) {
                if (str2.length() <= 2 || str2.charAt(1) < '0' || str2.charAt(1) > '9') {
                    strSubstring = str2;
                    i = -1;
                } else {
                    int iIndexOf = str2.indexOf(47, 1);
                    if (iIndexOf < 0) {
                        iIndexOf = str2.length();
                    }
                    i = Integer.parseInt(str2.substring(1, iIndexOf));
                    if (iIndexOf < str2.length()) {
                        strSubstring = str2.substring(iIndexOf);
                    }
                }
                String str4 = "application/json";
                try {
                    if (str2.startsWith("/launch")) {
                        bytes2 = doLaunch(str, context);
                    } else if (str2.startsWith("/res")) {
                        bytes2 = doRes(str);
                    } else if (str2.startsWith("/resize")) {
                        bytes2 = doResize(str, context);
                    } else if (str2.startsWith("/list")) {
                        bytes2 = listJson().getBytes("UTF-8");
                    } else if (i >= 0) {
                        Slot[] slotArr = slots;
                        if (i >= slotArr.length || slotArr[i] == null) {
                            bytes = "bad index".getBytes("UTF-8");
                        } else if (strSubstring.startsWith("/info")) {
                            Slot slot = slots[i];
                            bytes2 = ("{\"i\":" + i + ",\"displayId\":" + slot.id + ",\"width\":" + slot.w + ",\"height\":" + slot.h + ",\"frames\":" + slot.frames + ",\"trusted\":true}").getBytes("UTF-8");
                        } else {
                            String str5 = "image/png";
                            if (strSubstring.startsWith("/frame")) {
                                int iQi = qi(strSubstring, "w", -1);
                                if (iQi < 0) {
                                    int iIndexOf2 = strSubstring.indexOf("w=");
                                    if (iIndexOf2 >= 0) {
                                        try {
                                            i2 = Integer.parseInt(strSubstring.substring(iIndexOf2 + 2).replaceAll("[^0-9].*$", ""));
                                        } catch (Throwable unused) {
                                            i2 = 0;
                                        }
                                    } else {
                                        i2 = 0;
                                    }
                                } else {
                                    i2 = iQi;
                                }
                                boolean zIsPng = isPng(strSubstring);
                                bArrEncode = encode(slots[i], i2, zIsPng, 0, 0, 0, 0);
                                if (bArrEncode == null) {
                                    bytes = "no-frame-yet".getBytes("UTF-8");
                                } else {
                                    if (!zIsPng) {
                                        str5 = "image/jpeg";
                                    }
                                    str4 = str5;
                                    bytes2 = bArrEncode;
                                }
                            } else if (strSubstring.startsWith("/crop")) {
                                boolean zIsPng2 = isPng(strSubstring);
                                int iQi2 = qi(strSubstring, "x", 0);
                                int iQi3 = qi(strSubstring, "y", 0);
                                int iQi4 = qi(strSubstring, "w", 0);
                                int iQi5 = qi(strSubstring, "h", 0);
                                int iQi6 = qi(strSubstring, "scale", 0);
                                bArrEncode = encode(slots[i], iQi6 > 0 ? iQi6 * iQi4 : qi(strSubstring, "maxw", 0), zIsPng2, iQi2, iQi3, iQi4, iQi5);
                                if (bArrEncode == null) {
                                    bytes = "no-frame-yet".getBytes("UTF-8");
                                } else {
                                    if (!zIsPng2) {
                                        str5 = "image/jpeg";
                                    }
                                    str4 = str5;
                                    bytes2 = bArrEncode;
                                }
                            } else {
                                bytes = ("/list  /<i>/info  /<i>/frame[?w=N][&fmt=png]  /<i>/crop?x=&y=&w=&h=[&fmt=png][&scale=N]  POST /resize  POST /launch   (i=0.." + (slots.length - 1) + ")").getBytes("UTF-8");
                            }
                            return;
                        }
                        str4 = "text/plain";
                        bytes2 = bytes;
                    } else {
                        bytes = "bad index".getBytes("UTF-8");
                        str4 = "text/plain";
                        bytes2 = bytes;
                    }
                    return;
                } catch (Throwable unused2) {
                    return;
                }
                OutputStream outputStream = socket.getOutputStream();
                outputStream.write(("HTTP/1.1 200 OK\r\nContent-Type: " + str4 + "\r\nContent-Length: " + bytes2.length + "\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
                outputStream.write(bytes2);
                outputStream.flush();
            }
            byte[] bytes3 = "DENIED".getBytes("UTF-8");
            OutputStream outputStream2 = socket.getOutputStream();
            outputStream2.write(("HTTP/1.1 403 Forbidden\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: " + bytes3.length + "\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
            outputStream2.write(bytes3);
            outputStream2.flush();
            try {
                socket.close();
            } catch (Throwable unused3) {
            }
        } catch (Throwable th) {
            try {
                Log.w(TAG, "req", th);
            } finally {
                try {
                    socket.close();
                } catch (Throwable unused4) {
                }
            }
        }
    }

    static void serve(final Context context) {
        new Thread(new Runnable() { // from class: dsh.VsDaemon.2
            /* JADX WARN: Bottom block not found for handler: all -> 0x003b */
            @Override // java.lang.Runnable
            /*
                Code decompiled incorrectly, please refer to instructions dump.
                To view partially-correct add '--show-bad-code' argument
            */
            public void run() {
                /*
                    r7 = this;
                    java.lang.String r0 = "DSH-TRUSTED"
                    java.lang.String r1 = "HTTP 127.0.0.1:"
                    r2 = 8
                    java.util.concurrent.ExecutorService r2 = java.util.concurrent.Executors.newFixedThreadPool(r2)
                    java.net.ServerSocket r3 = new java.net.ServerSocket     // Catch: java.lang.Throwable -> L3b
                    int r4 = dsh.VsDaemon.PORT     // Catch: java.lang.Throwable -> L3b
                    java.lang.String r5 = "127.0.0.1"
                    java.net.InetAddress r5 = java.net.InetAddress.getByName(r5)     // Catch: java.lang.Throwable -> L3b
                    r6 = 50
                    r3.<init>(r4, r6, r5)     // Catch: java.lang.Throwable -> L3b
                    java.lang.StringBuilder r4 = new java.lang.StringBuilder     // Catch: java.lang.Throwable -> L3b
                    r4.<init>(r1)     // Catch: java.lang.Throwable -> L3b
                    int r1 = dsh.VsDaemon.PORT     // Catch: java.lang.Throwable -> L3b
                    r4.append(r1)     // Catch: java.lang.Throwable -> L3b
                    java.lang.String r1 = r4.toString()     // Catch: java.lang.Throwable -> L3b
                    android.util.Log.i(r0, r1)     // Catch: java.lang.Throwable -> L3b
                L2a:
                    java.net.Socket r1 = r3.accept()     // Catch: java.lang.Throwable -> L3b
                    dsh.VsDaemon$2$1 r4 = new dsh.VsDaemon$2$1     // Catch: java.lang.Throwable -> L37
                    r4.<init>()     // Catch: java.lang.Throwable -> L37
                    r2.execute(r4)     // Catch: java.lang.Throwable -> L37
                    goto L2a
                L37:
                    r1.close()     // Catch: java.lang.Throwable -> L2a
                    goto L2a
                L3b:
                    r1 = move-exception
                    java.lang.String r2 = "srv"
                    android.util.Log.w(r0, r2, r1)
                    return
                */
                throw new UnsupportedOperationException("Method not decompiled: dsh.VsDaemon.AnonymousClass2.run():void");
            }
        }).start();
    }

    public static void main(String[] strArr) throws Exception {
        String str;
        if (strArr != null && strArr.length > 0) {
            try {
                PORT = Integer.parseInt(strArr[0].trim());
            } catch (Throwable unused) {
            }
        }
        loadToken((strArr == null || strArr.length <= 1 || (str = strArr[1]) == null || str.trim().length() <= 0) ? DEFAULT_TOKEN_FILE : strArr[1].trim());
        Looper.prepareMainLooper();
        Context contextShellCtx = shellCtx();
        HandlerThread handlerThread = new HandlerThread("vsd");
        ht = handlerThread;
        handlerThread.start();
        DisplayManager displayManager = (DisplayManager) contextShellCtx.getSystemService("display");
        int i = 0;
        while (true) {
            int[][] iArr = SPEC;
            if (i < iArr.length) {
                Slot slot = new Slot();
                slot.w = iArr[i][0];
                slot.h = iArr[i][1];
                slot.dpi = iArr[i][2];
                slot.reader = ImageReader.newInstance(slot.w, slot.h, 1, 3);
                attach(slot, slot.reader);
                slot.vd = displayManager.createVirtualDisplay("dsh-trusted-" + i, slot.w, slot.h, slot.dpi, slot.reader.getSurface(), 17481, null, new Handler(ht.getLooper()));
                slot.id = slot.vd.getDisplay().getDisplayId();
                slots[i] = slot;
                System.out.println("TRUSTED[" + i + "] displayId=" + slot.id + " " + slot.w + "x" + slot.h);
                System.out.flush();
                i++;
            } else {
                serve(contextShellCtx);
                System.out.println("READY port=" + PORT);
                System.out.flush();
                Thread.sleep(86400000L);
                return;
            }
        }
    }
}
