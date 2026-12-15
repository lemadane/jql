package io.github.lemadane.jql;

import io.github.lemadane.jql.compiler.CompiledQuery;
import io.github.lemadane.jql.dialect.SqlDialect;
import io.github.lemadane.jql.exception.*;
import io.github.lemadane.jql.execution.ExecutionEngine;
import io.github.lemadane.jql.execution.JdbcStream;
import io.github.lemadane.jql.mapping.*;
import io.github.lemadane.jql.query.*;
import io.github.lemadane.jql.schema.Schema;
import javax.sql.DataSource;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.function.*;

/** Thread-safe database facade. Query builders are immutable and transactions thread-confined. */
public final class Jql implements AutoCloseable {
    @FunctionalInterface private interface Connections { Connection open() throws SQLException; }
    /** JDBC work executed inside a resource-owning scope. Do not retain the connection. */
    @FunctionalInterface
    public interface JdbcWork<T> {
        /** Performs work without retaining or closing the scope-owned connection. */
        T run(Connection connection) throws SQLException;
    }
    private final Connections connections;
    private final Runnable beforeExecution;
    private final ExecutionEngine engine;
    private final JqlConfig config;
    private final SqlDialect dialect;
    private final AutoCloseable owned;
    private final Connection transactionConnection;
    private final Thread owner;
    private final java.util.concurrent.atomic.AtomicBoolean rollbackOnly;
    private final ThreadLocal<Boolean> connectionScope = ThreadLocal.withInitial(() -> false);
    private final ThreadLocal<Long> acquisitionNanos = ThreadLocal.withInitial(() -> 0L);
    private volatile boolean active = true;
    private final java.util.concurrent.atomic.AtomicBoolean closing = new java.util.concurrent.atomic.AtomicBoolean();
    private final Set<JdbcStream<?>> streams = java.util.concurrent.ConcurrentHashMap.newKeySet();

