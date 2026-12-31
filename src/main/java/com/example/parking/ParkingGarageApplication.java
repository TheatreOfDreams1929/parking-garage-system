package com.example.parking;

import com.example.parking.service.GarageService;
import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.info.Info;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

import java.time.Clock;

/**
 * Entry point of the Spring Boot app. Starts the embedded web server (port 8080 by default),
 * serves the REST API under /api, the Swagger docs, and the demo UI (static/index.html).
 */
@SpringBootApplication
@OpenAPIDefinition(info = @Info(title = "Parking Garage API", version = "1.0.0",
        description = "Manage garage floors, bays and spots, and check cars in and out."))
public class ParkingGarageApplication {

    /** Standard Spring Boot start-up. */
    public static void main(String[] args) {
        SpringApplication.run(ParkingGarageApplication.class, args);
    }

    /** Injected into the service so tests can control "now" for check-in/check-out times. */
    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    /** Loads 2 floors / 4 bays / 20 spots at startup when app.sample-data=true. */
    @Bean
    public CommandLineRunner sampleData(GarageService garage, @Value("${app.sample-data:false}") boolean enabled) {
        return args -> {
            if (enabled) {
                garage.loadSampleData();
            }
        };
    }
}
