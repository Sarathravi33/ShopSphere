package com.shopsphere.batchservice.trigger;

import java.time.LocalDate;

/** Mirrors whatever upstream event source would announce a business day has closed — a consumer-side DTO, same cross-service-DTO-mirroring pattern used throughout this project. */
public record EndOfDayEvent(LocalDate date) {
}
