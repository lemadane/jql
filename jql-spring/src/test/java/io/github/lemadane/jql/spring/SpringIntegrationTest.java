package io.github.lemadane.jql.spring;

import io.github.lemadane.jql.Jql;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.sqlite.SQLiteDataSource;
import javax.sql.DataSource;
import java.nio.file.Path;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class SpringIntegrationTest {
    @TempDir Path directory;
    @Test void participatesInCommitRollbackAndKeepsCallingThread() throws Exception {
        try (var executor = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()) {
            executor.submit(() -> verifyTransactions()).get();
        }
    }
    private void verifyTransactions() {
        assertTrue(Thread.currentThread().isVirtual());
        var source = new SQLiteDataSource(); source.setUrl("jdbc:sqlite:" + directory.resolve("spring.db"));
        var transactions = new TransactionTemplate(new DataSourceTransactionManager(source));
        try (var db = SpringJql.connect(source)) {
            db.execute("CREATE TABLE users (id INTEGER PRIMARY KEY, name TEXT)");
            Thread caller = Thread.currentThread();
            transactions.executeWithoutResult(status -> {
                assertSame(caller, db.withConnection(c -> Thread.currentThread()));
                db.table("users").insert(Map.of("name", "rolled back"));
                assertEquals(1, db.table("users").count());
                status.setRollbackOnly();
            });
            assertEquals(0, db.table("users").count());
            transactions.executeWithoutResult(status -> db.table("users").insert(Map.of("name", "committed")));
            assertEquals(1, db.table("users").count());
            transactions.executeWithoutResult(status -> {
                db.table("users").insertBatch(java.util.List.of(Map.of("name", "batch A"), Map.of("name", "batch B")));
                assertEquals(3, db.table("users").count());
                status.setRollbackOnly();
            });
            assertEquals(1, db.table("users").count());
            transactions.executeWithoutResult(status -> assertThrows(IllegalStateException.class, () -> db.transaction(tx -> {})));
        }
    }
    @Test void rejectsPlatformTransactionBeforeExecutingSql() {
        var source = new SQLiteDataSource(); source.setUrl("jdbc:sqlite:" + directory.resolve("platform.db"));
        var transactions = new TransactionTemplate(new DataSourceTransactionManager(source));
        try (var db = SpringJql.connect(source)) {
            assertTrue(db.<Boolean>withConnection(c -> Thread.currentThread().isVirtual()));
            db.execute("CREATE TABLE users (id INTEGER PRIMARY KEY, name TEXT)");
            transactions.executeWithoutResult(status -> {
                assertThrows(IllegalStateException.class,
                    () -> db.table("users").insert(Map.of("name", "must not commit")));
            });
            assertEquals(0, db.table("users").count());
        }
    }
    @Test void autoConfigurationReusesDataSource() {
        var source = new SQLiteDataSource(); source.setUrl("jdbc:sqlite:" + directory.resolve("boot.db"));
        try (var context = new AnnotationConfigApplicationContext()) {
            context.registerBean(DataSource.class, () -> source);
            context.register(JqlAutoConfiguration.class);
            context.refresh();
            assertEquals(1, context.getBean(Jql.class).query("SELECT 1").get(Integer.class).getFirst());
        }
    }
}
