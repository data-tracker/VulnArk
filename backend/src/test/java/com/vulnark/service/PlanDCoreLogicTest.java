package com.vulnark.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vulnark.controller.AuditController;
import com.vulnark.entity.Asset;
import com.vulnark.entity.AuditLog;
import com.vulnark.entity.User;
import com.vulnark.entity.Vulnerability;
import com.vulnark.repository.AssetRepository;
import com.vulnark.repository.AuditLogRepository;
import com.vulnark.repository.UserRepository;
import com.vulnark.repository.VulnerabilityRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * 方案 D 核心业务逻辑与性能优化单元测试：
 * 1. CRA Band 分级边界（computeBand）
 * 2. DTrack 30% 置已解决熔断 & 200 字符标题截断
 * 3. Dashboard GROUP BY 聚合查询、趋势 days 上限与真实健康状态
 * 4. AuditService.logBatch 特殊字符 JSON 合法序列化
 * 5. 分页 size 上限保护
 */
@ExtendWith(MockitoExtension.class)
class PlanDCoreLogicTest {

    @Mock
    private VulnerabilityRepository vulnerabilityRepository;
    @Mock
    private AssetRepository assetRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private AuditLogRepository auditLogRepository;

    @InjectMocks
    private DashboardService dashboardService;
    @InjectMocks
    private AuditService auditService;

    @Test
    void computeBandCoversAllFiveCraBandsAndBoundaries() {
        // CVSS 缺失 -> null
        assertNull(Vulnerability.computeBand(null, new BigDecimal("0.9"), true));

        // EMERGENCY：KEV=true 或 (CVSS>=9.0 && EPSS>0.5)
        assertEquals(Vulnerability.Severity.EMERGENCY,
                Vulnerability.computeBand(new BigDecimal("3.1"), new BigDecimal("0.01"), true));
        assertEquals(Vulnerability.Severity.EMERGENCY,
                Vulnerability.computeBand(new BigDecimal("9.0"), new BigDecimal("0.51"), false));

        // CRITICAL：CVSS>=9.0 且非 KEV 且 EPSS<=0.5
        assertEquals(Vulnerability.Severity.CRITICAL,
                Vulnerability.computeBand(new BigDecimal("9.0"), new BigDecimal("0.50"), false));
        assertEquals(Vulnerability.Severity.CRITICAL,
                Vulnerability.computeBand(new BigDecimal("9.8"), null, null));

        // HIGH：CVSS 7.0-8.9 或 EPSS>0.5
        assertEquals(Vulnerability.Severity.HIGH,
                Vulnerability.computeBand(new BigDecimal("8.9"), new BigDecimal("0.10"), false));
        assertEquals(Vulnerability.Severity.HIGH,
                Vulnerability.computeBand(new BigDecimal("7.0"), null, false));
        assertEquals(Vulnerability.Severity.HIGH,
                Vulnerability.computeBand(new BigDecimal("3.5"), new BigDecimal("0.60"), false));

        // MEDIUM：CVSS 4.0-6.9 且 EPSS<=0.5 且非 KEV
        assertEquals(Vulnerability.Severity.MEDIUM,
                Vulnerability.computeBand(new BigDecimal("6.9"), new BigDecimal("0.50"), false));
        assertEquals(Vulnerability.Severity.MEDIUM,
                Vulnerability.computeBand(new BigDecimal("4.0"), BigDecimal.ZERO, false));

        // LOW：CVSS<4.0 且 EPSS<=0.5 且非 KEV
        assertEquals(Vulnerability.Severity.LOW,
                Vulnerability.computeBand(new BigDecimal("3.9"), new BigDecimal("0.10"), false));
    }

