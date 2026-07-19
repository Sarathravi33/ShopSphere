package com.shopsphere.orderservice.order;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The one place {@code REQUIRES_NEW} is used in this project. Every other
 * {@code @Transactional} method so far has used the default {@code REQUIRED}
 * propagation (join the caller's transaction, or start one if none exists) —
 * deliberately different here, because an audit trail is supposed to record what was
 * *attempted*, not just what ultimately committed. If {@link #record} joined the
 * caller's transaction instead, a later failure in that same transaction would roll
 * the audit row back along with everything else, defeating its purpose.
 */
@Service
public class OrderAuditService {

    private final OrderAuditLogRepository auditLogRepository;

    public OrderAuditService(OrderAuditLogRepository auditLogRepository) {
        this.auditLogRepository = auditLogRepository;
    }

    /**
     * Commits immediately, in its own transaction, independent of whatever
     * transaction the caller is in. Called mid-saga specifically so a compensation or
     * failure later in the same order-processing flow can never erase the record that
     * this step happened.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(Long orderId, String eventType, String details) {
        auditLogRepository.save(new OrderAuditLog(orderId, eventType, details));
    }
}
