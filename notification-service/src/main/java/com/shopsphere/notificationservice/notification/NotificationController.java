package com.shopsphere.notificationservice.notification;

import com.shopsphere.notificationservice.blast.BlastResult;
import com.shopsphere.notificationservice.blast.MarketingBlastService;
import com.shopsphere.notificationservice.notification.dto.MarketingBlastRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Introspection into what this consumer-group instance has actually sent, plus a live
 * demo endpoint for the platform-thread-pool vs virtual-thread comparison
 * (docs/adr/0022) — the real proof lives in {@code MarketingBlastBenchmarkTest}'s
 * measured numbers, this just makes the same comparison hittable over HTTP.
 */
@RestController
@RequestMapping("/api/notifications")
@Tag(name = "Notifications", description = "Order-completion notifications consumed off order-events, plus a marketing-blast fan-out demo")
public class NotificationController {

    private final SentNotificationLog sentNotificationLog;
    private final MarketingBlastService blastService;

    public NotificationController(SentNotificationLog sentNotificationLog, MarketingBlastService blastService) {
        this.sentNotificationLog = sentNotificationLog;
        this.blastService = blastService;
    }

    @GetMapping("/recent")
    @Operation(summary = "List recently sent notifications (this instance's view, most recent first)")
    @ApiResponses(@ApiResponse(responseCode = "200", description = "OK"))
    public List<SentNotification> recent() {
        return sentNotificationLog.recent();
    }

    @PostMapping("/marketing-blast")
    @Operation(summary = "Run a marketing-blast fan-out", description = "Sends to `subscriberCount` simulated subscribers via either a bounded platform-thread pool or a virtual-thread-per-task executor — see docs/adr/0022.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Blast completed — see elapsedMillis"),
            @ApiResponse(responseCode = "400", description = "Validation failed")
    })
    public BlastResult marketingBlast(@Valid @RequestBody MarketingBlastRequest request) {
        return request.executor() == MarketingBlastRequest.ExecutorType.VIRTUAL
                ? blastService.runWithVirtualThreads(request.subscriberCount())
                : blastService.runWithPlatformThreadPool(request.subscriberCount());
    }
}
