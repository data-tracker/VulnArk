package com.vulnark.security;

import com.vulnark.common.ApiResponse;
import com.vulnark.controller.DashboardController;
import com.vulnark.controller.ProjectController;
import com.vulnark.controller.ScanController;
import com.vulnark.controller.UserManagementController;
import com.vulnark.controller.VulnerabilityController;
import com.vulnark.controller.VulnerabilityStatusChangeController;
import com.vulnark.dto.VulnerabilityQueryRequest;
import com.vulnark.entity.SystemConfig;
import com.vulnark.entity.User;
import com.vulnark.entity.Vulnerability;
import com.vulnark.entity.VulnerabilityStatusChange;
import com.vulnark.repository.SystemConfigRepository;
import com.vulnark.repository.UserRepository;
import com.vulnark.repository.VulnerabilityRepository;
import com.vulnark.service.SystemConfigService;
import com.vulnark.service.UserManagementService;
import com.vulnark.service.UserService;
import com.vulnark.service.VulnerabilityService;
import com.vulnark.service.VulnerabilityStatusChangeService;
import com.vulnark.util.SecurityUtils;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationContext;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.bind.annotation.CrossOrigin;

import java.lang.reflect.Method;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * 方案 C（安全收口 + 导出参数补齐）单元测试
 */
@ExtendWith(MockitoExtension.class)
class PlanCSecurityTest {

    @Mock
    private JwtTokenProvider tokenProvider;
    @Mock
    private ApplicationContext applicationContext;
    @Mock
    private UserService userService;
    @Mock
    private UserRepository userRepository;
    @Mock
    private SystemConfigRepository systemConfigRepository;
    @Mock
    private VulnerabilityStatusChangeService statusChangeService;
    @Mock
    private UserManagementService userManagementService;
    @Mock
    private VulnerabilityRepository vulnerabilityRepository;
    @Mock
    private VulnerabilityService mockedVulnerabilityService;

    @InjectMocks
    private SystemConfigService systemConfigService;
    @InjectMocks
    private VulnerabilityStatusChangeController statusChangeController;
    @InjectMocks
    private UserManagementController userManagementController;
    @InjectMocks
    private VulnerabilityService vulnerabilityService;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void jwtFilterBlocksInactiveAndLockedUsersAndAllowsActiveUser() throws Exception {
        JwtAuthenticationFilter filter = new JwtAuthenticationFilter(tokenProvider, applicationContext);
        when(tokenProvider.validateToken("valid-jwt")).thenReturn(true);
        when(tokenProvider.getUsernameFromToken("valid-jwt")).thenReturn("alice");
        when(applicationContext.getBean(UserService.class)).thenReturn(userService);

        // 1. INACTIVE 用户禁止建立认证上下文
        User inactive = new User();
        inactive.setId(10L);
        inactive.setUsername("alice");
        inactive.setRole(User.Role.ANALYST);
        inactive.setStatus(User.Status.INACTIVE);
        when(userService.findByUsername("alice")).thenReturn(Optional.of(inactive));

        MockHttpServletRequest req1 = new MockHttpServletRequest();
        req1.addHeader("Authorization", "Bearer valid-jwt");
        filter.doFilter(req1, new MockHttpServletResponse(), mock(FilterChain.class));
        assertNull(SecurityContextHolder.getContext().getAuthentication());

        // 2. LOCKED 用户禁止建立认证上下文
        User locked = new User();
        locked.setId(10L);
        locked.setUsername("alice");
        locked.setRole(User.Role.ANALYST);
        locked.setStatus(User.Status.LOCKED);
        when(userService.findByUsername("alice")).thenReturn(Optional.of(locked));

        MockHttpServletRequest req2 = new MockHttpServletRequest();
        req2.addHeader("Authorization", "Bearer valid-jwt");
        filter.doFilter(req2, new MockHttpServletResponse(), mock(FilterChain.class));
        assertNull(SecurityContextHolder.getContext().getAuthentication());

        // 3. ACTIVE 用户正常放行并写入认证上下文
        User active = new User();
        active.setId(10L);
        active.setUsername("alice");
        active.setRole(User.Role.ANALYST);
        active.setStatus(User.Status.ACTIVE);
        active.setLastActiveAt(LocalDateTime.now());
        when(userService.findByUsername("alice")).thenReturn(Optional.of(active));

        MockHttpServletRequest req3 = new MockHttpServletRequest();
        req3.addHeader("Authorization", "Bearer valid-jwt");
        filter.doFilter(req3, new MockHttpServletResponse(), mock(FilterChain.class));
        assertNotNull(SecurityContextHolder.getContext().getAuthentication());
        assertEquals(active, SecurityContextHolder.getContext().getAuthentication().getPrincipal());
    }

