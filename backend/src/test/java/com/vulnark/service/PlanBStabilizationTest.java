package com.vulnark.service;

import com.vulnark.common.ApiResponse;
import com.vulnark.controller.BaselineCheckController;
import com.vulnark.controller.SyncController;
import com.vulnark.dto.AssetRequest;
import com.vulnark.dto.VulnerabilityUpdateRequest;
import com.vulnark.entity.Asset;
import com.vulnark.entity.SyncLog;
import com.vulnark.entity.User;
import com.vulnark.entity.Vulnerability;
import com.vulnark.repository.AssetDetectionRepository;
import com.vulnark.repository.AssetRepository;
import com.vulnark.repository.SyncLogRepository;
import com.vulnark.repository.VulnAnalysisLogRepository;
import com.vulnark.repository.VulnerabilityRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.RequestMapping;

import java.lang.reflect.Method;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 方案 B（P1 Bug 修复与性能优化）回归测试：覆盖 B1–B7
 */
class PlanBStabilizationTest {

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void b1_deleteOldDetectionsHasModifyingAndTransactional() throws Exception {
        Method m = AssetDetectionRepository.class.getMethod("deleteOldDetections", LocalDateTime.class);
        assertNotNull(m.getAnnotation(Modifying.class), "DELETE JPQL 必须标注 @Modifying");
        assertNotNull(m.getAnnotation(Transactional.class), "DELETE JPQL 必须标注 @Transactional");
    }

    @Test
    void b2_b3_bandUpgradeDirectionAndConcurrentSyncGuardAndDashboard() {
        // B3: 升级方向判定（与周报 is_band_upgrade 一致）
        assertTrue(DTrackSyncService.isBandUpgradeToHighRisk("HIGH", "CRITICAL"));
        assertTrue(DTrackSyncService.isBandUpgradeToHighRisk("CRITICAL", "EMERGENCY"));
        assertTrue(DTrackSyncService.isBandUpgradeToHighRisk("LOW", "EMERGENCY"));
        assertFalse(DTrackSyncService.isBandUpgradeToHighRisk("EMERGENCY", "CRITICAL"), "降级不应算升级");
        assertFalse(DTrackSyncService.isBandUpgradeToHighRisk("CRITICAL", "CRITICAL"), "未变化不应算升级");
        assertFalse(DTrackSyncService.isBandUpgradeToHighRisk("LOW", "HIGH"), "未升至 E/C 不进高危告警");

        // B2: 原子并发锁阻止重入
        DTrackSyncService realSync = new DTrackSyncService();
        AtomicBoolean lock = (AtomicBoolean) ReflectionTestUtils.getField(realSync, "running");
        assertNotNull(lock);
        lock.set(true);
        assertTrue(realSync.isRunning());
        assertThrows(RuntimeException.class, realSync::triggerManual);
        lock.set(false);

        // B3: SyncController 仪表板优先读 bandUpgrades 并过滤降级
        SyncLogRepository syncLogRepository = mock(SyncLogRepository.class);
        SyncController syncController = new SyncController();
        ReflectionTestUtils.setField(syncController, "syncLogRepo", syncLogRepository);

        SyncLog log = new SyncLog();
        log.setSyncTime(LocalDateTime.now());
        log.setTriggerType("AUTO");
        log.setUpdated(2);
        log.setDetail("{\"bandUpgrades\":["
                + "{\"asset\":\"AP-11BE\",\"cve\":\"CVE-2026-0001\",\"from\":\"HIGH\",\"to\":\"CRITICAL\",\"reason\":\"CVSS>=9\"},"
                + "{\"asset\":\"AP-11BE\",\"cve\":\"CVE-2026-0002\",\"from\":\"EMERGENCY\",\"to\":\"CRITICAL\",\"reason\":\"-\"}"
                + "],\"assets\":{\"AP-11BE\":{\"added\":[],\"updated\":[{\"cve\":\"CVE-2026-0001\",\"band\":\"HIGH→CRITICAL\"}],\"resolved\":[]}}}");
        when(syncLogRepository.findAllByOrderBySyncTimeDesc(any(Pageable.class))).thenReturn(List.of(log));

        ApiResponse<Map<String, Object>> resp = syncController.dashboardSummary();
        assertEquals(200, resp.getCode());
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> alerts = (List<Map<String, Object>>) resp.getData().get("bandAlerts");
        assertEquals(1, alerts.size());
        assertEquals("CVE-2026-0001", alerts.get(0).get("cve"));
    }

