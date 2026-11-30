package com.vulnark.controller;

import com.vulnark.common.ApiResponse;
import com.vulnark.dto.LoginRequest;
import com.vulnark.dto.LoginResponse;
import com.vulnark.dto.RegisterRequest;
import com.vulnark.entity.User;
import com.vulnark.service.SystemConfigService;
import com.vulnark.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import jakarta.validation.Valid;
import java.util.Map;

@Tag(name = "认证管理", description = "用户认证相关接口")
@RestController
@RequestMapping("/auth")
public class AuthController {
    
    @Autowired
    private UserService userService;

    @Autowired
    private SystemConfigService systemConfigService;
    
    @Operation(summary = "用户登录")
    @PostMapping("/login")
    public ApiResponse<LoginResponse> login(@Valid @RequestBody LoginRequest request) {
        try {
            LoginResponse response = userService.login(request);
            return ApiResponse.success("登录成功", response);
        } catch (Exception e) {
            return ApiResponse.error(e.getMessage());
        }
    }

    @Operation(summary = "查询是否开放公开注册")
    @GetMapping("/register-status")
    public ApiResponse<Map<String, Boolean>> registerStatus() {
        return ApiResponse.success("获取成功", Map.of("registerEnabled", systemConfigService.isRegisterEnabled()));
    }
    
    @Operation(summary = "用户注册")
    @PostMapping("/register")
    public ResponseEntity<ApiResponse<User>> register(@Valid @RequestBody RegisterRequest request) {
        if (!systemConfigService.isRegisterEnabled()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiResponse.error(403, "当前系统已关闭公开注册，请联系管理员创建账号"));
        }
        try {
            User user = userService.register(request);
            return ResponseEntity.ok(ApiResponse.success("注册成功", user));
        } catch (Exception e) {
            return ResponseEntity.ok(ApiResponse.error(e.getMessage()));
        }
    }
    
    @Operation(summary = "获取当前用户信息")
    @GetMapping("/me")
    public ApiResponse<User> getCurrentUser() {
        try {
            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            if (authentication != null && authentication.getPrincipal() instanceof User) {
                User user = (User) authentication.getPrincipal();
                return ApiResponse.success("获取用户信息成功", user);
            }
            return ApiResponse.unauthorized();
        } catch (Exception e) {
            return ApiResponse.error(e.getMessage());
        }
    }
    
    @Operation(summary = "更新本人资料", description = "个人设置：修改姓名/邮箱/电话")
    @PutMapping("/profile")
    public ApiResponse<User> updateOwnProfile(@RequestBody Map<String, String> request) {
        try {
            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            if (authentication == null || !(authentication.getPrincipal() instanceof User)) {
                return ApiResponse.unauthorized();
            }
            User current = (User) authentication.getPrincipal();
            User user = userService.updateOwnProfile(
                    current.getUsername(),
                    request.get("fullName"),
                    request.get("email"),
                    request.get("phone"));
            return ApiResponse.success("资料更新成功", user);
        } catch (Exception e) {
            return ApiResponse.error(e.getMessage());
        }
    }

    @Operation(summary = "修改本人密码", description = "个人设置：需提供旧密码")
    @PutMapping("/profile/password")
    public ApiResponse<Void> changeOwnPassword(@RequestBody Map<String, String> request) {
        try {
            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            if (authentication == null || !(authentication.getPrincipal() instanceof User)) {
                return ApiResponse.unauthorized();
            }
            User current = (User) authentication.getPrincipal();
            userService.changeOwnPassword(
                    current.getUsername(),
                    request.get("oldPassword"),
                    request.get("newPassword"));
            return ApiResponse.success("密码修改成功", null);
        } catch (Exception e) {
            return ApiResponse.error(e.getMessage());
        }
    }

    @Operation(summary = "用户登出")
    @PostMapping("/logout")
    public ApiResponse<String> logout() {
        // JWT是无状态的，客户端删除token即可
        return ApiResponse.success("登出成功");
    }
}
