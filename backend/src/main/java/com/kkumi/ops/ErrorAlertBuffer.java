package com.kkumi.ops;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@Component
public class ErrorAlertBuffer {

    private static final int MAX_GROUPS = 100;
    private static final int MAX_MESSAGE_LENGTH = 300;

    private final ConcurrentMap<String, ErrorGroup> groups = new ConcurrentHashMap<>();

    public void add(ErrorEvent event) {
        // 그룹 100개 이상이고 처음 보는 에러면 버림 (메모리 폭주 방지)
        if (groups.size() >= MAX_GROUPS && !groups.containsKey(event.groupKey())) {
            return;
        }
        // merge(key, 새 값, 합치는 법(키가 없으면 새 값(1건)을 넣고, 있으면 plus로 합침(함수로 써야함))
        // 값을 확인하고 값을 넣거나/합치거나 하는 동작이 key단위로 한번에 처리돼서 두 스레드가 동시에 같은 에러를 넣어도 건수가 빠지지 않음
        // get+put 을 쓰지않고 merge 를 쓴 이유 : key가 있는 칸을 잠근 상태에서 읽기 -> 합치기 -> 쓰기를 끝까지 하고 그 동안 같은 칸에 온 다른 스레드는 기다림
        // ErrorGroup::plus => (oldGroup, newGroup) -> oldGroup.plus(newGroup)
        groups.merge(event.groupKey(),
                ErrorGroup.first(event, MAX_MESSAGE_LENGTH),
                ErrorGroup::plus);
    }

    public List<ErrorGroup> drain() {
        List<ErrorGroup> drained = new ArrayList<>();
        for (String key : groups.keySet()) {
            // remove() : 값을 꺼낸 다음에 지움
            ErrorGroup group = groups.remove(key);
            if (group != null) {
                drained.add(group);
            }
        }
        return drained;
    }

    // 바꿀 수 없는 값이라 합칠 때마다 새 객체를 만듦
    // 같은 에러 묶음 1칸(map 에 남아있고 건수를 누적함)
    public record ErrorGroup(String type, String location, String firstMessage, int count, Instant firstAt,
                             Instant lastAt) {
        static ErrorGroup first(ErrorEvent event, int maxLength) {
            String message = event.message();
            if (message != null && message.length() > maxLength) {
                message = message.substring(0, maxLength) + "...";
            }
            return new ErrorGroup(event.type(), event.location(), message, 1, event.occurredAt(), event.occurredAt());
        }

        // 같은 에러 1건이 들어오면 count 2짜리 새 ErrorGroup으로 교체하고 (1짜리는 버려짐)
        // 기존 객체의 값을 바꾸는게 아니라 새로운 객체로 교체하는 것
        ErrorGroup plus(ErrorGroup other) {
            Instant later = other.lastAt.isAfter(lastAt) ? other.lastAt : lastAt;
            return new ErrorGroup(type, location, firstMessage, count + other.count, firstAt, later);
        }
    }
}
