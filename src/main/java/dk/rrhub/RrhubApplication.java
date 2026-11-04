package dk.rrhub;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Programmets startpunkt. Spring Boot starter webserveren (port 8082), forbinder til databasen
 * (se application.properties) og finder alle klasser i denne pakke og dens undermapper.
 */
@SpringBootApplication
public class RrhubApplication {

    public static void main(String[] args) {
        SpringApplication.run(RrhubApplication.class, args);
    }
}