    @Test
    void legacyControllersDoNotBypassCorsAndDashboardRefreshIsProtected() throws Exception {
        assertNull(ProjectController.class.getAnnotation(CrossOrigin.class),
                "ProjectController 不应再保留 @CrossOrigin(\"*\")");
        assertNull(ScanController.class.getAnnotation(CrossOrigin.class),
                "ScanController 不应再保留 @CrossOrigin(\"*\")");

        Method refresh = DashboardController.class.getMethod("refreshDashboardData");
        PreAuthorize pre = refresh.getAnnotation(PreAuthorize.class);
        assertNotNull(pre, "POST /dashboard/refresh 必须声明 @PreAuthorize");
        assertTrue(pre.value().contains("ADMIN") && pre.value().contains("MANAGER") && pre.value().contains("ANALYST"));
    }

    @Test
    void statusChangeDetailBlocksViewerIdorAndAllowsRequesterOrAnalyst() {
        VulnerabilityStatusChange change = new VulnerabilityStatusChange();
        change.setId(100L);
        change.setRequesterId(20L);
        when(statusChangeService.getStatusChangeById(100L)).thenReturn(change);

        // 其他 VIEWER 访问 -> 拒绝 403
        User otherViewer = new User();
        otherViewer.setId(21L);
        otherViewer.setRole(User.Role.VIEWER);
        ApiResponse<VulnerabilityStatusChange> denied = statusChangeController.getStatusChangeDetail(100L, otherViewer);
        assertEquals(403, denied.getCode());
        assertNull(denied.getData());

        // 本人 VIEWER 访问 -> 放行
        User ownerViewer = new User();
        ownerViewer.setId(20L);
        ownerViewer.setRole(User.Role.VIEWER);
        ApiResponse<VulnerabilityStatusChange> selfOk = statusChangeController.getStatusChangeDetail(100L, ownerViewer);
        assertEquals(200, selfOk.getCode());
        assertSame(change, selfOk.getData());

        // ANALYST 访问 -> 放行
        User analyst = new User();
        analyst.setId(30L);
        analyst.setRole(User.Role.ANALYST);
        ApiResponse<VulnerabilityStatusChange> analystOk = statusChangeController.getStatusChangeDetail(100L, analyst);
        assertEquals(200, analystOk.getCode());
        assertSame(change, analystOk.getData());
    }

