package io.github.dornol.webkit.web.guard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.zaxxer.hikari.HikariDataSource;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.stream.IntStream;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.JdbcDatabaseContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** The statements for the tables are the ones of the README. */
class JdbcIdempotencyStoreTest {

    private static final Duration TTL = Duration.ofSeconds(30);

    @Nested
    @Testcontainers
    class PostgreSql extends Contract {

        @Container
        static final PostgreSQLContainer DATABASE = new PostgreSQLContainer("postgres:16-alpine");

        PostgreSql() {
            super(DATABASE, "text");
        }
    }

    @Nested
    @Testcontainers
    class MySql extends Contract {

        @Container
        static final MySQLContainer DATABASE = new MySQLContainer("mysql:8.4");

        MySql() {
            super(DATABASE, "mediumtext");
        }
    }

    @TestInstance(TestInstance.Lifecycle.PER_CLASS)
    abstract static class Contract {

        private final JdbcDatabaseContainer<?> database;
        private final String textType;
        private final AtomicLong clock = new AtomicLong(1_000_000);

        private final AtomicInteger failures = new AtomicInteger();

        private HikariDataSource dataSource;
        private JdbcTemplate jdbc;
        private JdbcIdempotencyStore store;

        Contract(JdbcDatabaseContainer<?> database, String textType) {
            this.database = database;
            this.textType = textType;
        }

        @BeforeAll
        void connect() {
            dataSource = new HikariDataSource();
            dataSource.setJdbcUrl(database.getJdbcUrl());
            dataSource.setUsername(database.getUsername());
            dataSource.setPassword(database.getPassword());
            dataSource.setMaximumPoolSize(16);
            jdbc = new JdbcTemplate(dataSource);
            assertThatThrownBy(() -> new JdbcIdempotencyStore(dataSource, clock::get).checkTable())
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("web_kit_idempotency");
            jdbc.execute("CREATE TABLE web_kit_idempotency (id varchar(255) NOT NULL PRIMARY KEY, content " + textType
                    + " NOT NULL, expires_at bigint NOT NULL)");
            jdbc.execute("CREATE INDEX web_kit_idempotency_expires_at ON web_kit_idempotency (expires_at)");
        }

        @AfterAll
        void disconnect() {
            dataSource.close();
        }

        @BeforeEach
        void setUp() {
            jdbc.update("DELETE FROM web_kit_idempotency");
            store = new JdbcIdempotencyStore(dataSource, clock::get);
            store.checkTable();
            failures.set(0);
        }

        private int rows() {
            return jdbc.queryForObject("SELECT count(*) FROM web_kit_idempotency", Integer.class);
        }

        @Test
        void keepsTheFirstValueUntilItExpires() {
            assertThat(store.putIfAbsent("k", "a", TTL)).isNull();
            assertThat(store.putIfAbsent("k", "b", TTL)).isEqualTo("a");

            clock.addAndGet(TTL.toMillis());

            assertThat(store.putIfAbsent("k", "b", TTL)).isNull();
            assertThat(store.putIfAbsent("k", "c", TTL)).isEqualTo("b");
        }

        @Test
        void changesOnlyTheExpectedValueAndSetsTheNewTtl() {
            store.putIfAbsent("k", "a", TTL);

            assertThat(store.replace("k", "other", "b", TTL)).isFalse();
            store.remove("k", "other");
            assertThat(store.putIfAbsent("k", "x", TTL)).isEqualTo("a");

            String large = "가".repeat(100_000);
            assertThat(store.replace("k", "a", large, Duration.ofHours(1))).isTrue();
            clock.addAndGet(Duration.ofMinutes(59).toMillis());
            assertThat(store.putIfAbsent("k", "x", TTL)).isEqualTo(large);

            store.remove("k", large);
            assertThat(rows()).isZero();
        }

        @Test
        void expiredValueCannotBeReplaced() {
            store.putIfAbsent("k", "a", TTL);
            clock.addAndGet(TTL.toMillis());

            assertThat(store.replace("k", "a", "b", TTL)).isFalse();
        }

        @Test
        void onlyOneOfManyWins() throws Exception {
            ExecutorService threads = Executors.newFixedThreadPool(16);
            try {
                for (int round = 0; round < 20; round++) {
                    // Every other round starts with an expired row.
                    String key = "k" + round / 2;
                    List<Callable<Boolean>> calls = new ArrayList<>();
                    for (int i = 0; i < 16; i++) {
                        String value = "v" + i;
                        calls.add(() -> store.putIfAbsent(key, value, TTL) == null);
                    }
                    int winners = 0;
                    for (Future<Boolean> result : threads.invokeAll(calls)) {
                        winners += result.get() ? 1 : 0;
                    }
                    assertThat(winners).isEqualTo(1);
                    clock.addAndGet(TTL.toMillis());
                }
            }
            finally {
                threads.shutdownNow();
            }
        }

