package com.kkumi.ops;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.classic.spi.StackTraceElementProxy;
import ch.qos.logback.core.UnsynchronizedAppenderBase;
import lombok.RequiredArgsConstructor;

import java.time.Instant;

/*
 * 로거는 클래스마다 하나씩 있고, 이름이 패키지 모양(예. com.kkumi.trade.TradeService)으로 되어있음
 * 맨 꼭대기 조상 = Root 로거
 * Root
 *  ㄴ com.kkumi.trade.TradeService (우리 코드)
 *  ㄴ org.hibernate.SQL (SQL 로그)
 *  ㄴ org.apache.kafka.. (Kafka 로그)
 * 어느 로거에서 찍은 로그든 위로 올라가서 Root에 붙은 Appender까지 전달됨
 * 그래서 Root로거에 붙이면 모든 로그를 전부 받을 수 있음
 * */
/*
 * 로그는 여러 스레드가 동시에 찍음, 요청 처리 스레드 여러개... 스케쥴러 2개, Kafka컨슈머 3개
 * AppenderBase는 입구 메서드 doAppend에 synchronized가 걸려있어서 한 번에 한 스레드만 통과하고 나머지는 줄을 서서 기다림
 * 우리 Appender가 필요한 건 ERROR 만 필요한데 이거는 하나를 처리할 때 검사할 수 있음
 * -> INFO와 SQL 로그도 일단 줄을 서서 들어왔다가 검사만 받고 나가게 됨 -> 우리 Appender 때문에 서버의 모든 로그가 한 줄로 서게됨
 * unsynchronizedAppenderBase는 이 줄이 없어서 여러 스레드가 동시에 들어오고, 동시에 들어와도 안전하게 처리하는 것은 직접 해야됨
 * Root 로거에 붙는 Appender라 전 로그 경로에 락이 생기지 않도록 unsynchronized를 쓰고 동시성은 concurrentHashMap 묶음에서 보장
 * */
// LogBack : 로그를 실제로 찍어주는 라이브러리 (Spring Boot에 기본으로 들어있음)
/* log.error("...") 처리 순서
 -> SLF4J (인터페이스, @slf4j가 만들어주는 log 객체)
 -> Logback (실제 구현, 로그 이벤트를 만듦)
 -> Appender 들(출구, 어디로 보낼지)
    ㄴ ConsoleAppender : 콘솔에 출력(intelij에서 보이는 것)
    ㄴ ErrorLogAppender : 메모리에 있는 Map에 넣기(ErrorAlertBuffer에서 함)
*/
@RequiredArgsConstructor
public class ErrorLogAppender extends UnsynchronizedAppenderBase<ILoggingEvent> {
    /*
     * 우리 로그 처리 순서
     * 코드 내 log.error("매수 실패", e); <- 여기서 로그 찍음
     * Logback : 로그 이벤트(ILoggingEvent) 생성
     * 등록된 Appender 마다 차례로 전달
     *  ㄴ ConsoleAppender.append(event) -> 화면에 출력
     *  ㄴ ErrorLogAppender.append(event) -> Error면 메모리에 있는 ConcurrentHashMap에 넣도록 우리가 소스를 짬
     * */
    private static final String OPS_PACKAGE = "com.kkumi.ops";
    private static final String APP_PACKAGE = "com.kkumi";
    private static final String NO_EXCEPTION_TYPE = "log.error";
    private static final int MAX_CAUSE_DEPTH = 10;

    // lombok이 컴파일 할 때 ErrorLogAppender에 final 필드를 받는 생성자를 대신 만들어줌
    /*
     * public ErrorLogAppender(ErrorAlertBuffer buffer){
     *   this.buffer = buffer;
     * }
     * */
    private final ErrorAlertBuffer buffer;

    // Appender : logback이 만든 로그 이벤트를 받아서 어딘가로 내보내는 출구 객체
    // UnsynchronizedAppenderBase = Logback이 만든 부모
    // doAppend(event) logback이 부르는 입구
    //  ㄴ append(event) : 비어있고 이거를 우리가 상속해서 채움
    @Override
    protected void append(ILoggingEvent event) {
        if (!event.getLevel().isGreaterOrEqual(Level.ERROR)) {
            return; // 에러 레벨보다 낮은 것은 return
        }
        if (event.getLoggerName().startsWith(OPS_PACKAGE)) {
            return; // ops 자기 로그 제외 (무한 반복 방지)
        }
        buffer.add(toErrorEvent(event));
    }

    private ErrorEvent toErrorEvent(ILoggingEvent event) {
        // IThrowableProxy : log.error("예외 처리", e) 에서 넘긴 예외 e를 logback이 따로 정리해 둔 사본
        // logback은 로그 이벤트를 파일이나 네트워크로 보낼 수 있음. 그래서 예외 정보를 보내기 쉬운 모양으로 복사해둠
        IThrowableProxy throwable = event.getThrowableProxy();
        String type = (throwable == null) ? NO_EXCEPTION_TYPE : throwable.getClassName();
        String location = findLocation(throwable, event.getLoggerName());
        return new ErrorEvent(type, location, toMessage(event, throwable), Instant.ofEpochMilli(event.getTimeStamp()));
    }

    private String toMessage(ILoggingEvent event, IThrowableProxy throwable) {
        if(throwable == null) {
            return event.getFormattedMessage();
        }
        IThrowableProxy root = throwable;
        for(int i=0; i < MAX_CAUSE_DEPTH && root.getCause() != null; i++){
            root = root.getCause();
        }
        return event.getFormattedMessage() + " / "
                +root.getClassName().substring(root.getClassName().lastIndexOf(".")+1)
                +": " + root.getMessage();
    }

    private String findLocation(IThrowableProxy throwable, String loggerName) {
        if (throwable == null) {
            return loggerName;
        }
        for (StackTraceElementProxy proxy : throwable.getStackTraceElementProxyArray()) {
            StackTraceElement element = proxy.getStackTraceElement();
            if (element.getClassName().startsWith(APP_PACKAGE)) {
                return stripProxySuffix(element.getClassName()) + "." + element.getMethodName();
            }
        }
        return loggerName;
    }

    private String stripProxySuffix(String className) {
        int index = className.indexOf("$$");
        return (index == -1) ? className : className.substring(0, index);
    }
}
