package io.insureai;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
@SpringBootApplication(exclude=org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration.class)
public class InsureAI {
    public static void main(String[] args) {
        if (java.util.Arrays.asList(args).contains("--migrate-only")) {
            String url = java.util.Objects.requireNonNull(System.getenv("DATABASE_URL"), "DATABASE_URL");
            String user = java.util.Objects.requireNonNull(System.getenv("DATABASE_USER"), "DATABASE_USER");
            String password = java.util.Objects.requireNonNull(System.getenv("DATABASE_PASSWORD"), "DATABASE_PASSWORD");
            org.flywaydb.core.Flyway.configure().dataSource(url,user,password)
                .locations("classpath:db/migration","classpath:db/vendor/{vendor}").load().migrate();
            return;
        }
        SpringApplication.run(InsureAI.class,args);
    }
}