    @Test
    void b4_b5_vulnerabilityUpdateSkipsNoOpAuditAndRefreshesOldAsset() {
        VulnerabilityRepository vulnerabilityRepository = mock(VulnerabilityRepository.class);
        VulnAnalysisLogRepository analysisLogRepo = mock(VulnAnalysisLogRepository.class);
        AssetService assetServiceMock = mock(AssetService.class);
        AuditService auditServiceMock = mock(AuditService.class);

        VulnerabilityService vulnerabilityService = new VulnerabilityService();
        ReflectionTestUtils.setField(vulnerabilityService, "vulnerabilityRepository", vulnerabilityRepository);
        ReflectionTestUtils.setField(vulnerabilityService, "analysisLogRepo", analysisLogRepo);
        ReflectionTestUtils.setField(vulnerabilityService, "assetService", assetServiceMock);
        ReflectionTestUtils.setField(vulnerabilityService, "auditService", auditServiceMock);

        Vulnerability existing = new Vulnerability();
        existing.setId(100L);
        existing.setCveId("CVE-2026-9999");
        existing.setAssetId(10L);
        existing.setStatus(Vulnerability.Status.OPEN);
        existing.setVerificationStatus(Vulnerability.VerificationStatus.AFFECTED);
        existing.setAssigneeId(5L);
        existing.setTicketKey("S505-100");

        when(vulnerabilityRepository.findByIdAndDeletedFalse(100L)).thenReturn(Optional.of(existing));
        when(vulnerabilityRepository.save(any(Vulnerability.class))).thenAnswer(inv -> inv.getArgument(0));
        when(assetServiceMock.updateAssetStatistics(anyLong())).thenReturn(true);

        User operator = new User();
        operator.setId(2L);
        operator.setUsername("analyst");

        // 1) 提交与当前值完全相同的 4 个审计字段（仅改 solution / fixRecord）：不应产生任何 audit_log 噪声
        VulnerabilityUpdateRequest noOpReq = new VulnerabilityUpdateRequest();
        noOpReq.setStatus(Vulnerability.Status.OPEN);
        noOpReq.setVerificationStatus(Vulnerability.VerificationStatus.AFFECTED);
        noOpReq.setAssigneeId(5L);
        noOpReq.setTicketKey("S505-100");
        noOpReq.setSolution("补充排查说明");
        noOpReq.setFixRecord("Patch #9993 部分适配 https://git.kernel.org/pub/scm/linux/kernel/git/stable/linux.git/commit/?id=19d43105");

        Vulnerability updated = vulnerabilityService.updateVulnerability(100L, noOpReq, operator);
        assertEquals("Patch #9993 部分适配 https://git.kernel.org/pub/scm/linux/kernel/git/stable/linux.git/commit/?id=19d43105", updated.getFixRecord());
        verify(auditServiceMock, never()).logVulnChange(any(), any(), any(), any(), any(), any(), any(), any());
        verify(assetServiceMock, times(1)).updateAssetStatistics(10L);

        // 1.5) 显式清空 fixRecord：clearFields=["fixRecord"] 应将字段置 null
        VulnerabilityUpdateRequest clearReq = new VulnerabilityUpdateRequest();
        clearReq.setClearFields(List.of("fixRecord"));
        Vulnerability cleared = vulnerabilityService.updateVulnerability(100L, clearReq, operator);
        assertNull(cleared.getFixRecord());

        // 2) 变更资产 10L -> 20L 且分析状态 AFFECTED -> NOT_AFFECTED：新旧资产均刷新，且仅写一条 ANALYSIS_CHANGE
        reset(auditServiceMock, assetServiceMock);
        when(assetServiceMock.updateAssetStatistics(anyLong())).thenReturn(true);
        VulnerabilityUpdateRequest moveReq = new VulnerabilityUpdateRequest();
        moveReq.setAssetId(20L);
        moveReq.setStatus(Vulnerability.Status.OPEN); // 未变
        moveReq.setVerificationStatus(Vulnerability.VerificationStatus.NOT_AFFECTED); // 真实变化

        vulnerabilityService.updateVulnerability(100L, moveReq, operator);
        verify(assetServiceMock, times(1)).updateAssetStatistics(10L);
        verify(assetServiceMock, times(1)).updateAssetStatistics(20L);
        verify(auditServiceMock, times(1)).logVulnChange(
                eq(operator), eq("ANALYSIS_CHANGE"), eq(100L), eq("CVE-2026-9999"),
                eq("analysis"), eq("AFFECTED"), eq("NOT_AFFECTED"), anyString());
    }

