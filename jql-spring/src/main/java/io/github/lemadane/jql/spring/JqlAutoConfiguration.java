package io.github.lemadane.jql.spring;

import io.github.lemadane.jql.Jql;
import javax.sql.DataSource;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;

/** Optional Boot configuration reusing the application's existing DataSource. */
@AutoConfiguration(afterName = {
        "org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration",
        "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration"
})
@ConditionalOnBean(DataSource.class)
public class JqlAutoConfiguration {
    /** Registers the Spring-aware facade when the application has not supplied one. */
    @Bean(destroyMethod = "close")
    @ConditionalOnMissingBean(Jql.class)
    public Jql jql(DataSource source) { return SpringJql.connect(source); }
}
