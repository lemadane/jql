package io.github.lemadane.jql.benchmarks;

import io.github.lemadane.jql.*;
import io.github.lemadane.jql.mapping.*;
import org.openjdk.jmh.annotations.*;
import org.sqlite.SQLiteDataSource;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Comparable local SQLite workloads. Results are not representative of network databases. */
@State(Scope.Thread)
@BenchmarkMode({Mode.Throughput, Mode.AverageTime, Mode.SampleTime})
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Warmup(iterations = 3)
@Measurement(iterations = 5)
@Fork(2)
public class JqlBenchmark {
    private Path file;
    private SQLiteDataSource source;
    private Jql virtual;
    private Row row;
    public record User(long id, String name) {}
    public static class Pojo {
        public long id;
        public String name;
        public Pojo() {}
    }
    @Setup(Level.Trial) public void setup() throws Exception {
        file = Files.createTempFile("jql-benchmark", ".db");
        source = new SQLiteDataSource(); source.setUrl("jdbc:sqlite:" + file);
        virtual = Jql.connect(source);
        virtual.execute("CREATE TABLE users (id INTEGER PRIMARY KEY, name TEXT)");
        virtual.table("users").insert(Map.of("id", 1, "name", "Lemuel"));
        row = new Row(Map.of("id", 1L, "name", "Lemuel"));
    }
    @TearDown(Level.Trial) public void close() throws Exception { virtual.close(); Files.deleteIfExists(file); }
    @Benchmark public String rawJdbc() throws Exception {
        try (Connection connection = source.getConnection(); PreparedStatement statement = connection.prepareStatement("SELECT name FROM users WHERE id = ?")) {
            statement.setQueryTimeout(30); statement.setInt(1, 1);
            try (ResultSet result = statement.executeQuery()) { result.next(); return result.getString(1); }
        }
    }
    @Benchmark public String virtualDispatch() { return virtual.table("users").where("id", 1).value("name", String.class).orElseThrow(); }
    @Benchmark public String compilation() { return virtual.table("users").where("id", 1).select("name").toSql(); }
    @Benchmark public User recordMapping() { return ObjectMapper.map(row, User.class); }
    @Benchmark public Pojo pojoMapping() { return ObjectMapper.map(row, Pojo.class); }
    @Benchmark public int batchInsert() {
        return virtual.transactionResult(tx -> {
            int size = tx.table("users").insertBatch(List.of(Map.of("name", "A"), Map.of("name", "B"))).length;
            tx.table("users").where("id", ">", 1).delete();
            return size;
        });
    }
}
