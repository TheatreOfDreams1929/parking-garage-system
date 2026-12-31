package com.example.parking.ui;

import io.cucumber.spring.CucumberContextConfiguration;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * Starts the app once on a random port for all Cucumber scenarios. The step classes
 * read the port with @Value("${local.server.port}") and open the browser on it.
 */
@CucumberContextConfiguration
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "app.sample-data=false")
public class CucumberSpringConfig {
}
