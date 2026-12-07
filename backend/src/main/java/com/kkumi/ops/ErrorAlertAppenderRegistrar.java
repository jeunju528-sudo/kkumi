package com.kkumi.ops;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
// logback의 출구 목록에 내 Appender 등록
public class ErrorAlertAppenderRegistrar {

    private static final String APPENDER_NAME = "OPS_ERROR_ALERT";

    private final ErrorAlertBuffer buffer;

    // 서버가 다 뜨면 이 메서드가 한 번 불려짐. 빈이 전부 만들어지고 로그 설정도 끝난 후라 안전한 시점
    @EventListener(ApplicationReadyEvent.class)
    public void register() {
        // SLF4J(로그 인터페이스) LogBack(실제 구현체) 본체를 꺼냄
        // appender를 붙이는건 Logback 전용 기능이라 SLF4J 인터페이스로는 안되서
        // Logback 타입으로 형변환함
        LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
        Logger rootLogger = context.getLogger(Logger.ROOT_LOGGER_NAME);
        // 이미 우리 Appender가 붙어 있으면 다시 안 붙임 (중복 집계 방지)
        if (rootLogger.getAppender(APPENDER_NAME) != null) {
            return;
        }
        // UnsynchronizedAppenderBase 상속으로 Logback Appender가 됨
        // setContext, setName, start는 logback규칙
        ErrorLogAppender appender = new ErrorLogAppender(buffer);
        appender.setContext(context);
        appender.setName(APPENDER_NAME);
        appender.start(); // start를 안부르면 logback이 시작안된 appender로 보고 로그를 넘겨주지 않음
        rootLogger.addAppender(appender); // root로거에 출력 하나 끼움, 이제 내 appender에도 로그가 전달됨
        log.info("에러 알림 수집 시작");
    }

}
