package com.vulnark.security;

import com.vulnark.common.ApiResponse;
import com.vulnark.config.SecurityConfig;
import com.vulnark.controller.AssetController;
import com.vulnark.controller.AuthController;
import com.vulnark.controller.BaselineCheckController;
import com.vulnark.controller.HealthController;
import com.vulnark.controller.VulnerabilityController;
import com.vulnark.dto.RegisterRequest;
import com.vulnark.dto.VulnerabilityQueryRequest;
import com.vulnark.entity.SystemConfig;
import com.vulnark.entity.User;
import com.vulnark.repository.SystemConfigRepository;
import com.vulnark.repository.VulnerabilityRepository;
import com.vulnark.service.DTrackSyncService;
import com.vulnark.service.SystemConfigService;
import com.vulnark.service.UserService;
import com.vulnark.service.VulnerabilityService;
import com.vulnark.service.VulnerabilityStatusChangeService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.*;

/**
 * 方案 A（P0 安全加固）核心回归测试：覆盖 A1–A6 权限边界、注册开关、凭据脱敏、邮件转义与 CORS/健康检查
 */
@ExtendWith(MockitoExtension.class)
class SecurityHardeningTest {

    @Mock
    private SystemConfigRepository systemConfigRepository;

    @InjectMocks
    private SystemConfigService systemConfigService;

    @Mock
    private UserService userService;

    @Mock
    private SystemConfigService mockSystemConfigService;

    @InjectMocks
    private AuthController authController;

    @Mock
    private VulnerabilityRepository vulnerabilityRepository;

    @InjectMocks
    private VulnerabilityService vulnerabilityService;

    @Test
    void assetControllerWriteEndpointsRequireExpectedRoles() throws Exception {
        // 写接口：ADMIN / MANAGER / ANALYST
        String[] writeMethods = {
                "createAsset", "updateAsset", "updateAssetStatus",
                "updateAssetRiskScore", "updateAssetScanTime", "updateAssetStatistics", "importAssets"
        };
        for (String name : writeMethods) {
            Method m = findMethodByName(AssetController.class, name);
            PreAuthorize pa = m.getAnnotation(PreAuthorize.class);
            assertNotNull(pa, "AssetController." + name + " 必须配置 @PreAuthorize");
            assertTrue(pa.value().contains("ADMIN") && pa.value().contains("MANAGER") && pa.value().contains("ANALYST"),
                    "AssetController." + name + " 应允许 ADMIN/MANAGER/ANALYST");
            assertFalse(pa.value().contains("VIEWER"), "AssetController." + name + " 不应允许 VIEWER");
        }

        // 删除接口：仅 ADMIN
        for (String name : List.of("deleteAsset", "batchDeleteAssets")) {
            Method m = findMethodByName(AssetController.class, name);
            PreAuthorize pa = m.getAnnotation(PreAuthorize.class);
            assertNotNull(pa, "AssetController." + name + " 必须配置 @PreAuthorize");
            assertEquals("hasRole('ADMIN')", pa.value());
        }

        // 读接口不加写角色限制（VIEWER 可读）
        assertNull(findMethodByName(AssetController.class, "getAssets").getAnnotation(PreAuthorize.class));
        assertNull(findMethodByName(AssetController.class, "getAllAssets").getAnnotation(PreAuthorize.class));
    }

    @Test
    void baselineCheckControllerWriteEndpointsRequireExpectedRoles() {
        for (String name : List.of("createBaselineCheck", "startBaselineCheck", "stopBaselineCheck")) {
            Method m = findMethodByName(BaselineCheckController.class, name);
            PreAuthorize pa = m.getAnnotation(PreAuthorize.class);
            assertNotNull(pa, "BaselineCheckController." + name + " 必须配置 @PreAuthorize");
            assertTrue(pa.value().contains("ADMIN") && pa.value().contains("MANAGER"));
            assertFalse(pa.value().contains("VIEWER"));
        }
        PreAuthorize delPa = findMethodByName(BaselineCheckController.class, "deleteBaselineCheck")
                .getAnnotation(PreAuthorize.class);
        assertNotNull(delPa);
        assertEquals("hasRole('ADMIN')", delPa.value());
    }

