package com.kkumi.ops;

import com.kkumi.ops.ErrorAlertBuffer.ErrorGroup;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class ErrorAlertScheduler {

    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.of("Asia/Seoul"));
    private static final int MAX_LINES = 10;
    private static final String APP_PACKAGE_PREFIX = "com.kkumi.";

    private final ErrorAlertBuffer buffer;
    private final SlackClient slackClient;
    
    // 끝나고 1분 뒤에 다시 실행, :1m은 yaml에 값이 없을 때 쓰는 기본 값
    // initialDelayString : 바로 시작하는게 아니라 1분 기다렸다가 시작!
    @Scheduled(fixedDelayString = "${ops-alert.interval:1m}", initialDelayString = "${ops-alert.interval:1m}")
    public void sendAlerts() {
        try {
            List<ErrorGroup> groups = buffer.drain();
            if (groups.isEmpty()) {
                return;
            }
            slackClient.sendError(toMessage(groups));
        } catch (RuntimeException e) {
            // 예외가 밖으로 나가면 Spring이 ERROR로 찍어 다시 수집됨 → 여기서 잡고 WARN
            log.warn("에러 알림 전송 실패: {}", e.getMessage());
        }
    }

    String toMessage(List<ErrorGroup> groups) {
        List<ErrorGroup> sorted = groups.stream()
                .sorted(Comparator.comparingInt(ErrorGroup::count).reversed())
                .toList();
        int total = sorted.stream().mapToInt(ErrorGroup::count).sum();

        StringBuilder message = new StringBuilder();
        message.append(":rotating_light: 에러 ").append(sorted.size()).append("종류 ")
                .append(total).append("건\n");

        for (ErrorGroup group : sorted.stream().limit(MAX_LINES).toList()) {
            message.append("• `").append(shortType(group.type())).append("` @ ")
                    .append(group.location().replace(APP_PACKAGE_PREFIX, "")) // com.kkumi.는 떼고 패키지끝.클래스명.메서드 로 남김
                    .append(" ").append(group.count()).append("건 (")
                    .append(TIME_FORMAT.format(group.firstAt())).append("~")
                    .append(TIME_FORMAT.format(group.lastAt())).append(")\n")
                    .append("> ").append(escape(group.firstMessage())).append("\n");
        }
        if (sorted.size() > MAX_LINES) {
            message.append("외 ").append(sorted.size() - MAX_LINES).append("종류\n");
        }
        return message.toString();
    }

    private String shortType(String type) {
        // org.springframework.dao.DataAccessException → DataAccessException. 패키지를 떼고 이름만 사용
        return type.substring(type.lastIndexOf(".") + 1);
    }

    private String escape(String text) {
        if(text == null) {
            return "(메세지 없음)";
        }
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }


}
