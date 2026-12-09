package com.tyeeli.it.docs.service.sync;

import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONNull;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.tyeeli.it.docs.common.BizException;

import java.util.ArrayList;
import java.util.List;

/**
 * 从知识库 HTML 里抽出问题卡片和操作手册。正文在 KB_DATA / MANUAL_DATA 两个 JSON 数组里。
 */
public final class WorkbuddyPageParser {

    private WorkbuddyPageParser() {
    }

    public static ParsedKb parse(String html) {
        if (html == null || !html.contains("KB_DATA")) {
            throw BizException.badRequest("不是 WorkBuddy 知识库页面");
        }
        int cardsAt = assignmentAt(html, "KB_DATA", 0);
        if (cardsAt < 0) {
            throw BizException.badRequest("不是 WorkBuddy 知识库页面");
        }
        String cardsJson = extractArray(html, "KB_DATA", cardsAt);
        if (cardsJson == null) {
            throw BizException.badRequest("不是 WorkBuddy 知识库页面");
        }
        ParsedKb page = new ParsedKb();
        page.cards = readCards(cardsJson);
        int manualsAt = assignmentAt(html, "MANUAL_DATA", cardsAt);
        if (manualsAt >= 0) {
            String manualsJson = extractArray(html, "MANUAL_DATA", manualsAt);
            if (manualsJson != null) {
                page.manuals = readManuals(manualsJson);
            }
        }
        return page;
    }

    /** 只认「名字 = [」这种赋值，避免正文或图片里碰巧出现同名文字 */
    private static int assignmentAt(String html, String name, int from) {
        int at = from;
        while (at >= 0 && at < html.length()) {
            at = html.indexOf(name, at);
            if (at < 0) {
                return -1;
            }
            int j = at + name.length();
            while (j < html.length() && Character.isWhitespace(html.charAt(j))) {
                j++;
            }
            if (j < html.length() && html.charAt(j) == '=') {
                j++;
                while (j < html.length() && Character.isWhitespace(html.charAt(j))) {
                    j++;
                }
                if (j < html.length() && html.charAt(j) == '[') {
                    return at;
                }
            }
            at += name.length();
        }
        return -1;
    }

    /**
     * 从 marker 之后的第一个 JSON 数组或对象切出来。字符串里的括号不算。
     */
    static String extractArray(String html, String marker, int from) {
        int markerAt = html.indexOf(marker, from);
        if (markerAt < 0) {
            return null;
        }
        int start = html.indexOf('[', markerAt + marker.length());
        if (start < 0) {
            return null;
        }
        return sliceJson(html, start, '[', ']');
    }

