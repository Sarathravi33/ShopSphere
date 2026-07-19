package com.shopsphere.inventoryservice.inventory;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * Two finders for the same row, deliberately: {@link #findBySku} (a plain read) and
 * {@link #findBySkuForUpdate} (takes a DB row lock, used only by the pessimistic path
 * — the one that's actually correct across multiple service instances). See
 * docs/adr/0009-inventory-concurrency-control.md.
 *
 * <p><b>Why {@link #bulkUpdateAvailableQuantity} exists:</b> {@code @Version} is
 * entity-wide in JPA — it can't be "off" for {@code save()} calls from the naive path
 * and "on" for the optimistic path on the same entity. Calling {@code save()} on a
 * managed {@link InventoryItem} always goes through Hibernate's automatic version
 * check, which would make the naive/synchronized paths accidentally
 * conflict-safe and defeat the entire point of steps 1-2 of the exercise. A bulk JPQL
 * {@code UPDATE} bypasses the persistence context and its version check entirely —
 * which is itself realistic: this is exactly the kind of raw update a naive
 * implementation (or a hand-written SQL migration touching the same table) could issue
 * without ever knowing an {@code @Version} column existed.
 */
public interface InventoryItemRepository extends JpaRepository<InventoryItem, Long> {

    Optional<InventoryItem> findBySku(String sku);

    /**
     * Same row as {@link #findBySku}, but issued as {@code SELECT ... FOR UPDATE}
     * (via {@code PESSIMISTIC_WRITE}) — must be called inside an active
     * {@code @Transactional} method, since the row lock is held until that
     * transaction commits or rolls back, not until this method returns.
     *
     * @param sku the SKU to lock and fetch
     * @return the locked row, if it exists
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT i FROM InventoryItem i WHERE i.sku = :sku")
    Optional<InventoryItem> findBySkuForUpdate(@Param("sku") String sku);

    /**
     * Writes {@code newQuantity} directly, bypassing the {@code @Version} check — see
     * the class Javadoc for why this exists. Used only by the naive/synchronized
     * paths in {@link InventoryService}; the pessimistic and optimistic paths go
     * through the normal managed-entity save, deliberately.
     */
    @Modifying
    @Transactional
    @Query("UPDATE InventoryItem i SET i.availableQuantity = :newQuantity WHERE i.sku = :sku")
    void bulkUpdateAvailableQuantity(@Param("sku") String sku, @Param("newQuantity") int newQuantity);
}
