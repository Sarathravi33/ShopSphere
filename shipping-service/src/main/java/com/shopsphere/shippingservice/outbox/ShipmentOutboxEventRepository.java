package com.shopsphere.shippingservice.outbox;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface ShipmentOutboxEventRepository extends JpaRepository<ShipmentOutboxEvent, Long> {

    @Query("SELECT e FROM ShipmentOutboxEvent e WHERE e.processedAt IS NULL ORDER BY e.id ASC")
    List<ShipmentOutboxEvent> findUnprocessed();
}