    @Test
    void vulnerabilityTestEndpointRemovedAndViewerBlockedFromStatusMutation() {
        boolean hasTestEndpoint = Arrays.stream(VulnerabilityController.class.getDeclaredMethods())
                .anyMatch(m -> "testCreateVulnerability".equals(m.getName()));
        assertFalse(hasTestEndpoint, "遗留测试端点 testCreateVulnerability 必须已移除");

        Method updateStatus = findMethodByName(VulnerabilityController.class, "updateVulnerabilityStatus");
        PreAuthorize pa = updateStatus.getAnnotation(PreAuthorize.class);
        assertNotNull(pa);
        assertFalse(pa.value().contains("VIEWER"), "VIEWER 应为纯只读，不能调用状态变更接口");
    }

    @Test
    void viewerHasGlobalReadOnlyVisibilityOnVulnerabilities() {
        User viewer = new User();
        viewer.setId(99L);
        viewer.setRole(User.Role.VIEWER);

        VulnerabilityQueryRequest req = new VulnerabilityQueryRequest();
        req.setPage(0);
        req.setSize(10);
        req.setSortBy("severity,createdTime");
        req.setSortDir("desc");

        when(vulnerabilityRepository.findByConditions(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any(), any(), any(), any(), anyBoolean(), anyBoolean(), any()))
                .thenReturn(Page.empty());

        vulnerabilityService.getVulnerabilities(req, viewer);

        // 不应把 VIEWER 的查询强行限定为仅本人 assigneeId
        assertNull(req.getAssigneeId());

        VulnerabilityStatusChangeService statusChangeService = new VulnerabilityStatusChangeService();
        User manager = new User();
        manager.setRole(User.Role.MANAGER);
        assertTrue(statusChangeService.canDirectlyUpdateStatus(manager));
        assertFalse(statusChangeService.canDirectlyUpdateStatus(viewer));
    }

    @Test
    void registerEndpointBlockedWhenDisabledAndAllowedWhenEnabled() {
        RegisterRequest req = new RegisterRequest();
        req.setUsername("newuser");
        req.setEmail("newuser@example.com");
        req.setPassword("Pass123456");

        when(mockSystemConfigService.isRegisterEnabled()).thenReturn(false);
        ResponseEntity<ApiResponse<User>> forbiddenResp = authController.register(req);
        assertEquals(HttpStatus.FORBIDDEN, forbiddenResp.getStatusCode());
        assertNotNull(forbiddenResp.getBody());
        assertEquals(403, forbiddenResp.getBody().getCode());
        verify(userService, never()).register(any());

        ApiResponse<Map<String, Boolean>> statusOff = authController.registerStatus();
        assertEquals(Boolean.FALSE, statusOff.getData().get("registerEnabled"));

        User created = new User();
        created.setUsername("newuser");
        when(mockSystemConfigService.isRegisterEnabled()).thenReturn(true);
        when(userService.register(req)).thenReturn(created);
        ResponseEntity<ApiResponse<User>> okResp = authController.register(req);
        assertEquals(HttpStatus.OK, okResp.getStatusCode());
        assertNotNull(okResp.getBody());
        assertEquals(200, okResp.getBody().getCode());
        verify(userService, times(1)).register(req);
    }

