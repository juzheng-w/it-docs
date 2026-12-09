package com.tyeeli.it.docs.service.impl;

import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONNull;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.tyeeli.it.docs.common.BizException;
import com.tyeeli.it.docs.common.Constants;
import com.tyeeli.it.docs.dto.SyncRunResultDTO;
import com.tyeeli.it.docs.dto.SyncSourceDTO;
import com.tyeeli.it.docs.dto.SyncSourceSaveRequest;
import com.tyeeli.it.docs.repository.DocRepository;
import com.tyeeli.it.docs.repository.MetaRepository;
import com.tyeeli.it.docs.repository.SpaceRepository;
import com.tyeeli.it.docs.repository.SyncSourceRepository;
import com.tyeeli.it.docs.repository.entity.Doc;
import com.tyeeli.it.docs.repository.entity.Meta;
import com.tyeeli.it.docs.repository.entity.Space;
import com.tyeeli.it.docs.repository.entity.SyncSource;
import com.tyeeli.it.docs.service.DocService;
import com.tyeeli.it.docs.service.KbSyncService;
import com.tyeeli.it.docs.service.sync.WorkbuddyPageClient;
import com.tyeeli.it.docs.service.sync.WorkbuddyPageParser;
import com.tyeeli.it.docs.service.sync.WorkbuddyPageParser.ParsedCard;
import com.tyeeli.it.docs.service.sync.WorkbuddyPageParser.ParsedImage;
import com.tyeeli.it.docs.service.sync.WorkbuddyPageParser.ParsedKb;
import com.tyeeli.it.docs.service.sync.WorkbuddyPageParser.ParsedManual;
import com.tyeeli.it.docs.service.sync.WorkbuddyPageParser.ParsedPage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * 到点后由本系统打开页面，把问题记录写入 QA、手册写入 REQ。
 * 已有文档按 source_id 对齐。内容指纹和上次同步不一致时，视为本地改过，不覆盖。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class KbSyncServiceImpl implements KbSyncService {

    /** 定时任务写入文档时的操作人。没有对应登录账号，只出现在创建人/修改人上。 */
    private static final String OPERATOR_SYNC = "sync";
    private static final String SOURCE_SYNC = "SYNC";
    private static final Set<Integer> INTERVALS = new HashSet<Integer>(Arrays.asList(0, 60, 1440));

    private final SyncSourceRepository syncSourceRepository;
    private final DocRepository docRepository;
    private final DocService docService;
    private final SpaceRepository spaceRepository;
    private final MetaRepository metaRepository;
    private final WorkbuddyPageClient pageClient;

    /** 同一条源同时只能跑一次，避免定时和「立即同步」叠在一起 */
    private final ConcurrentHashMap<Long, ReentrantLock> locks = new ConcurrentHashMap<Long, ReentrantLock>();

    @Override
    public List<SyncSourceDTO> list() {
        List<SyncSourceDTO> list = new ArrayList<SyncSourceDTO>();
        for (SyncSource source : syncSourceRepository.listAll()) {
            list.add(toDto(source));
        }
        return list;
    }

    @Override
    public SyncSourceDTO create(SyncSourceSaveRequest req, String operator) {
        SyncSource source = new SyncSource();
        apply(source, req, null);
        Date now = new Date();
        source.setCreatedBy(operator);
        source.setUpdatedBy(operator);
        source.setCreatedAt(now);
        source.setUpdatedAt(now);
        syncSourceRepository.insert(source);
        return toDto(source);
    }

    @Override
    public SyncSourceDTO update(Long id, SyncSourceSaveRequest req, String operator) {
        SyncSource source = mustGet(id);
        apply(source, req, id);
        source.setUpdatedBy(operator);
        source.setUpdatedAt(new Date());
        syncSourceRepository.update(source);
        return toDto(source);
    }

    @Override
    public void delete(Long id) {
        if (syncSourceRepository.findById(id) == null) {
            throw BizException.notFound("同步源不存在");
        }
        syncSourceRepository.deleteById(id);
    }

    @Override
    public SyncRunResultDTO runNow(Long id, String operator) {
        return run(id, operator);
    }

    @Override
    public void runDue() {
        long now = System.currentTimeMillis();
        for (SyncSource source : syncSourceRepository.listAll()) {
            if (source.getEnabled() == null || source.getEnabled() != 1) {
                continue;
            }
            if (source.getIntervalMinutes() == null || source.getIntervalMinutes() <= 0) {
                continue;
            }
            if (source.getLastRunAt() != null) {
                long elapsed = now - source.getLastRunAt().getTime();
                if (elapsed < source.getIntervalMinutes().longValue() * 60L * 1000L) {
                    continue;
                }
            }
            try {
                run(source.getId(), OPERATOR_SYNC);
            } catch (RuntimeException e) {
                log.warn("同步源 {} 失败：{}", source.getId(), e.getMessage());
            }
        }
    }

    private SyncRunResultDTO run(Long id, String operator) {
        ReentrantLock lock = locks.computeIfAbsent(id, key -> new ReentrantLock());
        if (!lock.tryLock()) {
            throw BizException.badRequest("这条正在同步，请稍后再试");
        }
        try {
            SyncSource source = mustGet(id);
            mark(source, "RUNNING", "正在同步");
            try {
                SyncRunResultDTO result = pull(source, operator);
                mark(source, "SUCCESS", result.getMessage());
                log.info("知识库同步完成 id={} {}", id, result.getMessage());
                return result;
            } catch (RuntimeException e) {
                mark(source, "FAILED", rootMessage(e));
                throw e;
            }
        } finally {
            lock.unlock();
        }
    }

    private SyncRunResultDTO pull(SyncSource source, String operator) {
        String html = pageClient.loadKnowledgeHtml(source.getPageUrl());
        ParsedKb page = WorkbuddyPageParser.parse(html);
        Space qa = spaceRepository.findByCode("QA");
        Space req = spaceRepository.findByCode("REQ");
        if (qa == null || req == null) {
            throw BizException.badRequest("缺少问题记录或业务文档空间，无法写入");
        }
        SyncRunResultDTO result = new SyncRunResultDTO();
        List<String> errors = new ArrayList<String>();
        if (page.cards.isEmpty() && page.manuals.isEmpty()) {
            result.setMessage("页面里没有可导入的内容");
            return result;
        }
        for (ParsedCard card : page.cards) {
            try {
                upsertQa(card, qa.getId(), operator, result);
            } catch (RuntimeException e) {
                result.setFailed(result.getFailed() + 1);
                addError(errors, label(card.sourceId, card.title), e);
            }
        }
        for (ParsedManual manual : page.manuals) {
            try {
                upsertManual(manual, req.getId(), operator, result);
            } catch (RuntimeException e) {
                result.setFailed(result.getFailed() + 1);
                addError(errors, label(manual.sourceId, manual.title), e);
            }
        }
        result.setMessage(summarize(result, errors));
        return result;
    }

    private void upsertQa(ParsedCard card, Long spaceId, String operator, SyncRunResultDTO result) {
        if (StrUtil.isBlank(card.sourceId)) {
            throw BizException.badRequest("问题记录缺少编号");
        }
        ensureMeta(Constants.META_BIZ_SYSTEM, card.system);
        ensureMeta(Constants.META_CATEGORY, card.category);
        Doc incoming = new Doc();
        incoming.setSpaceId(spaceId);
        incoming.setDocType(Constants.DOC_QA);
        incoming.setTitle(text(StrUtil.blankToDefault(card.title, card.sourceId), 200));
        incoming.setSystem(text(card.system, 50));
        incoming.setCategory(text(card.category, 50));
        incoming.setOwner(text(card.owner, 50));
        incoming.setSummary(text(card.summary, 500));
        incoming.setContentMd(StrUtil.nullToEmpty(card.errorText));
        incoming.setTags(tagsOf(card.keywords));
        incoming.setContentJson(cardJson(card));
        incoming.setSourceType(SOURCE_SYNC);
        incoming.setSourceId(card.sourceId.trim());
        write(incoming, operator, result);
    }

    private void upsertManual(ParsedManual manual, Long spaceId, String operator, SyncRunResultDTO result) {
        if (StrUtil.isBlank(manual.sourceId)) {
            throw BizException.badRequest("操作手册缺少编号");
        }
        ensureMeta(Constants.META_BIZ_SYSTEM, manual.system);
        ensureMeta(Constants.META_CATEGORY, "操作手册");
        String markdown = manualMarkdown(manual);
        Doc incoming = new Doc();
        incoming.setSpaceId(spaceId);
        incoming.setDocType(Constants.DOC_REQUIREMENT);
        incoming.setTitle(text(StrUtil.blankToDefault(manual.title, manual.sourceId), 200));
        incoming.setSystem(text(manual.system, 50));
        incoming.setCategory("操作手册");
        incoming.setSummary(text(manualSummary(manual), 500));
        incoming.setContentMd(markdown);
        incoming.setContentJson("{}");
        incoming.setTags("培训手册");
        incoming.setSourceType(SOURCE_SYNC);
        incoming.setSourceId(manual.sourceId.trim());
        write(incoming, operator, result);
    }

    /**
     * 远程没变：只补指纹，不产生新版本。
     * 指纹对不上当前内容：本地改过，跳过。
     * 还没有指纹，或指纹和当前内容一致但远程变了：按页面写入。
     */
    private void write(Doc incoming, String operator, SyncRunResultDTO result) {
        if (incoming.getSourceId().length() > 100) {
            throw BizException.badRequest("编号过长");
        }
        String incomingHash = fingerprint(incoming);
        incoming.setSyncHash(incomingHash);
        Doc existing = docRepository.findActiveBySourceId(incoming.getSourceId());
        if (existing == null) {
            docService.create(incoming, operator, Constants.ROLE_ADMIN, false);
            result.setCreated(result.getCreated() + 1);
            return;
        }
        String currentHash = fingerprint(existing);
        if (incomingHash.equals(currentHash)) {
            if (!incomingHash.equals(existing.getSyncHash())) {
                existing.setSyncHash(incomingHash);
                docRepository.update(existing);
            }
            result.setUnchanged(result.getUnchanged() + 1);
            return;
        }
        if (StrUtil.isNotBlank(existing.getSyncHash()) && !existing.getSyncHash().equals(currentHash)) {
            result.setSkippedLocal(result.getSkippedLocal() + 1);
            return;
        }
        docService.update(existing.getId(), incoming, operator, Constants.ROLE_ADMIN, false);
        result.setUpdated(result.getUpdated() + 1);
    }

    private void ensureMeta(String type, String name) {
        if (StrUtil.isBlank(name)) {
            return;
        }
        String trimmed = text(name.trim(), 50);
        if (metaRepository.existsName(type, trimmed, null)) {
            return;
        }
        Meta meta = new Meta();
        meta.setMetaType(type);
        meta.setName(trimmed);
        meta.setColor(Constants.META_BIZ_SYSTEM.equals(type) ? "#409EFF" : "#E6A23C");
        meta.setSortNo(99);
        meta.setStatus(Constants.STATUS_ACTIVE);
        meta.setCreatedBy(OPERATOR_SYNC);
        meta.setCreatedAt(new Date());
        meta.setUpdatedAt(new Date());
        try {
            metaRepository.insert(meta);
        } catch (RuntimeException e) {
            // 两条同步同时补同一个名称时，唯一索引会挡住第二条，已有即可
            if (!metaRepository.existsName(type, trimmed, null)) {
                throw e;
            }
        }
    }

    private String cardJson(ParsedCard card) {
        JSONObject json = JSONUtil.createObj();
        json.set("errorText", StrUtil.nullToEmpty(card.errorText));
        json.set("cause", StrUtil.nullToEmpty(card.cause));
        json.set("steps", card.steps);
        json.set("tips", card.tips);
        List<Map<String, String>> images = new ArrayList<Map<String, String>>();
        for (ParsedImage image : card.images) {
            Map<String, String> one = new LinkedHashMap<String, String>();
            one.put("src", image.src);
            one.put("caption", image.caption == null ? "" : image.caption);
            images.add(one);
        }
        json.set("images", images);
        return json.toString();
    }

    private String manualMarkdown(ParsedManual manual) {
        StringBuilder sb = new StringBuilder();
        sb.append("# ").append(StrUtil.nullToEmpty(manual.title)).append("\n\n");
        if (StrUtil.isNotBlank(manual.source) || StrUtil.isNotBlank(manual.date)) {
            sb.append("来源：").append(StrUtil.nullToEmpty(manual.source));
            if (StrUtil.isNotBlank(manual.date)) {
                sb.append("（").append(manual.date).append("）");
            }
            sb.append("\n\n");
        }
        String lastChapter = null;
        for (ParsedPage page : manual.pages) {
            if (StrUtil.isNotBlank(page.chapter) && !page.chapter.equals(lastChapter)) {
                sb.append("## ").append(page.chapter).append("\n\n");
                lastChapter = page.chapter;
            }
            if (StrUtil.isNotBlank(page.title)) {
                sb.append("### ");
                if (page.no != null) {
                    sb.append(page.no).append(' ');
                }
                sb.append(page.title).append("\n\n");
            }
            for (String para : page.paras) {
                if (StrUtil.isNotBlank(para)) {
                    sb.append(para).append("\n\n");
                }
            }
            for (ParsedImage image : page.images) {
                if (StrUtil.isBlank(image.src)) {
                    continue;
                }
                String alt = StrUtil.blankToDefault(image.caption, page.title);
                sb.append("![").append(alt == null ? "" : alt.replace("]", "")).append("](")
                        .append(image.src).append(")\n\n");
            }
        }
        return sb.toString();
    }

    private String manualSummary(ParsedManual manual) {
        if (StrUtil.isNotBlank(manual.source)) {
            return "来源：" + manual.source;
        }
        for (ParsedPage page : manual.pages) {
            for (String para : page.paras) {
                if (StrUtil.isNotBlank(para)) {
                    return para;
                }
            }
        }
        return "操作手册";
    }

    /**
     * 指纹按字段算，不按 JSON 文本算，避免库里的键顺序和本次生成的不一致。
     */
    private String fingerprint(Doc doc) {
        StringBuilder sb = new StringBuilder();
        append(sb, doc.getTitle());
        append(sb, doc.getSystem());
        append(sb, doc.getCategory());
        append(sb, doc.getOwner());
        append(sb, doc.getSummary());
        append(sb, doc.getTags());
        // 正文不 trim，末尾多一个换行也算本地改过
        appendRaw(sb, doc.getContentMd());
        appendRaw(sb, canonicalJson(doc.getContentJson()));
        return sha256(sb.toString());
    }

    private String canonicalJson(String json) {
        if (StrUtil.isBlank(json)) {
            return "";
        }
        try {
            JSONObject obj = JSONUtil.parseObj(json);
            StringBuilder sb = new StringBuilder();
            append(sb, obj.getStr("errorText"));
            append(sb, obj.getStr("cause"));
            appendList(sb, stringList(obj.get("steps")));
            appendList(sb, stringList(obj.get("tips")));
            JSONArray images = obj.getJSONArray("images");
            if (images != null) {
                for (int i = 0; i < images.size(); i++) {
                    Object item = images.get(i);
                    if (item instanceof JSONObject) {
                        JSONObject image = (JSONObject) item;
                        append(sb, image.getStr("src"));
                        append(sb, image.getStr("caption"));
                    } else if (item != null && !(item instanceof JSONNull)) {
                        append(sb, String.valueOf(item));
                    }
                }
            }
            return sb.toString();
        } catch (RuntimeException e) {
            return json;
        }
    }

    private List<String> stringList(Object value) {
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

    private void append(StringBuilder sb, String value) {
        sb.append(value == null ? "" : value.trim()).append('\u001f');
    }

    private void appendRaw(StringBuilder sb, String value) {
        sb.append(value == null ? "" : value).append('\u001f');
    }

    private void appendList(StringBuilder sb, List<String> values) {
        if (values != null) {
            for (String value : values) {
                sb.append(value == null ? "" : value).append('\u001e');
            }
        }
        sb.append('\u001f');
    }

    private String sha256(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    private void apply(SyncSource source, SyncSourceSaveRequest req, Long excludeId) {
        if (req == null || StrUtil.isBlank(req.getName())) {
            throw BizException.badRequest("请填写名称");
        }
        String name = req.getName().trim();
        if (name.length() > 100) {
            throw BizException.badRequest("名称不能超过 100 个字");
        }
        if (req.getPageUrl() == null || StrUtil.isBlank(req.getPageUrl())) {
            throw BizException.badRequest("请填写页面链接");
        }
        if (req.getPageUrl().trim().length() > 500) {
            throw BizException.badRequest("页面链接不能超过 500 个字");
        }
        String url = req.getPageUrl().trim();
        pageClient.checkUrl(url);
        if (!INTERVALS.contains(req.getIntervalMinutes())) {
            throw BizException.badRequest("间隔只能是每小时、每天或仅手动");
        }
        if (syncSourceRepository.findByPageUrl(url, excludeId) != null) {
            throw BizException.badRequest("这个链接已经添加过了");
        }
        source.setName(name);
        source.setPageUrl(url);
        source.setEnabled(Boolean.FALSE.equals(req.getEnabled()) ? 0 : 1);
        source.setIntervalMinutes(req.getIntervalMinutes());
    }

    private void mark(SyncSource source, String status, String message) {
        source.setLastStatus(status);
        source.setLastMessage(limit(message, 500));
        source.setLastRunAt(new Date());
        syncSourceRepository.update(source);
    }

    private SyncSource mustGet(Long id) {
        SyncSource source = syncSourceRepository.findById(id);
        if (source == null) {
            throw BizException.notFound("同步源不存在");
        }
        return source;
    }

    private SyncSourceDTO toDto(SyncSource source) {
        SyncSourceDTO dto = new SyncSourceDTO();
        dto.setId(source.getId());
        dto.setName(source.getName());
        dto.setPageUrl(source.getPageUrl());
        dto.setEnabled(source.getEnabled() != null && source.getEnabled() == 1);
        dto.setIntervalMinutes(source.getIntervalMinutes());
        dto.setLastRunAt(source.getLastRunAt());
        dto.setLastStatus(source.getLastStatus());
        dto.setLastMessage(source.getLastMessage());
        return dto;
    }

    private String tagsOf(List<String> keywords) {
        if (keywords == null || keywords.isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (String keyword : keywords) {
            if (StrUtil.isBlank(keyword)) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(keyword.trim());
        }
        if (sb.length() == 0) {
            return "";
        }
        if (sb.length() <= 200) {
            return sb.toString();
        }
        String cut = sb.substring(0, 200);
        int comma = cut.lastIndexOf(',');
        return comma > 0 ? cut.substring(0, comma) : cut;
    }

    private String summarize(SyncRunResultDTO result, List<String> errors) {
        StringBuilder sb = new StringBuilder();
        sb.append("新增 ").append(result.getCreated())
                .append("，更新 ").append(result.getUpdated())
                .append("，未变化 ").append(result.getUnchanged())
                .append("，本地已改未覆盖 ").append(result.getSkippedLocal())
                .append("，失败 ").append(result.getFailed());
        for (String error : errors) {
            sb.append("。").append(error);
        }
        return limit(sb.toString(), 500);
    }

    private void addError(List<String> errors, String label, RuntimeException e) {
        if (errors.size() >= 5) {
            return;
        }
        errors.add(label + "：" + rootMessage(e));
    }

    private String label(String sourceId, String title) {
        if (StrUtil.isNotBlank(sourceId)) {
            return sourceId.trim();
        }
        return StrUtil.blankToDefault(title, "未命名");
    }

    private String rootMessage(Throwable e) {
        Throwable cur = e;
        while (cur.getCause() != null && cur.getCause() != cur) {
            cur = cur.getCause();
        }
        String msg = cur.getMessage();
        return StrUtil.isBlank(msg) ? cur.getClass().getSimpleName() : msg;
    }

    /** 文档字段用空串而不是 null，否则更新时 MyBatis 会跳过 null，指纹对不上会每次都写 */
    private String text(String value, int max) {
        String trimmed = value == null ? "" : value.trim();
        return trimmed.length() <= max ? trimmed : trimmed.substring(0, max);
    }

    private String limit(String value, int max) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed.length() <= max ? trimmed : trimmed.substring(0, max);
    }
}
