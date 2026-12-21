package com.vulnark.service;

import com.vulnark.entity.Asset;
import com.vulnark.entity.User;
import com.vulnark.entity.Vulnerability;
import com.vulnark.repository.VulnerabilityRepository;
// import com.vulnark.repository.ProjectRepository; // 已删除项目功能
import com.vulnark.repository.AssetRepository;
import com.vulnark.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class DashboardService {

    @Autowired
    private VulnerabilityRepository vulnerabilityRepository;
    
    // @Autowired
    // private ProjectRepository projectRepository; // 已删除项目功能
    
    @Autowired
    private AssetRepository assetRepository;
    
    @Autowired
    private UserRepository userRepository;

    static final int MAX_TREND_DAYS = 365;
    static final int MAX_LIST_LIMIT = 100;

    /**
     * 获取仪表盘统计数据（使用 GROUP BY 聚合查询取代 24 次逐项 COUNT(*)）
     */
    public DashboardStats getDashboardStats() {
        DashboardStats stats = new DashboardStats();

        try {
            // 漏洞统计（2 次 GROUP BY）
            VulnerabilityDashboardStats vulnStats = new VulnerabilityDashboardStats();
            Map<Vulnerability.Severity, Long> sevMap = toEnumCountMap(vulnerabilityRepository.countGroupBySeverityAndDeletedFalse());
            long vulnTotal = sevMap.values().stream().mapToLong(Long::longValue).sum();
            vulnStats.setTotal(vulnTotal);
            vulnStats.setEmergency(sevMap.getOrDefault(Vulnerability.Severity.EMERGENCY, 0L));
            vulnStats.setCritical(sevMap.getOrDefault(Vulnerability.Severity.CRITICAL, 0L));
            vulnStats.setHigh(sevMap.getOrDefault(Vulnerability.Severity.HIGH, 0L));
            vulnStats.setMedium(sevMap.getOrDefault(Vulnerability.Severity.MEDIUM, 0L));
            vulnStats.setLow(sevMap.getOrDefault(Vulnerability.Severity.LOW, 0L));

            Map<Vulnerability.Status, Long> statusMap = toEnumCountMap(vulnerabilityRepository.countGroupByStatusAndDeletedFalse());
            vulnStats.setOpen(statusMap.getOrDefault(Vulnerability.Status.OPEN, 0L));
            vulnStats.setInProgress(statusMap.getOrDefault(Vulnerability.Status.IN_PROGRESS, 0L));
            vulnStats.setResolved(statusMap.getOrDefault(Vulnerability.Status.RESOLVED, 0L));
            vulnStats.setClosed(statusMap.getOrDefault(Vulnerability.Status.CLOSED, 0L));
            vulnStats.setReopened(statusMap.getOrDefault(Vulnerability.Status.REOPENED, 0L));
            stats.setVulnerabilities(vulnStats);
        } catch (Exception e) {
            stats.setVulnerabilities(new VulnerabilityDashboardStats());
        }

        // 项目统计 - 已弱化项目维度，保持兼容默认值
        stats.setProjects(new ProjectDashboardStats());

        try {
            // 资产统计（2 次 GROUP BY）
            AssetDashboardStats assetStats = new AssetDashboardStats();
            Map<Asset.Status, Long> assetStatusMap = toEnumCountMap(assetRepository.getAssetStatusStatistics());
            long assetTotal = assetStatusMap.values().stream().mapToLong(Long::longValue).sum();
            assetStats.setTotal(assetTotal);
            assetStats.setOnline(assetStatusMap.getOrDefault(Asset.Status.ACTIVE, 0L));
            assetStats.setOffline(assetStatusMap.getOrDefault(Asset.Status.INACTIVE, 0L));
            assetStats.setMaintenance(assetStatusMap.getOrDefault(Asset.Status.MAINTENANCE, 0L));

            Map<Asset.Importance, Long> impMap = toEnumCountMap(assetRepository.getAssetImportanceStatistics());
            assetStats.setHigh(impMap.getOrDefault(Asset.Importance.HIGH, 0L));
            assetStats.setCritical(impMap.getOrDefault(Asset.Importance.CRITICAL, 0L));
            stats.setAssets(assetStats);
        } catch (Exception e) {
            stats.setAssets(new AssetDashboardStats());
        }

        try {
            // 用户统计（2 次 GROUP BY）
            UserDashboardStats userStats = new UserDashboardStats();
            Map<User.Status, Long> userStatusMap = toEnumCountMap(userRepository.getUserStatusStatistics());
            long userTotal = userStatusMap.values().stream().mapToLong(Long::longValue).sum();
            userStats.setTotal(userTotal);
            userStats.setActive(userStatusMap.getOrDefault(User.Status.ACTIVE, 0L));
            userStats.setInactive(userStatusMap.getOrDefault(User.Status.INACTIVE, 0L)
                    + userStatusMap.getOrDefault(User.Status.LOCKED, 0L));

            Map<User.Role, Long> roleMap = toEnumCountMap(userRepository.getUserRoleStatistics());
            userStats.setAdmin(roleMap.getOrDefault(User.Role.ADMIN, 0L));
            userStats.setAnalyst(roleMap.getOrDefault(User.Role.ANALYST, 0L));
            userStats.setViewer(roleMap.getOrDefault(User.Role.VIEWER, 0L));
            stats.setUsers(userStats);
        } catch (Exception e) {
            stats.setUsers(new UserDashboardStats());
        }

        return stats;
    }

    /**
     * 获取漏洞趋势数据（2 次 GROUP BY 聚合，彻底消除 2*(days+1) 次循环查询；days 限制在 1..365）
     */
    public List<VulnerabilityTrendData> getVulnerabilityTrends(Integer days) {
        int safeDays = normalizeRange(days, 30, 1, MAX_TREND_DAYS);
        LocalDate endDate = LocalDate.now();
        LocalDate startDate = endDate.minusDays(safeDays);

        Map<LocalDate, Long> discoveredMap = toDateCountMap(
                vulnerabilityRepository.countDiscoveredByDateBetween(startDate, endDate));
        Map<LocalDate, Long> resolvedMap = toDateCountMap(
                vulnerabilityRepository.countResolvedByDateBetween(startDate, endDate));

        List<VulnerabilityTrendData> trends = new ArrayList<>(safeDays + 1);
        for (LocalDate date = startDate; !date.isAfter(endDate); date = date.plusDays(1)) {
            VulnerabilityTrendData trend = new VulnerabilityTrendData();
            trend.setDate(date.toString());
            trend.setDiscovered(discoveredMap.getOrDefault(date, 0L));
            trend.setResolved(resolvedMap.getOrDefault(date, 0L));
            trends.add(trend);
        }

        return trends;
    }

    /**
     * 获取漏洞严重程度分布（单次 GROUP BY 查询）
     */
    public List<SeverityDistribution> getVulnerabilitySeverityDistribution() {
        List<SeverityDistribution> distribution = new ArrayList<>();
        Map<Vulnerability.Severity, Long> sevMap = toEnumCountMap(vulnerabilityRepository.countGroupBySeverityAndDeletedFalse());
        long total = sevMap.values().stream().mapToLong(Long::longValue).sum();

        for (Vulnerability.Severity severity : Vulnerability.Severity.values()) {
            long count = sevMap.getOrDefault(severity, 0L);
            if (count > 0) {
                SeverityDistribution item = new SeverityDistribution();
                item.setSeverity(severity.name());
                item.setCount(count);
                item.setPercentage(total > 0 ? (double) count / total * 100 : 0);
                distribution.add(item);
            }
        }

        return distribution;
    }

    /**
     * 获取项目漏洞排行榜
     */
    public List<ProjectVulnerabilityRankData> getProjectVulnerabilityRanks(Integer limit) {
        int safeLimit = normalizeRange(limit, 10, 1, MAX_LIST_LIMIT);
        try {
            List<Object[]> results = vulnerabilityRepository.getProjectVulnerabilityRanks(safeLimit);

            return results.stream().map(row -> {
                ProjectVulnerabilityRankData rank = new ProjectVulnerabilityRankData();
                rank.setProjectId(row[0] != null ? ((Number) row[0]).longValue() : 0L);
                rank.setProjectName(row[1] != null ? (String) row[1] : "未知项目");
                rank.setVulnerabilityCount(row[2] != null ? ((Number) row[2]).longValue() : 0L);
                rank.setCriticalCount(row[3] != null ? ((Number) row[3]).longValue() : 0L);
                rank.setHighCount(row[4] != null ? ((Number) row[4]).longValue() : 0L);
                return rank;
            }).collect(Collectors.toList());
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    /**
     * 获取资产状态分布（单次 GROUP BY 查询）
     */
    public List<AssetStatusDistribution> getAssetStatusDistribution() {
        List<AssetStatusDistribution> distribution = new ArrayList<>();
        Map<Asset.Status, Long> statusMap = toEnumCountMap(assetRepository.getAssetStatusStatistics());
        long total = statusMap.values().stream().mapToLong(Long::longValue).sum();

        Asset.Status[] statuses = {Asset.Status.ACTIVE, Asset.Status.INACTIVE, Asset.Status.MAINTENANCE, Asset.Status.DECOMMISSIONED};
        for (Asset.Status status : statuses) {
            long count = statusMap.getOrDefault(status, 0L);
            if (count > 0) {
                AssetStatusDistribution item = new AssetStatusDistribution();
                item.setStatus(mapStatusToDisplayName(status));
                item.setCount(count);
                item.setPercentage(total > 0 ? (double) count / total * 100 : 0);
                distribution.add(item);
            }
        }

        return distribution;
    }

    @SuppressWarnings("unchecked")
    private <E> Map<E, Long> toEnumCountMap(List<Object[]> rows) {
        Map<E, Long> map = new HashMap<>();
        if (rows == null) return map;
        for (Object[] row : rows) {
            if (row != null && row.length >= 2 && row[0] != null && row[1] != null) {
                map.put((E) row[0], ((Number) row[1]).longValue());
            }
        }
        return map;
    }

    private Map<LocalDate, Long> toDateCountMap(List<Object[]> rows) {
        Map<LocalDate, Long> map = new HashMap<>();
        if (rows == null) return map;
        for (Object[] row : rows) {
            if (row != null && row.length >= 2 && row[0] != null && row[1] != null) {
                LocalDate date = row[0] instanceof LocalDate ld
                        ? ld
                        : (row[0] instanceof java.sql.Date sd ? sd.toLocalDate() : LocalDate.parse(row[0].toString()));
                map.put(date, ((Number) row[1]).longValue());
            }
        }
        return map;
    }

    static int normalizeRange(Integer value, int defaultVal, int min, int max) {
        if (value == null) return defaultVal;
        return Math.max(min, Math.min(max, value));
    }

    /**
     * 将Asset.Status枚举映射为前端友好的显示名称
     */
    private String mapStatusToDisplayName(Asset.Status status) {
        switch (status) {
            case ACTIVE:
                return "active";
            case INACTIVE:
                return "inactive";
            case MAINTENANCE:
                return "maintenance";
            case DECOMMISSIONED:
                return "decommissioned";
            default:
                return status.name().toLowerCase();
        }
    }

    /**
     * 获取最近活动
     */
    public List<RecentActivity> getRecentActivities(Integer limit) {
        int safeLimit = normalizeRange(limit, 10, 1, MAX_LIST_LIMIT);
        List<RecentActivity> activities = new ArrayList<>();

        try {
            // 获取最近的漏洞活动
            Pageable pageable = PageRequest.of(0, safeLimit);
            List<Object[]> recentVulns = vulnerabilityRepository.getRecentVulnerabilityActivities(pageable);
            for (Object[] row : recentVulns) {
                RecentActivity activity = new RecentActivity();
                activity.setId(row[0] != null ? ((Number) row[0]).longValue() : 0L);
                activity.setType("vulnerability");
                activity.setTitle("漏洞: " + (row[1] != null ? (String) row[1] : "未知"));
                activity.setDescription("严重程度: " + (row[2] != null ? row[2] : "未知") +
                                      ", 状态: " + (row[3] != null ? row[3] : "未知"));
                activity.setTimestamp(row[4] != null ? row[4].toString() : "");
                activity.setSeverity(row[2] != null ? row[2].toString() : "UNKNOWN");
                activity.setStatus(row[3] != null ? row[3].toString() : "UNKNOWN");
                activities.add(activity);
            }
        } catch (Exception e) {
            return activities;
        }

        // 按时间排序
        activities.sort((a, b) -> b.getTimestamp().compareTo(a.getTimestamp()));

        return activities.stream().limit(safeLimit).collect(Collectors.toList());
    }

    /**
     * 获取系统健康状态（真实 JVM 内存、磁盘占用与数据库连通性探测，移除 Math.random 模拟数据）
     */
    public SystemHealth getSystemHealth() {
        SystemHealth health = new SystemHealth();

        // JVM 堆内存真实占比（%）
        Runtime rt = Runtime.getRuntime();
        long maxMem = rt.maxMemory();
        long usedMem = rt.totalMemory() - rt.freeMemory();
        double memPct = maxMem > 0 ? Math.round((usedMem * 1000.0) / maxMem) / 10.0 : 0.0;
        health.setMemory(memPct);

        // 根分区真实磁盘占用（%）
        java.io.File root = new java.io.File("/");
        long totalDisk = root.getTotalSpace();
        long freeDisk = root.getUsableSpace();
        double diskPct = totalDisk > 0 ? Math.round(((totalDisk - freeDisk) * 1000.0) / totalDisk) / 10.0 : 0.0;
        health.setDisk(diskPct);

        // 系统负载（无 OS 指标采集器时取 OperatingSystemMXBean 1m load 归一估算，不可用时返回 0）
        double loadAvg = java.lang.management.ManagementFactory.getOperatingSystemMXBean().getSystemLoadAverage();
        int cpus = Math.max(1, rt.availableProcessors());
        double cpuPct = loadAvg >= 0 ? Math.min(100.0, Math.round((loadAvg / cpus) * 1000.0) / 10.0) : 0.0;
        health.setCpu(cpuPct);
        health.setNetwork(0.0);

        // 数据库真实连通性探测
        boolean dbOk;
        try {
            vulnerabilityRepository.countByDeletedFalse();
            dbOk = true;
        } catch (Exception e) {
            dbOk = false;
        }
        health.setDatabase(dbOk ? "healthy" : "unhealthy");

        long uptimeSec = java.lang.management.ManagementFactory.getRuntimeMXBean().getUptime() / 1000;
        List<ServiceStatus> services = new ArrayList<>();
        services.add(new ServiceStatus("Web服务", "running", uptimeSec));
        services.add(new ServiceStatus("数据库", dbOk ? "running" : "error", uptimeSec));
        health.setServices(services);

        return health;
    }

    /**
     * 刷新仪表盘数据
     */
    public void refreshDashboardData() {
        // 这里可以实现缓存刷新逻辑
        // 目前是空实现，因为我们没有使用缓存
    }

    // 数据传输对象
    public static class DashboardStats {
        private VulnerabilityDashboardStats vulnerabilities;
        private ProjectDashboardStats projects;
        private AssetDashboardStats assets;
        private UserDashboardStats users;

        // Getters and Setters
        public VulnerabilityDashboardStats getVulnerabilities() { return vulnerabilities; }
        public void setVulnerabilities(VulnerabilityDashboardStats vulnerabilities) { this.vulnerabilities = vulnerabilities; }
        public ProjectDashboardStats getProjects() { return projects; }
        public void setProjects(ProjectDashboardStats projects) { this.projects = projects; }
        public AssetDashboardStats getAssets() { return assets; }
        public void setAssets(AssetDashboardStats assets) { this.assets = assets; }
        public UserDashboardStats getUsers() { return users; }
        public void setUsers(UserDashboardStats users) { this.users = users; }
    }

    public static class VulnerabilityDashboardStats {
        private long total;
        private long critical;
        private long high;
        private long medium;
        private long low;
        private long emergency;
        private long open;
        private long inProgress;
        private long resolved;
        private long closed;
        private long reopened;

        // Getters and Setters
        public long getTotal() { return total; }
        public void setTotal(long total) { this.total = total; }
        public long getCritical() { return critical; }
        public void setCritical(long critical) { this.critical = critical; }
        public long getHigh() { return high; }
        public void setHigh(long high) { this.high = high; }
        public long getMedium() { return medium; }
        public void setMedium(long medium) { this.medium = medium; }
        public long getLow() { return low; }
        public void setLow(long low) { this.low = low; }
        public long getEmergency() { return emergency; }
        public void setEmergency(long emergency) { this.emergency = emergency; }
        public long getOpen() { return open; }
        public void setOpen(long open) { this.open = open; }
        public long getInProgress() { return inProgress; }
        public void setInProgress(long inProgress) { this.inProgress = inProgress; }
        public long getResolved() { return resolved; }
        public void setResolved(long resolved) { this.resolved = resolved; }
        public long getClosed() { return closed; }
        public void setClosed(long closed) { this.closed = closed; }
        public long getReopened() { return reopened; }
        public void setReopened(long reopened) { this.reopened = reopened; }
    }

    public static class ProjectDashboardStats {
        private long total;
        private long active;
        private long completed;
        private long archived;
        private long overdue;

        // Getters and Setters
        public long getTotal() { return total; }
        public void setTotal(long total) { this.total = total; }
        public long getActive() { return active; }
        public void setActive(long active) { this.active = active; }
        public long getCompleted() { return completed; }
        public void setCompleted(long completed) { this.completed = completed; }
        public long getArchived() { return archived; }
        public void setArchived(long archived) { this.archived = archived; }
        public long getOverdue() { return overdue; }
        public void setOverdue(long overdue) { this.overdue = overdue; }
    }

    public static class AssetDashboardStats {
        private long total;
        private long online;
        private long offline;
        private long maintenance;
        private long high;
        private long critical;

        // Getters and Setters
        public long getTotal() { return total; }
        public void setTotal(long total) { this.total = total; }
        public long getOnline() { return online; }
        public void setOnline(long online) { this.online = online; }
        public long getOffline() { return offline; }
        public void setOffline(long offline) { this.offline = offline; }
        public long getMaintenance() { return maintenance; }
        public void setMaintenance(long maintenance) { this.maintenance = maintenance; }
        public long getHigh() { return high; }
        public void setHigh(long high) { this.high = high; }
        public long getCritical() { return critical; }
        public void setCritical(long critical) { this.critical = critical; }
    }

    public static class UserDashboardStats {
        private long total;
        private long active;
        private long inactive;
        private long admin;
        private long analyst;
        private long viewer;

        // Getters and Setters
        public long getTotal() { return total; }
        public void setTotal(long total) { this.total = total; }
        public long getActive() { return active; }
        public void setActive(long active) { this.active = active; }
        public long getInactive() { return inactive; }
        public void setInactive(long inactive) { this.inactive = inactive; }
        public long getAdmin() { return admin; }
        public void setAdmin(long admin) { this.admin = admin; }
        public long getAnalyst() { return analyst; }
        public void setAnalyst(long analyst) { this.analyst = analyst; }
        public long getViewer() { return viewer; }
        public void setViewer(long viewer) { this.viewer = viewer; }
    }

    public static class VulnerabilityTrendData {
        private String date;
        private long discovered;
        private long resolved;

        // Getters and Setters
        public String getDate() { return date; }
        public void setDate(String date) { this.date = date; }
        public long getDiscovered() { return discovered; }
        public void setDiscovered(long discovered) { this.discovered = discovered; }
        public long getResolved() { return resolved; }
        public void setResolved(long resolved) { this.resolved = resolved; }
    }

    public static class SeverityDistribution {
        private String severity;
        private long count;
        private double percentage;

        // Getters and Setters
        public String getSeverity() { return severity; }
        public void setSeverity(String severity) { this.severity = severity; }
        public long getCount() { return count; }
        public void setCount(long count) { this.count = count; }
        public double getPercentage() { return percentage; }
        public void setPercentage(double percentage) { this.percentage = percentage; }
    }

    public static class ProjectVulnerabilityRankData {
        private long projectId;
        private String projectName;
        private long vulnerabilityCount;
        private long criticalCount;
        private long highCount;

        // Getters and Setters
        public long getProjectId() { return projectId; }
        public void setProjectId(long projectId) { this.projectId = projectId; }
        public String getProjectName() { return projectName; }
        public void setProjectName(String projectName) { this.projectName = projectName; }
        public long getVulnerabilityCount() { return vulnerabilityCount; }
        public void setVulnerabilityCount(long vulnerabilityCount) { this.vulnerabilityCount = vulnerabilityCount; }
        public long getCriticalCount() { return criticalCount; }
        public void setCriticalCount(long criticalCount) { this.criticalCount = criticalCount; }
        public long getHighCount() { return highCount; }
        public void setHighCount(long highCount) { this.highCount = highCount; }
    }

    public static class AssetStatusDistribution {
        private String status;
        private long count;
        private double percentage;

        // Getters and Setters
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public long getCount() { return count; }
        public void setCount(long count) { this.count = count; }
        public double getPercentage() { return percentage; }
        public void setPercentage(double percentage) { this.percentage = percentage; }
    }

    public static class RecentActivity {
        private long id;
        private String type;
        private String title;
        private String description;
        private String timestamp;
        private String severity;
        private String status;

        // Getters and Setters
        public long getId() { return id; }
        public void setId(long id) { this.id = id; }
        public String getType() { return type; }
        public void setType(String type) { this.type = type; }
        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }
        public String getDescription() { return description; }
        public void setDescription(String description) { this.description = description; }
        public String getTimestamp() { return timestamp; }
        public void setTimestamp(String timestamp) { this.timestamp = timestamp; }
        public String getSeverity() { return severity; }
        public void setSeverity(String severity) { this.severity = severity; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
    }

    public static class SystemHealth {
        private double cpu;
        private double memory;
        private double disk;
        private double network;
        private String database;
        private List<ServiceStatus> services;

        // Getters and Setters
        public double getCpu() { return cpu; }
        public void setCpu(double cpu) { this.cpu = cpu; }
        public double getMemory() { return memory; }
        public void setMemory(double memory) { this.memory = memory; }
        public double getDisk() { return disk; }
        public void setDisk(double disk) { this.disk = disk; }
        public double getNetwork() { return network; }
        public void setNetwork(double network) { this.network = network; }
        public String getDatabase() { return database; }
        public void setDatabase(String database) { this.database = database; }
        public List<ServiceStatus> getServices() { return services; }
        public void setServices(List<ServiceStatus> services) { this.services = services; }
    }

    public static class ServiceStatus {
        private String name;
        private String status;
        private long uptime;

        public ServiceStatus() {}

        public ServiceStatus(String name, String status, long uptime) {
            this.name = name;
            this.status = status;
            this.uptime = uptime;
        }

        // Getters and Setters
        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public long getUptime() { return uptime; }
        public void setUptime(long uptime) { this.uptime = uptime; }
    }

    /**
     * 获取 PSIRT 核心态势汇总（各资产 E+C 分析进度、待分析量、受影响待修复、KEV、近 7 天新增渠道分布）
     */
    public PsirtSummary getPsirtSummary() {
        PsirtSummary summary = new PsirtSummary();
        List<AssetCraProgress> progressList = new ArrayList<>();
        long ecTotalSum = 0L;
        long ecUnanalyzedSum = 0L;
        long ecAffectedSum = 0L;

        List<Object[]> rows = vulnerabilityRepository.countAssetCraProgress();
        if (rows != null) {
            for (Object[] r : rows) {
                if (r == null || r.length < 7) continue;
                AssetCraProgress item = new AssetCraProgress();
                item.setAssetId(((Number) r[0]).longValue());
                item.setAssetName(String.valueOf(r[1]));
                long ecTotal = toLong(r[2]);
                long unanalyzed = toLong(r[3]);
                long affected = toLong(r[4]);
                long notAffected = toLong(r[5]);
                long falsePositive = toLong(r[6]);
                long analyzed = Math.max(0L, ecTotal - unanalyzed);
                item.setEcTotal(ecTotal);
                item.setAnalyzed(analyzed);
                item.setUnanalyzed(unanalyzed);
                item.setAffected(affected);
                item.setNotAffected(notAffected);
                item.setFalsePositive(falsePositive);
                item.setRate(ecTotal > 0 ? (int) Math.round(analyzed * 100.0 / ecTotal) : 100);
                progressList.add(item);

                ecTotalSum += ecTotal;
                ecUnanalyzedSum += unanalyzed;
                ecAffectedSum += affected;
            }
        }
        summary.setAssetProgress(progressList);
        summary.setEcTotal(ecTotalSum);
        summary.setEcUnanalyzed(ecUnanalyzedSum);
        summary.setEcAnalyzed(Math.max(0L, ecTotalSum - ecUnanalyzedSum));
        summary.setEcAffected(ecAffectedSum);
        summary.setAffectedActive(vulnerabilityRepository.countAffectedActive());

        List<Object[]> kevRows = vulnerabilityRepository.countKevSummary();
        if (kevRows != null && !kevRows.isEmpty() && kevRows.get(0) != null && kevRows.get(0).length >= 2) {
            summary.setKevTotal(toLong(kevRows.get(0)[0]));
            summary.setKevUnanalyzed(toLong(kevRows.get(0)[1]));
        }

        Map<String, Long> channelMap = new LinkedHashMap<>();
        long recent7Total = 0L;
        List<Object[]> recentRows = vulnerabilityRepository.countRecentCreatedByChannel(LocalDateTime.now().minusDays(7));
        if (recentRows != null) {
            for (Object[] r : recentRows) {
                if (r == null || r.length < 2) continue;
                long c = toLong(r[1]);
                channelMap.put(String.valueOf(r[0]), c);
                recent7Total += c;
            }
        }
        summary.setRecent7DaysTotal(recent7Total);
        summary.setRecent7DaysByChannel(channelMap);
        return summary;
    }

    private long toLong(Object val) {
        return val instanceof Number ? ((Number) val).longValue() : 0L;
    }

    public static class PsirtSummary {
        private long ecTotal;
        private long ecAnalyzed;
        private long ecUnanalyzed;
        private long ecAffected;
        private long affectedActive;
        private long kevTotal;
        private long kevUnanalyzed;
        private long recent7DaysTotal;
        private Map<String, Long> recent7DaysByChannel = new LinkedHashMap<>();
        private List<AssetCraProgress> assetProgress = new ArrayList<>();

        public long getEcTotal() { return ecTotal; }
        public void setEcTotal(long ecTotal) { this.ecTotal = ecTotal; }
        public long getEcAnalyzed() { return ecAnalyzed; }
        public void setEcAnalyzed(long ecAnalyzed) { this.ecAnalyzed = ecAnalyzed; }
        public long getEcUnanalyzed() { return ecUnanalyzed; }
        public void setEcUnanalyzed(long ecUnanalyzed) { this.ecUnanalyzed = ecUnanalyzed; }
        public long getEcAffected() { return ecAffected; }
        public void setEcAffected(long ecAffected) { this.ecAffected = ecAffected; }
        public long getAffectedActive() { return affectedActive; }
        public void setAffectedActive(long affectedActive) { this.affectedActive = affectedActive; }
        public long getKevTotal() { return kevTotal; }
        public void setKevTotal(long kevTotal) { this.kevTotal = kevTotal; }
        public long getKevUnanalyzed() { return kevUnanalyzed; }
        public void setKevUnanalyzed(long kevUnanalyzed) { this.kevUnanalyzed = kevUnanalyzed; }
        public long getRecent7DaysTotal() { return recent7DaysTotal; }
        public void setRecent7DaysTotal(long recent7DaysTotal) { this.recent7DaysTotal = recent7DaysTotal; }
        public Map<String, Long> getRecent7DaysByChannel() { return recent7DaysByChannel; }
        public void setRecent7DaysByChannel(Map<String, Long> recent7DaysByChannel) { this.recent7DaysByChannel = recent7DaysByChannel; }
        public List<AssetCraProgress> getAssetProgress() { return assetProgress; }
        public void setAssetProgress(List<AssetCraProgress> assetProgress) { this.assetProgress = assetProgress; }
    }

    public static class AssetCraProgress {
        private Long assetId;
        private String assetName;
        private long ecTotal;
        private long analyzed;
        private long unanalyzed;
        private long affected;
        private long notAffected;
        private long falsePositive;
        private int rate;

        public Long getAssetId() { return assetId; }
        public void setAssetId(Long assetId) { this.assetId = assetId; }
        public String getAssetName() { return assetName; }
        public void setAssetName(String assetName) { this.assetName = assetName; }
        public long getEcTotal() { return ecTotal; }
        public void setEcTotal(long ecTotal) { this.ecTotal = ecTotal; }
        public long getAnalyzed() { return analyzed; }
        public void setAnalyzed(long analyzed) { this.analyzed = analyzed; }
        public long getUnanalyzed() { return unanalyzed; }
        public void setUnanalyzed(long unanalyzed) { this.unanalyzed = unanalyzed; }
        public long getAffected() { return affected; }
        public void setAffected(long affected) { this.affected = affected; }
        public long getNotAffected() { return notAffected; }
        public void setNotAffected(long notAffected) { this.notAffected = notAffected; }
        public long getFalsePositive() { return falsePositive; }
        public void setFalsePositive(long falsePositive) { this.falsePositive = falsePositive; }
        public int getRate() { return rate; }
        public void setRate(int rate) { this.rate = rate; }
    }
}