    @Test
    void systemConfigsMaskSensitiveKeysAndPreserveOnMaskedSave() {
        SystemConfig smtpPwd = new SystemConfig("smtp.password", "real-smtp-secret", "SMTP 密码", "email");
        SystemConfig dtKey = new SystemConfig("dtrack.api_key", "odt_real_key_123", "API Key", "dtrack");
        SystemConfig emptyPwd = new SystemConfig("smtp.host", "smtp.example.com", "SMTP 服务器", "email");
        SystemConfig regCfg = new SystemConfig("auth.register_enabled", "false", "注册开关", "general");

        when(systemConfigRepository.findAllByOrderByCategoryAscConfigKeyAsc())
                .thenReturn(List.of(regCfg, emptyPwd, smtpPwd, dtKey));

        Map<String, Map<String, String>> grouped = systemConfigService.getAllGrouped();
        assertEquals(SystemConfigService.SECRET_MASK, grouped.get("email").get("smtp.password"));
        assertEquals("smtp.example.com", grouped.get("email").get("smtp.host"));
        assertEquals(SystemConfigService.SECRET_MASK, grouped.get("dtrack").get("dtrack.api_key"));
        assertEquals("false", grouped.get("general").get("auth.register_enabled"));

        // 提交掩码占位符时不覆盖数据库原值，提交普通字段正常更新
        when(systemConfigRepository.findByConfigKey("smtp.password")).thenReturn(Optional.of(smtpPwd));
        when(systemConfigRepository.findByConfigKey("smtp.host")).thenReturn(Optional.of(emptyPwd));
        systemConfigService.saveBatch(Map.of(
                "smtp.password", SystemConfigService.SECRET_MASK,
                "smtp.host", "smtp2.example.com"
        ));

        ArgumentCaptor<SystemConfig> savedCaptor = ArgumentCaptor.forClass(SystemConfig.class);
        verify(systemConfigRepository, times(1)).save(savedCaptor.capture());
        assertEquals("smtp.host", savedCaptor.getValue().getConfigKey());
        assertEquals("smtp2.example.com", savedCaptor.getValue().getConfigValue());
        assertEquals("real-smtp-secret", smtpPwd.getConfigValue());

        // 注册开关读取默认 false
        when(systemConfigRepository.findByConfigKey("auth.register_enabled")).thenReturn(Optional.of(regCfg));
        assertFalse(systemConfigService.isRegisterEnabled());
    }

    @Test
    void syncEmailHtmlEscapeAndCorsAndHealthEndpointWorkAsExpected() throws Exception {
        // 通过反射调用包级静态方法验证 HTML 转义
        Method escapeHtml = DTrackSyncService.class.getDeclaredMethod("escapeHtml", Object.class);
        escapeHtml.setAccessible(true);
        String escaped = (String) escapeHtml.invoke(null, "<script>alert('xss')</script> & a>b");
        assertFalse(escaped.contains("<script>"));
        assertTrue(escaped.contains("&lt;script&gt;"));
        assertTrue(escaped.contains("&amp;"));
        assertEquals("-", escapeHtml.invoke(null, new Object[]{null}));

        // CORS 不再包含全局通配符 "*"
        SecurityConfig securityConfig = new SecurityConfig();
        ReflectionTestUtils.setField(securityConfig, "corsAllowedOrigins",
                "http://localhost:*, https://sec.example.com");
        CorsConfigurationSource source = securityConfig.corsConfigurationSource();
        CorsConfiguration cors = source.getCorsConfiguration(new MockHttpServletRequest("POST", "/api/auth/login"));
        assertNotNull(cors);
        assertNotNull(cors.getAllowedOriginPatterns());
        assertFalse(cors.getAllowedOriginPatterns().contains("*"));
        assertEquals(List.of("http://localhost:*", "https://sec.example.com"), cors.getAllowedOriginPatterns());

        // HealthController 返回 200 UP
        HealthController healthController = new HealthController();
        ApiResponse<Map<String, String>> health = healthController.health();
        assertEquals(200, health.getCode());
        assertEquals("UP", health.getData().get("status"));
    }

    private static Method findMethodByName(Class<?> clazz, String name) {
        return Arrays.stream(clazz.getDeclaredMethods())
                .filter(m -> m.getName().equals(name))
                .findFirst()
                .orElseThrow(() -> new AssertionError("未找到方法: " + clazz.getSimpleName() + "." + name));
    }
}
