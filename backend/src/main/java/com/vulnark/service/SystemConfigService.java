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
     * 若密码为掩码占位符，仅在服务器/端口/用户名与已保存配置一致时才回填数据库密码，防止凭据被转发至外部主机。
     */
    public void sendTestMail(Map<String, String> smtp, String to) {
        String host = smtp.getOrDefault("smtp.host", "").trim();
        String portStr = smtp.getOrDefault("smtp.port", "587").trim();
        String username = smtp.getOrDefault("smtp.username", "").trim();
        String password = resolveTestSmtpPassword(host, portStr, username, smtp.getOrDefault("smtp.password", ""));

        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        sender.setHost(host);
        sender.setPort(Integer.parseInt(portStr));
        sender.setUsername(username);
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

    /**
     * 解析测试邮件密码：当提交值为掩码时，仅在 host/port/username 与库中配置完全一致时回填真实密码，
     * 避免已保存的 SMTP 密码通过修改目标 host 被外泄。
     */
    String resolveTestSmtpPassword(String host, String portStr, String username, String submittedPassword) {
        if (!SECRET_MASK.equals(submittedPassword)) {
            return submittedPassword;
        }
        String savedHost = getRawConfig("smtp.host").trim();
        String savedPort = getRawConfig("smtp.port").trim();
        String savedUser = getRawConfig("smtp.username").trim();
        if (!savedHost.equals(host) || !savedPort.equals(portStr) || !savedUser.equals(username)) {
            throw new IllegalArgumentException("修改 SMTP 服务器、端口或用户名后，请重新输入密码再测试");
        }
        return getRawConfig("smtp.password");
    }

    private String getRawConfig(String key) {
        return systemConfigRepository.findByConfigKey(key)
                .map(SystemConfig::getConfigValue)
                .orElse("");
    }

    private String maskIfSensitive(String key, String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        return SENSITIVE_KEYS.contains(key) ? SECRET_MASK : value;
    }
}
