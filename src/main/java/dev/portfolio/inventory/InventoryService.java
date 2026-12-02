package dev.portfolio.inventory;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class InventoryService {
    private final JdbcTemplate db;
    private final Clock clock;
    private final long holdSeconds;

    InventoryService(JdbcTemplate db, Clock clock,
                     @Value("${inventory.hold-seconds:300}") long holdSeconds) {
        if (holdSeconds <= 0) {
            throw new IllegalArgumentException("inventory.hold-seconds must be positive");
        }
        this.db = db;
        this.clock = clock;
        this.holdSeconds = holdSeconds;
    }

    Stock createStock(String sku, int available) {
        validateSku(sku);
        if (available < 0) {
            throw error(HttpStatus.BAD_REQUEST, "Stock must be nonnegative");
        }
        try {
            db.update("INSERT INTO inventory (sku, available) VALUES (?, ?)", sku, available);
        } catch (DuplicateKeyException e) {
            throw error(HttpStatus.CONFLICT, "SKU already exists");
        }
        return new Stock(sku, available);
    }

    Stock stock(String sku) {
        return db.query("SELECT available FROM inventory WHERE sku = ?",
                (row, index) -> new Stock(sku, row.getInt("available")), sku)
                .stream().findFirst().orElseThrow(() -> error(HttpStatus.NOT_FOUND, "SKU not found"));
    }

    @Transactional
    public Reservation reserve(String sku, int quantity) {
        validateSku(sku);
        if (quantity <= 0) {
            throw error(HttpStatus.BAD_REQUEST, "Quantity must be positive");
        }

        int updated = db.update("""
                UPDATE inventory SET available = available - ?
                WHERE sku = ? AND available >= ?
                """, quantity, sku, quantity);
        if (updated == 0) {
            stock(sku);
            throw error(HttpStatus.CONFLICT, "Insufficient available stock");
        }

        UUID id = UUID.randomUUID();
        long expiresAt = clock.instant().plusSeconds(holdSeconds).toEpochMilli();
        db.update("""
                INSERT INTO reservations (id, sku, quantity, status, expires_at)
                VALUES (?, ?, ?, 'HELD', ?)
                """, id.toString(), sku, quantity, expiresAt);
        return new Reservation(id, sku, quantity, "HELD", Instant.ofEpochMilli(expiresAt));
    }

    Reservation reservation(UUID id) {
        return db.query("SELECT * FROM reservations WHERE id = ?", (row, index) ->
                new Reservation(id, row.getString("sku"), row.getInt("quantity"),
                        row.getString("status"), Instant.ofEpochMilli(row.getLong("expires_at"))),
                id.toString()).stream().findFirst()
                .orElseThrow(() -> error(HttpStatus.NOT_FOUND, "Reservation not found"));
    }

    @Transactional
    public Reservation confirm(UUID id) {
        // Lock first so the deadline is checked after any concurrent transition finishes.
        db.queryForList("SELECT id FROM reservations WHERE id = ? FOR UPDATE", id.toString());
        Reservation current = reservation(id);
        if (current.status().equals("CONFIRMED")) {
            return current;
        }
        if (!current.status().equals("HELD") || !current.expiresAt().isAfter(clock.instant())) {
            throw error(HttpStatus.CONFLICT, "Reservation is no longer confirmable");
        }
        db.update("UPDATE reservations SET status = 'CONFIRMED' WHERE id = ?", id.toString());
        return reservation(id);
    }

    @Scheduled(fixedDelayString = "${inventory.sweep-ms:1000}")
    @Transactional
    public void releaseExpired() {
        long now = clock.millis();
        var ids = db.queryForList("""
                SELECT id FROM reservations WHERE status = 'HELD' AND expires_at <= ?
                ORDER BY expires_at, id LIMIT 100
                """, String.class, now);
        for (String id : ids) {
            int updated = db.update("""
                    UPDATE reservations SET status = 'EXPIRED'
                    WHERE id = ? AND status = 'HELD' AND expires_at <= ?
                    """, id, now);
            if (updated == 1) {
                Reservation expired = reservation(UUID.fromString(id));
                db.update("UPDATE inventory SET available = available + ? WHERE sku = ?",
                        expired.quantity(), expired.sku());
            }
        }
    }

    private static void validateSku(String sku) {
        if (sku == null || !sku.matches("[A-Za-z0-9_-]{1,80}")) {
            throw error(HttpStatus.BAD_REQUEST, "Invalid SKU");
        }
    }

    private static ResponseStatusException error(HttpStatus status, String message) {
        return new ResponseStatusException(status, message);
    }

    record Stock(String sku, int available) {}
    record Reservation(UUID id, String sku, int quantity, String status, Instant expiresAt) {}
}
