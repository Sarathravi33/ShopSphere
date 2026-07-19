package com.shopsphere.inventoryservice.inventory;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Manual, raw-JDBC transaction control (bypassing Spring/JPA entirely) to test what
 * Postgres's isolation levels actually do, rather than assume textbook anomaly tables
 * apply unchanged. Two things are proven here, precisely:
 *
 * <ol>
 *   <li>{@link #readUncommittedCannotProduceADirtyReadOnPostgres} — Postgres has no
 *       true READ UNCOMMITTED; requesting it is silently treated as READ COMMITTED
 *       (per Postgres's own documentation), so a transaction can never see another
 *       transaction's uncommitted write, regardless of the isolation level requested.</li>
 *   <li>{@link #readCommittedAllowsANonRepeatableRead} — the anomaly READ COMMITTED
 *       (Postgres's default, and what {@link InventoryService#decrementPessimistic}
 *       runs under) *does* allow: two reads in the same transaction can see two
 *       different committed values if another transaction commits in between.</li>
 * </ol>
 *
 * See docs/adr/0009-inventory-concurrency-control.md for why this matters: the
 * pessimistic row lock is what prevents the decrement race, not the isolation level —
 * READ COMMITTED is sufficient once the row itself is locked.
 */
@SpringBootTest
class InventoryIsolationLevelTest {

    @Autowired
    private DataSource dataSource;

    private String sku;

    @BeforeEach
    void seedRow() throws Exception {
        sku = "SKU-ISOLATION-" + System.nanoTime();
        try (Connection connection = dataSource.getConnection()) {
            try (PreparedStatement insert = connection.prepareStatement(
                    "INSERT INTO inventory_items (sku, available_quantity, version, created_at) VALUES (?, 100, 0, now())")) {
                insert.setString(1, sku);
                insert.executeUpdate();
            }
        }
    }

    @AfterEach
    void cleanup() throws Exception {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement delete = connection.prepareStatement("DELETE FROM inventory_items WHERE sku = ?")) {
            delete.setString(1, sku);
            delete.executeUpdate();
        }
    }

    @Test
    void readUncommittedCannotProduceADirtyReadOnPostgres() throws Exception {
        try (Connection readerConnection = dataSource.getConnection();
             Connection writerConnection = dataSource.getConnection()) {

            readerConnection.setAutoCommit(false);
            readerConnection.setTransactionIsolation(Connection.TRANSACTION_READ_UNCOMMITTED);
            writerConnection.setAutoCommit(false);

            // writerConnection changes the row but does NOT commit yet.
            setQuantity(writerConnection, sku, 999);

            // readerConnection asked for READ UNCOMMITTED — if Postgres honored that
            // literally, this would see the uncommitted 999. It won't: Postgres maps
            // READ UNCOMMITTED to READ COMMITTED, so uncommitted writes stay invisible
            // to every other transaction no matter what isolation level was requested.
            int seenByReader = readQuantity(readerConnection, sku);
            assertThat(seenByReader).isEqualTo(100);

            writerConnection.rollback(); // discard the bogus 999, never actually committed
            readerConnection.commit();
        }
    }

    @Test
    void readCommittedAllowsANonRepeatableRead() throws Exception {
        try (Connection readerConnection = dataSource.getConnection();
             Connection writerConnection = dataSource.getConnection()) {

            readerConnection.setAutoCommit(false);
            readerConnection.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED); // Postgres's default
            writerConnection.setAutoCommit(false);

            int firstRead = readQuantity(readerConnection, sku);
            assertThat(firstRead).isEqualTo(100);

            setQuantity(writerConnection, sku, 42);
            writerConnection.commit(); // now visible to any new read under READ COMMITTED

            // Same transaction, same connection, no commit in between — yet this
            // returns the NEW value. This is the exact anomaly READ COMMITTED permits
            // and REPEATABLE READ/SERIALIZABLE would not (see the contrast test below).
            int secondRead = readQuantity(readerConnection, sku);
            assertThat(secondRead).isEqualTo(42);

            readerConnection.commit();
        }
    }

    @Test
    void repeatableReadPreventsTheSameNonRepeatableRead() throws Exception {
        try (Connection readerConnection = dataSource.getConnection();
             Connection writerConnection = dataSource.getConnection()) {

            readerConnection.setAutoCommit(false);
            readerConnection.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            writerConnection.setAutoCommit(false);

            int firstRead = readQuantity(readerConnection, sku);
            assertThat(firstRead).isEqualTo(100);

            setQuantity(writerConnection, sku, 42);
            writerConnection.commit();

            // REPEATABLE READ takes its snapshot at the transaction's first read/write
            // and holds it for the whole transaction — this still sees 100, unlike the
            // READ COMMITTED test above.
            int secondRead = readQuantity(readerConnection, sku);
            assertThat(secondRead).isEqualTo(100);

            readerConnection.commit();
        }
    }

    private static int readQuantity(Connection connection, String sku) throws Exception {
        try (PreparedStatement select = connection.prepareStatement(
                "SELECT available_quantity FROM inventory_items WHERE sku = ?")) {
            select.setString(1, sku);
            try (ResultSet resultSet = select.executeQuery()) {
                resultSet.next();
                return resultSet.getInt(1);
            }
        }
    }

    private static void setQuantity(Connection connection, String sku, int quantity) throws Exception {
        try (PreparedStatement update = connection.prepareStatement(
                "UPDATE inventory_items SET available_quantity = ? WHERE sku = ?")) {
            update.setInt(1, quantity);
            update.setString(2, sku);
            update.executeUpdate();
        }
    }
}