    static String sliceJson(String text, int start, char open, char close) {
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int i = start; i < text.length(); i++) {
            char c = text.charAt(i);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }
            if (c == '"') {
                inString = true;
                continue;
            }
            if (c == open) {
                depth++;
            } else if (c == close) {
                depth--;
                if (depth == 0) {
                    return text.substring(start, i + 1);
                }
            }
        }
        throw BizException.badRequest("页面内容不完整，没有读到完整的知识库数据");
    }

    private static List<ParsedCard> readCards(String json) {
        List<ParsedCard> cards = new ArrayList<ParsedCard>();
        JSONArray arr = JSONUtil.parseArray(json);
        for (int i = 0; i < arr.size(); i++) {
            JSONObject o = arr.getJSONObject(i);
            if (o == null) {
                continue;
            }
            ParsedCard card = new ParsedCard();
            card.sourceId = o.getStr("id");
            card.title = o.getStr("question");
            card.system = o.getStr("system");
            card.category = o.getStr("category");
            card.owner = o.getStr("owner");
            card.summary = o.getStr("summary");
            card.errorText = o.getStr("errorText");
            card.cause = o.getStr("cause");
            card.steps = stringList(o.get("steps"));
            card.tips = stringList(o.get("tips"));
            card.keywords = stringList(o.get("keywords"));
            card.images = images(o.getJSONArray("images"));
            cards.add(card);
        }
        return cards;
    }

    private static List<ParsedManual> readManuals(String json) {
        List<ParsedManual> manuals = new ArrayList<ParsedManual>();
        JSONArray arr = JSONUtil.parseArray(json);
        for (int i = 0; i < arr.size(); i++) {
            JSONObject o = arr.getJSONObject(i);
            if (o == null) {
                continue;
            }
            ParsedManual manual = new ParsedManual();
            manual.sourceId = o.getStr("id");
            manual.title = o.getStr("title");
            manual.system = o.getStr("system");
            manual.source = o.getStr("source");
            manual.date = o.getStr("date");
            manual.pages = new ArrayList<ParsedPage>();
            JSONArray pages = o.getJSONArray("pages");
            if (pages != null) {
                for (int p = 0; p < pages.size(); p++) {
                    JSONObject page = pages.getJSONObject(p);
                    if (page == null) {
                        continue;
                    }
                    ParsedPage one = new ParsedPage();
                    one.no = page.getInt("no");
                    one.chapter = page.getStr("chapter");
                    one.title = page.getStr("title");
                    one.paras = stringList(page.get("paras"));
                    one.images = images(page.getJSONArray("images"));
                    manual.pages.add(one);
                }
            }
            manuals.add(manual);
        }
        return manuals;
    }

    private static List<ParsedImage> images(JSONArray arr) {
        List<ParsedImage> list = new ArrayList<ParsedImage>();
        if (arr == null) {
            return list;
        }
        for (int i = 0; i < arr.size(); i++) {
            Object item = arr.get(i);
            if (item == null || item instanceof JSONNull) {
                continue;
            }
            ParsedImage image = new ParsedImage();
            if (item instanceof JSONObject) {
                JSONObject o = (JSONObject) item;
                image.src = o.getStr("src");
                image.caption = o.getStr("caption");
            } else {
                image.src = String.valueOf(item);
            }
            if (StrUtil.isNotBlank(image.src)) {
                list.add(image);
            }
        }
        return list;
    }

    private static List<String> stringList(Object value) {
        List<String> list = new ArrayList<String>();
        if (value == null || value instanceof JSONNull) {
            return list;
        }
        if (value instanceof JSONArray) {
            JSONArray arr = (JSONArray) value;
            for (int i = 0; i < arr.size(); i++) {
                String text = arr.getStr(i);
                if (StrUtil.isNotBlank(text)) {
                    list.add(text);
                }
            }
            return list;
        }
        if (value instanceof CharSequence && StrUtil.isNotBlank(value.toString())) {
            list.add(value.toString());
        }
        return list;
    }

    /** 一页知识库解析结果 */
    public static class ParsedKb {
        public List<ParsedCard> cards = new ArrayList<ParsedCard>();
        public List<ParsedManual> manuals = new ArrayList<ParsedManual>();
    }

    /** 一条问题记录 */
    public static class ParsedCard {
        public String sourceId;
        public String title;
        public String system;
        public String category;
        public String owner;
        public String summary;
        public String errorText;
        public String cause;
        public List<String> steps = new ArrayList<String>();
        public List<String> tips = new ArrayList<String>();
        public List<String> keywords = new ArrayList<String>();
        public List<ParsedImage> images = new ArrayList<ParsedImage>();
    }

    /** 一份操作手册 */
    public static class ParsedManual {
        public String sourceId;
        public String title;
        public String system;
        public String source;
        public String date;
        public List<ParsedPage> pages = new ArrayList<ParsedPage>();
    }

    /** 手册里的一页 */
    public static class ParsedPage {
        public Integer no;
        public String chapter;
        public String title;
        public List<String> paras = new ArrayList<String>();
        public List<ParsedImage> images = new ArrayList<ParsedImage>();
    }

    /** 截图：src 是 data URL，随文档正文保存 */
    public static class ParsedImage {
        public String src;
        public String caption;
    }
}
