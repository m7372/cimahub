package com.mh.cimahub;

import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class Sources {

    final Engine e;
    final Map<String, Src> map = new LinkedHashMap<String, Src>();

    public Sources(Engine engine) {
        this.e = engine;
        map.put("shoffree", new ShoffreeSrc(e));
        map.put("wecima", new WecimaSrc(e));
        map.put("aloytv", new AloySrc(e));
        map.put("shooflive", new ShoofliveSrc(e));
        map.put("akwam", new AkwamSrc(e));
    }

    JSONArray list() {
        JSONArray a = new JSONArray();
        for (Src s : map.values()) {
            try {
                JSONObject o = new JSONObject();
                o.put("id", s.id());
                o.put("name", s.name());
                a.put(o);
            } catch (Exception ignored) { }
        }
        return a;
    }

    Src get(String id) {
        if (id == null || id.isEmpty()) return map.get("shoffree");
        Src s = map.get(id);
        return s == null ? map.get("shoffree") : s;
    }

    public static abstract class Src {
        final Engine e;

        Src(Engine e) {
            this.e = e;
        }

        abstract String id();

        abstract String name();

        abstract JSONArray categories(String type) throws Exception;

        abstract JSONArray list(String type, String cat, int page, String q) throws Exception;

        JSONObject series(String id) throws Exception {
            throw new Exception("هذا المصدر لا يدعم قوائم الحلقات");
        }

        abstract JSONObject resolve(String id) throws Exception;
    }

    // ------------------------------------------------------------------ compat source

    static class ShoffreeSrc extends Src {
        ShoffreeSrc(Engine e) {
            super(e);
        }

        public String id() {
            return "shoffree";
        }

        public String name() {
            return "Shoflive (الأساسي)";
        }

        public JSONArray categories(String type) throws Exception {
            return e.parseCategories("series".equals(type) ? "series" : "movies");
        }

        public JSONArray list(String type, String cat, int page, String q) throws Exception {
            boolean isSeries = "series".equals(type);
            if (q != null && !q.isEmpty()) {
                String url = Engine.BASE + "/search?query=" + Uri.encode(q);
                return e.parseCatalogCards(e.getPage(url, Engine.BASE + "/"), isSeries);
            }
            String sec = isSeries ? "series" : "movies";
            String base = cat == null || cat.isEmpty() ? Engine.BASE + "/" + sec : Engine.BASE + "/" + sec + "/" + cat;
            String url = page <= 1 ? base : base + "/page/" + page;
            return e.parseCatalogCards(e.getPage(url, Engine.BASE + "/"), isSeries);
        }

        public JSONObject series(String id) throws Exception {
            return e.getSeriesDetail(id);
        }

        public JSONObject resolve(String id) throws Exception {
            return e.resolveSources(id);
        }
    }

    // ------------------------------------------------------------------ shared helpers

    static String enc(String s) {
        try {
            return URLEncoder.encode(s == null ? "" : s, "UTF-8").replace("+", "%20");
        } catch (Exception e) {
            return "";
        }
    }

    static String qs(Map<String, String> p) {
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, String> en : p.entrySet()) {
            if (b.length() > 0) b.append('&');
            b.append(enc(en.getKey())).append('=').append(enc(en.getValue()));
        }
        return b.toString();
    }

    static String strip(String html) {
        if (html == null) return "";
        return Engine.unesc(html.replaceAll("(?is)<[^>]+>", " ")).replaceAll("\\s+", " ").trim();
    }

    static String m1(String pat, String s) {
        Matcher m = Pattern.compile(pat, Pattern.DOTALL).matcher(s == null ? "" : s);
        return m.find() ? m.group(1) : "";
    }

    static List<String> all(String pat, String s) {
        List<String> out = new ArrayList<String>();
        Matcher m = Pattern.compile(pat, Pattern.DOTALL).matcher(s == null ? "" : s);
        while (m.find()) out.add(m.group(1));
        return out;
    }

    static String originOf(String url) {
        try {
            URL u = new URL(url);
            return u.getProtocol() + "://" + u.getHost() + "/";
        } catch (Exception e) {
            return "https://www.shooflive.watch/";
        }
    }

    static String wpTitle(JSONObject p) {
        Object t = p.opt("title");
        if (t instanceof JSONObject) return ((JSONObject) t).optString("rendered", "");
        return t == null ? "" : String.valueOf(t);
    }

    static JSONObject item(String id, String title, String poster, String year, String type) throws Exception {
        JSONObject o = new JSONObject();
        o.put("id", id);
        o.put("title", title == null ? "" : title);
        o.put("poster", poster == null ? "" : poster);
        o.put("year", year == null ? "" : year);
        o.put("type", type == null ? "movie" : type);
        return o;
    }

    static JSONObject source(String url, String label, String referer, int height) throws Exception {
        JSONObject o = new JSONObject();
        o.put("url", url);
        o.put("label", label);
        o.put("referer", referer == null ? "" : referer);
        String low = url.toLowerCase();
        o.put("type", low.contains(".m3u8") ? "hls" : "mp4");
        if (height > 0) o.put("height", height);
        return o;
    }

    static int detectHeight(String url, String label) {
        Matcher m = Pattern.compile("(\\d{3,4})[pP]").matcher((url == null ? "" : url) + " " + (label == null ? "" : label));
        if (m.find()) {
            try {
                return Integer.parseInt(m.group(1));
            } catch (Exception ignored) { }
        }
        return 0;
    }

    static JSONObject result(boolean ok, String error, JSONArray sources) throws Exception {
        JSONObject o = new JSONObject();
        o.put("ok", ok);
        if (error != null && !error.isEmpty()) o.put("error", error);
        o.put("sources", sources == null ? new JSONArray() : sources);
        return o;
    }

    static JSONObject sortedSources(List<JSONObject> list) throws Exception {
        JSONArray out = new JSONArray();
        for (JSONObject o : list) out.put(o);
        return result(out.length() > 0, out.length() > 0 ? "" : "لم يتم العثور على روابط تشغيل", out);
    }

    static List<JSONObject> extractDirect(String html) {
        List<JSONObject> out = new ArrayList<JSONObject>();
        List<String> urls = all("(https?://[^\\s\"'<>\\\\)]+?\\.(?:m3u8|mp4)(?:\\?[^\\s\"'<>\\\\)]*)?)", html);
        for (String u : urls) {
            String low = u.toLowerCase();
            if (low.contains("youtube.") || low.contains("vimeo.com") || low.contains("dailymotion.") || low.contains("schema.org") || low.contains("w3.org")) continue;
            boolean dup = false;
            for (JSONObject o : out) if (o.optString("url").equals(u)) { dup = true; break; }
            if (dup) continue;
            try {
                out.add(source(u, "سيرفر مباشر", null, detectHeight(u, "")));
            } catch (Exception ignored) { }
        }
        return out;
    }

    static JSONObject tryOkRu(Engine e, String okUrl) {
        try {
            String html = e.fetchPage(okUrl, okUrl);
            String opt = m1("data-options\\s*=\\s*\"([^\"]+)\"", html);
            if (opt.isEmpty()) return null;
            JSONObject data = new JSONObject(Engine.unesc(opt));
            JSONObject fv = data.optJSONObject("flashvars");
            if (fv == null) return null;
            JSONArray arr = new JSONArray();
            String hls = fv.optString("hlsManifestUrl", "");
            if (!hls.isEmpty()) arr.put(source(hls, "HLS", "https://ok.ru/", 0));
            Object md = fv.opt("metadata");
            JSONObject meta = md instanceof JSONObject ? (JSONObject) md : (md instanceof String ? new JSONObject((String) md) : null);
            if (meta != null) {
                JSONArray vids = meta.optJSONArray("videos");
                if (vids != null) {
                    List<JSONObject> tmp = new ArrayList<JSONObject>();
                    for (int i = 0; i < vids.length(); i++) {
                        JSONObject v = vids.optJSONObject(i);
                        if (v == null) continue;
                        String url = v.optString("url", "");
                        if (url.isEmpty() || url.contains(".m3u8")) continue;
                        String name = v.optString("name", "MP4");
                        tmp.add(source(url, name, "https://ok.ru/", detectHeight(url, name)));
                    }
                    for (JSONObject t : tmp) arr.put(t);
                }
                String metaHls = meta.optString("hlsManifestUrl", "");
                if (!metaHls.isEmpty()) {
                    JSONObject s = source(metaHls, "HLS", "https://ok.ru/", 0);
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject x = arr.optJSONObject(i);
                        if (x != null && x.optString("url").equals(metaHls)) { arr = new JSONArray(); break; }
                    }
                    arr.put(s);
                }
            }
            return arr.length() > 0 ? result(true, "", arr) : null;
        } catch (Exception ex) {
            return null;
        }
    }

    static JSONObject tryEmbed(Engine e, String url, String label) {
        try {
            String low = url.toLowerCase();
            if (low.contains("ok.ru") || low.contains("odnoklassniki")) {
                JSONObject r = tryOkRu(e, url);
                if (r != null) return r;
            }
            if (low.contains("dailymotion") || low.contains("youtube.") || low.contains("youtu.be") || low.contains("vimeo.com")) return null;
            String html = e.fetchPage(url, url);
            List<JSONObject> list = extractDirect(html);
            if (list.isEmpty()) return null;
            JSONArray a = new JSONArray();
            for (JSONObject o : list) {
                o.put("referer", originOf(url));
                o.put("label", label + " — " + o.optString("label"));
                a.put(o);
            }
            return result(true, "", a);
        } catch (Exception ex) {
            return null;
        }
    }

    // ------------------------------------------------------------------ WeCima

    static class WecimaSrc extends Src {
        static final String API = "https://wecima.bar/api.php";
        static final String UA_OK = "okhttp/4.12.0";

        WecimaSrc(Engine e) {
            super(e);
        }

        public String id() {
            return "wecima";
        }

        public String name() {
            return "WeCima";
        }

        static Map<String, String> headers() {
            Map<String, String> h = new LinkedHashMap<String, String>();
            h.put("X-App-Key", "sv_x9k2m7p4q8n3r6t1w5y0z");
            h.put("X-App-Sig", "0de08ec6cd0526dcc699041ed8e6dfb3");
            h.put("X-App-Chk", "cebe2159");
            h.put("X-Device-ID", "3b29c9ef4e872d8a");
            h.put("X-Device-Name", "Samsung SM-S901B");
            return h;
        }

        Object api(Map<String, String> p) throws Exception {
            Engine.TextResp r = e.httpGet(API + "?" + qs(p), null, UA_OK, headers());
            if (r == null || r.code != 200 || r.body == null || r.body.trim().isEmpty())
                throw new Exception("تعذر الاتصال بـ WeCima");
            String t = r.body.trim();
            if (t.startsWith("{")) return new JSONObject(t);
            return new JSONArray(t);
        }

        public JSONArray categories(String type) throws Exception {
            Map<String, String> p = new LinkedHashMap<String, String>();
            p.put("action", "categories");
            Object o = api(p);
            JSONArray out = new JSONArray();
            if (o instanceof JSONArray) {
                JSONArray arr = (JSONArray) o;
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject c = arr.optJSONObject(i);
                    if (c == null) continue;
                    JSONObject x = new JSONObject();
                    x.put("label", c.optString("name"));
                    try {
                        x.put("slug", java.net.URLDecoder.decode(c.optString("slug"), "UTF-8"));
                    } catch (Exception ex) {
                        x.put("slug", c.optString("slug"));
                    }
                    out.put(x);
                }
            }
            return out;
        }

        boolean isSeriesPost(JSONObject p) {
            return !p.optString("series_slug", "").isEmpty() || !p.optString("season_slug", "").isEmpty();
        }

        public JSONArray list(String type, String cat, int page, String q) throws Exception {
            boolean series = "series".equals(type);
            Map<String, String> p = new LinkedHashMap<String, String>();
            p.put("action", "posts");
            p.put("page", "" + page);
            p.put("per_page", "24");
            if (q != null && !q.isEmpty()) p.put("search", q);
            else if (cat != null && !cat.isEmpty()) p.put("category", cat);
            else if (series) p.put("search", "مسلسل");
            else p.put("type", "all");
            Object o = api(p);
            JSONArray posts = (o instanceof JSONObject) ? ((JSONObject) o).optJSONArray("posts") : (JSONArray) o;
            JSONArray out = new JSONArray();
            if (posts == null) return out;
            for (int i = 0; i < posts.length(); i++) {
                JSONObject post = posts.optJSONObject(i);
                if (post == null) continue;
                boolean isS = isSeriesPost(post);
                if (isS != series) continue;
                String title = post.optString("title", "");
                String poster = post.optString("thumbnail", "");
                String year = "";
                JSONObject meta = post.optJSONObject("meta");
                if (meta != null) year = meta.optString("release_year", "");
                String id = (isS ? "ep:" : "post:") + post.optString("id");
                out.put(item(id, title, e.proxied(poster, "https://wecima.bar/"), year, isS ? "series" : "movie"));
            }
            return out;
        }

        JSONObject post(String id) throws Exception {
            Map<String, String> p = new LinkedHashMap<String, String>();
            p.put("action", "posts");
            p.put("id", id);
            p.put("per_page", "1");
            Object o = api(p);
            JSONObject obj = o instanceof JSONObject ? (JSONObject) o : new JSONObject();
            JSONArray posts = obj.optJSONArray("posts");
            if (posts == null || posts.length() == 0) throw new Exception("لم يتم العثور على المحتوى في WeCima");
            return posts.optJSONObject(0);
        }

        public JSONObject series(String id) throws Exception {
            String pid = id.startsWith("ep:") ? id.substring(3) : (id.startsWith("post:") ? id.substring(5) : id);
            JSONObject first = post(pid);
            String seriesSlug = first.optString("series_slug", "");
            String title = first.optString("title", "");
            JSONObject si = first.optJSONObject("series_info");
            if (si != null && !si.optString("name").isEmpty()) title = si.optString("name");
            String poster = first.optString("thumbnail", "");
            JSONObject plot = first.optJSONObject("meta");
            String story = plot != null ? plot.optString("story", "") : "";

            JSONArray seasonsArr = null;
            if (!seriesSlug.isEmpty()) {
                Map<String, String> sp = new LinkedHashMap<String, String>();
                sp.put("action", "seasons");
                sp.put("series_slug", seriesSlug);
                Object so = api(sp);
                if (so instanceof JSONArray) seasonsArr = (JSONArray) so;
                if (seasonsArr != null && seasonsArr.length() == 0) seasonsArr = null;
            }
            if (seasonsArr == null) {
                JSONObject one = new JSONObject();
                one.put("slug", first.optString("season_slug", ""));
                one.put("name", first.optString("movie_season", "الموسم الأول"));
                seasonsArr = new JSONArray();
                seasonsArr.put(one);
            }

            JSONObject seasons = new JSONObject();
            for (int i = 0; i < seasonsArr.length(); i++) {
                JSONObject sea = seasonsArr.optJSONObject(i);
                if (sea == null) continue;
                String slug = sea.optString("slug", "");
                Map<String, String> epq = new LinkedHashMap<String, String>();
                epq.put("action", "posts");
                epq.put("season_slug", slug);
                epq.put("page", "1");
                epq.put("per_page", "200");
                JSONArray eps = new JSONArray();
                try {
                    Object eo = api(epq);
                    JSONArray posts = eo instanceof JSONObject ? ((JSONObject) eo).optJSONArray("posts") : null;
                    List<JSONObject> ordered = new ArrayList<JSONObject>();
                    if (posts != null) {
                        for (int k = 0; k < posts.length(); k++) {
                            JSONObject ep = posts.optJSONObject(k);
                            if (ep != null) ordered.add(ep);
                        }
                    }
                    java.util.Collections.sort(ordered, new java.util.Comparator<JSONObject>() {
                        public int compare(JSONObject a, JSONObject b) {
                            return num(a) - num(b);
                        }
                    });
                    int seq = 0;
                    for (JSONObject ep : ordered) {
                        int n = num(ep);
                        if (n >= 9999) n = ++seq;
                        JSONObject ho = new JSONObject();
                        ho.put("num", n);
                        ho.put("title", "الحلقة " + n);
                        ho.put("id", "realid:" + ep.optString("realid", ep.optString("id")));
                        eps.put(ho);
                    }
                } catch (Exception ignored) { }
                if (eps.length() > 0) seasons.put(String.valueOf(i + 1), eps);
            }

            JSONObject out = new JSONObject();
            out.put("title", title);
            out.put("plot", strip(story));
            out.put("poster", e.proxied(poster, "https://wecima.bar/"));
            out.put("seasons", seasons);
            return out;
        }

        static int num(JSONObject ep) {
            try {
                JSONObject meta = ep.optJSONObject("meta");
                if (meta != null) {
                    String n = meta.optString("number", "");
                    if (!n.isEmpty()) return Integer.parseInt(n.replaceAll("[^0-9].*$", ""));
                }
            } catch (Exception ignored) { }
            return 9999;
        }

        public JSONObject resolve(String id) throws Exception {
            if (id.startsWith("realid:")) {
                return streamSources(id.substring(7));
            }
            String pid = id.startsWith("post:") ? id.substring(5) : (id.startsWith("ep:") ? id.substring(3) : id);
            JSONObject p = post(pid);
            String rid = p.optString("realid", pid);
            List<JSONObject> list = new ArrayList<JSONObject>();
            JSONObject main = streamSources(rid);
            JSONArray a = main.optJSONArray("sources");
            if (a != null) for (int i = 0; i < a.length(); i++) list.add(a.optJSONObject(i));
            JSONObject meta = p.optJSONObject("meta");
            if (meta != null) {
                String dls = meta.optString("download_links_list", "");
                if (!dls.isEmpty()) {
                    try {
                        JSONArray dl = new JSONArray(dls);
                        for (int i = 0; i < dl.length(); i++) {
                            JSONObject d = dl.optJSONObject(i);
                            if (d == null) continue;
                            String u = d.optString("link", d.optString("url", ""));
                            if (u.isEmpty()) continue;
                            String lab = d.optString("quality", d.optString("label", "تحميل"));
                            list.add(source(u, "تحميل " + lab, "https://wecima.bar/", detectHeight("", lab)));
                        }
                    } catch (Exception ignored) { }
                }
            }
            return sortedSources(list);
        }

        JSONObject streamSources(String realid) throws Exception {
            Map<String, String> p = new LinkedHashMap<String, String>();
            p.put("action", "stream");
            p.put("realid", realid);
            Object o = api(p);
            if (!(o instanceof JSONObject)) throw new Exception("لم يتم العثور على رابط تشغيل");
            JSONObject st = (JSONObject) o;
            String url = st.optString("url", "");
            if (url.isEmpty()) throw new Exception("لم يتم العثور على رابط تشغيل");
            JSONArray out = new JSONArray();
            out.put(source(url, st.optBoolean("is_premium", false) ? "HLS (بريميوم)" : "سيرفر WeCima", "https://wecima.bar/", 0));
            return result(true, "", out);
        }
    }

    // ------------------------------------------------------------------ AloyTV

    static class AloySrc extends Src {
        static final String BASE = "https://aloytv.me";
        static final String API = BASE + "/wp-json/wp/v2";

        AloySrc(Engine e) {
            super(e);
        }

        public String id() {
            return "aloytv";
        }

        public String name() {
            return "AloyTV";
        }

        public JSONArray categories(String type) throws Exception {
            JSONArray out = new JSONArray();
            try {
                Engine.TextResp r = e.httpGet(API + "/categories?per_page=60&orderby=count&order=desc", BASE + "/", Engine.UA, null);
                if (r == null || r.code != 200) return out;
                JSONArray a = new JSONArray(r.body);
                for (int i = 0; i < a.length(); i++) {
                    JSONObject c = a.optJSONObject(i);
                    if (c == null || c.optInt("count", 0) <= 0) continue;
                    JSONObject x = new JSONObject();
                    x.put("label", c.optString("name"));
                    x.put("slug", c.optString("id"));
                    out.put(x);
                }
            } catch (Exception ignored) { }
            return out;
        }

        public JSONArray list(String type, String cat, int page, String q) throws Exception {
            String url = API + "/posts?per_page=18&page=" + page + "&_embed=wp:featuredmedia";
            if (q != null && !q.isEmpty()) url += "&search=" + enc(q);
            if (cat != null && !cat.isEmpty()) url += "&categories=" + enc(cat);
            JSONArray out = new JSONArray();
            Engine.TextResp r = e.httpGet(url, BASE + "/", Engine.UA, null);
            if (r == null || r.code != 200) return out;
            JSONArray arr = new JSONArray(r.body);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject p = arr.optJSONObject(i);
                if (p == null) continue;
                String title = strip(wpTitle(p));
                String slug = p.optString("slug", "");
                String poster = "";
                JSONObject em = p.optJSONObject("_embedded");
                if (em != null) {
                    JSONArray md = em.optJSONArray("wp:featuredmedia");
                    if (md != null && md.length() > 0) {
                        JSONObject m0 = md.optJSONObject(0);
                        if (m0 != null) poster = m0.optString("source_url", "");
                    }
                }
                out.put(item("post:" + slug, title, e.proxied(poster, BASE + "/"), "", "movie"));
            }
            return out;
        }

        public JSONObject resolve(String id) throws Exception {
            String slug = id.startsWith("post:") ? id.substring(5) : id;
            String pageUrl = BASE + "/" + slug + "/";
            String serversUrl = BASE + "/watch/" + slug + "/servers/";
            String html = e.fetchPage(serversUrl, pageUrl);
            List<JSONObject> list = new ArrayList<JSONObject>();
            List<String> urls = all("(https?://[^\\s\"'<>\\\\]+)", html);
            java.util.LinkedHashSet<String> uniq = new java.util.LinkedHashSet<String>();
            for (String u : urls) uniq.add(u);
            int idx = 0;
            for (String u : uniq) {
                String low = u.toLowerCase();
                if (low.contains("aloytv.") || low.contains("google") || low.contains("gstatic") || low.contains("facebook") || low.contains("twitter") || low.contains("wp-content") || low.contains("fonts.") || low.contains("cloudflare") || low.contains("w.org")) continue;
                if (!(low.contains("ok.ru") || low.contains("dailymotion") || low.contains("youtube") || low.contains("vimeo") || low.contains("embed") || low.contains("player") || low.contains(".m3u8") || low.contains(".mp4") || low.contains("stream") || low.contains("tape") || low.contains("wish") || low.contains("filemoon") || low.contains("dood") || low.contains("voe") || low.contains("lulu") || low.contains("hglink") || low.contains("mp4upload") || low.contains("mixdrop") || low.contains("vidhide") || low.contains("vk.com"))) continue;
                if (low.contains(".m3u8") || low.contains(".mp4")) {
                    try { list.add(source(u, "سيرفر مباشر", pageUrl, detectHeight(u, ""))); } catch (Exception ignored) { }
                    continue;
                }
                idx++;
                JSONObject r = tryEmbed(e, u, "سيرفر " + idx);
                if (r != null) {
                    JSONArray a = r.optJSONArray("sources");
                    if (a != null) for (int i = 0; i < a.length(); i++) list.add(a.optJSONObject(i));
                }
            }
            return sortedSources(list);
        }
    }

    // ------------------------------------------------------------------ ShooFlive

    static class ShoofliveSrc extends Src {
        static final String BASE = "https://www.shooflive.watch";
        static final String API = BASE + "/wp-json/wp/v2";

        ShoofliveSrc(Engine e) {
            super(e);
        }

        public String id() {
            return "shooflive";
        }

        public String name() {
            return "ShooFlive";
        }

        public JSONArray categories(String type) throws Exception {
            JSONArray out = new JSONArray();
            try {
                Engine.TextResp r = e.httpGet(API + "/categories?per_page=60&orderby=count&order=desc", BASE + "/", Engine.UA, null);
                if (r == null || r.code != 200) return out;
                JSONArray a = new JSONArray(r.body);
                for (int i = 0; i < a.length(); i++) {
                    JSONObject c = a.optJSONObject(i);
                    if (c == null || c.optInt("count", 0) <= 0) continue;
                    JSONObject x = new JSONObject();
                    x.put("label", strip(c.optString("name")));
                    x.put("slug", c.optString("id"));
                    out.put(x);
                }
            } catch (Exception ignored) { }
            return out;
        }

        public JSONArray list(String type, String cat, int page, String q) throws Exception {
            String kind = "series".equals(type) ? "episodes" : "movies";
            String url = API + "/" + kind + "?per_page=18&page=" + page + "&_embed=wp:featuredmedia";
            if (q != null && !q.isEmpty()) url += "&search=" + enc(q);
            if (cat != null && !cat.isEmpty()) url += "&categories=" + enc(cat);
            JSONArray out = new JSONArray();
            Engine.TextResp r = e.httpGet(url, BASE + "/", Engine.UA, null);
            if (r == null || r.code != 200) return out;
            JSONArray arr = new JSONArray(r.body);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject p = arr.optJSONObject(i);
                if (p == null) continue;
                String title = strip(wpTitle(p));
                String slug = p.optString("slug", "");
                String poster = "";
                JSONObject em = p.optJSONObject("_embedded");
                if (em != null) {
                    JSONArray md = em.optJSONArray("wp:featuredmedia");
                    if (md != null && md.length() > 0) {
                        JSONObject m0 = md.optJSONObject(0);
                        if (m0 != null) poster = m0.optString("source_url", "");
                    }
                }
                out.put(item(kind + ":" + slug, title, e.proxied(poster, BASE + "/"), "", "movie"));
            }
            return out;
        }

        public JSONObject resolve(String id) throws Exception {
            int cut = id.indexOf(':');
            String kind = id.substring(0, cut);
            String slug = id.substring(cut + 1);
            String pageUrl = BASE + "/" + kind + "/" + slug + "/";
            String html = e.fetchPage(pageUrl, BASE + "/");
            List<JSONObject> list = new ArrayList<JSONObject>();

            String play = m1("<iframe[^>]+src=[\"'](https?://[^\"']*shooof\\.[^\"']+/play/[^\"']+)[\"']", html);
            if (play.isEmpty()) play = m1("[\"'](https?://shooof\\.[^\"']+/play/[^\"']+)[\"']", html);
            if (!play.isEmpty()) {
                String basePlay = play.replaceAll("/+$", "").replaceAll("\\?.*$", "");
                java.util.LinkedHashSet<String> seen = new java.util.LinkedHashSet<String>();
                int serv = 0;
                for (int n = 1; n <= 8; n++) {
                    String target = basePlay + "?serv=" + n;
                    try {
                        String ph = e.fetchPage(target, pageUrl);
                        boolean any = false;
                        String[] pages = new String[]{ph};
                        List<String> innerIframes = all("<iframe[^>]+src=[\"'](https?://[^\"']+)[\"']", ph);
                        List<String> inner = new ArrayList<String>();
                        for (String iu : innerIframes) {
                            if (iu.contains("shooof.") || iu.contains("google") || iu.contains("youtube")) continue;
                            inner.add(iu);
                        }
                        List<String> allPages = new ArrayList<String>();
                        allPages.add(ph);
                        for (String iu : inner) {
                            try { allPages.add(e.fetchPage(iu, target)); } catch (Exception ignored) { }
                        }
                        for (String pg : allPages) {
                            Matcher fm = Pattern.compile("file\\s*:\\s*[\"'](https?://[^\"']+)[\"'](?:\\s*,\\s*(?:label|type)\\s*:\\s*[\"']([^\"']*)[\"'])?").matcher(pg);
                            boolean first = true;
                            while (fm.find()) {
                                String fu = fm.group(1);
                                String flab = fm.group(2) == null ? "" : fm.group(2);
                                if (!seen.add(fu)) continue;
                                if (first) { serv++; first = false; }
                                int hgt = detectHeight(fu, flab);
                                String lab = "سيرفر " + serv + (flab.isEmpty() ? "" : " - " + flab);
                                list.add(source(fu, lab, originOf(target), hgt));
                                any = true;
                            }
                        }
                        if (n > 1 && !any) break;
                    } catch (Exception ignored) { }
                }
            }

            // legacy path: direct/embed sources inside the page itself
            if (list.isEmpty()) {
                List<String> urls = new ArrayList<String>(all("(?:src|data-src|data-url|data-video|value|href)=[\"']([^\"']+)[\"']", html));
                urls.addAll(extractUrls(html));
                java.util.LinkedHashSet<String> uniq = new java.util.LinkedHashSet<String>();
                for (String u : urls) {
                    if (u.startsWith("//")) u = "https:" + u;
                    if (!u.startsWith("http")) continue;
                    uniq.add(u.replace("&amp;", "&"));
                }
                int idx = 0;
                for (String u : uniq) {
                    String low = u.toLowerCase();
                    if (low.contains("shooflive.") || low.contains("shooof.") || low.contains("google") || low.contains("gstatic") || low.contains("facebook") || low.contains("twitter") || low.contains("wp-") || low.contains("fonts.") || low.contains("cloudflare") || low.contains("w.org") || low.contains(".css") || low.contains(".js") || low.contains(".jpg") || low.contains(".png") || low.contains(".webp") || low.contains(".svg")) continue;
                    if (low.contains(".m3u8") || low.contains(".mp4")) {
                        try { list.add(source(u, "سيرفر مباشر", pageUrl, detectHeight(u, ""))); } catch (Exception ignored) { }
                        continue;
                    }
                    idx++;
                    JSONObject r = tryEmbed(e, u, "سيرفر " + idx);
                    if (r != null) {
                        JSONArray a = r.optJSONArray("sources");
                        if (a != null) for (int i = 0; i < a.length(); i++) list.add(a.optJSONObject(i));
                    }
                }
            }
            return sortedSources(list);
        }

        static List<String> extractUrls(String html) {
            List<String> out = new ArrayList<String>();
            Matcher m = Pattern.compile("https?://[^\\s\"'<>\\\\]+").matcher(html == null ? "" : html);
            while (m.find()) out.add(m.group());
            return out;
        }
    }

    // ------------------------------------------------------------------ Akwam

    static class AkwamSrc extends Src {
        static final String BASE = "https://akwams.one";

        AkwamSrc(Engine e) {
            super(e);
        }

        public String id() {
            return "akwam";
        }

        public String name() {
            return "Akwam";
        }

        static String section(String type) {
            return "series".equals(type) ? "series" : "movies";
        }

        public JSONArray categories(String type) throws Exception {
            JSONArray out = new JSONArray();
            String[][] secs = {{"أحدث الإضافات", BASE + "/recent/"}, {"الأفلام", BASE + "/movies/"}, {"المسلسلات", BASE + "/series/"}, {"الحلقات", BASE + "/tv/"}};
            for (String[] c : secs) {
                JSONObject x = new JSONObject();
                x.put("label", c[0]);
                x.put("slug", c[1]);
                out.put(x);
            }
            return out;
        }

        static List<String> splitBlocks(String html) {
            List<String> blocks = new ArrayList<String>();
            Matcher m = Pattern.compile("entry-box", Pattern.CASE_INSENSITIVE).matcher(html == null ? "" : html);
            int lastStart = -1;
            while (m.find()) {
                if (lastStart >= 0 && m.start() > lastStart) blocks.add(html.substring(lastStart, Math.min(html.length(), m.start())));
                lastStart = Math.max(0, m.start() - 450);
            }
            if (lastStart >= 0) blocks.add(html.substring(lastStart));
            return blocks;
        }

        public JSONArray list(String type, String cat, int page, String q) throws Exception {
            String base;
            if (q != null && !q.isEmpty()) {
                base = BASE + "/?s=" + enc(q);
            } else if (cat != null && !cat.isEmpty()) {
                base = cat.replaceAll("/+$", "");
            } else {
                base = BASE + "/" + section(type);
            }
            String url = page <= 1 ? base : base.replaceAll("/+$", "") + "/page/" + page + "/";
            String html = e.getPage(url, BASE + "/");
            JSONArray out = new JSONArray();
            List<String> blocks = splitBlocks(html);
            java.util.LinkedHashSet<String> seen = new java.util.LinkedHashSet<String>();
            for (String b : blocks) {
                String href = m1("href=\"(" + Pattern.quote(BASE) + "/[^\"]+)\"", b);
                if (href.isEmpty() || href.contains("/category/") || href.contains("/actor/") || href.contains("/tag/")) continue;
                href = href.replaceAll("/+$", "") + "/";
                if (!seen.add(href)) continue;
                String poster = "";
                for (String u : all("(?:data-src|data-original|src)=\"(https?://[^\"]+)\"", b)) {
                    if (u.contains("/themes/") || u.contains("load.jpg") || u.contains("logo") || u.endsWith(".svg")) continue;
                    poster = u;
                    break;
                }
                String title = m1("<h[23][^>]*>\\s*(?:<a[^>]*>)?([^<]+)", b);
                if (title.isEmpty()) title = m1("alt=\"([^\"]+)\"", b);
                if (title.isEmpty()) title = m1("title=\"([^\"]+)\"", b);
                boolean isS = href.contains("/series/") || strip(title).startsWith("مسلسل");
                out.put(item(href, strip(title), e.proxied(poster, BASE + "/"), "", isS ? "series" : "movie"));
            }
            return out;
        }

        public JSONObject series(String id) throws Exception {
            String html = e.getPage(id, BASE + "/");
            JSONArray eps = new JSONArray();
            java.util.LinkedHashSet<String> seen = new java.util.LinkedHashSet<String>();
            Matcher m = Pattern.compile("href=\"(" + Pattern.quote(BASE) + "/[^\"]+)\"[^>]*>(.*?)</a>", Pattern.DOTALL).matcher(html);
            while (m.find()) {
                String href = m.group(1).replaceAll("/+$", "") + "/";
                String txt = strip(m.group(2));
                String low = href.toLowerCase();
                if (low.contains("/category/") || low.contains("/actor/") || low.contains("/tag/") || low.contains("/series/")) continue;
                if (!(low.contains("/episode/") || txt.contains("الحلقة") || txt.contains("حلقة"))) continue;
                if (!seen.add(href)) continue;
                Matcher d = Pattern.compile("(\\d{1,4})").matcher(strip(txt).replace("الحلقة", " ").trim());
                int n = d.find() ? Integer.parseInt(d.group(1)) : 9999;
                JSONObject o = new JSONObject();
                o.put("num", n);
                o.put("title", txt.isEmpty() ? ("الحلقة " + n) : txt);
                o.put("id", href);
                eps.put(o);
            }
            List<JSONObject> ordered = new ArrayList<JSONObject>();
            for (int i = 0; i < eps.length(); i++) { JSONObject o = eps.optJSONObject(i); if (o != null) ordered.add(o); }
            java.util.Collections.sort(ordered, new java.util.Comparator<JSONObject>() {
                public int compare(JSONObject a, JSONObject b) { return a.optInt("num", 9999) - b.optInt("num", 9999); }
            });
            JSONArray sorted = new JSONArray();
            for (JSONObject o : ordered) sorted.put(o);
            JSONObject seasons = new JSONObject();
            seasons.put("1", sorted);
            String ogTitle = m1("<meta[^>]+property=[\"']og:title[\"'][^>]+content=[\"']([^\"']+)", html);
            if (ogTitle.isEmpty()) ogTitle = strip(m1("<title>(.*?)</title>", html)).replace(" - اكوام", "");
            String ogImg = m1("<meta[^>]+property=[\"']og:image[\"'][^>]+content=[\"']([^\"']+)", html);
            JSONObject out = new JSONObject();
            out.put("title", ogTitle);
            out.put("plot", "");
            out.put("poster", e.proxied(ogImg, BASE + "/"));
            out.put("seasons", seasons);
            return out;
        }

        public JSONObject resolve(String id) throws Exception {
            String watchUrl = id.replaceAll("/+$", "") + "/watch";
            String html = e.fetchPage(watchUrl, id);
            List<JSONObject> list = new ArrayList<JSONObject>();
            for (JSONObject o : extractDirect(html)) {
                if (o.optString("url").contains("akwams.")) continue;
                list.add(o);
            }
            List<String> embeds = all("[\"'](https?://(?:[a-z0-9-]+\\.)*(?:mxdrop|mixdrop|m1xdrop|ok\\.ru|odnoklassniki\\.ru|voe\\.sx|hgcloud\\.to|dailymotion\\.com|vk\\.com|streamtape\\.com|doodstream|filemoon|vidhide|luluvdo|mp4upload|rubystm|sharkstream|tapecontent|moonstream|waaw|netu|vidoza|upstream|vidlox|abysscdn)[^\"']*)[\"']", html);
            java.util.LinkedHashSet<String> uniq = new java.util.LinkedHashSet<String>(embeds);
            List<String> failed = new ArrayList<String>();
            int idx = 0;
            StringBuilder names = new StringBuilder();
            for (String u : uniq) {
                String low = u.toLowerCase();
                if (low.contains("akwams.") || low.contains(".jpg") || low.contains(".png") || low.contains(".css") || low.contains(".js")) continue;
                idx++;
                JSONObject r = null;
                if (low.contains("ok.ru") || low.contains("odnoklassniki")) {
                    r = tryOkRu(e, u);
                    if (r == null) r = tryEmbed(e, u, "سيرفر " + idx);
                } else if (low.contains("mxdrop") || low.contains("mixdrop") || low.contains("m1xdrop")) {
                    String finalUrl = mxdropMp4(e, u);
                    if (finalUrl != null && !finalUrl.isEmpty()) {
                        JSONArray one = new JSONArray();
                        one.put(source(finalUrl, "سيرفر " + idx + " (MixDrop)", originOf(u), 0));
                        r = result(true, "", one);
                    }
                } else {
                    r = tryEmbed(e, u, "سيرفر " + idx);
                }
                if (r != null && r.optBoolean("ok")) {
                    JSONArray a = r.optJSONArray("sources");
                    if (a != null) for (int i = 0; i < a.length(); i++) list.add(a.optJSONObject(i));
                } else {
                    String host = hostOfUrl(u);
                    failed.add(u);
                    if (names.length() > 0 && names.indexOf(host) < 0) names.append(" · ");
                    if (names.indexOf(host) < 0) names.append(host);
                }
            }
            if (list.isEmpty()) {
                int tries = 0;
                for (String fu : failed) {
                    if (tries >= 2) break;
                    tries++;
                    String sniffed = e.sniffMedia(fu, 9000);
                    if (sniffed != null && !sniffed.isEmpty()) {
                        list.add(source(sniffed, "سيرفر مباشر (WebView)", originOf(fu), 0));
                        break;
                    }
                }
            }
            if (list.isEmpty()) {
                String msg;
                if (names.length() > 0) msg = "سيرفرات Akwam الحالية (" + names + ") تعمل عبر مشغّل JavaScript ولا تدعم الاستخراج المباشر بعد";
                else msg = "لا توجد سيرفرات تشغيل متاحة لهذا العمل على Akwam";
                return result(false, msg, new JSONArray());
            }
            return sortedSources(list);
        }

        static String hostOfUrl(String u) {
            try { return new URL(u).getHost(); } catch (Exception ex) { return "server"; }
        }

        static String mxdropMp4(Engine e, String embedUrl) {
            try {
                String html = e.fetchPage(embedUrl, embedUrl);
                Matcher m = Pattern.compile("eval\\(function\\(p,a,c,k,e,d\\)\\{.*?\\}\\('([^']*)',(\\d+),(\\d+),'([^']*)'", Pattern.DOTALL).matcher(html);
                if (!m.find()) return null;
                String packed = m.group(1);
                int radix = Integer.parseInt(m.group(2));
                String keys = m.group(4);
                String unpacked = unpackJs(packed, radix, keys);
                Matcher w = Pattern.compile("wurl\\s*=\\s*\"([^\"]+)\"").matcher(unpacked);
                if (w.find()) return w.group(1);
                Matcher w2 = Pattern.compile("(https?://[^\"']+\\.(?:mp4|m3u8)[^\"']*)").matcher(unpacked);
                if (w2.find()) return w2.group(1);
            } catch (Exception ignored) { }
            return null;
        }

        static String unpackJs(String packed, int radix, String keys) {
            String[] keyArr = keys.split("\\|", -1);
            StringBuilder out = new StringBuilder();
            Matcher m = Pattern.compile("\\b[0-9a-zA-Z]+\\b").matcher(packed);
            while (m.find()) {
                String tok = m.group();
                int val = -1;
                try {
                    val = Integer.parseInt(tok, radix);
                } catch (Exception ignored) { }
                if (val >= 0 && val < keyArr.length && !keyArr[val].isEmpty()) {
                    m.appendReplacement(out, Matcher.quoteReplacement(keyArr[val]));
                } else {
                    m.appendReplacement(out, Matcher.quoteReplacement(tok));
                }
            }
            m.appendTail(out);
            return out.toString();
        }
    }
}
