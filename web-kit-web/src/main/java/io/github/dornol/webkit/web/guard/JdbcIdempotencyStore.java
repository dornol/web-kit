package io.github.dornol.webkit.web.guard;

import java.time.Duration;
import java.util.List;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.BadSqlGrammarException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Shares the state between all servers that use the same database. Every statement runs in its own short transaction,
 * so it depends neither on the transactions of the application nor on the auto-commit setting of the pool.
 */
final class JdbcIdempotencyStore implements IdempotencyStore {

    static final String TABLE = "web_kit_idempotency";

    private static final Logger log = LoggerFactory.getLogger(JdbcIdempotencyStore.class);

    private static final long CLEANUP_INTERVAL = Duration.ofMinutes(1).toMillis();
    private static final int CLEANUP_SIZE = 500;

    private final JdbcTemplate jdbc;
    private final JdbcTemplate cleanupJdbc;
    private final TransactionTemplate transaction;
    private final LongSupplier clock;
    private long nextCleanup;

    JdbcIdempotencyStore(DataSource dataSource, LongSupplier millisClock) {
        this.jdbc = new JdbcTemplate(dataSource);
        this.cleanupJdbc = new JdbcTemplate(dataSource);
        this.cleanupJdbc.setMaxRows(CLEANUP_SIZE);
        this.transaction = new TransactionTemplate(new JdbcTransactionManager(dataSource));
        this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.clock = millisClock;
        this.nextCleanup = millisClock.getAsLong() + CLEANUP_INTERVAL;
    }

    /** Without the table every request would fail, so say it at startup. */
    void checkTable() {
        try {
            jdbc.queryForList("SELECT id, content, expires_at FROM " + TABLE + " WHERE 1 = 0");
        }
        catch (BadSqlGrammarException ex) {
            throw new IllegalStateException("web-kit.guard.idempotency.store=jdbc needs the table " + TABLE
                    + " with the columns id, content and expires_at. The README of web-kit has the statement", ex);
        }
    }

    @Override
    public @Nullable String putIfAbsent(String key, String value, Duration ttl) {
        cleanUp();
        // Another server may insert or remove the row between the statements. Then look again.
        for (int attempt = 0; attempt < 5; attempt++) {
            Row row = find(key);
            long now = clock.getAsLong();
            if (row != null && row.expiresAt > now) {
                return row.content;
            }
            if (row == null ? insert(key, value, now + ttl.toMillis())
                    : takeOver(key, value, now + ttl.toMillis(), row.expiresAt)) {
                return null;
            }
        }
        throw new IllegalStateException("Could neither store nor read the key");
    }

    @Override
    public boolean replace(String key, String expected, String value, Duration ttl) {
        long now = clock.getAsLong();
        return update("UPDATE " + TABLE + " SET content = ?, expires_at = ? "
                + "WHERE id = ? AND content = ? AND expires_at > ?",
                value, now + ttl.toMillis(), key, expected, now) == 1;
    }

    @Override
    public void remove(String key, String expected) {
        update("DELETE FROM " + TABLE + " WHERE id = ? AND content = ?", key, expected);
    }

    private @Nullable Row find(String key) {
        List<Row> rows = inTransaction(() -> jdbc.query(
                "SELECT content, expires_at FROM " + TABLE + " WHERE id = ?",
                (result, index) -> new Row(result.getString(1), result.getLong(2)), key));
        return rows.isEmpty() ? null : rows.get(0);
    }

    private boolean insert(String key, String value, long expiresAt) {
        try {
            return update("INSERT INTO " + TABLE + " (id, content, expires_at) VALUES (?, ?, ?)",
                    key, value, expiresAt) == 1;
        }
        catch (DuplicateKeyException ex) {
            return false;
        }
    }

    /** Of several servers that see the same expired row, only one still finds the old time. */
    private boolean takeOver(String key, String value, long expiresAt, long oldExpiresAt) {
        return update("UPDATE " + TABLE + " SET content = ?, expires_at = ? WHERE id = ? AND expires_at = ?",
                value, expiresAt, key, oldExpiresAt) == 1;
    }

    /** Deletes by primary key and in order, because a range of times could block new rows and other servers on MySQL. */
    private void cleanUp() {
        long now = clock.getAsLong();
        synchronized (this) {
            if (now < nextCleanup) {
                return;
            }
            nextCleanup = now + CLEANUP_INTERVAL;
        }
        try {
            List<String> expired = inTransaction(() -> cleanupJdbc.query(
                    "SELECT id FROM " + TABLE + " WHERE expires_at <= ? ORDER BY id",
                    (result, index) -> result.getString(1), now));
            if (!expired.isEmpty()) {
                List<Object[]> rows = expired.stream().map(id -> new Object[] {id, now}).toList();
                inTransaction(() -> jdbc.batchUpdate(
                        "DELETE FROM " + TABLE + " WHERE id = ? AND expires_at <= ?", rows));
            }
            if (expired.size() == CLEANUP_SIZE) {
                synchronized (this) {
                    nextCleanup = now;
                }
            }
        }
        catch (RuntimeException ex) {
            log.warn("Could not delete expired rows of {}", TABLE, ex);
        }
    }

    private int update(String sql, Object... args) {
        return inTransaction(() -> jdbc.update(sql, args));
    }

    private <T> T inTransaction(Supplier<T> action) {
        return transaction.execute(status -> action.get());
    }

    private record Row(String content, long expiresAt) {
    }
}