    @Test
    void dtrackResolveFuseAndTitleTruncationWorkAsExpected() {
        // 30% 熔断边界
        assertFalse(DTrackSyncService.shouldTriggerResolveFuse(0, 10));
        assertFalse(DTrackSyncService.shouldTriggerResolveFuse(3, 10));  // 恰好 30% 不触发
        assertTrue(DTrackSyncService.shouldTriggerResolveFuse(4, 10));   // 40% > 30% 触发熔断
        assertTrue(DTrackSyncService.shouldTriggerResolveFuse(1, 0));

        // 标题长度截断至 200（与 vulnerabilities.title varchar(200) 一致）
        assertEquals("", DTrackSyncService.truncateTitle(null));
        String exact = "A".repeat(200);
        assertEquals(exact, DTrackSyncService.truncateTitle(exact));
        String tooLong = "CVE-2026-12345 (" + "x".repeat(250) + ")";
        String truncated = DTrackSyncService.truncateTitle(tooLong);
        assertEquals(200, truncated.length());
        assertTrue(truncated.startsWith("CVE-2026-12345 ("));
    }

    @Test
    void dashboardStatsAndTrendsUseAggregatedQueriesAndClampDays() {
        when(vulnerabilityRepository.countGroupBySeverityAndDeletedFalse()).thenReturn(List.of(
                new Object[]{Vulnerability.Severity.EMERGENCY, 2L},
                new Object[]{Vulnerability.Severity.CRITICAL, 5L},
                new Object[]{Vulnerability.Severity.HIGH, 10L}
        ));
        when(vulnerabilityRepository.countGroupByStatusAndDeletedFalse()).thenReturn(List.of(
                new Object[]{Vulnerability.Status.OPEN, 12L},
                new Object[]{Vulnerability.Status.RESOLVED, 5L}
        ));
        when(assetRepository.getAssetStatusStatistics()).thenReturn(List.of(
                new Object[]{Asset.Status.ACTIVE, 3L},
                new Object[]{Asset.Status.INACTIVE, 1L}
        ));
        when(assetRepository.getAssetImportanceStatistics()).thenReturn(List.of(
                new Object[]{Asset.Importance.CRITICAL, 2L},
                new Object[]{Asset.Importance.HIGH, 1L}
        ));
        when(userRepository.getUserStatusStatistics()).thenReturn(List.of(
                new Object[]{User.Status.ACTIVE, 4L},
                new Object[]{User.Status.LOCKED, 1L}
        ));
        when(userRepository.getUserRoleStatistics()).thenReturn(List.of(
                new Object[]{User.Role.ADMIN, 1L},
                new Object[]{User.Role.ANALYST, 2L},
                new Object[]{User.Role.VIEWER, 2L}
        ));

        DashboardService.DashboardStats stats = dashboardService.getDashboardStats();
        assertEquals(17L, stats.getVulnerabilities().getTotal());
        assertEquals(2L, stats.getVulnerabilities().getEmergency());
        assertEquals(5L, stats.getVulnerabilities().getCritical());
        assertEquals(12L, stats.getVulnerabilities().getOpen());
        assertEquals(4L, stats.getAssets().getTotal());
        assertEquals(3L, stats.getAssets().getOnline());
        assertEquals(5L, stats.getUsers().getTotal());
        assertEquals(1L, stats.getUsers().getInactive());

        // 确认不再走逐项 COUNT(*) 放大查询
        verify(vulnerabilityRepository, never()).countBySeverityAndDeletedFalse(any());
        verify(vulnerabilityRepository, never()).countByStatusAndDeletedFalse(any());

        // 趋势图：传入 9999 天会被钳制为 365 天（366 个点），且仅发 2 次 GROUP BY 查询
        LocalDate today = LocalDate.now();
        when(vulnerabilityRepository.countDiscoveredByDateBetween(any(), any()))
                .thenReturn(List.<Object[]>of(new Object[]{today, 7L}));
        when(vulnerabilityRepository.countResolvedByDateBetween(any(), any()))
                .thenReturn(List.<Object[]>of(new Object[]{today, 3L}));

        List<DashboardService.VulnerabilityTrendData> trends = dashboardService.getVulnerabilityTrends(9999);
        assertEquals(DashboardService.MAX_TREND_DAYS + 1, trends.size());
        DashboardService.VulnerabilityTrendData lastPoint = trends.get(trends.size() - 1);
        assertEquals(today.toString(), lastPoint.getDate());
        assertEquals(7L, lastPoint.getDiscovered());
        assertEquals(3L, lastPoint.getResolved());
        verify(vulnerabilityRepository, times(1)).countDiscoveredByDateBetween(any(), any());
        verify(vulnerabilityRepository, times(1)).countResolvedByDateBetween(any(), any());
        verify(vulnerabilityRepository, never()).countByDiscoveredDateBetweenAndDeletedFalse(any(), any());

        // 系统健康检查：真实探活（DB 正常 vs 异常）
        when(vulnerabilityRepository.countByDeletedFalse()).thenReturn(17L);
        DashboardService.SystemHealth okHealth = dashboardService.getSystemHealth();
        assertEquals("healthy", okHealth.getDatabase());
        assertTrue(okHealth.getMemory() >= 0.0 && okHealth.getMemory() <= 100.0);

        when(vulnerabilityRepository.countByDeletedFalse()).thenThrow(new RuntimeException("DB down"));
        DashboardService.SystemHealth badHealth = dashboardService.getSystemHealth();
        assertEquals("unhealthy", badHealth.getDatabase());

        // PSIRT 态势汇总：各资产 E+C 进度、受影响待修复、KEV 与近 7 天渠道新增
        when(vulnerabilityRepository.countAssetCraProgress()).thenReturn(List.<Object[]>of(
                new Object[]{11L, "AP-11BE", 100L, 10L, 15L, 70L, 5L},
                new Object[]{3L, "DAP855", 50L, 0L, 8L, 42L, 0L}
        ));
        when(vulnerabilityRepository.countAffectedActive()).thenReturn(12L);
        when(vulnerabilityRepository.countKevSummary()).thenReturn(List.<Object[]>of(new Object[]{25L, 2L}));
        when(vulnerabilityRepository.countRecentCreatedByChannel(any())).thenReturn(List.<Object[]>of(
                new Object[]{"SCA", 30L},
                new Object[]{"CUSTOMER_FEEDBACK", 5L}
        ));
        DashboardService.PsirtSummary psirt = dashboardService.getPsirtSummary();
        assertEquals(150L, psirt.getEcTotal());
        assertEquals(140L, psirt.getEcAnalyzed());
        assertEquals(10L, psirt.getEcUnanalyzed());
        assertEquals(23L, psirt.getEcAffected());
        assertEquals(12L, psirt.getAffectedActive());
        assertEquals(25L, psirt.getKevTotal());
        assertEquals(2L, psirt.getKevUnanalyzed());
        assertEquals(35L, psirt.getRecent7DaysTotal());
        assertEquals(2, psirt.getAssetProgress().size());
        assertEquals(90, psirt.getAssetProgress().get(0).getRate());
        assertEquals(100, psirt.getAssetProgress().get(1).getRate());
    }

