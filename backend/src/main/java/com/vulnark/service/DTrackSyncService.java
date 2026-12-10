package com.vulnark.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.vulnark.entity.Asset;
import com.vulnark.entity.SyncLog;
import com.vulnark.entity.SystemConfig;
import com.vulnark.entity.Vulnerability;
import com.vulnark.repository.AssetRepository;
import com.vulnark.repository.SyncLogRepository;
import com.vulnark.repository.SystemConfigRepository;
import com.vulnark.repository.VulnerabilityRepository;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.Properties;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Dependency-Track 定期同步服务。
 *
 * 同步语义（与设置页展示一致）：
 * - 映射表为同步白名单：仅遍历已配置的 DTrack 项目 -> VulnArk 资产
 * - 新增：DTrack 有而平台无 -> 创建（API 内部走 computeBand 自动分级，source=API）
 * - 移除：DTrack 不再报告 且 平台状态=OPEN -> 自动置 RESOLVED（人工改过状态的绝不触碰）
 * - 刷新：仅对 source=API 的漏洞更新 CVSS/EPSS/KEV 并重算 Band（人工/Excel 数据不动）
 * - 人工数据（分析状态/状态/负责人/分析说明/修复记录）永不覆盖
 */
@Service
public class DTrackSyncService {

    private static final Logger logger = LoggerFactory.getLogger(DTrackSyncService.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Autowired private SystemConfigRepository configRepo;
    @Autowired private SyncLogRepository syncLogRepo;
    @Autowired private VulnerabilityRepository vulnRepo;
    @Autowired private com.vulnark.repository.AssetComponentRepository assetComponentRepo;
    @Autowired private com.vulnark.service.AuditService auditSvc;
    @Autowired private AssetRepository assetRepo;
    @Autowired private AssetService assetService;

    private static final int VULN_TITLE_MAX_LEN = 200;
    private static final double RESOLVE_FUSE_RATIO = 0.3;
    private static final int MAX_DTRACK_PAGES = 100;

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10)).build();

    private final AtomicBoolean running = new AtomicBoolean(false);

    private final ExecutorService syncExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "dtrack-manual-sync");
        t.setDaemon(true);
        return t;
    });

    @PreDestroy
    void shutdownSyncExecutor() {
        syncExecutor.shutdown();
    }

    // ===== 配置读取 =====
    private String cfg(String key) {
        return configRepo.findByConfigKey(key).map(SystemConfig::getConfigValue).orElse("");
    }

    public boolean isConfigured() {
        return !cfg("dtrack.url").isEmpty() && !cfg("dtrack.api_key").isEmpty();
    }

    /**
     * 同步完成后发送邮件通知（有变更时才发，全 0 不发防骚扰）
     */
    private void sendSyncNotification(SyncLog log, Map<String, Object> detailJson) {
        if (!Boolean.parseBoolean(cfg("notify.enabled"))) return;
        if (log.getAdded() == 0 && log.getUpdated() == 0 && log.getResolved() == 0
                && log.getFailed() == 0) {
            logger.info("同步无变更，跳过通知邮件");
            return;
        }
        String recipients = cfg("notify.recipients");
        if (recipients == null || recipients.isBlank()) {
            logger.info("通知收件人未配置，跳过");
            return;
        }

        // 构建邮件正文（HTML）
        StringBuilder sb = new StringBuilder();
        sb.append("<html><body style='font-family: sans-serif; max-width: 800px; margin: 0 auto;'>");
        sb.append("<h2 style='color: #1a6ee0;'>Dependency-Track 数据同步报告</h2>");
        sb.append(String.format("<p>时间：%s &nbsp;|&nbsp; 触发：%s</p>",
                log.getSyncTime().toLocalDate(), "AUTO".equals(log.getTriggerType()) ? "定时" : "手动"));
        sb.append(String.format(
                "<p><b>新增 %d</b> · <b>更新 %d</b> · <b>置已解决 %d</b> · 失败 %d</p>",
                log.getAdded(), log.getUpdated(), log.getResolved(), log.getFailed()));

        // 按资产分块
        Map<String, Object> assets = (Map<String, Object>) detailJson.get("assets");
        if (assets != null) {
            for (Map.Entry<String, Object> e : assets.entrySet()) {
                Map<String, Object> blk = (Map<String, Object>) e.getValue();
                List<Map<String, Object>> added = (List<Map<String, Object>>) blk.get("added");
                List<Map<String, Object>> resolved = (List<Map<String, Object>>) blk.get("resolved");
                List<Map<String, Object>> updated = (List<Map<String, Object>>) blk.get("updated");
                if ((added == null || added.isEmpty()) && (resolved == null || resolved.isEmpty())
                        && (updated == null || updated.isEmpty())) continue;

                sb.append(String.format("<h3 style='color: #333; border-bottom: 2px solid #1a6ee0; padding-bottom: 4px;'>资产：%s</h3>", escapeHtml(e.getKey())));

                if (added != null && !added.isEmpty()) {
                    sb.append(String.format("<p style='color: #dc2626; font-weight: bold;'>⚠ 新增 %d 条</p>", added.size()));
                    sb.append(String.format("<p style='font-size:12px;color:#666;'>Band 分布：%s</p>", escapeHtml(bandDistribution(added))));
                    sb.append("<table style='border-collapse:collapse;width:100%;font-size:13px;margin:8px 0;'>");
                    sb.append("<tr style='background:#f1f5f9;'><th style='border:1px solid #ddd;padding:6px 10px;text-align:left;'>CVE 编号</th><th style='border:1px solid #ddd;padding:6px 10px;text-align:left;'>CVSS 级别</th><th style='border:1px solid #ddd;padding:6px 10px;text-align:left;'>Band</th><th style='border:1px solid #ddd;padding:6px 10px;text-align:left;'>标题</th></tr>");
                    for (Map<String, Object> d : added) {
                        sb.append(String.format("<tr><td style='border:1px solid #ddd;padding:5px 10px;'><b>%s</b></td><td style='border:1px solid #ddd;padding:5px 10px;'>%s</td><td style='border:1px solid #ddd;padding:5px 10px;'>%s</td><td style='border:1px solid #ddd;padding:5px 10px;'>%s</td></tr>",
                                escapeHtml(d.get("cve")), escapeHtml(d.getOrDefault("cvssLevel", "-")), escapeHtml(d.get("band")), escapeHtml(d.get("title"))));
                    }
                    sb.append("</table>");
                }
                if (updated != null && !updated.isEmpty()) {
                    sb.append(String.format("<p style='color: #ea580c; font-weight: bold;'>⟳ 更新 %d 条</p>", updated.size()));
                    sb.append(String.format("<p style='font-size:12px;color:#666;'>Band 分布：%s</p>", escapeHtml(bandDistribution(updated))));
                    sb.append("<table style='border-collapse:collapse;width:100%;font-size:13px;margin:8px 0;'>");
                    sb.append("<tr style='background:#f1f5f9;'><th style='border:1px solid #ddd;padding:6px 10px;text-align:left;'>CVE 编号</th><th style='border:1px solid #ddd;padding:6px 10px;text-align:left;'>CVSS 级别</th><th style='border:1px solid #ddd;padding:6px 10px;text-align:left;'>分数</th><th style='border:1px solid #ddd;padding:6px 10px;text-align:left;'>Band</th><th style='border:1px solid #ddd;padding:6px 10px;text-align:left;'>触发信号</th></tr>");
                    for (Map<String, Object> d : updated) {
                        sb.append(String.format("<tr><td style='border:1px solid #ddd;padding:5px 10px;'><b>%s</b></td><td style='border:1px solid #ddd;padding:5px 10px;'>%s</td><td style='border:1px solid #ddd;padding:5px 10px;'>%s</td><td style='border:1px solid #ddd;padding:5px 10px;'>%s</td><td style='border:1px solid #ddd;padding:5px 10px;color:#1a6ee0;'>%s</td></tr>",
                                escapeHtml(d.get("cve")), escapeHtml(d.getOrDefault("cvssLevel", "-")), escapeHtml(d.getOrDefault("cvssScore", "-")),
                                escapeHtml(d.get("band")), escapeHtml(d.getOrDefault("reason", "-"))));
                    }
                    sb.append("</table>");
                }
                if (resolved != null && !resolved.isEmpty()) {
                    sb.append(String.format("<p style='color: #16a34a; font-weight: bold;'>✓ 置已解决 %d 条 <span style='font-weight:normal;font-size:12px;color:#999;'>(DTrack 不再报告该漏洞，组件可能已升级或移除)</span></p>", resolved.size()));
                    sb.append(String.format("<p style='font-size:12px;color:#666;'>Band 分布：%s</p>", escapeHtml(bandDistribution(resolved))));
                    sb.append("<table style='border-collapse:collapse;width:100%;font-size:13px;margin:8px 0;'>");
                    sb.append("<tr style='background:#f1f5f9;'><th style='border:1px solid #ddd;padding:6px 10px;text-align:left;'>CVE 编号</th><th style='border:1px solid #ddd;padding:6px 10px;text-align:left;'>CVSS 级别</th><th style='border:1px solid #ddd;padding:6px 10px;text-align:left;'>Band</th><th style='border:1px solid #ddd;padding:6px 10px;text-align:left;'>标题</th></tr>");
                    for (Map<String, Object> d : resolved) {
                        sb.append(String.format("<tr><td style='border:1px solid #ddd;padding:5px 10px;'><b>%s</b></td><td style='border:1px solid #ddd;padding:5px 10px;'>%s</td><td style='border:1px solid #ddd;padding:5px 10px;'>%s</td><td style='border:1px solid #ddd;padding:5px 10px;'>%s</td></tr>",
                                escapeHtml(d.get("cve")), escapeHtml(d.getOrDefault("cvssLevel", "-")), escapeHtml(d.get("band")), escapeHtml(d.get("title"))));
                    }
                    sb.append("</table>");
                }
            }
        }

        // Band 升级告警（优先读 DTrack 5.x 直刷采集的 bandUpgrades，兼容旧版 enrich.bandRecalcedList）
        List<Map<String, Object>> bandList = extractBandUpgradeAlerts(detailJson);
        if (!bandList.isEmpty()) {
            sb.append("<h3 style='color: #dc2626;'>🚨 Band 升级告警</h3>");
            sb.append("<table style='border-collapse:collapse;width:100%;font-size:13px;margin:8px 0;'>");
            sb.append("<tr style='background:#f1f5f9;'><th style='border:1px solid #ddd;padding:6px 10px;text-align:left;'>资产</th><th style='border:1px solid #ddd;padding:6px 10px;text-align:left;'>CVE 编号</th><th style='border:1px solid #ddd;padding:6px 10px;text-align:left;'>原 Band</th><th style='border:1px solid #ddd;padding:6px 10px;text-align:left;'>触发信号</th><th style='border:1px solid #ddd;padding:6px 10px;text-align:left;'>新 Band</th></tr>");
            for (Map<String, Object> d : bandList) {
                sb.append(String.format("<tr><td style='border:1px solid #ddd;padding:5px 10px;'>%s</td><td style='border:1px solid #ddd;padding:5px 10px;'><b>%s</b></td><td style='border:1px solid #ddd;padding:5px 10px;'>%s</td><td style='border:1px solid #ddd;padding:5px 10px;color:#1a6ee0;'>%s</td><td style='border:1px solid #ddd;padding:5px 10px;color:#dc2626;font-weight:bold;'>%s</td></tr>",
                        escapeHtml(d.getOrDefault("asset", "-")), escapeHtml(d.get("cve")), escapeHtml(d.get("from")), escapeHtml(d.get("reason")), escapeHtml(d.get("to"))));
            }
            sb.append("</table>");
        }

        sb.append("<hr style='border: none; border-top: 1px solid #ddd; margin: 20px 0;'>");
        sb.append("<p style='color: #888; font-size: 12px;'>此邮件由 VulnArk 自动发送 · 全 0 同步不发信</p>");
        sb.append("</body></html>");

        // 发送
        try {
            org.springframework.mail.javamail.JavaMailSenderImpl sender = new org.springframework.mail.javamail.JavaMailSenderImpl();
            sender.setHost(cfg("smtp.host"));
            sender.setPort(Integer.parseInt(cfg("smtp.port")));
            sender.setUsername(cfg("smtp.username"));
            sender.setPassword(cfg("smtp.password"));
            sender.setDefaultEncoding("UTF-8");
            Properties props = sender.getJavaMailProperties();
            boolean ssl = Boolean.parseBoolean(cfg("smtp.ssl"));
            props.put("mail.transport.protocol", "smtp");
            props.put("mail.smtp.auth", "true");
            props.put("mail.smtp.ssl.enable", String.valueOf(ssl));
            props.put("mail.smtp.starttls.enable", String.valueOf(!ssl));
            props.put("mail.smtp.connectiontimeout", "10000");
            props.put("mail.smtp.timeout", "30000");

            jakarta.mail.internet.MimeMessage msg = sender.createMimeMessage();
            org.springframework.mail.javamail.MimeMessageHelper helper = new org.springframework.mail.javamail.MimeMessageHelper(msg, "UTF-8");
            String dn = cfg("smtp.display_name").trim();
            helper.setFrom(dn.isEmpty() ? cfg("smtp.from")
                    : new String(dn.getBytes("UTF-8"), "UTF-8") + " <" + cfg("smtp.from") + ">");
            helper.setTo(recipients.split("[,;\s]+"));
            helper.setSubject(String.format("[VulnArk 漏洞管理平台] Dependency-Track 同步：新增 %d / 更新 %d / 置已解决 %d",
                    log.getAdded(), log.getUpdated(), log.getResolved()));
            helper.setText(sb.toString(), true);
            sender.send(msg);
            logger.info("同步通知邮件已发送至 {}", recipients);
        } catch (Exception e) {
            throw new RuntimeException("邮件发送失败: " + e.getMessage(), e);
        }
    }

    /** HTML 文本转义，防止动态漏洞标题/资产名破坏邮件排版或注入 HTML */
    static String escapeHtml(Object value) {
        return value == null ? "-" : HtmlUtils.htmlEscape(String.valueOf(value));
    }

    // ===== DTrack HTTP =====
    private JsonNode dtrackGet(String path) throws Exception {
        String baseUrl = cfg("dtrack.url").trim().replaceAll("/+$", "");
        HttpRequest req = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .header("X-Api-Key", cfg("dtrack.api_key"))
                .header("Accept", "application/json")
                .timeout(Duration.ofSeconds(30))
                .GET().build();
        HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() != 200) {
            throw new RuntimeException("DTrack HTTP " + resp.statusCode() + " " + path);
        }
        return MAPPER.readTree(resp.body());
    }

    /**
     * DTrack REST API 通用翻页拉取（pageNumber 从 1 开始，直至返回条数小于 pageSize 或达到安全上限），
     * 避免默认 100 项目 / 500 组件上限导致数据静默截断。
     */
    private JsonNode dtrackGetAllPages(String basePath, int pageSize) throws Exception {
        ArrayNode merged = MAPPER.createArrayNode();
        String sep = basePath.contains("?") ? "&" : "?";
        for (int page = 1; page <= MAX_DTRACK_PAGES; page++) {
            JsonNode chunk = dtrackGet(basePath + sep + "pageNumber=" + page + "&pageSize=" + pageSize);
            if (chunk == null || !chunk.isArray() || chunk.isEmpty()) {
                break;
            }
            chunk.forEach(merged::add);
            if (chunk.size() < pageSize) {
                break;
            }
        }
        return merged;
    }

    /** 测试连接：拉一次全量项目列表 */
    public Map<String, Object> testConnection() {
        Map<String, Object> r = new HashMap<>();
        try {
            JsonNode projects = dtrackGetAllPages("/api/v1/project", 100);
            r.put("ok", true);
            r.put("projectCount", projects.size());
        } catch (Exception e) {
            r.put("ok", false);
            r.put("message", e.getMessage());
        }
        return r;
    }

    /** DTrack 项目名列表（供同名自动匹配） */
    public List<String> listDtrackProjects() throws Exception {
        List<String> names = new ArrayList<>();
        dtrackGetAllPages("/api/v1/project", 100).forEach(p -> names.add(p.path("name").asText()));
        return names;
    }

    /**
     * 判断是否为向 EMERGENCY / CRITICAL 的真实向上升级（与周报 is_band_upgrade 口径一致；
     * 过滤 EMERGENCY→CRITICAL 这类降级，避免误报）
     */
    public static boolean isBandUpgradeToHighRisk(String fromBand, String toBand) {
        int fromRank = bandRank(fromBand);
        int toRank = bandRank(toBand);
        if (fromRank < 0 || toRank < 0) return false;
        return toRank < fromRank && ("EMERGENCY".equals(toBand) || "CRITICAL".equals(toBand));
    }

    private static int bandRank(String band) {
        if (band == null) return -1;
        switch (band.trim()) {
            case "EMERGENCY": return 0;
            case "CRITICAL": return 1;
            case "HIGH": return 2;
            case "MEDIUM": return 3;
            case "LOW": return 4;
            default: return -1;
        }
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> extractBandUpgradeAlerts(Map<String, Object> detailJson) {
        List<Map<String, Object>> raw = (List<Map<String, Object>>) detailJson.get("bandUpgrades");
        if (raw == null || raw.isEmpty()) {
            Map<String, Object> enrich = (Map<String, Object>) detailJson.get("enrich");
            if (enrich != null) {
                raw = (List<Map<String, Object>>) enrich.get("bandRecalcedList");
            }
        }
        if (raw == null || raw.isEmpty()) return Collections.emptyList();
        List<Map<String, Object>> filtered = new ArrayList<>();
        for (Map<String, Object> item : raw) {
            String from = String.valueOf(item.getOrDefault("from", ""));
            String to = String.valueOf(item.getOrDefault("to", ""));
            if (isBandUpgradeToHighRisk(from, to)) {
                filtered.add(item);
            }
        }
        return filtered;
    }

    // ===== 同步主体 =====
    public boolean isRunning() { return running.get(); }

    /** 定时触发：每分钟检查频率配置（hourly/daily/off） */
    @Scheduled(fixedDelay = 60000)
    public void scheduledTick() {
        try {
            String freq = cfg("dtrack.frequency");
            if ("off".equals(freq) || !isConfigured() || running.get()) return;
            // 注意：必须查最近一次 AUTO 记录（此前写法先取最近1条再过滤，
            // 手动同步后会误判 last=null 而触发多余的定时同步）
            LocalDateTime last = syncLogRepo
                    .findFirstByTriggerTypeOrderBySyncTimeDesc("AUTO")
                    .map(SyncLog::getSyncTime).orElse(null);
            boolean due = false;
            LocalDateTime now = LocalDateTime.now();
            if (last == null) {
                due = true;
            } else if ("hourly".equals(freq)) {
                due = last.isBefore(now.minusHours(1));
            } else { // daily：每天早上 9:00 固定时刻（未到 9 点看昨天窗口）
                LocalDateTime windowStart = now.toLocalDate().atTime(9, 0);
                if (now.isBefore(windowStart)) windowStart = windowStart.minusDays(1);
                due = last.isBefore(windowStart);
            }
            if (due) runSync("AUTO", null);
        } catch (Exception e) {
            logger.error("同步定时检查异常", e);
        }
    }

    /** 手动触发（异步，AtomicBoolean 防止并发重复启动，受管单线程池执行） */
    public void triggerManual() {
        if (!running.compareAndSet(false, true)) {
            throw new RuntimeException("同步正在进行中，请稍候");
        }
        try {
            syncExecutor.submit(() -> executeSync("MANUAL"));
        } catch (Throwable t) {
            running.set(false);
            throw t;
        }
    }

    /** 执行同步（triggerType: AUTO/MANUAL；仅测试时传 dryMapping） */
    public SyncLog runSync(String triggerType, Void unused) {
        if (!running.compareAndSet(false, true)) {
            throw new RuntimeException("同步正在进行中，请稍候");
        }
        return executeSync(triggerType);
    }

    /** 内部同步执行体（调用前必须已获取 running 锁，finally 统一释放） */
    @SuppressWarnings("unchecked")
    private SyncLog executeSync(String triggerType) {
        SyncLog log = new SyncLog();
        log.setTriggerType(triggerType);
        List<String> details = new ArrayList<>();
        try {
            Map<String, String> mapping = parseMapping();
            boolean autoResolve = Boolean.parseBoolean(cfg("dtrack.auto_resolve"));
            boolean refresh = Boolean.parseBoolean(cfg("dtrack.refresh_fields"));

            // 明细按资产分块组织：资产名 -> {summary, added, updated, resolved}
            Map<String, Object> assetsDetail = new LinkedHashMap<>();
            List<Map<String, Object>> bandUpgrades = new ArrayList<>();
            int descSuppTotal = 0;
            JsonNode dtrackProjects = mapping.isEmpty() ? null : dtrackGetAllPages("/api/v1/project", 100);
            Long defaultProjectId = mapping.isEmpty() ? null : getDefaultProjectId();
            for (Map.Entry<String, String> e : mapping.entrySet()) {
                String dtrackName = e.getKey(), assetName = e.getValue();
                Map<String, Object> block = new LinkedHashMap<>();
                block.put("summary", "");
                block.put("added", new ArrayList<Map<String, Object>>());
                block.put("updated", new ArrayList<Map<String, Object>>());
                block.put("resolved", new ArrayList<Map<String, Object>>());
                assetsDetail.put(assetName, block);
                try {
                    Map<String, Object> r = syncOne(dtrackName, assetName, autoResolve, refresh, dtrackProjects, defaultProjectId);
                    String line = String.format("新增%d 更新%d 置已解决%d 失败%d",
                            (Integer) r.get("added"), (Integer) r.get("updated"),
                            (Integer) r.get("resolved"), (Integer) r.get("failed"));
                    details.add(String.format("%s -> %s：%s", dtrackName, assetName, line));
                    block.put("summary", line);
                    log.setAdded(log.getAdded() + (Integer) r.get("added"));
                    log.setUpdated(log.getUpdated() + (Integer) r.get("updated"));
                    log.setResolved(log.getResolved() + (Integer) r.get("resolved"));
                    log.setFailed(log.getFailed() + (Integer) r.get("failed"));
                    descSuppTotal += (Integer) r.get("descSupplemented");
                    block.put("added", r.get("addedList"));
                    block.put("updated", r.get("updatedList"));
                    block.put("resolved", r.get("resolvedList"));
                    List<Map<String, Object>> assetUpgrades = (List<Map<String, Object>>) r.get("bandUpgrades");
                    if (assetUpgrades != null && !assetUpgrades.isEmpty()) {
                        bandUpgrades.addAll(assetUpgrades);
                    }
                    if (Boolean.TRUE.equals(r.get("resolveFuse"))) {
                        block.put("resolveFuse", true);
                        details.add(String.format("%s -> %s：置已解决熔断触发（DTrack 数据疑似异常，跳过自动置已解决）",
                                dtrackName, assetName));
                    }
                } catch (Exception ex) {
                    log.setFailed(log.getFailed() + 1);
                    block.put("summary", "失败 " + ex.getMessage());
                    details.add(dtrackName + " -> " + assetName + "：失败 " + ex.getMessage());
                }
            }
            if (mapping.isEmpty()) details.add("映射表为空，未同步任何项目");

            // ===== EPSS/KEV：DTrack 5.x 项目级接口已自带（与 FIRST/CISA 同源），
            // 随 syncOne 逐条刷新，不再单独走外部补全（enrichRiskFields 保留备用）=====

            // detail 存 JSON：摘要 + 各类变更的 CVE 明细 + Band 升级告警（前端/邮件共用）
            Map<String, Object> detailJson = new LinkedHashMap<>();
            detailJson.put("descSupplemented", descSuppTotal);
            detailJson.put("summary", String.join("\n", details));
            detailJson.put("assets", assetsDetail);
            detailJson.put("bandUpgrades", bandUpgrades);

            log.setDetail(MAPPER.writeValueAsString(detailJson));

            // ===== 同步邮件通知（有变更时才发）=====
            // 失败原因写入同步日志明细（界面红字可见），不再只留 backend 日志
            try {
                sendSyncNotification(log, detailJson);
            } catch (Exception e) {
                logger.error("同步通知邮件发送失败: {}", e.getMessage());
                detailJson.put("mailError", "邮件发送失败: " + e.getMessage());
                try { log.setDetail(MAPPER.writeValueAsString(detailJson)); } catch (Exception ignored) {}
            }
        } catch (Exception e) {
            log.setFailed(log.getFailed() + 1);
            log.setDetail("同步失败: " + e.getMessage());
        }
        try {
            // 先落库同步日志再释放 running 锁，避免前端轮询读到旧记录或并发竞态
            return syncLogRepo.save(log);
        } finally {
            running.set(false);
        }
    }

    /**
     * EPSS/KEV 自动补全：
     * - KEV：下载 CISA 目录 JSON，全量比对（CISA 为权威源，字段按目录刷新）
     * - EPSS：FIRST API 批量查询（100/批）
     * - Band 重算：仅 source=API 且开关开启时（人工/Excel 的 Band 不动，
     *   但 EPSS/KEV 字段本身对所有漏洞补全——字段是事实，Band 是决策）
     */
    private Map<String, Object> enrichRiskFields(boolean recalcBand) throws Exception {
        Map<String, Object> result = new LinkedHashMap<>();
        List<Vulnerability> all = vulnRepo.findAll().stream()
                .filter(v -> Boolean.FALSE.equals(v.getDeleted()) && v.getCveId() != null).toList();

        // --- CISA KEV 目录 ---
        Set<String> kevSet = new HashSet<>();
        HttpRequest kevReq = HttpRequest.newBuilder(URI.create(
                "https://www.cisa.gov/sites/default/files/feeds/known_exploited_vulnerabilities.json"))
                .timeout(Duration.ofSeconds(60)).GET().build();
        HttpResponse<String> kevResp = http.send(kevReq, HttpResponse.BodyHandlers.ofString());
        if (kevResp.statusCode() == 200) {
            MAPPER.readTree(kevResp.body()).path("vulnerabilities")
                    .forEach(v -> kevSet.add(v.path("cveID").asText()));
        } else {
            throw new RuntimeException("CISA KEV 目录下载失败 HTTP " + kevResp.statusCode());
        }

        // --- FIRST EPSS 批量查询 ---
        Map<String, Double> epssMap = new HashMap<>();
        List<String> cves = all.stream().map(Vulnerability::getCveId).distinct().toList();
        for (int i = 0; i < cves.size(); i += 100) {
            List<String> batch = cves.subList(i, Math.min(i + 100, cves.size()));
            HttpRequest epssReq = HttpRequest.newBuilder(URI.create(
                    "https://api.first.org/data/v1/epss?cve=" + String.join(",", batch)))
                    .timeout(Duration.ofSeconds(30)).GET().build();
            HttpResponse<String> epssResp = http.send(epssReq, HttpResponse.BodyHandlers.ofString());
            if (epssResp.statusCode() == 200) {
                MAPPER.readTree(epssResp.body()).path("data").forEach(d ->
                        epssMap.put(d.path("cve").asText(), d.path("epss").asDouble()));
            }
        }

        // --- 应用更新 ---
        Map<Long, String> assetNames = new HashMap<>();
        assetRepo.findAll().forEach(a -> assetNames.put(a.getId(), a.getName()));
        int epssUpdated = 0, kevUpdated = 0, bandRecalced = 0;
        List<Map<String, Object>> bandRecalcedList = new ArrayList<>();
        List<Vulnerability> toSave = new ArrayList<>();
        for (Vulnerability v : all) {
            boolean changed = false;
            Double epss = epssMap.get(v.getCveId());
            if (epss != null) {
                BigDecimal bd = BigDecimal.valueOf(epss).setScale(5, java.math.RoundingMode.HALF_UP);
                if (v.getEpssScore() == null || v.getEpssScore().compareTo(bd) != 0) {
                    v.setEpssScore(bd); epssUpdated++; changed = true;
                }
            }
            boolean kev = kevSet.contains(v.getCveId());
            if ((v.getKev() == null || v.getKev()) != kev) {
                v.setKev(kev); kevUpdated++; changed = true;
            }
            // 统一更新策略：Band 全量重算（不受字段是否变化限制——存量漏洞
            // 即使 EPSS/KEV 无更新，也可能存在旧人工 Band 与最新数据不一致）
            if (recalcBand && v.getCvssScore() != null) {
                Vulnerability.Severity band = Vulnerability.computeBand(
                        v.getCvssScore(), v.getEpssScore(), v.getKev());
                if (band != null && band != v.getSeverity()) {
                    Map<String, Object> bd = new LinkedHashMap<>();
                    bd.put("asset", assetNames.getOrDefault(v.getAssetId(), "-"));
                    bd.put("cve", v.getCveId());
                    bd.put("from", String.valueOf(v.getSeverity()));
                    bd.put("reason", bandReason(v));
                    bd.put("to", String.valueOf(band));
                    bandRecalcedList.add(bd);
                    v.setSeverity(band); bandRecalced++;
                    changed = true;
                }
            }
            if (changed) {
                toSave.add(v);
            }
        }
        if (!toSave.isEmpty()) vulnRepo.saveAll(toSave);

        result.put("epssUpdated", epssUpdated);
        result.put("kevUpdated", kevUpdated);
        result.put("bandRecalced", bandRecalced);
        result.put("bandRecalcedList", bandRecalcedList);
        result.put("kevCatalogSize", kevSet.size());
        logger.info("EPSS/KEV 补全完成: epss={}, kev={}, band 重算={}", epssUpdated, kevUpdated, bandRecalced);
        return result;
    }

    @SuppressWarnings("unchecked")
    private Map<String, String> parseMapping() throws Exception {
        String raw = cfg("dtrack.mapping");
        if (raw == null || raw.isBlank()) return Collections.emptyMap();
        return MAPPER.readValue(raw, Map.class);
    }

    /** 同步单个映射：返回计数与 CVE 级明细 */
    @SuppressWarnings("unchecked")
    private Map<String, Object> syncOne(String dtrackName, String assetName,
                          boolean autoResolve, boolean refresh, JsonNode cachedProjects, Long defaultProjectId) throws Exception {
        List<Map<String, Object>> addedList = new ArrayList<>();
        List<Map<String, Object>> updatedList = new ArrayList<>();
        List<Map<String, Object>> resolvedList = new ArrayList<>();
        List<Map<String, Object>> bandUpgrades = new ArrayList<>();
        // 目标资产必须存在（白名单右值，按名精准查询避免全表扫描）
        Asset asset = assetRepo.findByNameAndDeletedFalse(assetName)
                .orElseThrow(() -> new RuntimeException("资产不存在: " + assetName));

        // DTrack 项目（优先复用本轮已拉取的全量项目列表）
        JsonNode projects = cachedProjects != null ? cachedProjects : dtrackGetAllPages("/api/v1/project", 100);
        JsonNode target = null;
        for (JsonNode p : projects) {
            if (dtrackName.equals(p.path("name").asText())) { target = p; break; }
        }
        if (target == null) throw new RuntimeException("DTrack 项目不存在: " + dtrackName);
        String projectUuid = target.path("uuid").asText();

        // 项目级一次拉取全部漏洞（DTrack 5.x 推荐：组件级接口在 5.1+ 只返回
        // 组件直接关联的部分漏洞；项目级接口返回完整清单且自带 components 数组）
        Map<String, JsonNode> dtrackVulns = new HashMap<>();
        Map<String, String[]> compInfo = new HashMap<>();  // cveId -> [name, version]
        JsonNode projectVulns = dtrackGet("/api/v1/vulnerability/project/" + projectUuid);
        for (JsonNode v : projectVulns) {
            String vid = v.path("vulnId").asText();
            if (vid.isEmpty() || dtrackVulns.containsKey(vid)) continue;
            dtrackVulns.put(vid, v);
            JsonNode comps = v.path("components");
            if (comps.isArray() && comps.size() > 0) {
                compInfo.put(vid, new String[]{
                        comps.get(0).path("name").asText("-"),
                        comps.get(0).path("version").asText("-")});
            }
        }
        logger.info("项目 {} 拉取到漏洞 {} 条", asset.getName(), dtrackVulns.size());

        // BOM 静默积累：分页拉取全量组件清单，一次预加载 + 批量写库（消除 N+1）
        try {
            JsonNode bomComps = dtrackGetAllPages("/api/v1/component/project/" + projectUuid, 500);
            LocalDate today = LocalDate.now();
            Map<String, com.vulnark.entity.AssetComponent> existingComps = new HashMap<>();
            for (com.vulnark.entity.AssetComponent ac : assetComponentRepo.findByAssetId(asset.getId())) {
                String k = ac.getComponentName() + "\0" + (ac.getComponentVersion() == null ? "" : ac.getComponentVersion());
                existingComps.putIfAbsent(k, ac);
            }
            List<com.vulnark.entity.AssetComponent> toSaveComps = new ArrayList<>();
            for (JsonNode c : bomComps) {
                String cn = c.path("name").asText(""), cv = c.path("version").asText("");
                if (cn.isEmpty()) continue;
                String key = cn + "\0" + cv;
                com.vulnark.entity.AssetComponent ac = existingComps.get(key);
                if (ac == null) {
                    ac = new com.vulnark.entity.AssetComponent();
                    ac.setAssetId(asset.getId());
                    ac.setComponentName(cn);
                    ac.setComponentVersion(cv);
                    ac.setComponentUuid(c.path("uuid").asText(null));
                    ac.setSource("DT_SYNC");
                    existingComps.put(key, ac);
                }
                ac.setLastSeen(today);
                toSaveComps.add(ac);
            }
            if (!toSaveComps.isEmpty()) {
                assetComponentRepo.saveAll(toSaveComps);
            }
        } catch (Exception e) {
            logger.warn("BOM 写入失败（不影响同步）: {}", e.getMessage());
        }

        // 平台该资产现有漏洞（按资产精准查询，避免每轮全表加载全部资产漏洞导致内存激增）
        List<Vulnerability> existing = vulnRepo.findByAssetIdAndDeletedFalse(asset.getId());
        Map<String, Vulnerability> existingByCve = new HashMap<>();
        for (Vulnerability v : existing) {
            if (v.getCveId() != null) existingByCve.putIfAbsent(v.getCveId(), v);
        }

        int added = 0, updated = 0, resolvedN = 0, failed = 0, descSupp = 0;
        boolean resolveFuse = false;   // 置已解决熔断（数据源异常保护）

        // 新增与刷新
        for (Map.Entry<String, JsonNode> e : dtrackVulns.entrySet()) {
            String cveId = e.getKey();
            JsonNode dv = e.getValue();
            String[] ci = compInfo.get(cveId);
            Vulnerability cur = existingByCve.get(cveId);
            try {
                if (cur == null) {
                    Vulnerability v = buildVulnerability(cveId, dv, ci, asset, defaultProjectId != null ? defaultProjectId : getDefaultProjectId());
                    vulnRepo.save(v);
                    added++;
                    Map<String, Object> d = new LinkedHashMap<>();
                    d.put("asset", asset.getName());
                    d.put("cve", cveId); d.put("title", v.getTitle());
                    d.put("cvssLevel", v.getCvssLevel() == null ? "-" : String.valueOf(v.getCvssLevel()));
                    d.put("band", String.valueOf(v.getSeverity()));
                    addedList.add(d);
                } else if (refresh) {
                    // 统一更新策略：所有已存在 CVE 均比对并刷新 CVSS/级别/Band
                    // （人工判定与分析内容：分析状态/处置状态/负责人/分析说明/修复记录不碰）
                    String oldLevel = cur.getCvssLevel() == null ? "-" : String.valueOf(cur.getCvssLevel());
                    String oldScore = cur.getCvssScore() == null ? "-" : String.valueOf(cur.getCvssScore());
                    String oldBand = String.valueOf(cur.getSeverity());
                    boolean[] descSuppFlag = {false};
                    boolean changed = applyRiskFields(cur, dv, descSuppFlag);
                    // 管辖权升级：人工来源被 DTrack 报告 -> DT_SYNC（从此参与置已解决）
                    if (cur.getSource() != Vulnerability.VulnerabilitySource.DT_SYNC) {
                        cur.setSource(Vulnerability.VulnerabilitySource.DT_SYNC);
                        changed = true;
                    }
                    // 组件结构化补全（人工导入记录首次被 DT 匹配时）
                    if (cur.getComponentName() == null) {
                        JsonNode comps0 = dv.path("components");
                        if (comps0.isArray() && comps0.size() > 0) {
                            cur.setComponentName(comps0.get(0).path("name").asText(null));
                            cur.setComponentVersion(comps0.get(0).path("version").asText(null));
                            changed = true;
                        }
                    }
                    if (descSuppFlag[0]) descSupp++;
                    boolean riskChanged = changed;
                    if (descSuppFlag[0] && !riskChanged) vulnRepo.save(cur); // 仅描述变化：保存但不计更新
                    if (riskChanged) {
                        vulnRepo.save(cur); updated++;
                        // 明细记录变化前后值（from -> to），便于追溯
                        Map<String, Object> d = new LinkedHashMap<>();
                        d.put("cve", cveId);
                        String newLevel = cur.getCvssLevel() == null ? "-" : String.valueOf(cur.getCvssLevel());
                        String newScore = cur.getCvssScore() == null ? "-" : String.valueOf(cur.getCvssScore());
                        String newBand = String.valueOf(cur.getSeverity());
                        d.put("cvssLevel", oldLevel.equals(newLevel) ? newLevel : oldLevel + "→" + newLevel);
                        d.put("cvssScore", oldScore.equals(newScore) ? newScore : oldScore + "→" + newScore);
                        d.put("band", oldBand.equals(newBand) ? newBand : oldBand + "→" + newBand);
                        // 始终输出触发信号（无论 Band 是否变化）
                        String reasonStr = bandReason(cur);
                        d.put("reason", "-".equals(reasonStr) ? reasonStr : reasonStr);
                        logger.info("更新明细: {} reason={} epss={} kev={} cvss={}",
                                cveId, reasonStr,
                                cur.getEpssScore(), cur.getKev(), cur.getCvssScore());
                        updatedList.add(d);
                        // 采集真正向上升级至 EMERGENCY/CRITICAL 且未判定为不受影响/误报的记录，供同步邮件与仪表板告警
                        Vulnerability.VerificationStatus vs = cur.getVerificationStatus();
                        boolean dismissed = vs == Vulnerability.VerificationStatus.NOT_AFFECTED
                                || vs == Vulnerability.VerificationStatus.FALSE_POSITIVE;
                        if (!dismissed && isBandUpgradeToHighRisk(oldBand, newBand)) {
                            Map<String, Object> up = new LinkedHashMap<>();
                            up.put("asset", asset.getName());
                            up.put("cve", cveId);
                            up.put("from", oldBand);
                            up.put("to", newBand);
                            up.put("reason", reasonStr);
                            bandUpgrades.add(up);
                        }
                    }
                }
            } catch (Exception ex) {
                failed++;
                logger.warn("同步 {} 失败: {}", cveId, ex.getMessage());
            }
        }

        // 移除语义：DTrack 不再报告 且 状态=OPEN
        // 统一策略（用户确认）：无论 source（API 或 Excel 人工导入），DTrack 不再
        // 报告的待处理 CVE 均自动置已解决并附备注，保留记录不删除
        if (autoResolve) {
            // 先收集候选，再做熔断判断：防止 DTrack 数据源异常（如升级重启后漏洞
            // 匹配重建未完成返回空数据）导致存量被批量误置已解决
            List<Vulnerability> toResolve = new ArrayList<>();
            for (Vulnerability v : existing) {
                if (v.getCveId() == null) continue;
                if (!dtrackVulns.containsKey(v.getCveId())
                        && v.getStatus() == Vulnerability.Status.OPEN
                        // 仅 DTrack 管辖记录参与自动置已解决；人工来源（客户反馈/
                        // 扫描导入等）豁免——DTrack 无权结案非管辖记录
                        && v.getSource() == Vulnerability.VulnerabilitySource.DT_SYNC) {
                    toResolve.add(v);
                }
            }
            if (shouldTriggerResolveFuse(toResolve.size(), existing.size())) {
                resolveFuse = true;
                logger.warn("熔断触发[{}]：待置已解决 {} 条占存量 {} 的比例超过 {}%，"
                                + "疑似 DTrack 数据源异常（升级/重启重建期），跳过自动置已解决",
                        asset.getName(), toResolve.size(), existing.size(),
                        (int) (RESOLVE_FUSE_RATIO * 100));
            } else {
                for (Vulnerability v : toResolve) {
                    // 审计：系统自动置已解决（谁/何时/为什么）
                    try {
                        auditSvc.logVulnChange(null, "AUTO_RESOLVE", v.getId(), v.getCveId(),
                                "status", "OPEN", "RESOLVED");
                    } catch (Exception ignored) {}
                    v.setStatus(Vulnerability.Status.RESOLVED);
                    v.setResolvedDate(LocalDate.now());
                    String note = String.format("[%s] DTrack 不再报告该漏洞（组件可能已升级或移除），自动置为已解决",
                            LocalDate.now());
                    v.setSolution(v.getSolution() == null ? note : note + "\n\n" + v.getSolution());
                    vulnRepo.save(v);
                    resolvedN++;
                    Map<String, Object> d = new LinkedHashMap<>();
                    d.put("asset", asset.getName());
                    d.put("cve", v.getCveId()); d.put("title", v.getTitle());
                    d.put("cvssLevel", v.getCvssLevel() == null ? "-" : String.valueOf(v.getCvssLevel()));
                    d.put("band", String.valueOf(v.getSeverity()));
                    resolvedList.add(d);
                }
            }
        }
        // 刷新资产漏洞计数（创建/置已解决都会改变数量）
        try {
            assetService.updateAssetStatistics(asset.getId());
        } catch (Exception e) {
            logger.warn("资产统计刷新失败: {}", e.getMessage());
        }
        // 按 Band 级别从高到低排序
        java.util.Comparator<String> bandOrder = java.util.Comparator.comparingInt((String b) -> {
            switch (b) { case "EMERGENCY": return 0; case "CRITICAL": return 1;
                case "HIGH": return 2; case "MEDIUM": return 3; default: return 4; }
        });
        addedList.sort((a, b) -> bandOrder.compare(
                String.valueOf(a.getOrDefault("band", "LOW")),
                String.valueOf(b.getOrDefault("band", "LOW"))));
        updatedList.sort((a, b) -> bandOrder.compare(
                String.valueOf(a.getOrDefault("band", "LOW")),
                String.valueOf(b.getOrDefault("band", "LOW"))));
        resolvedList.sort((a, b) -> bandOrder.compare(
                String.valueOf(a.getOrDefault("band", "LOW")),
                String.valueOf(b.getOrDefault("band", "LOW"))));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("added", added); result.put("updated", updated);
        result.put("resolved", resolvedN); result.put("failed", failed);
        result.put("descSupplemented", descSupp);
        result.put("resolveFuse", resolveFuse);
        result.put("addedList", addedList);
        result.put("updatedList", updatedList);
        result.put("resolvedList", resolvedList);
        result.put("bandUpgrades", bandUpgrades);
        return result;
    }

    /** 置已解决熔断判定：候选数超过该资产存量 30% 时视为数据源异常，跳过批量结案 */
    static boolean shouldTriggerResolveFuse(int candidateCount, int existingCount) {
        return candidateCount > 0 && candidateCount > existingCount * RESOLVE_FUSE_RATIO;
    }

    /** 标题截断：与库表 vulnerabilities.title varchar(200) 对齐，防止 DataTruncation 导致同步失败 */
    static String truncateTitle(String title) {
        if (title == null) return "";
        return title.length() > VULN_TITLE_MAX_LEN ? title.substring(0, VULN_TITLE_MAX_LEN) : title;
    }

    private Vulnerability buildVulnerability(String cveId, JsonNode dv, String[] ci, Asset asset, Long projectId) {
        Vulnerability v = new Vulnerability();
        String cname = ci != null ? ci[0] : "?", cver = ci != null ? ci[1] : "?";
        boolean isCve = cveId.startsWith("CVE-");
        String display = isCve ? cveId : dv.path("source").asText("") + ":" + cveId;
        String title = display + " (" + cname + "@" + cver + ")";
        v.setTitle(truncateTitle(title));
        v.setCveId(cveId);
        StringBuilder desc = new StringBuilder("组件: " + cname + "@" + cver + "\n来源: " + dv.path("source").asText());
        String dtrackDesc = dv.path("description").asText("");
        if (!dtrackDesc.isBlank()) {
            desc.append("\n\n漏洞描述: ").append(dtrackDesc.trim());
        }
        if (isCve) desc.append("\n\n参考: https://nvd.nist.gov/vuln/detail/").append(cveId);
        v.setDescription(desc.toString());
        v.setStatus(Vulnerability.Status.OPEN);
        v.setDiscoveredDate(LocalDate.now());
        v.setAssetId(asset.getId());
        v.setProjectId(projectId);
        v.setReporterId(1L);
        v.setSource(Vulnerability.VulnerabilitySource.DT_SYNC);
        v.setDiscoveryChannel("SCA");   // 组件分析发现（自动标记）
        // 组件结构化（项目级接口 components[0]，与标题同源）
        JsonNode comps0 = dv.path("components");
        if (comps0.isArray() && comps0.size() > 0) {
            v.setComponentName(comps0.get(0).path("name").asText(null));
            v.setComponentVersion(comps0.get(0).path("version").asText(null));
        }
        v.setKev(Boolean.FALSE);
        v.setAffectedSystems("依赖组件 " + cname + "@" + cver);
        applyRiskFields(v, dv, null);
        return v;
    }

    /** 应用风险字段并按 CRA 规则重算 Band；返回是否有变化 */
    private boolean applyRiskFields(Vulnerability v, JsonNode dv, boolean[] descSupp) {
        boolean changed = false;
        // 补充 DTrack 官方漏洞描述（若缺失则追加，不覆盖已有内容）
        // 不计入"更新"（量大且重要性低于风险字段变化），单独统计
        String dtrackDesc = dv.path("description").asText("").trim();
        if (!dtrackDesc.isBlank() && (v.getDescription() == null
                || !v.getDescription().contains(dtrackDesc.substring(0, Math.min(50, dtrackDesc.length()))))) {
            String base = v.getDescription() == null ? "" : v.getDescription();
            v.setDescription(base + (base.isEmpty() ? "" : "\n\n") + "漏洞描述: " + dtrackDesc);
            if (descSupp != null) descSupp[0] = true;
        }
        // EPSS/KEV：DTrack 5.x 项目级接口自带（与 FIRST/CISA 同源），同步时一次刷新。
        // 注意：EPSS 每日微漂移（小数位）属常态，刷新数据但不计入"更新"——否则
        // 每天几百条"无变化却更新"的噪声。真正的风险信号（EPSS 跨 0.5 阈值引起
        // Band 变化）由下方 computeBand 比对捕获并正确计入更新。
        if (dv.hasNonNull("epssScore")) {
            BigDecimal epss = BigDecimal.valueOf(dv.get("epssScore").asDouble()).setScale(5, java.math.RoundingMode.HALF_UP);
            if (v.getEpssScore() == null || v.getEpssScore().compareTo(epss) != 0) {
                v.setEpssScore(epss);
                if (descSupp != null) descSupp[0] = true;   // 刷新需保存，但不计更新
            }
        }
        if (dv.has("isKev")) {
            boolean kev = dv.get("isKev").asBoolean(false);
            if (v.getKev() == null || v.getKev() != kev) {
                v.setKev(kev);
                if (descSupp != null) descSupp[0] = true;   // 同上
            }
        }
        Double cvss = dv.hasNonNull("cvssV3BaseScore") ? dv.get("cvssV3BaseScore").asDouble()
                : (dv.hasNonNull("cvssV2BaseScore") ? dv.get("cvssV2BaseScore").asDouble() : null);
        if (cvss != null) {
            BigDecimal bd = BigDecimal.valueOf(cvss).setScale(1, java.math.RoundingMode.HALF_UP);
            if (bd.compareTo(cvss(v)) != 0) { v.setCvssScore(bd); changed = true; }
            Vulnerability.CvssLevel lvl = Vulnerability.CvssLevel.valueOf(bandToLevel(bd.doubleValue()));
            if (lvl != v.getCvssLevel()) { v.setCvssLevel(lvl); changed = true; }
            // Band 用本轮最新 EPSS/KEV 计算（不再依赖后续 enrich）
            Vulnerability.Severity band = Vulnerability.computeBand(bd,
                    v.getEpssScore(), v.getKev());
            if (band != null && band != v.getSeverity()) { v.setSeverity(band); changed = true; }
        }
        return changed;
    }

    private BigDecimal cvss(Vulnerability v) {
        return v.getCvssScore() == null ? BigDecimal.valueOf(-1) : v.getCvssScore();
    }

    /**
     * Band 变化的触发信号说明：标注哪些风险信号命中了 CRA 规则
     */
    /** Band 分布统计字符串 */
    private String bandDistribution(List<Map<String, Object>> list) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Map<String, Object> d : list) {
            String band = String.valueOf(d.getOrDefault("band", "LOW")).split("\u2192")[0].trim();
            counts.merge(band, 1, Integer::sum);
        }
        String[] order = {"EMERGENCY", "CRITICAL", "HIGH", "MEDIUM", "LOW"};
        List<String> parts = new ArrayList<>();
        for (String b : order) {
            if (counts.containsKey(b)) parts.add(b + " " + counts.get(b));
        }
        return String.join(" · ", parts);
    }

    private String bandReason(Vulnerability v) {
        List<String> reasons = new ArrayList<>();
        if (Boolean.TRUE.equals(v.getKev())) reasons.add("KEV");
        if (v.getEpssScore() != null && v.getEpssScore().doubleValue() > 0.5) {
            reasons.add("EPSS " + v.getEpssScore() + ">0.5");
        } else if (v.getEpssScore() == null) {
            reasons.add("EPSS待补全");  // enrich 步骤稍后补上，可能触发 Band 变化
        }
        if (v.getCvssScore() != null && v.getCvssScore().doubleValue() >= 9.0) {
            reasons.add("CVSS≥9");
        } else if (v.getCvssScore() != null && v.getCvssScore().doubleValue() >= 7.0) {
            reasons.add("CVSS≥7");
        }
        return reasons.isEmpty() ? "-" : String.join(" + ", reasons);
    }

    private String bandToLevel(double score) {
        if (score >= 9.0) return "CRITICAL";
        if (score >= 7.0) return "HIGH";
        if (score >= 4.0) return "MEDIUM";
        return "LOW";
    }

    @Autowired private com.vulnark.repository.ProjectRepository projectRepo;

    private Long getDefaultProjectId() {
        return findDefaultProject();
    }

    private Long findDefaultProject() {
        return projectRepo.findFirstByName("默认项目").map(com.vulnark.entity.Project::getId)
                .orElseGet(() -> {
                    com.vulnark.entity.Project p = new com.vulnark.entity.Project();
                    p.setName("默认项目");
                    p.setPriority(com.vulnark.entity.Project.Priority.MEDIUM);
                    p.setStatus(com.vulnark.entity.Project.Status.ACTIVE);
                    return projectRepo.save(p).getId();
                });
    }
}