    @Test
    void b6_assetServiceLogsRealOperatorAndAuditsDeleteOnlyAfterValidation() {
        AssetRepository assetRepository = mock(AssetRepository.class);
        AuditService assetAuditService = mock(AuditService.class);
        VulnerabilityRepository assetVulnRepository = mock(VulnerabilityRepository.class);

        AssetService assetService = new AssetService();
        ReflectionTestUtils.setField(assetService, "assetRepository", assetRepository);
        ReflectionTestUtils.setField(assetService, "auditService", assetAuditService);
        ReflectionTestUtils.setField(assetService, "vulnerabilityRepository", assetVulnRepository);

        User admin = new User();
        admin.setId(1L);
        admin.setUsername("admin");
        admin.setFullName("管理员");
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(admin, null, Collections.emptyList()));

        AssetRequest createReq = new AssetRequest();
        createReq.setName("GW-01");
        createReq.setIpAddress("10.0.0.1");
        createReq.setType(Asset.AssetType.NETWORK_DEVICE);
        createReq.setStatus(Asset.Status.ACTIVE);
        when(assetRepository.findByIpAddressAndDeletedFalse("10.0.0.1")).thenReturn(Optional.empty());
        when(assetRepository.save(any(Asset.class))).thenAnswer(inv -> {
            Asset a = inv.getArgument(0);
            a.setId(7L);
            return a;
        });

        assetService.createAsset(createReq);
        verify(assetAuditService, times(1)).logAsset(
                eq(admin), eq("ASSET_CREATE"), eq(7L), eq("GW-01"), isNull(), isNull(), anyString());

        // 若资产下还有漏洞，删除报错且不应写入 ASSET_DELETE 审计日志
        Asset target = new Asset();
        target.setId(7L);
        target.setName("GW-01");
        target.setIpAddress("10.0.0.1");
        when(assetRepository.findByIdAndDeletedFalse(7L)).thenReturn(Optional.of(target));
        when(assetVulnRepository.countByAssetIdAndDeletedFalse(7L)).thenReturn(3L);

        assertThrows(RuntimeException.class, () -> assetService.deleteAsset(7L));
        verify(assetAuditService, never()).logAsset(any(), eq("ASSET_DELETE"), any(), any(), any(), any(), any());

        // 清空漏洞后删除成功，且审计记录真实操作人 admin
        when(assetVulnRepository.countByAssetIdAndDeletedFalse(7L)).thenReturn(0L);
        assetService.deleteAsset(7L);
        verify(assetAuditService, times(1)).logAsset(
                eq(admin), eq("ASSET_DELETE"), eq(7L), eq("GW-01"), isNull(), isNull(), anyString());
    }

    @Test
    void b7_baselineCheckControllerPathHasNoDuplicateApiPrefix() {
        RequestMapping rm = BaselineCheckController.class.getAnnotation(RequestMapping.class);
        assertNotNull(rm);
        assertArrayEquals(new String[]{"/baseline"}, rm.value());
    }
}
