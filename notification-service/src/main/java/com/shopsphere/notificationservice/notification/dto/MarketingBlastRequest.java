package com.shopsphere.notificationservice.notification.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

@Schema(description = "A marketing-blast fan-out request, run against either executor for comparison")
public record MarketingBlastRequest(
        @Min(1) @Max(200_000) @Schema(example = "5000") int subscriberCount,
        @NotNull @Schema(example = "VIRTUAL") ExecutorType executor
) {
    public enum ExecutorType {
        PLATFORM,
        VIRTUAL
    }
}
