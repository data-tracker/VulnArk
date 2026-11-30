package com.vulnark.controller;

import com.vulnark.common.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 轻量公开健康检查端点（供 Docker HEALTHCHECK 探活，替代原公开暴露的 /v3/api-docs）
 */
@Tag(name = "健康检查", description = "服务存活探针")
@RestController
@RequestMapping("/health")
public class HealthController {

    @Operation(summary = "服务健康检查")
    @GetMapping
    public ApiResponse<Map<String, String>> health() {
        return ApiResponse.success("ok", Map.of("status", "UP"));
    }
}