    private Jql(Connections connections, JqlConfig config, AutoCloseable owned) {
        this(connections, config, owned, () -> {});
    }
    private Jql(Connections connections, JqlConfig config, AutoCloseable owned, Runnable beforeExecution) {
        this.beforeExecution = Objects.requireNonNull(beforeExecution);
        this.connections = connections;
        this.config = Objects.requireNonNull(config);
        this.engine = new ExecutionEngine(config);
        this.owned = owned;
        this.transactionConnection = null;
        this.owner = null;
        this.rollbackOnly = new java.util.concurrent.atomic.AtomicBoolean();
        try {
            beforeExecution.run();
            this.dialect = config.dialect() != null ? config.dialect() : engine.run(() -> {
                try (Connection connection = connections.open()) {
                    return SqlDialect.detect(connection.getMetaData().getDatabaseProductName());
                }
            });
        } catch (RuntimeException | Error failure) {
            engine.close();
            if (owned != null) try { owned.close(); } catch (Exception close) { failure.addSuppressed(close); }
            throw failure;
        }
    }
    private Jql(Jql parent, Connection connection) {
        connections = parent.connections;
        beforeExecution = parent.beforeExecution;
        engine = parent.engine;
        config = parent.config;
        dialect = parent.dialect;
        owned = null;
        transactionConnection = connection;
        owner = Thread.currentThread();
        rollbackOnly = parent.transactionConnection == null ? new java.util.concurrent.atomic.AtomicBoolean() : parent.rollbackOnly;
    }
    /** Connects using an externally owned DataSource. */
    public static Jql connect(DataSource source) { return connect(source, JqlConfig.defaults()); }
    /** Connects using explicit execution settings; the DataSource remains externally owned. */
    public static Jql connect(DataSource source, JqlConfig config) {
        Objects.requireNonNull(source);
        return new Jql(source::getConnection, config, null);
    }
    /**
     * Connects with an integration guard invoked on the calling thread before JDBC dispatch.
     * The guard may reject incompatible thread-bound context; it must not execute JDBC work.
     */
    public static Jql connect(DataSource source, JqlConfig config, Runnable beforeExecution) {
        Objects.requireNonNull(source);
        return new Jql(source::getConnection, config, null, beforeExecution);
    }
    /** Transfers ownership of an AutoCloseable DataSource to Jql. */
    public static <T extends DataSource & AutoCloseable> Jql connectOwned(T source, JqlConfig config) {
        return new Jql(source::getConnection, config, source);
    }
    /** Connects through DriverManager. Include the appropriate JDBC driver at runtime. */
    public static Jql connect(String url) { return new Jql(() -> DriverManager.getConnection(url), JqlConfig.defaults(), null); }
    /** Connects through DriverManager with credentials, which Jql never logs. */
    public static Jql connect(String url, String user, String password) {
        return new Jql(() -> DriverManager.getConnection(url, user, password), JqlConfig.defaults(), null);
    }
    /** Creates an immutable query for a table or aliased table. */
    public QueryBuilder table(String table) { checkActive(); return new QueryBuilder(this, table); }
    /** Returns the detected or explicitly selected dialect. */
    public SqlDialect dialect() { return dialect; }
    /** Creates an explicit parameterized raw query. SQL text must be trusted. */
    public RawQuery query(String sql, Object... bindings) { return new RawQuery(this, new CompiledQuery(sql, Arrays.asList(bindings))); }
    /** Executes explicit parameterized raw SQL and returns affected rows. */
    public int execute(String sql, Object... bindings) { return update(new CompiledQuery(sql, Arrays.asList(bindings))); }
    /** Creates an explicit migration registry; initialization never runs migrations. */
    public io.github.lemadane.jql.migration.MigrationManager migrations() {
        return new io.github.lemadane.jql.migration.MigrationManager(this);
    }
    /** Creates a schema builder. */
    public Schema schema() { return new Schema(this); }
    private void checkActive() {
        if (!active) throw new IllegalStateException("Jql handle is closed or transaction has completed");
        if (owner != null && owner != Thread.currentThread())
            throw new IllegalStateException("Transaction handles must stay on their owning thread");
    }
    /** Runs JDBC work without allowing independent operations to share a connection. */
    public <T> T withConnection(JdbcWork<T> work) {
        checkActive();
        beforeExecution.run();
        if (transactionConnection != null) {
            try { return work.run(transactionConnection); }
            catch (SQLException e) { throw new QueryException("JDBC transaction operation failed", e); }
        }
        return engine.run(() -> {
            if (connectionScope.get()) throw new IllegalStateException("Do not reenter a root Jql connection scope; use the transaction handle");
            connectionScope.set(true);
            long started = System.nanoTime();
            try (Connection connection = connections.open()) {
                acquisitionNanos.set(System.nanoTime() - started);
                return work.run(connection);
            } catch (SQLException e) { throw new QueryException("JDBC operation failed", e); }
            finally { acquisitionNanos.remove(); connectionScope.remove(); }
        });
    }
    /** Prepares and binds a query. Caller owns the statement within the current JDBC scope. */
    public PreparedStatement prepare(Connection connection, CompiledQuery query) throws SQLException {
        if (query.bindings().size() > dialect.parameterLimit()) throw new IllegalArgumentException("Dialect parameter limit exceeded");
        PreparedStatement statement = connection.prepareStatement(query.sql());
        try {
            statement.setQueryTimeout(config.queryTimeoutSeconds());
            bind(statement, query.bindings());
            engine.track(statement);
            return statement;
        } catch (SQLException | RuntimeException | Error e) {
            try { statement.close(); } catch (SQLException close) { e.addSuppressed(close); }
            throw e;
        }
    }
    private void bind(PreparedStatement statement, List<Object> bindings) throws SQLException {
        for (int i = 0; i < bindings.size(); i++) {
            statement.setObject(i + 1, dialect.jdbcValue(bindings.get(i)));
        }
    }
    private <T> T observed(CompiledQuery query, JdbcWork<T> work, java.util.function.ToLongFunction<T> rowCount) {
        return withConnection(connection -> {
            long started = System.nanoTime();
            boolean failed = true;
            long rows = 0;
            try {
                T result = work.run(connection);
                rows = rowCount.applyAsLong(result);
                failed = false;
                return result;
            } finally {
                var event = new io.github.lemadane.jql.listener.QueryListener.QueryEvent(query.sql(),
                        System.nanoTime() - started, acquisitionNanos.get(), rows, failed);
                try { config.listener().onQuery(event); } catch (RuntimeException ignored) { /* Observers cannot change database outcomes. */ }
            }
        });
    }
    /** Executes and eagerly maps rows before releasing JDBC resources. */
    public <T> List<T> select(CompiledQuery query, RowMapper<T> mapper) {
        return observed(query, connection -> {
            try (PreparedStatement statement = prepare(connection, query); ResultSet result = statement.executeQuery()) {
                var items = new ArrayList<T>();
                while (result.next()) items.add(mapper.map(readRow(result)));
                return Collections.unmodifiableList(items);
            }
        }, List::size);
    }
    /** Opens a bounded lazy stream. Transaction and thread-bound integration handles require eager or chunked retrieval. */
    public <T> java.util.stream.Stream<T> stream(CompiledQuery query, RowMapper<T> mapper) {
        checkActive();
        if (transactionConnection != null || config.executionPolicy() == JqlConfig.ExecutionPolicy.VIRTUAL_THREAD_BOUND)
            throw new IllegalStateException("Lazy streams require a standalone virtual execution scope");
        var reference = new java.util.concurrent.atomic.AtomicReference<JdbcStream<T>>();
        var resource = new JdbcStream<T>(engine, this, query, mapper, () -> streams.remove(reference.get()));
        reference.set(resource);
        streams.add(resource);
        if (closing.get()) { resource.close(); throw new IllegalStateException("Jql is closing"); }
        return resource.stream();
    }
    /** Copies one result row, rejecting duplicate labels instead of dropping columns. */
    public static Row readRow(ResultSet result) throws SQLException {
        var metadata = result.getMetaData();
        var values = new LinkedHashMap<String, Object>();
        var labels = new HashSet<String>();
        for (int i = 1; i <= metadata.getColumnCount(); i++) {
            String label = metadata.getColumnLabel(i);
            if (!labels.add(label.toLowerCase(Locale.ROOT))) throw new MappingException("Duplicate column label: " + label);
            values.put(label, result.getObject(i));
        }
        return new Row(values);
    }
    /** Executes a compiled modification. */
    public int update(CompiledQuery query) {
        return observed(query, connection -> {
            try (PreparedStatement statement = prepare(connection, query)) { return statement.executeUpdate(); }
        }, Integer::longValue);
    }
    /** Executes a duplicate-tolerant insert using dialect-specific SQL. */
    public int insertOrIgnore(CompiledQuery query) {
        if (dialect != SqlDialect.ORACLE)
            return update(new CompiledQuery(dialect.insertOrIgnore(query.sql()), query.bindings()));
        if (query.bindings().size() + 2 > dialect.parameterLimit())
            throw new IllegalArgumentException("Dialect parameter limit exceeded");
        var wrapped = new CompiledQuery("BEGIN " + query.sql()
                + "; ? := SQL%ROWCOUNT; EXCEPTION WHEN DUP_VAL_ON_INDEX THEN ? := 0; END;", query.bindings());
        return observed(wrapped, connection -> {
            try (var statement = connection.prepareCall(wrapped.sql())) {
                statement.setQueryTimeout(config.queryTimeoutSeconds());
                bind(statement, query.bindings());
                int output = query.bindings().size() + 1;
                statement.registerOutParameter(output, Types.INTEGER);
                statement.registerOutParameter(output + 1, Types.INTEGER);
                engine.track(statement);
                statement.execute();
                int count = statement.getInt(output);
                return statement.wasNull() ? 0 : count;
            }
        }, Integer::longValue);
    }
    /** Executes a same-shape JDBC batch atomically on this transaction or a new one. */
    public int[] batch(List<CompiledQuery> queries) {
        checkActive();
        if (queries.isEmpty()) return new int[0];
        return withConnection(connection -> {
            if (transactionConnection == null && connection.getAutoCommit())
                return transactionOnConnection(connection, null, false, tx -> tx.batch(queries));
            try (PreparedStatement statement = prepare(connection, queries.getFirst())) {
                for (var query : queries) {
                    if (!queries.getFirst().sql().equals(query.sql())) throw new IllegalArgumentException("Batch rows must have identical columns");
                    bind(statement, query.bindings());
                    statement.addBatch();
                }
                return statement.executeBatch();
            }
        });
    }
    /** Retrieves a generated key; RETURNING is used where supported. */
    public <T> T insertKey(CompiledQuery query, String key, Class<T> type) {
        if (dialect.returning()) {
            var rows = select(new CompiledQuery(query.sql() + " RETURNING " + dialect.name(key), query.bindings()), row -> row.get(key, type));
            if (rows.size() != 1 || rows.getFirst() == null) throw new QueryException("Insert did not return a generated key");
            return rows.getFirst();
        }
        return withConnection(connection -> {
            if (query.bindings().size() > dialect.parameterLimit()) throw new IllegalArgumentException("Dialect parameter limit exceeded");
            try (PreparedStatement statement = dialect == SqlDialect.ORACLE
                    ? connection.prepareStatement(query.sql(), new String[]{dialect.name(key)})
                    : connection.prepareStatement(query.sql(), Statement.RETURN_GENERATED_KEYS)) {
                statement.setQueryTimeout(config.queryTimeoutSeconds());
                bind(statement, query.bindings());
                engine.track(statement);
                statement.executeUpdate();
                try (ResultSet keys = statement.getGeneratedKeys()) {
                    if (!keys.next()) throw new QueryException("Driver returned no generated key");
                    T value = TypeConverter.convert(keys.getObject(1), type);
                    if (value == null) throw new QueryException("Driver returned a null generated key");
                    return value;
                }
            }
        });
    }
    /** Executes and commits one transaction; exceptions cause rollback. */
    public void transaction(Consumer<Jql> callback) { transactionResult(tx -> { callback.accept(tx); return null; }); }
    /** Executes a transaction and returns its result. */
    public <T> T transactionResult(Function<Jql, T> callback) { return transactionResult(null, false, callback); }
    /** Executes with optional JDBC isolation and read-only configuration. Nested calls use savepoints. */
    public <T> T transactionResult(Integer isolation, boolean readOnly, Function<Jql, T> callback) {
        checkActive();
        Objects.requireNonNull(callback);
        if (transactionConnection != null) {
            if (isolation != null || readOnly) throw new IllegalArgumentException("Nested transactions inherit outer settings");
            return withConnection(connection -> {
                Savepoint savepoint = connection.setSavepoint();
                Jql child = new Jql(this, connection);
                try {
                    T value = callback.apply(child);
                    if (dialect != SqlDialect.ORACLE) connection.releaseSavepoint(savepoint);
                    return value;
                } catch (RuntimeException | Error | SQLException e) {
                    try { connection.rollback(savepoint); if (dialect != SqlDialect.ORACLE) connection.releaseSavepoint(savepoint); }
                    catch (SQLException rollback) { rollbackOnly.set(true); e.addSuppressed(rollback); }
                    throw e;
                } finally { child.active = false; }
            });
        }
        return withConnection(connection -> transactionOnConnection(connection, isolation, readOnly, callback));
    }
    private <T> T transactionOnConnection(Connection connection, Integer isolation, boolean readOnly,
            Function<Jql, T> callback) throws SQLException {
        boolean autoCommit = connection.getAutoCommit();
        boolean previousReadOnly = connection.isReadOnly();
        int previousIsolation = connection.getTransactionIsolation();
        if (!autoCommit) throw new IllegalStateException("Connection is already externally transactional; use its integration adapter");
        Jql tx = new Jql(this, connection);
        Throwable primary = null;
        boolean reusable = true;
        try {
            if (isolation != null && isolation != previousIsolation) connection.setTransactionIsolation(isolation);
            if (readOnly != previousReadOnly) connection.setReadOnly(readOnly);
            connection.setAutoCommit(false);
            T value = callback.apply(tx);
            if (Thread.currentThread().isInterrupted()) throw new JqlException("Transaction interrupted before commit");
            if (tx.rollbackOnly.get()) throw new JqlException("Transaction is rollback-only after a savepoint failure");
            connection.commit();
            return value;
        } catch (RuntimeException | Error | SQLException failure) {
            primary = failure;
            try { connection.rollback(); } catch (SQLException rollback) {
                reusable = false;
                failure.addSuppressed(rollback);
                try { connection.abort(Runnable::run); } catch (SQLException abort) { failure.addSuppressed(abort); }
            }
            throw failure;
        } finally {
            tx.active = false;
            try {
                if (reusable) {
                    connection.setAutoCommit(autoCommit);
                    if (connection.isReadOnly() != previousReadOnly) connection.setReadOnly(previousReadOnly);
                    if (connection.getTransactionIsolation() != previousIsolation) connection.setTransactionIsolation(previousIsolation);
                }
            } catch (SQLException restore) {
                try { connection.abort(Runnable::run); } catch (SQLException abort) { restore.addSuppressed(abort); }
                if (primary != null) primary.addSuppressed(restore); else throw restore;
            }
        }
    }
    /** Closes owned execution resources, leaving external DataSources open. */
    @Override public void close() {
        if (transactionConnection != null) throw new IllegalStateException("Transaction lifecycle is managed by its callback");
        engine.checkCloseAllowed();
        if (!closing.compareAndSet(false, true)) return;
        for (var stream : streams) stream.close();
        engine.close();
        active = false;
        if (owned != null) {
            try { owned.close(); } catch (Exception e) { throw new JqlException("Could not close owned DataSource", e); }
        }
    }
}
