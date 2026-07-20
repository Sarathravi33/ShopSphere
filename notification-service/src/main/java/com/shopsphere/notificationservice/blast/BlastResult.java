package com.shopsphere.notificationservice.blast;

/** Wall-clock result of one marketing-blast fan-out run — see docs/adr/0022. */
public record BlastResult(int subscriberCount, String executorType, long elapsedMillis) {
}
