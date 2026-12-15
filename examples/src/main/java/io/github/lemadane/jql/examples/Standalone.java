package io.github.lemadane.jql.examples;

import io.github.lemadane.jql.Jql;
import java.util.Map;

/** Runnable SQLite/PostgreSQL/MySQL example using a disposable jql_example_users table. */
public final class Standalone {
    private Standalone() {}
    /** Uses JQL_URL, JQL_USER and JQL_PASSWORD, defaulting to a local SQLite file. */
    public static void main(String[] args) {
        String url = System.getenv().getOrDefault("JQL_URL", "jdbc:sqlite:jql-example.db");
        String user = System.getenv("JQL_USER");
        try (var db = user == null ? Jql.connect(url) : Jql.connect(url, user, System.getenv("JQL_PASSWORD"))) {
            db.schema().createTableIfNotExists("jql_example_users", table -> {
                table.id(); table.string("name").notNull(); table.string("email").unique(); table.bool("active").defaultValue(true);
            });
            db.transaction(tx -> {
                tx.table("jql_example_users").upsert(Map.of("name", "Lemuel", "email", "lemuel@example.com", "active", true),
                        java.util.List.of("email"), java.util.List.of("name", "active"));
            });
            record User(long id, String name, String email, boolean active) {}
            var users = db.table("jql_example_users").where("active", true).orderBy("name").get(User.class);
            users.forEach(System.out::println);
        }
    }
}
