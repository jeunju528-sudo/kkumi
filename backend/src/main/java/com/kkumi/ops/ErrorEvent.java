package com.kkumi.ops;

import java.time.Instant;

// 에러 1건 record
public record ErrorEvent(String type, String location, String message, Instant occurredAt) {
    public String groupKey() {
        return type + "@" + location;
    }
}