        @Test
        void deletesExpiredRows() {
            for (int i = 0; i < 10; i++) {
                store.putIfAbsent("old" + i, "a", TTL);
            }
            store.putIfAbsent("live", "a", Duration.ofHours(1));

            clock.addAndGet(Duration.ofMinutes(2).toMillis());
            store.putIfAbsent("new", "a", TTL);

            assertThat(jdbc.queryForList("SELECT id FROM web_kit_idempotency ORDER BY id", String.class))
                    .containsExactly("live", "new");
        }

        /** The next request goes on where the first one stopped, without waiting for a minute. */
        @Test
        void deletesManyExpiredRowsInSteps() {
            jdbc.batchUpdate("INSERT INTO web_kit_idempotency (id, content, expires_at) VALUES (?, 'a', 0)",
                    IntStream.range(0, 700).mapToObj(i -> new Object[] {"old" + i}).toList());
            clock.addAndGet(Duration.ofMinutes(2).toMillis());

            store.putIfAbsent("new1", "a", TTL);
            assertThat(rows()).isEqualTo(201);
            store.putIfAbsent("new2", "a", TTL);
            assertThat(rows()).isEqualTo(2);
        }

        /** Another server takes the row over between the search for expired rows and their removal. */
        @Test
        void cleanupKeepsRowsThatAreInUseAgain() {
            store.putIfAbsent("k", "a", TTL);
            AtomicInteger takeovers = new AtomicInteger();
            JdbcIdempotencyStore cleaning = new JdbcIdempotencyStore(intercepted(sql -> {
                if (sql.startsWith("DELETE")) {
                    takeovers.incrementAndGet();
                    jdbc.update("UPDATE web_kit_idempotency SET content = 'b', expires_at = ? WHERE id = 'k'",
                            clock.get() + TTL.toMillis());
                }
            }), clock::get);
            clock.addAndGet(Duration.ofMinutes(2).toMillis());

            cleaning.putIfAbsent("new", "a", TTL);

            assertThat(takeovers).hasValue(1);
            assertThat(jdbc.queryForList("SELECT content FROM web_kit_idempotency WHERE id = 'k'", String.class))
                    .containsExactly("b");
        }

        /** Calls the action with every statement before it is prepared. */
        private DataSource intercepted(Consumer<String> action) {
            return new DelegatingDataSource(dataSource) {
                @Override
                public Connection getConnection() throws SQLException {
                    Connection connection = super.getConnection();
                    return (Connection) Proxy.newProxyInstance(getClass().getClassLoader(),
                            new Class<?>[] {Connection.class}, (proxy, method, args) -> {
                                if (args != null && args[0] instanceof String sql) {
                                    action.accept(sql);
                                }
                                return method.invoke(connection, args);
                            });
                }
            };
        }

        @Test
        void failedCleanupDoesNotAffectTheRequest() {
            DataSource withoutCleanup = intercepted(sql -> {
                if (sql.contains("ORDER BY")) {
                    failures.incrementAndGet();
                    throw new IllegalStateException("cleanup");
                }
            });
            JdbcIdempotencyStore failing = new JdbcIdempotencyStore(withoutCleanup, clock::get);
            clock.addAndGet(Duration.ofMinutes(2).toMillis());

            assertThat(failing.putIfAbsent("k", "a", TTL)).isNull();
            assertThat(failing.putIfAbsent("k", "b", TTL)).isEqualTo("a");
            assertThat(failures).hasValue(1);
        }

        @Test
        void doesNotDependOnAutoCommitOrOuterTransactions() {
            try (HikariDataSource manual = new HikariDataSource()) {
                manual.setJdbcUrl(database.getJdbcUrl());
                manual.setUsername(database.getUsername());
                manual.setPassword(database.getPassword());
                manual.setAutoCommit(false);
                JdbcIdempotencyStore other = new JdbcIdempotencyStore(manual, clock::get);

                new TransactionTemplate(new JdbcTransactionManager(manual)).executeWithoutResult(status -> {
                    other.putIfAbsent("k", "a", TTL);
                    status.setRollbackOnly();
                });
            }

            assertThat(store.putIfAbsent("k", "b", TTL)).isEqualTo("a");
        }
    }
}
