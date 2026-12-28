package com.xmas.tree;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.util.Base64;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.webkit.ConsoleMessage;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.json.JSONObject;
import org.json.JSONTokener;

/**
 * 纯代码圣诞树 · 手机版
 *
 * 页面本体与桌面版同一份（WebGL/Canvas 粒子树 + MediaPipe 手势 + 背景音乐），
 * 这一层只负责三件事：
 *   1) 把 assets/webroot 里的网页喂给 WebView
 *      —— 摄像头 getUserMedia 要求"安全上下文"，file:// 会被浏览器直接拒掉。
 *      主用本机 127.0.0.1 起一个极简 HTTP 服务（与桌面版同构，MediaPipe 的
 *      Worker / wasm / 模型 fetch 全部走标准 HTTP，最不容易出岔子）；
 *      HTTP 起不来时回落成 https://appassets.local + shouldInterceptRequest。
 *   2) 摄像头权限、系统相册选图；
 *   3) 桌面版靠托盘右键菜单做设置，手机上没有托盘，改成"长按屏幕 0.7 秒"弹同样的菜单。
 */
public class MainActivity extends Activity {

    private static final String HOST = "appassets.local";
    private static final String START_PATH = "/index.html?mode=popup";

    private static final int REQ_FILE = 1001;
    private static final int REQ_CAM = 1002;

    private WebView web;
    private ValueCallback<Uri[]> fileCb;
    private PermissionRequest pendingCamPerm;
    private long lastBackAt = 0;
    private volatile int localPort = 0;
    private volatile ServerSocket serverSocket = null;

    // 与桌面版 main.js 里的菜单保持一致
    private static final String[] TRACKS = {
            "温柔钢琴", "八音盒", "轻爵士", "古典圆舞曲", "平安夜", "铃儿响叮当",
            "Merry Christmas Mr. Lawrence（钢琴·降3半音）"
    };
    private static final String[] PALETTES = { "随机", "冰蓝", "樱花粉", "香槟金", "薄荷绿", "薰衣草紫", "莓红" };
    private static final String[] BG_VALUES = { "none", "g1", "g2", "g3", "lake", "aurora", "train", "moon", "courtyard" };
    private static final String[] BG_LABELS = { "只有树（透明底）", "深蓝渐变", "玫瑰紫", "暗夜光晕", "原版冰湖",
            "极光雪原", "雪夜末班车", "云隙月光", "宇宙星云" };
    private static final String[] BLESSINGS = { "默认（圣诞老人那句）", "圣诞快乐 · 来年顺遂", "山高路远 · 见字如面",
            "谢谢你今年还在", "不写祝福" };
    private static final String[] VOLS = { "30%", "45%", "60%", "75%", "90%" };
    private static final int[] VOL_VALUES = { 30, 45, 60, 75, 90 };

