package com.vulnark.service;

import com.vulnark.entity.SystemConfig;
import com.vulnark.repository.SystemConfigRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 系统配置服务：KV 配置读写（含敏感凭据脱敏）+ SMTP 测试发送
 */
@Service
public class SystemConfigService {

    /** 敏感配置向前端返回时的统一掩码占位符（原值仍保留于数据库以兼容内部服务与周报脚本） */
    public static final String SECRET_MASK = "********";
    private static final Set<String> SENSITIVE_KEYS = Set.of("smtp.password", "dtrack.api_key");

    @Autowired
    private SystemConfigRepository systemConfigRepository;

    /**
     * 全部配置，按 category 分组（敏感字段已脱敏）
     */
    public Map<String, Map<String, String>> getAllGrouped() {
        List<SystemConfig> all = systemConfigRepository.findAllByOrderByCategoryAscConfigKeyAsc();
        return all.stream().collect(Collectors.groupingBy(
                SystemConfig::getCategory,
                Collectors.toMap(SystemConfig::getConfigKey,
                        c -> maskIfSensitive(c.getConfigKey(), c.getConfigValue()),
                        (a, b) -> b)));
    }

    /**
     * 是否允许公开自注册（默认 false）
     */
    public boolean isRegisterEnabled() {
        return systemConfigRepository.findByConfigKey("auth.register_enabled")
                .map(c -> Boolean.parseBoolean(c.getConfigValue()))
                .orElse(false);
    }

    /**
     * 批量保存配置（存在则更新值，不存在则忽略——配置项由迁移脚本定义）。
     * 敏感字段提交值为掩码占位符时保留数据库原值，防止页面保存其他配置时误覆盖密码/API Key。
     */
    @Transactional
    public void saveBatch(Map<String, String> configs) {
        configs.forEach((key, value) -> systemConfigRepository.findByConfigKey(key).ifPresent(cfg -> {
            if (SENSITIVE_KEYS.contains(key) && SECRET_MASK.equals(value)) {
                return;
            }
            cfg.setConfigValue(value == null ? "" : value);
            systemConfigRepository.save(cfg);
        }));
    }

    /**
     * 用给定 SMTP 配置发送测试邮件（不落库，验证配置可用性）。
     * 若密码为掩码占位符，自动回填数据库已保存密码。
     */
    public void sendTestMail(Map<String, String> smtp, String to) {
        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        sender.setHost(smtp.getOrDefault("smtp.host", ""));
        sender.setPort(Integer.parseInt(smtp.getOrDefault("smtp.port", "587")));
        sender.setUsername(smtp.getOrDefault("smtp.username", ""));
        String password = smtp.getOrDefault("smtp.password", "");
        if (SECRET_MASK.equals(password)) {
            password = systemConfigRepository.findByConfigKey("smtp.password")
                    .map(SystemConfig::getConfigValue)
                    .orElse("");
        }
        sender.setPassword(password);
        sender.setDefaultEncoding("UTF-8");

        Properties props = sender.getJavaMailProperties();
        boolean ssl = Boolean.parseBoolean(smtp.getOrDefault("smtp.ssl", "true"));
        props.put("mail.transport.protocol", "smtp");
        props.put("mail.smtp.auth", "true");
        props.put("mail.smtp.ssl.enable", String.valueOf(ssl));
        props.put("mail.smtp.starttls.enable", String.valueOf(!ssl));
        props.put("mail.smtp.connectiontimeout", "5000");
        props.put("mail.smtp.timeout", "10000");

        SimpleMailMessage message = new SimpleMailMessage();
        String fromAddr = smtp.getOrDefault("smtp.from", smtp.get("smtp.username"));
        String displayName = smtp.getOrDefault("smtp.display_name", "").trim();
        if (displayName.isEmpty()) {
            message.setFrom(fromAddr);
        } else {
            try {
                message.setFrom(new jakarta.mail.internet.InternetAddress(fromAddr, displayName, "UTF-8").toString());
            } catch (java.io.UnsupportedEncodingException e) {
                message.setFrom(displayName + " <" + fromAddr + ">");
            }
        }
        message.setTo(to);
        message.setSubject("VulnArk 邮件配置测试");
        message.setText("这是一封 VulnArk 系统设置的测试邮件。\n\n如果您收到此邮件，说明 SMTP 配置有效。");
        sender.send(message);
    }

    private String maskIfSensitive(String key, String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        return SENSITIVE_KEYS.contains(key) ? SECRET_MASK : value;
    }
}
