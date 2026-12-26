package com.mh.cimahub;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.webkit.ValueCallback;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.CookieManager;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class Engine {

    public static final String VHOST = "app.cimahub";
    static final String BASE = "https://shoffree.cc";
    static final String KEY = "b3ad5e429ee8fc4f4d0654dbd214e851";
    static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36";

    final Context ctx;
    final Handler main = new Handler(Looper.getMainLooper());

    WebView hidden;
    final Object hiddenInitLock = new Object();

    Sources sources;

    public Engine(Context ctx) {
        this.ctx = ctx.getApplicationContext();
        this.sources = new Sources(this);
    }

    // ------------------------------------------------------------------ http

    static class TextResp {
        int code;
        String body;
        String ctype;

        TextResp(int c, String b, String ct) {
            code = c;
            body = b == null ? "" : b;
            ctype = ct;
        }
    }

    static String readAll(InputStream in) {
        if (in == null) return "";
        try {
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return new String(bos.toByteArray(), "UTF-8");
        } catch (Exception e) {
            return "";
        } finally {
            try { in.close(); } catch (Exception ignored) { }
        }
    }

    static String cookieFor(String url) {
        try {
            String c = CookieManager.getInstance().getCookie(url);
            return c == null || c.isEmpty() ? null : c;
        } catch (Throwable t) {
            return null;
        }
    }

    TextResp getPlain(String url, String referer) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setInstanceFollowRedirects(true);
            c.setConnectTimeout(15000);
            c.setReadTimeout(25000);
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Accept", "text/html,application/json,*/*;q=0.8");
            c.setRequestProperty("Accept-Language", "ar,en;q=0.9");
            c.setRequestProperty("Accept-Encoding", "identity");
            if (referer != null && !referer.isEmpty()) c.setRequestProperty("Referer", referer);
            String ck1 = cookieFor(url);
            if (ck1 != null) c.setRequestProperty("Cookie", ck1);
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            String body = readAll(in);
            return new TextResp(code, body, c.getContentType());
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    TextResp postPlain(String url, String referer, String formBody) {
        HttpURLConnection c = null;
        try {
            byte[] payload = formBody.getBytes("UTF-8");
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setInstanceFollowRedirects(true);
            c.setConnectTimeout(15000);
            c.setReadTimeout(25000);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Referer", referer == null ? "" : referer);
            c.setRequestProperty("X-Requested-With", "XMLHttpRequest");
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            c.setRequestProperty("Accept", "application/json, text/javascript, */*; q=0.01");
            c.setRequestProperty("Accept-Language", "ar,en;q=0.9");
            c.setRequestProperty("Accept-Encoding", "identity");
            String ck2 = cookieFor(url);
            if (ck2 != null) c.setRequestProperty("Cookie", ck2);
            OutputStream os = c.getOutputStream();
            os.write(payload);
            os.flush();
            os.close();
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            String body = readAll(in);
            return new TextResp(code, body, c.getContentType());
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    static boolean isChallenge(String body, int code) {
        if (body == null) return code == 403 || code == 503;
        if (body.contains("Just a moment") || body.contains("__cf_chl") || body.contains("challenge-platform") || body.contains("cf-browser-verification")) return true;
        return code == 403 || code == 503;
    }

    // ------------------------------------------------------ media sniff (hidden WebView)

    final java.util.List<String> sniffed = java.util.Collections.synchronizedList(new java.util.ArrayList<String>());
    volatile boolean sniffOn = false;

    static boolean sniffableUrl(String u) {
        if (u == null) return false;
        String l = u.toLowerCase();
        if (l.startsWith("data:") || l.startsWith("blob:")) return false;
        return l.contains(".m3u8") || l.contains(".mp4") || l.contains(".mpd") || l.contains("/manifest");
    }

    void sniffAdd(String u) {
        if (!sniffOn || u == null || !sniffableUrl(u)) return;
        synchronized (sniffed) {
            if (!sniffed.contains(u)) sniffed.add(u);
        }
    }

    static boolean isRealDevice() {
        try {
            Class.forName("android.os.Build$VERSION");
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    // Loads an embed page in the hidden WebView and records media requests issued by its JS player.
    String sniffMedia(String url, long waitMs) {
        if (!isRealDevice()) return "";
        try {
            ensureHidden();
            synchronized (sniffed) { sniffed.clear(); }
            sniffOn = true;
            loadHiddenUrl(url);
            long end = System.currentTimeMillis() + waitMs;
            String found = "";
            while (System.currentTimeMillis() < end) {
                synchronized (sniffed) {
                    for (String u : sniffed) {
                        String l = u.toLowerCase();
                        if (l.contains(".m3u8") || l.contains("/manifest") || l.contains(".mpd")) { found = u; break; }
                        if (found.isEmpty() && l.contains(".mp4")) found = u;
                    }
                }
                if (!found.isEmpty()) break;
                try { Thread.sleep(250); } catch (InterruptedException ignored) { }
            }
            return found;
        } catch (Throwable t) {
            return "";
        } finally {
            sniffOn = false;
            try { loadHiddenUrl("about:blank"); } catch (Throwable ignored) { }
        }
    }

    // ------------------------------------------------------ hidden WebView

    void ensureHidden() throws Exception {
        final CountDownLatch latch = new CountDownLatch(1);
        main.post(new Runnable() {
            @Override
            public void run() {
                try {
                    synchronized (hiddenInitLock) {
                        if (hidden == null) {
                            hidden = new WebView(ctx);
                            WebSettings s = hidden.getSettings();
                            s.setJavaScriptEnabled(true);
                            s.setDomStorageEnabled(true);
                            s.setDatabaseEnabled(true);
                            s.setUserAgentString(UA);
                            s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
                            s.setAllowFileAccess(true);
                            hidden.setWebViewClient(new WebViewClient() {
                                @Override
                                public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                                    try {
                                        if (sniffOn && request != null) {
                                            android.net.Uri uu = request.getUrl();
                                            if (uu != null) sniffAdd(uu.toString());
                                        }
                                    } catch (Throwable ignored) { }
                                    return null;
                                }

                                @Override
                                public WebResourceResponse shouldInterceptRequest(WebView view, String url) {
                                    try { if (sniffOn) sniffAdd(url); } catch (Throwable ignored) { }
                                    return null;
                                }
                            });
                            hidden.loadUrl(BASE + "/");
                        }
                    }
                } finally {
                    latch.countDown();
                }
            }
        });
        latch.await(10, TimeUnit.SECONDS);
        if (hidden == null) throw new Exception("WebView engine unavailable");
    }

    static String decodeJs(String v) {
        if (v == null) return null;
        try {
            Object o = new JSONTokener(v).nextValue();
            if (o == null || o == JSONObject.NULL) return null;
            return String.valueOf(o);
        } catch (Exception e) {
            return v;
        }
    }

    String evalOnMain(final String script, long timeoutMs) throws Exception {
        final CountDownLatch latch = new CountDownLatch(1);
        final String[] out = new String[1];
        final boolean[] ok = new boolean[1];
        main.post(new Runnable() {
            @Override
            public void run() {
                WebView w = hidden;
                if (w == null) {
                    latch.countDown();
                    return;
                }
                try {
                    w.evaluateJavascript(script, new ValueCallback<String>() {
                        @Override
                        public void onReceiveValue(String value) {
                            out[0] = value;
                            ok[0] = true;
                            latch.countDown();
                        }
                    });
                } catch (Exception e) {
                    latch.countDown();
                }
            }
        });
        if (!latch.await(timeoutMs, TimeUnit.MILLISECONDS)) throw new Exception("webview eval timeout");
        if (!ok[0]) throw new Exception("webview eval failed");
        return decodeJs(out[0]);
    }

    static final String JS_CHALLENGE =
            "(function(){try{"
            + "if(document.querySelector('#challenge-form,#challenge-running,#challenge-stage,#challenge-error-text,iframe[src*=\"challenges.cloudflare.com\"]'))return true;"
            + "if(/just a moment|checking your browser|verifying you are human|enable javascript and cookies/i.test(document.title||''))return true;"
            + "var t=(document.body&&document.body.innerText)||'';"
            + "if(t.length<400&&/verifying|checking your browser|just a moment|cloudflare|ray id|تحقق/i.test(t))return true;"
            + "return false;}catch(e){return false;}})()";

    static String jsStatusCurrent(String host) {
        return "(function(){try{"
                + "if(!(document.readyState==='complete'&&document.body&&location.host.indexOf(" + JSONObject.quote(host) + ")>=0))return 'WAIT';"
                + "if(" + JS_CHALLENGE + ")return 'WAIT';"
                + "return 'OK';}catch(e){return 'WAIT';}})()";
    }

    static String jsStatusNew(String host) {
        return "(function(){try{"
                + "if(window.__nav!==undefined)return 'WAIT';"
                + "if(!(document.readyState==='complete'&&document.body&&location.host.indexOf(" + JSONObject.quote(host) + ")>=0))return 'WAIT';"
                + "if(" + JS_CHALLENGE + ")return 'WAIT';"
                + "if(!((document.body.innerText||'').trim()||document.body.querySelector('a[href],img[src],img[data-src]')))return 'WAIT';"
                + "return 'OK';}catch(e){return 'WAIT';}})()";
    }

    static String hostOf(String url) {
        try {
            String h = new URI(url).getHost();
            if (h == null) return "";
            return h.startsWith("www.") ? h.substring(4) : h;
        } catch (Exception e) {
            return "";
        }
    }

    static String originOf(String url) {
        try {
            URI u = new URI(url);
            return u.getScheme() + "://" + u.getHost() + "/";
        } catch (Exception e) {
            return BASE + "/";
        }
    }

    void waitStatus(String js, long timeoutMs, String errMsg) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (true) {
            String st;
            try {
                st = evalOnMain(js, 5000);
            } catch (Exception e) {
                st = null;
            }
            if ("OK".equals(st)) return;
            if (System.currentTimeMillis() > deadline) throw new Exception(errMsg);
            Thread.sleep(600);
        }
    }

    String readWindowR() throws Exception {
        String ls = evalOnMain("String(window.__r===undefined?'':window.__r.length)", 5000);
        int len = 0;
        try { if (ls != null) len = Integer.parseInt(ls.trim()); } catch (Exception ignored) { }
        StringBuilder sb = new StringBuilder(Math.max(0, Math.min(len, 1 << 22)));
        int off = 0;
        while (off < len) {
            String chunk = evalOnMain("window.__r.substr(" + off + ",60000)", 10000);
            if (chunk == null || chunk.isEmpty()) break;
            sb.append(chunk);
            off += chunk.length();
        }
        evalOnMain("window.__r=undefined", 3000);
        return sb.toString();
    }

    void loadHiddenUrl(final String url) throws Exception {
        final CountDownLatch l = new CountDownLatch(1);
        main.post(new Runnable() {
            @Override
            public void run() {
                try {
                    synchronized (hiddenInitLock) {
                        if (hidden != null) hidden.loadUrl(url);
                    }
                } finally {
                    l.countDown();
                }
            }
        });
        l.await(5, TimeUnit.SECONDS);
    }

    // GET through real navigation in the hidden WebView: passes Cloudflare challenges
    // and WAF rules that reject XHR/fetch requests, then returns the rendered HTML.
    String hiddenGet(String url) throws Exception {
        ensureHidden();
        try { evalOnMain("window.__nav=1;1", 3000); } catch (Exception ignored) { }
        loadHiddenUrl(url);
        waitStatus(jsStatusNew(hostOf(url)), 45000, "تعذر تحميل الصفحة عبر WebView (تحقق Cloudflare أو مهلة)");
        Thread.sleep(200);
        evalOnMain("window.__r=document.documentElement.outerHTML;1", 10000);
        String html = readWindowR();
        if (html == null || html.trim().isEmpty()) throw new Exception("استجابة فارغة من WebView");
        return html;
    }

    // POST (and GET fallback) via in-page fetch() in the hidden WebView, using its cookies.
    String hiddenFetch(String method, String url, String postBody, String referer) throws Exception {
        ensureHidden();
        String host = hostOf(url);
        try {
            waitStatus(jsStatusCurrent(host), 3000, "");
        } catch (Exception e) {
            loadHiddenUrl(originOf(url));
            waitStatus(jsStatusCurrent(host), 40000, "تعذر اجتياز تحقق Cloudflare على الموقع");
        }
        String opts;
        if ("POST".equals(method)) {
            opts = "{method:'POST',headers:{'Content-Type':'application/x-www-form-urlencoded','X-Requested-With':'XMLHttpRequest'},credentials:'include',body:" + JSONObject.quote(postBody);
        } else {
            opts = "{method:'GET',credentials:'include'";
        }
        if (referer != null && referer.startsWith("http")) opts += ",referrer:" + JSONObject.quote(referer);
        opts += "}";
        evalOnMain("(function(){window.__r='__WAIT__';fetch(" + JSONObject.quote(url) + "," + opts
                + ").then(function(r){if(!r.ok){window.__r='__ERR__:HTTP '+r.status;return;}return r.text();})"
                + ".then(function(t){if(t!==undefined)window.__r=t;})"
                + ".catch(function(e){window.__r='__ERR__:'+e});return 1;})()", 5000);
        long dl2 = System.currentTimeMillis() + 30000;
        while (System.currentTimeMillis() < dl2) {
            Thread.sleep(220);
            String st;
            try {
                st = evalOnMain("(function(){var v=window.__r;if(v===undefined||v==='__WAIT__')return '__WAIT__';"
                        + "if(typeof v==='string'&&v.indexOf('__ERR__:')===0)return v;return '__DONE__';})()", 5000);
            } catch (Exception e) {
                st = null;
            }
            if (st != null && st.startsWith("__ERR__:")) {
                try { evalOnMain("window.__r=undefined", 3000); } catch (Exception ignored) { }
                throw new Exception("فشل الجلب عبر WebView: " + st.substring(8));
            }
            if ("__DONE__".equals(st)) return readWindowR();
        }
        throw new Exception("انتهت مهلة الجلب عبر WebView");
    }

    static String jsPairs(String body) {
        StringBuilder sb = new StringBuilder("[");
        if (body != null) {
            for (String kv : body.split("&")) {
                int i = kv.indexOf('=');
                String k = i >= 0 ? kv.substring(0, i) : kv;
                String v = i >= 0 ? kv.substring(i + 1) : "";
                try {
                    k = java.net.URLDecoder.decode(k, "UTF-8");
                    v = java.net.URLDecoder.decode(v, "UTF-8");
                } catch (Exception ignored) { }
                if (sb.length() > 1) sb.append(",");
                sb.append("[").append(JSONObject.quote(k)).append(",").append(JSONObject.quote(v)).append("]");
            }
        }
        return sb.append("]").toString();
    }

    // POST by real form submission in the hidden WebView (works when XHR gets 403).
    String hiddenFormPost(String url, String body) throws Exception {
        ensureHidden();
        String script = "(function(){try{window.__nav=1;var f=document.createElement('form');"
                + "f.method='POST';f.action=" + JSONObject.quote(url) + ";f.style.display='none';"
                + "var p=" + jsPairs(body) + ";"
                + "for(var i=0;i<p.length;i++){var el=document.createElement('input');el.type='hidden';"
                + "el.name=p[i][0];el.value=p[i][1];f.appendChild(el);}"
                + "document.body.appendChild(f);f.submit();return 1;}catch(e){return 0;}})()";
        evalOnMain(script, 5000);
        waitStatus(jsStatusNew(hostOf(url)), 45000, "تعذر إرسال الطلب عبر WebView");
        Thread.sleep(200);
        evalOnMain("window.__r=(document.body&&document.body.innerText)||'';1", 10000);
        return readWindowR();
    }

    String hiddenFetch(String method, String url, String postBody) throws Exception {
        return hiddenFetch(method, url, postBody, BASE + "/");
    }

    String getPage(String url, String referer) throws Exception {
        TextResp r = getPlain(url, referer);
        if (r != null && r.code == 200 && !isChallenge(r.body, r.code)) return r.body;
        return hiddenGet(url);
    }

    String postForm(String url, String referer, String body) throws Exception {
        TextResp r = postPlain(url, referer, body);
        if (r != null && r.code == 200 && !isChallenge(r.body, r.code) && r.body.trim().startsWith("{")) return r.body;
        try {
            String out = hiddenFetch("POST", url, body, referer);
            if (out != null && out.trim().startsWith("{")) return out;
        } catch (Exception ignored) { }
        String out2 = hiddenFormPost(url, body);
        if (out2 == null || !out2.trim().startsWith("{")) throw new Exception("فشل جلب السيرفرات من الموقع");
        return out2;
    }

    // -------------------------------------------------- generic source helpers

    TextResp httpRequest(String url, String method, String referer, String ua, Map<String, String> extra, String body) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setInstanceFollowRedirects(true);
            c.setConnectTimeout(15000);
            c.setReadTimeout(30000);
            if ("POST".equals(method)) {
                c.setRequestMethod("POST");
                c.setDoOutput(true);
            }
            String useUa = (ua == null || ua.isEmpty()) ? UA : ua;
            c.setRequestProperty("User-Agent", useUa);
            c.setRequestProperty("Accept-Language", "ar,en;q=0.9");
            c.setRequestProperty("Accept-Encoding", "identity");
            if (referer != null && !referer.isEmpty()) c.setRequestProperty("Referer", referer);
            if (extra != null) {
                for (Map.Entry<String, String> en : extra.entrySet()) c.setRequestProperty(en.getKey(), en.getValue());
            }
            String ck = cookieFor(url);
            if (ck != null) c.setRequestProperty("Cookie", ck);
            if ("POST".equals(method) && body != null) {
                OutputStream os = c.getOutputStream();
                os.write(body.getBytes("UTF-8"));
                os.flush();
                os.close();
            }
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            String text = readAll(in);
            return new TextResp(code, text, c.getContentType());
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    TextResp httpGet(String url, String referer, String ua, Map<String, String> extra) {
        return httpRequest(url, "GET", referer, ua, extra, null);
    }

    TextResp httpPost(String url, String referer, String ua, Map<String, String> extra, String body) {
        return httpRequest(url, "POST", referer, ua, extra, body);
    }

    // direct fetch, falling back to real navigation in the hidden WebView (passes Cloudflare)
    String fetchPage(String url, String referer, String ua, Map<String, String> extra) throws Exception {
        TextResp r = httpGet(url, referer, ua, extra);
        if (r != null && r.code == 200 && r.body != null && !r.body.trim().isEmpty() && !isChallenge(r.body, r.code)) return r.body;
        boolean blocked = r == null || r.code == 403 || r.code == 503 || r.code == 429 || (r.body != null && isChallenge(r.body, r.code));
        if (blocked) return hiddenGet(url);
        throw new Exception("HTTP " + (r == null ? "?" : r.code) + " من السيرفر البعيد");
    }

    String fetchPage(String url, String referer) throws Exception {
        return fetchPage(url, referer, UA, null);
    }

    // ---------------------------------------------------------------- utils

    static String unesc(String s) {
        if (s == null) return "";
        String r = s.replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'")
                .replace("&#039;", "'").replace("&apos;", "'").replace("&lt;", "<")
                .replace("&gt;", ">").replace("&nbsp;", " ");
        try {
            Matcher m = Pattern.compile("&#(x?[0-9a-fA-F]+);").matcher(r);
            StringBuffer sb = new StringBuffer();
            while (m.find()) {
                String g = m.group(1);
                int cp = (g.startsWith("x") || g.startsWith("X"))
                        ? Integer.parseInt(g.substring(1), 16) : Integer.parseInt(g);
                m.appendReplacement(sb, Matcher.quoteReplacement(new String(Character.toChars(cp))));
            }
            m.appendTail(sb);
            r = sb.toString();
        } catch (Exception ignored) { }
        return r.trim();
    }

    static String pick(Pattern p, String s) {
        Matcher m = p.matcher(s);
        return m.find() ? m.group(1).trim() : null;
    }

    static String proxied(String url, String ref) {
        if (url == null || url.isEmpty()) return "";
        if (url.startsWith("data:")) return url;
        if (url.startsWith("//")) url = "https:" + url;
        if (!url.startsWith("http")) {
            try {
                url = new URI(BASE + "/").resolve(url).toString();
            } catch (Exception e) {
                return url;
            }
        }
        return "/proxy?url=" + Uri.encode(url) + "&ref=" + Uri.encode(ref == null ? BASE + "/" : ref);
    }

    static WebResourceResponse jsonResponse(String json) {
        try {
            byte[] b = json.getBytes("UTF-8");
            Map<String, String> h = new HashMap<>();
            h.put("Content-Type", "application/json; charset=utf-8");
            h.put("Cache-Control", "no-store");
            h.put("Access-Control-Allow-Origin", "*");
            return new WebResourceResponse("application/json", "utf-8", 200, "OK", h, new ByteArrayInputStream(b));
        } catch (Exception e) {
            return new WebResourceResponse("application/json", "utf-8", 500, "Error", new HashMap<String, String>(), new ByteArrayInputStream(new byte[0]));
        }
    }

    static String errorJson(String msg) {
        try {
            JSONObject o = new JSONObject();
            o.put("error", msg == null ? "unknown" : msg);
            o.put("movies", new JSONArray());
            return o.toString();
        } catch (Exception e) {
            return "{\"error\":\"unknown\"}";
        }
    }

    // ------------------------------------------------------------- scraping

    JSONArray parseCategories(String section) throws Exception {
        String raw = getPage(BASE + "/" + section, BASE + "/");
        JSONArray out = new JSONArray();
        Pattern rx = Pattern.compile("<a[^>]+href=[\"']" + Pattern.quote(BASE + "/" + section) + "/([^\"'/#?]+)[\"'][^>]*>([^<]+)</a>", Pattern.CASE_INSENSITIVE);
        Map<String, String> seen = new LinkedHashMap<>();
        Matcher m = rx.matcher(raw);
        while (m.find()) {
            String slug = m.group(1).trim();
            String label = unesc(m.group(2));
            if (slug.isEmpty() || slug.equalsIgnoreCase("page") || slug.matches("\\d+") || label.isEmpty()) continue;
            if (!seen.containsKey(slug)) seen.put(slug, label);
        }
        for (Map.Entry<String, String> e : seen.entrySet()) {
            JSONObject o = new JSONObject();
            o.put("slug", e.getKey());
            o.put("label", e.getValue());
            out.put(o);
        }
        return out;
    }

    JSONArray parseCatalogCards(String rawHtml, boolean isSeries) {
        JSONArray items = new JSONArray();
        if (rawHtml == null || rawHtml.isEmpty()) return items;
        String seg = isSeries ? "serie" : "movie";
        Pattern anchor = Pattern.compile("<a[^>]+href=[\"'](" + Pattern.quote(BASE + "/" + seg + "/") + "[^\"'#?]+)[\"'][^>]*>(.*?)</a>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
        Pattern dataSrc = Pattern.compile("data-src=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);
        Pattern srcRx = Pattern.compile("src=[\"'](https?://[^\"']+)[\"']", Pattern.CASE_INSENSITIVE);
        Pattern altRx = Pattern.compile("alt=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);
        Pattern titleRx = Pattern.compile("title=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);
        Pattern yearRx = Pattern.compile("\\((\\d{4})\\)");
        java.util.Set<String> seen = new java.util.HashSet<>();
        Matcher m = anchor.matcher(rawHtml);
        while (m.find()) {
            String url = m.group(1).trim();
            if (!seen.add(url)) continue;
            String block = m.group(0);
            String inner = m.group(2);
            String poster = pick(dataSrc, inner);
            if (poster == null) poster = pick(srcRx, inner);
            String rawTitle = pick(altRx, inner);
            if (rawTitle == null) {
                rawTitle = pick(titleRx, block);
                if (rawTitle != null) {
                    for (String prefix : new String[]{"مشاهدة وتحميل فيلم ", "مشاهدة وتحميل مسلسل "}) {
                        if (rawTitle.startsWith(prefix)) rawTitle = rawTitle.substring(prefix.length());
                    }
                    if (rawTitle.endsWith(" مترجم")) rawTitle = rawTitle.substring(0, rawTitle.length() - " مترجم".length());
                    rawTitle = rawTitle.trim();
                }
            }
            if (rawTitle == null || rawTitle.isEmpty()) rawTitle = url.replaceAll("/+$", "");
            if (rawTitle == null || rawTitle.isEmpty()) rawTitle = url;
            if (!rawTitle.contains(" ")) rawTitle = rawTitle.substring(rawTitle.lastIndexOf('/') + 1);
            String clean = unesc(rawTitle);
            String year = "";
            Matcher ym = yearRx.matcher(clean);
            if (ym.find()) year = ym.group(1);
            try {
                JSONObject o = new JSONObject();
                o.put("id", url);
                o.put("title", clean);
                o.put("poster", proxied(poster == null ? "" : poster, url));
                o.put("year", year);
                o.put("type", isSeries ? "series" : "movie");
                items.put(o);
            } catch (Exception ignored) { }
        }
        return items;
    }

    static String extractMeta(String html, String prop) {
        String q = Pattern.quote(prop);
        Pattern p = Pattern.compile("<meta[^>]+(?:property|name)=[\"']" + q + "[\"'][^>]+content=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);
        Matcher m = p.matcher(html);
        if (m.find()) return unesc(m.group(1));
        Pattern p2 = Pattern.compile("<meta[^>]+content=[\"']([^\"']+)[\"'][^>]+(?:property|name)=[\"']" + q + "[\"']", Pattern.CASE_INSENSITIVE);
        Matcher m2 = p2.matcher(html);
        if (m2.find()) return unesc(m2.group(1));
        return "";
    }

    JSONObject getSeriesDetail(String url) throws Exception {
        String raw = getPage(url, BASE + "/");
        JSONObject out = new JSONObject();
        String plot = extractMeta(raw, "og:description");
        if (plot.isEmpty()) plot = "لا يوجد وصف متاح";
        String thumb = extractMeta(raw, "og:image");
        String title = extractMeta(raw, "og:title");
        out.put("title", title);
        out.put("plot", plot);
        out.put("poster", proxied(thumb, url));

        Map<Integer, String> seasons = new TreeMap<>();
        Matcher prefM = Pattern.compile(Pattern.quote(BASE + "/serie/") + "(.+?)-s\\d+", Pattern.CASE_INSENSITIVE).matcher(url);
        if (prefM.find()) {
            String basePrefix = BASE + "/serie/" + prefM.group(1);
            Pattern sPat = Pattern.compile("(" + Pattern.quote(basePrefix) + "-s(\\d+)[^\"'<> ]*)", Pattern.CASE_INSENSITIVE);
            Matcher sm = sPat.matcher(raw);
            while (sm.find()) {
                String sUrl = sm.group(1).trim();
                int sNum;
                try { sNum = Integer.parseInt(sm.group(2)); } catch (Exception e) { continue; }
                if (!seasons.containsKey(sNum)) seasons.put(sNum, sUrl);
            }
        }
        Matcher curM = Pattern.compile("-s(\\d+)", Pattern.CASE_INSENSITIVE).matcher(url);
        int curS = 1;
        if (curM.find()) {
            try { curS = Integer.parseInt(curM.group(1)); } catch (Exception ignored) { }
        }
        if (!seasons.containsKey(curS)) seasons.put(curS, url);

        Pattern epRx = Pattern.compile("<a[^>]+href=[\"'](" + Pattern.quote(BASE + "/watch/") + "[^\"'#?]+)[\"'][^>]*>(.*?)</a>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
        JSONObject seasonObj = new JSONObject();
        for (Map.Entry<Integer, String> se : seasons.entrySet()) {
            String sUrl = se.getValue();
            String sHtml;
            try {
                sHtml = sUrl.equals(url) ? raw : getPage(sUrl, BASE + "/");
            } catch (Exception e) {
                continue;
            }
            TreeMap<Integer, JSONObject> eps = new TreeMap<>();
            java.util.Set<String> seen = new java.util.HashSet<>();
            Matcher em = epRx.matcher(sHtml);
            while (em.find()) {
                String epUrl = em.group(1).trim();
                if (!seen.add(epUrl)) continue;
                String txt = unesc(em.group(2).replaceAll("<[^>]+>", " ").replaceAll("\\s+", " "));
                int epNum;
                Matcher nm = Pattern.compile("episode-(\\d+)", Pattern.CASE_INSENSITIVE).matcher(epUrl);
                Matcher nm2 = Pattern.compile("الحلقة\\s*(\\d+)").matcher(txt);
                if (nm.find()) epNum = Integer.parseInt(nm.group(1));
                else if (nm2.find()) epNum = Integer.parseInt(nm2.group(1));
                else epNum = eps.size() + 1;
                if (!eps.containsKey(epNum)) {
                    JSONObject e = new JSONObject();
                    e.put("num", epNum);
                    e.put("title", "الحلقة " + epNum);
                    e.put("id", epUrl);
                    eps.put(epNum, e);
                }
            }
            if (eps.isEmpty()) continue;
            JSONArray arr = new JSONArray();
            for (JSONObject e : eps.values()) arr.put(e);
            seasonObj.put(String.valueOf(se.getKey()), arr);
        }
        out.put("seasons", seasonObj);
        return out;
    }

    JSONObject resolveSources(String targetId) {
        JSONObject err = new JSONObject();
        try {
            String t = targetId == null ? "" : targetId.trim();
            String path = null;
            if (t.startsWith("movie/") || t.startsWith("serie/")) {
                path = t;
            } else {
                String watchUrl;
                if (t.toLowerCase(Locale.ROOT).contains("/movie/")) {
                    String movieHtml = getPage(t, BASE + "/");
                    Matcher dm = Pattern.compile(Pattern.quote(BASE + "/download/movie/") + "(\\d+)", Pattern.CASE_INSENSITIVE).matcher(movieHtml);
                    if (dm.find()) {
                        path = "movie/" + dm.group(1);
                        watchUrl = null;
                    } else {
                        Matcher wm = Pattern.compile("href=[\"'](" + Pattern.quote(BASE + "/watch/") + "[^\"'#?]+)[\"']", Pattern.CASE_INSENSITIVE).matcher(movieHtml);
                        watchUrl = wm.find() ? wm.group(1).trim() : t.replace("/movie/", "/watch/");
                    }
                } else {
                    watchUrl = t;
                }
                if (path == null) {
                    String wh = getPage(watchUrl, BASE + "/");
                    Matcher sm = Pattern.compile(Pattern.quote(BASE + "/streem/watch/") + "(serie/\\d+/\\d+|movie/\\d+)", Pattern.CASE_INSENSITIVE).matcher(wh);
                    if (sm.find()) {
                        path = sm.group(1);
                    } else {
                        Matcher dm2 = Pattern.compile(Pattern.quote(BASE + "/download/") + "(serie/\\d+/\\d+|movie/\\d+)", Pattern.CASE_INSENSITIVE).matcher(wh);
                        if (dm2.find()) path = dm2.group(1);
                    }
                }
            }
            if (path == null) {
                err.put("ok", false);
                err.put("error", "لم يتم العثور على رابط السيرفر");
                err.put("sources", new JSONArray());
                return err;
            }
            String sourcesUrl = BASE + "/streem/sources/" + path;
            String refererUrl = BASE + "/streem/watch/" + path;
            for (int srv = 1; srv <= 4; srv++) {
                String raw;
                try {
                    raw = postForm(sourcesUrl, refererUrl, "key=" + Uri.encode(KEY) + "&server=" + srv);
                } catch (Exception e) {
                    continue;
                }
                JSONObject data;
                try {
                    data = new JSONObject(raw);
                } catch (Exception e) {
                    continue;
                }
                if (!"online".equalsIgnoreCase(data.optString("server_status", ""))) continue;
                JSONArray arr = data.optJSONArray("sources");
                if (arr == null) continue;
                List<JSONObject> parsed = new ArrayList<>();
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject item = arr.optJSONObject(i);
                    if (item == null) continue;
                    String fileUrl = item.optString("file", "").trim();
                    if (fileUrl.isEmpty()) continue;
                    String label = item.optString("label", "").trim();
                    String rawType = item.optString("type", "").toLowerCase(Locale.ROOT);
                    String lowFile = fileUrl.toLowerCase(Locale.ROOT);
                    boolean isHls = rawType.contains("mpegurl") || rawType.contains("hls") || lowFile.contains(".m3u8") || lowFile.contains("/m3u8/");
                    Matcher hm = Pattern.compile("(\\d{3,4})p").matcher(label);
                    int height = hm.find() ? Integer.parseInt(hm.group(1)) : 0;
                    String lbl = label.isEmpty() ? (height > 0 ? height + "p" : (isHls ? "HLS" : "MP4")) : label;
                    JSONObject o = new JSONObject();
                    o.put("url", fileUrl);
                    o.put("label", lbl);
                    o.put("height", height);
                    o.put("type", isHls ? "hls" : "mp4");
                    o.put("referer", refererUrl);
                    parsed.add(o);
                }
                if (!parsed.isEmpty()) {
                    Collections.sort(parsed, new Comparator<JSONObject>() {
                        @Override
                        public int compare(JSONObject a, JSONObject b) {
                            int ta = "mp4".equals(a.optString("type")) ? 0 : 1;
                            int tb = "mp4".equals(b.optString("type")) ? 0 : 1;
                            if (ta != tb) return ta - tb;
                            return b.optInt("height") - a.optInt("height");
                        }
                    });
                    JSONObject res = new JSONObject();
                    res.put("ok", true);
                    res.put("server", srv);
                    res.put("referer", refererUrl);
                    JSONArray sa = new JSONArray();
                    for (JSONObject p : parsed) sa.put(p);
                    res.put("sources", sa);
                    return res;
                }
            }
            err.put("ok", false);
            err.put("error", "السيرفرات غير متاحة حالياً");
            err.put("sources", new JSONArray());
            return err;
        } catch (Exception e) {
            try {
                err.put("ok", false);
                err.put("error", String.valueOf(e.getMessage()));
                err.put("sources", new JSONArray());
            } catch (Exception ignored) { }
            return err;
        }
    }

    // ------------------------------------------------------------------- api

    public WebResourceResponse handleApi(String path, Uri u) {
        String json;
        try {
            String srcId = u.getQueryParameter("src");
            Sources.Src src = sources.get(srcId);
            if (path.equals("/api/ping")) {
                JSONObject o = new JSONObject();
                o.put("ok", true);
                o.put("engine", "internal");
                json = o.toString();
            } else if (path.equals("/api/sources")) {
                json = sources.list().toString();
            } else if (path.equals("/api/categories")) {
                String t = u.getQueryParameter("type");
                if (t == null) t = "movie";
                json = src.categories(t).toString();
            } else if (path.equals("/api/list")) {
                String t = u.getQueryParameter("type");
                if (t == null) t = "movie";
                String cat = u.getQueryParameter("cat");
                if (cat == null) cat = "";
                String q = u.getQueryParameter("q");
                if (q == null) q = "";
                String pageS = u.getQueryParameter("page");
                int page = 1;
                try { page = Integer.parseInt(pageS); } catch (Exception ignored) { }
                json = src.list(t, cat, page, q).toString();
            } else if (path.equals("/api/search")) {
                String t = u.getQueryParameter("type");
                if (t == null) t = "movie";
                String q = u.getQueryParameter("q");
                if (q == null) q = "";
                json = src.list(t, "", 1, q).toString();
            } else if (path.equals("/api/series")) {
                String url = u.getQueryParameter("url");
                json = src.series(url).toString();
            } else if (path.equals("/api/resolve")) {
                String type = u.getQueryParameter("type");
                json = src.resolve(u.getQueryParameter("id")).toString();
            } else {
                json = errorJson("unknown api endpoint");
            }
        } catch (Exception e) {
            json = errorJson(String.valueOf(e.getMessage()));
        }
        return jsonResponse(json);
    }

    // ----------------------------------------------------------------- proxy

    static String header(Map<String, String> h, String name) {
        if (h == null) return null;
        for (Map.Entry<String, String> e : h.entrySet()) {
            if (e.getKey() != null && e.getKey().equalsIgnoreCase(name)) return e.getValue();
        }
        return null;
    }

    static String rewriteM3u8(String text, String baseUrl, String ref) {
        StringBuilder sb = new StringBuilder();
        URI base;
        try { base = new URI(baseUrl); } catch (Exception e) { base = null; }
        for (String line : text.split("\n", -1)) {
            String s = line.trim();
            if (!s.isEmpty() && !s.startsWith("#")) {
                String abs = s;
                try {
                    if (base != null) abs = base.resolve(s).toString();
                } catch (Exception ignored) { }
                sb.append("/proxy?url=").append(Uri.encode(abs)).append("&ref=").append(Uri.encode(ref)).append("\n");
            } else {
                sb.append(line).append("\n");
            }
        }
        return sb.toString();
    }

    static WebResourceResponse simple(int code, String reason, String mime, String body) {
        try {
            byte[] b = body == null ? new byte[0] : body.getBytes("UTF-8");
            Map<String, String> h = new HashMap<>();
            h.put("Content-Type", mime + "; charset=utf-8");
            h.put("Content-Length", String.valueOf(b.length));
            return new WebResourceResponse(mime, "utf-8", code, reason, h, new ByteArrayInputStream(b));
        } catch (Exception e) {
            return new WebResourceResponse(mime, "utf-8", code, reason, new HashMap<String, String>(), new ByteArrayInputStream(new byte[0]));
        }
    }

    public WebResourceResponse handleProxy(WebResourceRequest request, Uri u) {
        String target = u.getQueryParameter("url");
        String ref = u.getQueryParameter("ref");
        if (target == null || !(target.startsWith("http://") || target.startsWith("https://"))) {
            return simple(400, "Bad Request", "text/plain", "bad url");
        }
        if (ref == null || ref.isEmpty()) ref = BASE + "/";
        Map<String, String> reqH = request.getRequestHeaders();
        String range = header(reqH, "range");
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(target).openConnection();
            c.setInstanceFollowRedirects(true);
            c.setConnectTimeout(15000);
            c.setReadTimeout(30000);
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Referer", ref);
            c.setRequestProperty("Accept", "*/*");
            c.setRequestProperty("Accept-Encoding", "identity");
            if (range != null) c.setRequestProperty("Range", range);
            String ck3 = cookieFor(target);
            if (ck3 != null) c.setRequestProperty("Cookie", ck3);
            int code = c.getResponseCode();
            String ctype = c.getContentType();
            if (ctype == null || ctype.isEmpty()) ctype = "application/octet-stream";
            String lowType = ctype.toLowerCase(Locale.ROOT);
            boolean isM3u8 = lowType.contains("mpegurl") || target.toLowerCase(Locale.ROOT).contains(".m3u8");
            if (isM3u8 && code < 400) {
                String text = readAll(c.getInputStream());
                String rewritten = rewriteM3u8(text, target, ref);
                byte[] b = rewritten.getBytes("UTF-8");
                Map<String, String> h = new HashMap<>();
                h.put("Content-Type", "application/vnd.apple.mpegurl");
                h.put("Content-Length", String.valueOf(b.length));
                h.put("Cache-Control", "no-store");
                h.put("Access-Control-Allow-Origin", "*");
                return new WebResourceResponse("application/vnd.apple.mpegurl", "utf-8", 200, "OK", h, new ByteArrayInputStream(b));
            }
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            if (in == null) in = new ByteArrayInputStream(new byte[0]);
            Map<String, String> h = new HashMap<>();
            h.put("Content-Type", ctype);
            String len = c.getHeaderField("Content-Length");
            if (len != null) h.put("Content-Length", len);
            String cr = c.getHeaderField("Content-Range");
            if (cr != null) h.put("Content-Range", cr);
            String ar = c.getHeaderField("Accept-Ranges");
            h.put("Accept-Ranges", ar != null ? ar : "bytes");
            h.put("Access-Control-Allow-Origin", "*");
            String reason = code == 206 ? "Partial Content" : (code == 200 ? "OK" : (code == 404 ? "Not Found" : "Status"));
            return new WebResourceResponse(ctype, null, code, reason, h, in);
        } catch (Exception e) {
            return simple(502, "Bad Gateway", "text/plain", "proxy error: " + e.getMessage());
        }
    }

    // --------------------------------------------------------------- cleanup

    public void destroy() {
        main.post(new Runnable() {
            @Override
            public void run() {
                synchronized (hiddenInitLock) {
                    if (hidden != null) {
                        try {
                            hidden.loadUrl("about:blank");
                            hidden.destroy();
                        } catch (Exception ignored) { }
                        hidden = null;
                    }
                }
            }
        });
    }
}