    private interface Pick { void on(int index); }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        immersive();

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        web = new WebView(this);
        web.setBackgroundColor(Color.BLACK);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);
        s.setUseWideViewPort(false);
        s.setLoadWithOverviewMode(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        if (Build.VERSION.SDK_INT >= 26) {
            s.setSafeBrowsingEnabled(false);
        }
        WebView.setWebContentsDebuggingEnabled(true);

        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                // 手机上没有桌面那个"开启摄像头"的小按钮，进来自动开一次（手势是这个 App 的入口）。
                // 已经有流就不动；不想用可以在长按菜单里关掉。
                if (checkSelfPermission(android.Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return;
                view.postDelayed(new Runnable() {
                    @Override public void run() {
                        if (web == null) return;
                        web.evaluateJavascript(
                                "(function(){try{var v=document.querySelector('video');"
                                        + "if(v&&v.videoWidth>0)return 'already-on';"
                                        + "if(window.__xmasCmd){window.__xmasCmd({t:'cam',v:'toggle'});return 'toggled';}"
                                        + "return 'no-cmd';}catch(e){return 'err';}})()", null);
                    }
                }, 3500);
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                return serve(request == null ? null : request.getUrl());
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, String url) {
                return serve(Uri.parse(url));
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onPermissionRequest(final PermissionRequest request) {
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        boolean wantsCamera = false;
                        for (String r : request.getResources()) {
                            if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(r)) wantsCamera = true;
                        }
                        if (!wantsCamera) { request.deny(); return; }
                        if (checkSelfPermission(android.Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                            request.grant(new String[] { PermissionRequest.RESOURCE_VIDEO_CAPTURE });
                        } else {
                            pendingCamPerm = request;
                            requestPermissions(new String[] { android.Manifest.permission.CAMERA }, REQ_CAM);
                        }
                    }
                });
            }

            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (fileCb != null) { fileCb.onReceiveValue(null); fileCb = null; }
                fileCb = callback;
                try {
                    Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    i.setType("image/*");
                    i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                    startActivityForResult(Intent.createChooser(i, "选择照片"), REQ_FILE);
                } catch (Exception e) {
                    fileCb = null;
                    return false;
                }
                return true;
            }

            @Override
            public boolean onConsoleMessage(ConsoleMessage m) {
                // 页面里的 console.error / 未捕获异常都会走到这里；打到 logcat 才能排查
                android.util.Log.d("XmasWeb", "[" + m.messageLevel() + "] " + m.message()
                        + " @" + m.sourceId() + ":" + m.lineNumber());
                return true;
            }
        });

        root.addView(web, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // 长按 0.7 秒 = 桌面版的托盘右键菜单（手机上唯一稳定的设置入口）
        final GestureDetector gd = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public void onLongPress(MotionEvent e) { showMenu(); }
        });
        web.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent e) {
                gd.onTouchEvent(e);
                return false;   // 不吃事件，网页里的点按/拖动照常
            }
        });

        setContentView(root);
        String url;
        try {
            int port = startLocalServer();
            localPort = port;
            url = "http://127.0.0.1:" + port + START_PATH;
        } catch (Exception e) {
            url = "https://" + HOST + START_PATH;   // 兜底：走 shouldInterceptRequest
        }
        web.loadUrl(url);
        ensureCameraPermission();
    }

    // ---------------- 极简本机 HTTP 服务（127.0.0.1，读 assets/webroot） ----------------

    private int startLocalServer() throws IOException {
        // 端口必须固定。WebView 的 localStorage / IndexedDB 是按 origin（含端口）隔离的，
        // 以前用 new ServerSocket(0) 每次启动抽随机端口，等于每次换一个空数据库：
        // 用户拍的照片、音量、曲目、配色在重启后全部"消失"（实测 origin 44047 → 38227，探针值丢失）。
        int[] preferred = { 41789, 41790, 41791, 41792 };   // 41789 与桌面版同款
        ServerSocket bound = null;
        for (int p : preferred) {
            try {
                ServerSocket tmp = new ServerSocket();
                tmp.setReuseAddress(true);
                tmp.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), p), 24);
                bound = tmp;
                break;
            } catch (IOException ignored) { /* 该端口被占，试下一个固定端口 */ }
        }
        if (bound == null) {
            // 固定端口全被占（极罕见）才退回随机，此时本次运行的设置不会与下次共享
            bound = new ServerSocket(0, 24, InetAddress.getByName("127.0.0.1"));
        }
        final ServerSocket ss = bound;
        serverSocket = ss;
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                while (true) {
                    try {
                        final Socket c = ss.accept();
                        Thread w = new Thread(new Runnable() {
                            @Override public void run() { handle(c); }
                        });
                        w.setDaemon(true);
                        w.start();
                    } catch (IOException e) {
                        break;
                    }
                }
            }
        });
        t.setDaemon(true);
        t.start();
        return ss.getLocalPort();
    }

    private void handle(Socket c) {
        try {
            InputStream in = c.getInputStream();
            BufferedReader br = new BufferedReader(new InputStreamReader(in, "UTF-8"));
            String line = br.readLine();
            if (line == null) { c.close(); return; }
            String[] parts = line.split(" ");
            if (parts.length < 2) { c.close(); return; }
            String path = parts[1];
            int q = path.indexOf('?'); if (q >= 0) path = path.substring(0, q);
            q = path.indexOf('#'); if (q >= 0) path = path.substring(0, q);

            long rangeStart = -1, rangeEnd = -1;
            String h;
            while ((h = br.readLine()) != null && !h.isEmpty()) {
                String lh = h.toLowerCase();
                if (lh.startsWith("range:")) {
                    String v = h.substring(6).trim();
                    int eq = v.indexOf('=');
                    if (eq >= 0) {
                        String r = v.substring(eq + 1);
                        int dash = r.indexOf('-');
                        try {
                            if (dash > 0) rangeStart = Long.parseLong(r.substring(0, dash).trim());
                            if (dash >= 0 && dash < r.length() - 1) rangeEnd = Long.parseLong(r.substring(dash + 1).trim());
                        } catch (Exception ignored) {}
                    }
                }
            }

            if (path.isEmpty() || "/".equals(path)) path = "/index.html";
            String assetPath = "webroot" + URLDecoder.decode(path, "UTF-8");

            byte[] body;
            try {
                InputStream as = getAssets().open(assetPath);
                ByteArrayOutputStream bo = new ByteArrayOutputStream(1 << 16);
                byte[] buf = new byte[32768];
                int n;
                while ((n = as.read(buf)) > 0) bo.write(buf, 0, n);
                as.close();
                body = bo.toByteArray();
            } catch (IOException e) {
                byte[] nf = "404 not found".getBytes("UTF-8");
                OutputStream o0 = c.getOutputStream();
                o0.write(("HTTP/1.1 404 Not Found\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: "
                        + nf.length + "\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
                o0.write(nf);
                o0.flush();
                c.close();
                return;
            }

            String mime = mimeOf(path);
            if (isText(mime)) mime = mime + "; charset=utf-8";
            OutputStream o = c.getOutputStream();
            if (rangeStart >= 0 && rangeStart < body.length) {
                long end = (rangeEnd < 0 || rangeEnd >= body.length) ? body.length - 1 : rangeEnd;
                long len = end - rangeStart + 1;
                o.write(("HTTP/1.1 206 Partial Content\r\nContent-Type: " + mime
                        + "\r\nContent-Length: " + len
                        + "\r\nContent-Range: bytes " + rangeStart + "-" + end + "/" + body.length
                        + "\r\nAccept-Ranges: bytes\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
                o.write(body, (int) rangeStart, (int) len);
            } else {
                o.write(("HTTP/1.1 200 OK\r\nContent-Type: " + mime
                        + "\r\nContent-Length: " + body.length
                        + "\r\nAccept-Ranges: bytes\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
                o.write(body);
            }
            o.flush();
            c.close();
        } catch (Exception e) {
            try { c.close(); } catch (Exception ignored) {}
        }
    }

    // ---------------- 把 assets/webroot 映射成 https://appassets.local/ ----------------

    private WebResourceResponse serve(Uri u) {
        if (u == null || !HOST.equals(u.getHost())) return null;
        String path = u.getPath();
        if (path == null || path.isEmpty() || "/".equals(path)) path = "/index.html";
        try {
            InputStream is = getAssets().open("webroot" + path);
            String mime = mimeOf(path);
            String enc = isText(mime) ? "utf-8" : null;
            WebResourceResponse r = new WebResourceResponse(mime, enc, is);
            Map<String, String> h = new HashMap<String, String>();
            h.put("Access-Control-Allow-Origin", "*");
            h.put("Cache-Control", "no-store");
            r.setResponseHeaders(h);
            return r;
        } catch (IOException e) {
            byte[] empty = new byte[0];
            return new WebResourceResponse("text/plain", "utf-8", new ByteArrayInputStream(empty));
        }
    }

    private static String mimeOf(String path) {
        String p = path.toLowerCase();
        if (p.endsWith(".html") || p.endsWith(".htm")) return "text/html";
        if (p.endsWith(".js") || p.endsWith(".mjs")) return "text/javascript";
        if (p.endsWith(".css")) return "text/css";
        if (p.endsWith(".json")) return "application/json";
        if (p.endsWith(".wasm")) return "application/wasm";
        if (p.endsWith(".task") || p.endsWith(".bin")) return "application/octet-stream";
        if (p.endsWith(".png")) return "image/png";
        if (p.endsWith(".jpg") || p.endsWith(".jpeg")) return "image/jpeg";
        if (p.endsWith(".webp")) return "image/webp";
        if (p.endsWith(".gif")) return "image/gif";
        if (p.endsWith(".svg")) return "image/svg+xml";
        if (p.endsWith(".mp3")) return "audio/mpeg";
        if (p.endsWith(".m4a")) return "audio/mp4";
        if (p.endsWith(".mp4")) return "video/mp4";
        if (p.endsWith(".ttf")) return "font/ttf";
        if (p.endsWith(".otf")) return "font/otf";
        if (p.endsWith(".woff")) return "font/woff";
        if (p.endsWith(".woff2")) return "font/woff2";
        return "application/octet-stream";
    }

    private static boolean isText(String mime) {
        return mime.startsWith("text/") || mime.equals("application/json")
                || mime.equals("application/javascript") || mime.equals("image/svg+xml");
    }

    // ---------------- 权限 ----------------

    private void ensureCameraPermission() {
        if (checkSelfPermission(android.Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] { android.Manifest.permission.CAMERA }, REQ_CAM);
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code == REQ_CAM) {
            boolean ok = results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED;
            if (pendingCamPerm != null) {
                if (ok) pendingCamPerm.grant(new String[] { PermissionRequest.RESOURCE_VIDEO_CAPTURE });
                else pendingCamPerm.deny();
                pendingCamPerm = null;
            }
            if (!ok) toast("没有相机权限，手势用不了；右下角设置里也没法开摄像头");
        }
    }

    // ---------------- 选图 ----------------

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_FILE) return;
        if (fileCb != null) { fileCb.onReceiveValue(null); fileCb = null; }
        if (res != RESULT_OK || data == null) return;
        List<Uri> uris = new ArrayList<Uri>();
        if (data.getClipData() != null) {
            int n = Math.min(6, data.getClipData().getItemCount());
            for (int i = 0; i < n; i++) uris.add(data.getClipData().getItemAt(i).getUri());
        } else if (data.getData() != null) {
            uris.add(data.getData());
        }
        if (uris.isEmpty()) return;

        StringBuilder sb = new StringBuilder("[");
        int added = 0;
        for (Uri u : uris) {
            String d = readImageAsDataUrl(u);
            if (d == null) continue;
            if (added > 0) sb.append(",");
            sb.append("'").append(d).append("'");
            added++;
        }
        sb.append("]");
        if (added == 0) { toast("这张图读不出来，换 jpg / png 再试"); return; }
        web.evaluateJavascript("window.__xmasAddDataUrls && window.__xmasAddDataUrls(" + sb + ")", new ValueCallback<String>() {
            @Override public void onReceiveValue(String v) {
                int n = -1;
                try { n = Integer.parseInt(String.valueOf(v).trim()); } catch (Exception ignored) {}
                if (n > 0) toast("已加入 " + n + " 张照片，张开手掌炸开就能看到");
                else toast("加入失败：网页侧没接上（看一次日志）");
            }
        });
    }

    /** 读图 → 超过 1600px 或 1.2MB 就缩，再转 base64（页面里存 localStorage，不能塞原图） */
    private String readImageAsDataUrl(Uri u) {
        InputStream is = null;
        try {
            is = getContentResolver().openInputStream(u);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) > 0) bo.write(buf, 0, n);
            byte[] raw = bo.toByteArray();

            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(raw, 0, raw.length, o);
            int w = o.outWidth, h = o.outHeight;
            int scale = 1;
            int maxSide = Math.max(w, h);
            while (maxSide / scale > 1600) scale *= 2;

            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = scale;
            Bitmap bm = BitmapFactory.decodeByteArray(raw, 0, raw.length, o2);
            if (bm == null) return null;

            if (Math.max(bm.getWidth(), bm.getHeight()) > 1600) {
                float k = 1600f / Math.max(bm.getWidth(), bm.getHeight());
                Bitmap sb = Bitmap.createScaledBitmap(bm,
                        Math.max(1, Math.round(bm.getWidth() * k)), Math.max(1, Math.round(bm.getHeight() * k)), true);
                if (sb != bm) { bm.recycle(); bm = sb; }
            }

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            bm.compress(Bitmap.CompressFormat.JPEG, 84, out);
            bm.recycle();
            return "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
        } catch (Exception e) {
            return null;
        } finally {
            try { if (is != null) is.close(); } catch (Exception ignored) {}
        }
    }

    // ---------------- 设置菜单（对应桌面版托盘菜单） ----------------

    private JSONObject st = new JSONObject();    // 页面设置快照，用来在菜单标题上直接显示"开 / 关"

    private interface TextOf { String of(JSONObject s); }

    private void cmd(String jsObj) {
        web.evaluateJavascript("window.__xmasCmd && window.__xmasCmd(" + jsObj + ")", null);
    }

    private static String unquote(String v) {
        if (v == null || v.length() < 2) return "{}";
        try {
            if (v.charAt(0) == '"') return (String) new JSONTokener(v).nextValue();
        } catch (Exception ignored) {}
        return v;
    }

    /** 拉一次页面设置快照，读完在 UI 线程执行 then（可空）。 */
    private void syncState(final Runnable then) {
        web.evaluateJavascript(
                "(function(){try{return window.__xmasState?window.__xmasState():'{}'}catch(e){return '{}'}})()",
                new ValueCallback<String>() {
                    @Override public void onReceiveValue(String v) {
                        try { st = new JSONObject(unquote(v)); } catch (Exception e) { st = new JSONObject(); }
                        if (then != null) runOnUiThread(then);
                    }
                });
    }

    /**
     * 执行一条设置命令 → 立刻读回新状态 → 弹"已设置结果"吐司 → 按新状态重开菜单。
     * 这样点完一定看得见结果：吐司给一句人话，菜单标题里的开/关同步变。
     */
    private void apply(String jsObj, String fixedText, final TextOf dyn, final boolean reopen) {
        web.evaluateJavascript(
                "(function(){try{return window.__xmasCmdState?window.__xmasCmdState(" + jsObj + "):'{}'}catch(e){return '{}'}})()",
                new ValueCallback<String>() {
                    @Override public void onReceiveValue(String v) {
                        try { st = new JSONObject(unquote(v)); } catch (Exception e) { st = new JSONObject(); }
                        runOnUiThread(new Runnable() {
                            @Override public void run() {
                                String msg = fixedText;
                                if (dyn != null) { try { msg = dyn.of(st); } catch (Exception ignored) {} }
                                toast(msg == null ? "已设置" : msg);
                                if (reopen) buildMenu();
                            }
                        });
                    }
                });
    }

    private String onOff(String key, String label) {
        return label + "：" + (st.optBoolean(key, false) ? "开" : "关");
    }

    /** 摄像头那一行单独做：关着且上次开失败过，就把失败原因写出来，不然用户只看到"关"不知道怎么救。 */
    private String camItem() {
        boolean on = st.optBoolean("cam", false);
        String err = st.optString("camErr", "");
        if (on) return "摄像头：开　点一下关闭";
        if (!err.isEmpty()) return "摄像头：关（上次没开起来：" + err + "，点这里重试）";
        return "摄像头：关　点一下开启";
    }

    private String withVal(String label, String val) {
        return (val == null || val.trim().isEmpty()) ? label : label + "（" + val + "）";
    }

    private String trackName(int i) {
        return (i >= 0 && i < TRACKS.length) ? TRACKS[i] : "";
    }

    private String bgName(String v) {
        for (int i = 0; i < BG_VALUES.length; i++) if (BG_VALUES[i].equals(v)) return BG_LABELS[i];
        return "";
    }

    private static String clip(String s, int n) {
        if (s == null) return "";
        return s.length() > n ? s.substring(0, n) + "…" : s;
    }

    private void pick(String title, String[] items, final Pick p) {
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setItems(items, new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int i) { p.on(i); }
                })
                .setNegativeButton("返回", null)
                .show();
    }

    private void showMenu() {
        syncState(new Runnable() { @Override public void run() { buildMenu(); } });
    }

    private void buildMenu() {
        final String[] items = {
                onOff("bgm", "音乐") + "　点一下切换",
                withVal("音乐曲目…", trackName(st.optInt("track", 0))),
                withVal("音乐音量…", st.optInt("vol", 75) + "%"),
                withVal("祝福语…", clip(st.optString("blessing", ""), 12)),
                withVal("树配色…", st.optString("palette", "")),
                withVal("背景…", bgName(st.optString("bg", ""))),
                camItem(),
                "试识别一次（炸开 / 聚合）",
                "我的照片…（" + st.optInt("photos", 0) + " 张 · 每次炸开换一张："
                        + (st.optBoolean("cycle", false) ? "开" : "关") + "）",
                "重播开场动画",
                "帧率…（当前 " + st.optInt("fps", 0) + " 帧）",
                "退出"
        };
        new AlertDialog.Builder(this)
                .setTitle("圣诞树设置　括号里是当前状态")
                .setItems(items, new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int i) {
                        switch (i) {
                            case 0: {
                                final boolean cur = st.optBoolean("bgm", true);
                                apply("{t:'bgm',v:'" + (cur ? "off" : "on") + "'}",
                                        (cur ? "音乐：已关闭" : "音乐：已开启（开场动画结束后才响）"), null, true);
                                break;
                            }
                            case 1: pick("音乐曲目", TRACKS, new Pick() {
                                        @Override public void on(final int k) {
                                            apply("{t:'track',v:" + k + "}", "曲目已切换：" + trackName(k), null, true);
                                        }
                                    }); break;
                            case 2: pick("音乐音量", VOLS, new Pick() {
                                        @Override public void on(int k) {
                                            apply("{t:'vol',v:" + VOL_VALUES[k] + "}", "音量已设为：" + VOL_VALUES[k] + "%", null, true);
                                        }
                                    }); break;
                            case 3: pick("祝福语", BLESSINGS, new Pick() {
                                        @Override public void on(int k) {
                                            apply("{t:'blessing',v:" + k + "}", "祝福语已换成：" + clip(BLESSINGS[k], 14), null, true);
                                        }
                                    }); break;
                            case 4: pick("树配色", PALETTES, new Pick() {
                                        @Override public void on(int k) {
                                            apply("{t:'palette',v:" + k + "}", "配色已换成：" + PALETTES[k], null, true);
                                        }
                                    }); break;
                            case 5: pick("背景", BG_LABELS, new Pick() {
                                        @Override public void on(int k) {
                                            apply("{t:'bg',v:'" + BG_VALUES[k] + "'}", "背景已换成：" + BG_LABELS[k], null, true);
                                        }
                                    }); break;
                            case 6: apply("{t:'cam',v:'toggle'}", null, new TextOf() {
                                        @Override public String of(JSONObject s) {
                                            if (s.optBoolean("cam", false)) return "摄像头：已开启（左下角出现预览，举手试试）";
                                            String e = s.optString("camErr", "");
                                            if (!e.isEmpty()) return "摄像头没开起来：" + e + "（被别的程序占着就关掉它再点一次）";
                                            return "摄像头：已关闭（手势停用）";
                                        }
                                    }, true); break;
                            case 7: apply("{t:'cam',v:'test'}", "试识别：已触发一次炸开，约 2 秒后自动聚合", null, false); break;
                            case 8: pick("我的照片", new String[] { "添加图片…", "清空", "每次炸开自动换一张（开/关）" }, new Pick() {
                                        @Override public void on(int k) {
                                            if (k == 0) openGallery();
                                            else if (k == 1) apply("{t:'photo',v:'clear'}", "照片：已全部清空", null, true);
                                            else apply("{t:'photo',v:'cycle'}", null, new TextOf() {
                                                @Override public String of(JSONObject s) {
                                                    return "每次炸开换一张：" + (s.optBoolean("cycle", false) ? "已开启" : "已关闭");
                                                }
                                            }, true);
                                        }
                                    }); break;
                            case 9: apply("{t:'replay'}", "开场动画：正在重播", null, false); break;
                            case 10: pick("帧率", new String[] { "流畅 60 帧", "标准 30 帧", "省电 20 帧" }, new Pick() {
                                        @Override public void on(int k) {
                                            String fps = (k == 0) ? "60" : (k == 1 ? "30" : "20");
                                            apply("{t:'perf',v:" + fps + "}", "帧率已设为：" + fps + " 帧", null, true);
                                        }
                                    }); break;
                            case 11: finish(); break;
                            default: break;
                        }
                    }
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    private void openGallery() {
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("image/*");
            i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            startActivityForResult(Intent.createChooser(i, "选择照片"), REQ_FILE);
        } catch (Exception e) {
            toast("打不开相册");
        }
    }

    // ---------------- 系统行为 ----------------

    private void immersive() {
        View dv = getWindow().getDecorView();
        dv.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) immersive();
    }

    @Override
    public void onBackPressed() {
        long now = System.currentTimeMillis();
        if (now - lastBackAt < 2000) { finish(); return; }
        lastBackAt = now;
        showMenu();     // 手机上没有托盘，返回键先当"设置"用；2 秒内再按一次退出
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (web != null){
            web.onResume();
            // 从系统相册回来时把摄像头接回来：选图期间 App 在后台，Android 会把相机流掐掉。
            // 延时 300ms 再调，给 WebView 恢复 JS 上下文的时间，否则这次调用可能落空。
            web.postDelayed(new Runnable() {
                @Override public void run() {
                    if (web != null) web.evaluateJavascript("window.__xmasResumeCam && window.__xmasResumeCam()", null);
                }
            }, 300);
        }
        immersive();
    }

    @Override
    protected void onPause() {
        if (web != null) web.onPause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        try { if (serverSocket != null) { serverSocket.close(); serverSocket = null; } } catch (Exception ignored) {}
        try { if (web != null) { web.loadUrl("about:blank"); web.destroy(); } } catch (Exception ignored) {}
        super.onDestroy();
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}
