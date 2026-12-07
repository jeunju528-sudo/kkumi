package com.kkumi.ops;

import org.springframework.boot.context.properties.ConfigurationProperties;
// yaml의 external.slack.webhook-error 값을 받음
// BackendApplication에 @ConfigurationPropertiesScan에서 읽힘
@ConfigurationProperties(prefix = "external.slack")
public record SlackProperties(String webhookError) {
}
