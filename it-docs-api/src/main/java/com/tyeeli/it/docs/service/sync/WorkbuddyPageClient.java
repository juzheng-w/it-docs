package com.tyeeli.it.docs.service.sync;

import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.tyeeli.it.docs.common.BizException;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLEncoder;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * 只访问 WorkBuddy 知识库页面。公开链接是一层壳，真正的正文在壳里的静态 HTML 地址上。
 */
@Component
public class WorkbuddyPageClient {

    /** 单页上限，避免把超大响应读进内存 */
    private static final int MAX_BYTES = 20 * 1024 * 1024;

    private static final Set<String> ALLOWED_HOSTS = new HashSet<String>(Arrays.asList(
            "www.workbuddy.link",
            "workbuddy.link",
            "workbuddy-space-static.codebuddy.work"
    ));

    /**
     * 打开管理员填的链接，拿到带 KB_DATA 的 HTML。
     */
    public String loadKnowledgeHtml(String pageUrl) {
        String body = httpGet(pageUrl, 0);
        if (body.contains("KB_DATA")) {
            return body;
        }
        String staticUrl = staticHtmlUrl(body);
        if (staticUrl == null) {
            throw BizException.badRequest("不是 WorkBuddy 知识库页面");
        }
        String html = httpGet(staticUrl, 0);
        if (!html.contains("KB_DATA")) {
            throw BizException.badRequest("不是 WorkBuddy 知识库页面");
        }
        return html;
    }

    /**
     * 保存配置时先校验链接，不发起请求。
     */
    public void checkUrl(String pageUrl) {
        parseHttps(pageUrl);
    }

    /**
     * 壳页面里的 __PUBLISH_BOOTSTRAP__ 带静态目录和 html 文件名。
     */
    private String staticHtmlUrl(String html) {
        String marker = "__PUBLISH_BOOTSTRAP__=";
        int markerAt = html.indexOf(marker);
        if (markerAt < 0) {
            return null;
        }
        int start = html.indexOf('{', markerAt + marker.length());
        if (start < 0) {
            return null;
        }
        String json = WorkbuddyPageParser.sliceJson(html, start, '{', '}');
        JSONObject root = JSONUtil.parseObj(json);
        JSONObject artifact = root.getJSONObject("artifact");
        if (artifact == null) {
            return null;
        }
        String base = artifact.getStr("url");
        JSONArray files = artifact.getJSONArray("artifacts");
        if (StrUtil.isBlank(base) || files == null) {
            return null;
        }
        String path = null;
        for (int i = 0; i < files.size(); i++) {
            JSONObject file = files.getJSONObject(i);
            String name = file == null ? null : file.getStr("path");
            if (name != null && name.toLowerCase(Locale.ROOT).endsWith(".html")) {
                path = name;
                break;
            }
        }
        if (path == null) {
            return null;
        }
        if (!base.endsWith("/")) {
            base = base + "/";
        }
        StringBuilder url = new StringBuilder(base);
        boolean first = true;
        for (String part : path.split("/")) {
            if (part.isEmpty()) {
                continue;
            }
            if (!first) {
                url.append('/');
            }
            first = false;
            try {
                url.append(URLEncoder.encode(part, "UTF-8").replace("+", "%20"));
            } catch (java.io.UnsupportedEncodingException e) {
                throw new IllegalStateException("UTF-8 不可用", e);
            }
        }
        return url.toString();
    }

    private String httpGet(String rawUrl, int hops) {
        if (hops > 3) {
            throw BizException.badRequest("页面跳转次数过多");
        }
        URL url = parseHttps(rawUrl);
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) url.openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(60000);
            conn.setRequestProperty("User-Agent", "it-docs-sync");
            conn.setRequestProperty("Accept", "text/html,application/xhtml+xml");
            int code = conn.getResponseCode();
            if (code >= 300 && code < 400) {
                String location = conn.getHeaderField("Location");
                if (StrUtil.isBlank(location)) {
                    throw BizException.badRequest("页面跳转地址为空");
                }
                return httpGet(new URL(url, location).toString(), hops + 1);
            }
            if (code < 200 || code >= 300) {
                throw BizException.badRequest("页面打开失败（HTTP " + code + "）");
            }
            InputStream in = conn.getInputStream();
            try {
                return readLimited(in);
            } finally {
                in.close();
            }
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            String msg = e.getMessage();
            throw BizException.badRequest("页面打开失败：" + (StrUtil.isBlank(msg) ? e.getClass().getSimpleName() : msg));
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private URL parseHttps(String raw) {
        if (StrUtil.isBlank(raw)) {
            throw BizException.badRequest("请填写页面链接");
        }
        URL url;
        try {
            url = new URL(raw.trim());
        } catch (MalformedURLException e) {
            throw BizException.badRequest("页面链接格式不正确");
        }
        if (!"https".equalsIgnoreCase(url.getProtocol())) {
            throw BizException.badRequest("只允许 https 链接");
        }
        if (url.getUserInfo() != null) {
            throw BizException.badRequest("链接里不能带账号");
        }
        if (url.getPort() != -1 && url.getPort() != 443) {
            throw BizException.badRequest("只允许默认的 https 端口");
        }
        String host = url.getHost() == null ? "" : url.getHost().toLowerCase(Locale.ROOT);
        if (!ALLOWED_HOSTS.contains(host)) {
            throw BizException.badRequest("只支持 WorkBuddy 知识库页面");
        }
        return url;
    }

    private String readLimited(InputStream in) throws java.io.IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int total = 0;
        int n;
        while ((n = in.read(buf)) >= 0) {
            total += n;
            if (total > MAX_BYTES) {
                throw BizException.badRequest("页面超过 20MB，已停止读取");
            }
            out.write(buf, 0, n);
        }
        return new String(out.toByteArray(), "UTF-8");
    }
}
