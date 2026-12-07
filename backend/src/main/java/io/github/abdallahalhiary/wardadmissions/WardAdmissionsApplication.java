package io.github.abdallahalhiary.wardadmissions;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;

// Spring Boot would otherwise create an in-memory "user" account with a generated
// password and print it to the log. Staff accounts come from the database (Stage 4).
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
public class WardAdmissionsApplication {

    public static void main(String[] args) {
        SpringApplication.run(WardAdmissionsApplication.class, args);
    }
}