    @Test
    void smtpTestRejectsMaskedPasswordWhenHostPortOrUserChanged() throws Exception {
        when(systemConfigRepository.findByConfigKey("smtp.host"))
                .thenReturn(Optional.of(new SystemConfig("smtp.host", "smtp.corp.local", "", "email")));
        when(systemConfigRepository.findByConfigKey("smtp.port"))
                .thenReturn(Optional.of(new SystemConfig("smtp.port", "465", "", "email")));
        when(systemConfigRepository.findByConfigKey("smtp.username"))
                .thenReturn(Optional.of(new SystemConfig("smtp.username", "sec@corp.local", "", "email")));
        lenient().when(systemConfigRepository.findByConfigKey("smtp.password"))
                .thenReturn(Optional.of(new SystemConfig("smtp.password", "super-secret", "", "email")));

        Method resolve = SystemConfigService.class.getDeclaredMethod(
                "resolveTestSmtpPassword", String.class, String.class, String.class, String.class);
        resolve.setAccessible(true);

        // 配置未变更：允许回填真实密码
        String resolved = (String) resolve.invoke(
                systemConfigService, "smtp.corp.local", "465", "sec@corp.local", SystemConfigService.SECRET_MASK);
        assertEquals("super-secret", resolved);

        // 修改了 host 仍传掩码：拒绝外发真实密码
        Exception hostErr = assertThrows(Exception.class, () -> resolve.invoke(
                systemConfigService, "evil.attacker.invalid", "465", "sec@corp.local", SystemConfigService.SECRET_MASK));
        assertInstanceOf(IllegalArgumentException.class, hostErr.getCause());

        // 修改了 port 仍传掩码：拒绝
        Exception portErr = assertThrows(Exception.class, () -> resolve.invoke(
                systemConfigService, "smtp.corp.local", "2525", "sec@corp.local", SystemConfigService.SECRET_MASK));
        assertInstanceOf(IllegalArgumentException.class, portErr.getCause());

        // 修改了 username 仍传掩码：拒绝
        Exception userErr = assertThrows(Exception.class, () -> resolve.invoke(
                systemConfigService, "smtp.corp.local", "465", "other@corp.local", SystemConfigService.SECRET_MASK));
        assertInstanceOf(IllegalArgumentException.class, userErr.getCause());

        // 明确传入新密码：直接返回新密码
        String newPwd = (String) resolve.invoke(
                systemConfigService, "smtp2.corp.local", "587", "new@corp.local", "new-password-123");
        assertEquals("new-password-123", newPwd);
    }

    @Test
    void securityUtilsReturnsRealUserIdAndNullWhenUnauthenticated() {
        SecurityContextHolder.clearContext();
        assertNull(SecurityUtils.getCurrentUserId());
        assertNull(SecurityUtils.getCurrentUsername());

        User user = new User();
        user.setId(42L);
        user.setUsername("bob");
        user.setRole(User.Role.ANALYST);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        user, null, Collections.singletonList(new SimpleGrantedAuthority("ROLE_ANALYST")))
        );

        assertEquals(42L, SecurityUtils.getCurrentUserId());
        assertEquals("bob", SecurityUtils.getCurrentUsername());
    }

    @Test
    void resetUserPasswordRejectsShortPasswords() {
        ApiResponse<User> resp = userManagementController.resetUserPassword(2L, Map.of("password", "12345"));
        assertNotEquals(200, resp.getCode());
        verify(userManagementService, never()).resetUserPassword(any(), any());
    }

    @Test
    void exportVulnerabilitiesHonorsKeywordAndExtendedFilters() {
        VulnerabilityController controller = new VulnerabilityController();
        ReflectionTestUtils.setField(controller, "vulnerabilityService", mockedVulnerabilityService);
        when(mockedVulnerabilityService.exportVulnerabilities(any())).thenReturn(List.of());

        User currentUser = new User();
        currentUser.setId(1L);
        currentUser.setUsername("admin");
        currentUser.setRole(User.Role.ADMIN);

        controller.exportVulnerabilities(
                null, "CRITICAL,HIGH", null, null, null, null,
                null, null, null, null, null, null, null,
                "openssl", "SCA,PENTEST", "SEC-101", "libssl",
                null, null, currentUser
        );

        ArgumentCaptor<VulnerabilityQueryRequest> captor = ArgumentCaptor.forClass(VulnerabilityQueryRequest.class);
        verify(mockedVulnerabilityService).exportVulnerabilities(captor.capture());
        VulnerabilityQueryRequest captured = captor.getValue();
        assertEquals("openssl", captured.getKeyword());
        assertEquals(List.of("SCA", "PENTEST"), captured.getDiscoveryChannels());
        assertEquals("SEC-101", captured.getTicketKey());
        assertEquals("libssl", captured.getComponentName());

        // Service 层带 keyword 时走全文搜索
        Vulnerability v = new Vulnerability();
        v.setId(7L);
        when(vulnerabilityRepository.searchByKeyword(eq("openssl"), eq(Pageable.unpaged())))
                .thenReturn(new PageImpl<>(List.of(v)));
        List<Vulnerability> exported = vulnerabilityService.exportVulnerabilities(captured);
        assertEquals(1, exported.size());
        assertEquals(7L, exported.get(0).getId());
    }
}
