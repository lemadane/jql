package io.github.lemadane.jql.benchmarks;

import java.util.List;
import java.util.concurrent.*;

/** JMH custom executor: benchmark loops already run on virtual threads, without per-operation dispatch. */
public final class VirtualBenchmarkExecutor extends AbstractExecutorService {
    private final ExecutorService delegate;
    /** Constructor required by JMH's CUSTOM executor contract. */
    public VirtualBenchmarkExecutor(int threads, String prefix) {
        delegate = Executors.newThreadPerTaskExecutor(Thread.ofVirtual().name(prefix, 0).factory());
    }
    @Override public void execute(Runnable command) { delegate.execute(command); }
    @Override public void shutdown() { delegate.shutdown(); }
    @Override public List<Runnable> shutdownNow() { return delegate.shutdownNow(); }
    @Override public boolean isShutdown() { return delegate.isShutdown(); }
    @Override public boolean isTerminated() { return delegate.isTerminated(); }
    @Override public boolean awaitTermination(long timeout, TimeUnit unit) throws InterruptedException { return delegate.awaitTermination(timeout, unit); }
}