    @Test
    void auditLogBatchProducesValidEscapedJsonForSpecialChars() throws Exception {
        User admin = new User();
        admin.setId(1L);
        admin.setUsername("admin");
        admin.setFullName("Admin");

        AuditLog item = new AuditLog();
        item.setObjectLabel("CVE-2026-0001 \"quoted\"");
        item.setOldValue("line1\nline2\\path");
        item.setNewValue("val\"with\"quotes");

        auditService.logBatch(admin, "ASSIGNEE_CHANGE", "BATCH_ASSIGN", List.of(item), "批量分配 1 条");

        ArgumentCaptor<AuditLog> captor = ArgumentCaptor.forClass(AuditLog.class);
        verify(auditLogRepository).save(captor.capture());
        String detail = captor.getValue().getDetail();
        JsonNode parsed = new ObjectMapper().readTree(detail);
        assertTrue(parsed.isArray());
        assertEquals(1, parsed.size());
        assertEquals("CVE-2026-0001 \"quoted\"", parsed.get(0).get("cve").asText());
        assertEquals("line1\nline2\\path", parsed.get(0).get("old").asText());
        assertEquals("val\"with\"quotes", parsed.get(0).get("new").asText());
    }

    @Test
    void auditControllerClampsNegativePageAndOversizedPageSize() {
        AuditController controller = new AuditController();
        AuditService mockAuditSvc = mock(AuditService.class);
        ReflectionTestUtils.setField(controller, "auditService", mockAuditSvc);
        when(mockAuditSvc.query(eq(0), eq(200), any(), any())).thenReturn(new PageImpl<>(List.of()));

        controller.query(-5, 9999, null, null);
        verify(mockAuditSvc).query(0, 200, null, null);
    }
}
