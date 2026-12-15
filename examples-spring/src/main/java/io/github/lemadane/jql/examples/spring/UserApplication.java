package io.github.lemadane.jql.examples.spring;

import io.github.lemadane.jql.Jql;
import org.springframework.boot.*;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.sqlite.SQLiteDataSource;
import javax.sql.DataSource;
import java.util.*;

/** Local development REST example. Authentication and deployment policy belong to the application. */
@SpringBootApplication
public class UserApplication {
    /** Starts the local Spring Boot HTTP application. */
    public static void main(String[] args) { SpringApplication.run(UserApplication.class, args); }
    /** Reuses one DataSource with Spring's transaction manager and Jql auto-configuration. */
    @Bean public DataSource dataSource() {
        var source = new SQLiteDataSource();
        source.setUrl(System.getenv().getOrDefault("JQL_URL", "jdbc:sqlite:jql-rest-example.db"));
        return source;
    }
    /** Initializes only the example table; production applications should register migrations explicitly. */
    @Bean public ApplicationRunner initialize(Jql db) {
        return args -> db.schema().createTableIfNotExists("users", table -> {
            table.id(); table.string("name").notNull(); table.string("email").unique().notNull();
        });
    }
    /** HTTP representation of a stored user. */
    public record User(long id, String name, String email) {}
    /** Explicit allowlist of fields accepted for inserts. */
    public record CreateUser(String name, String email) {}
    /** Minimal endpoints demonstrating ordinary synchronous use. */
    @RestController @RequestMapping("/users")
    public static class Users {
        private final Jql db;
        public Users(Jql db) { this.db = db; }
        @GetMapping public List<User> list() { return db.table("users").orderBy("id").limit(100).get(User.class); }
        @PostMapping @Transactional public User create(@RequestBody CreateUser input) {
            if (input.name() == null || input.name().isBlank() || input.email() == null || input.email().isBlank())
                throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST, "Name and email are required");
            long id = db.table("users").insertGetId(input, Long.class);
            return db.table("users").findOrFail(id, User.class);
        }
    }
}
