package io.github.lemadane.jql.spring;

import io.github.lemadane.jql.Jql;
import io.github.lemadane.jql.JqlConfig;
import javax.sql.DataSource;
import org.springframework.jdbc.datasource.TransactionAwareDataSourceProxy;

/** Bridges Jql to Spring's thread-bound JDBC transactions without taking DataSource ownership. */
public final class SpringJql {
    private SpringJql() {}
    /** Creates a virtual-thread Jql facade using Spring-aware connection acquisition and release. */
    public static Jql connect(DataSource source) {
        var config = new JqlConfig(JqlConfig.ExecutionPolicy.VIRTUAL_THREAD_BOUND, 32, 30, null);
        return Jql.connect(new TransactionAwareDataSourceProxy(source), config, () -> {
            if (!Thread.currentThread().isVirtual()
                    && (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()
                        || org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()
                        || org.springframework.transaction.support.TransactionSynchronizationManager.hasResource(source))) {
                throw new IllegalStateException("Start the Spring transaction on a virtual thread before executing Jql SQL");
            }
        });
    }
}
