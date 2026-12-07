package com.kkumi.ops;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.Map;

@Slf4j
@Component
public class SlackClient {
    // 스케줄러 스레드는 2개 뿐이라 Slack이 느리면 시세 같은 다른 @Scheduled 작업이 밀리기 때문에
    // 타임아웃 시간을 짧게 가져감
    private static final int CONNECT_TIMEOUT_MS = 3_000;
    private static final int READ_TIMEOUT_MS = 5_000;
    // 에러 메세지에 "나 줄바꿈이 섞여 있으면 조립한 JSON은 깨질 수도 있어서 JsonMapper가 이스케이프를 대신 해줌
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private final RestClient restClient;
    private final SlackProperties properties;

    public SlackClient (SlackProperties properties) {
        // HttpClient 생성
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(CONNECT_TIMEOUT_MS);
        factory.setReadTimeout(READ_TIMEOUT_MS);
        this.restClient = RestClient.builder().requestFactory(factory).build();
        this.properties = properties;
    }

    public void sendError(String text) {
        send(properties.webhookError(), text);
    }

    private void send(String webhookUrl, String text) {
        if(webhookUrl== null || webhookUrl.isBlank()) {
            log.debug("Slack Webhook 미설정, 전송 생략");
            return;
        }
        // ("text", 문장)을 {"text":"..."} JSON 문자열로 바꾸고 UTF-8로 바꿔서 한글이 안깨지게 해서 보냄
        byte[] body = MAPPER.writeValueAsString(Map.of("text", text)).getBytes(StandardCharsets.UTF_8);
        try {
            restClient.post()
                    .uri(webhookUrl)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException e) {
            // 로그 전체를 찍었을 때 메세지 안에 요청 URL이 그대로 들어있어 Webhook URL이 로그 파일에 그대로 남을 수가 있어서
            // getSimpleName으로 예외 종류 이름만 찍음
            log.warn("Slack 전송 실패: {}", e.getClass().getSimpleName());
        }
    }
}
