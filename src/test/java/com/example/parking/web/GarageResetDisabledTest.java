package com.example.parking.web;

import io.restassured.RestAssured;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;

/** The reset endpoint must refuse to work when it is switched off (app.reset-enabled=false, e.g. in production). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"app.sample-data=false", "app.reset-enabled=false"})
class GarageResetDisabledTest {

    // Random port of the embedded server
    @LocalServerPort
    int port;

    @BeforeEach
    void setUp() {
        RestAssured.port = port;
        RestAssured.basePath = "/api";
    }

    /** With the flag off, POST /api/admin/reset -> 403 Forbidden with the standard error body. */
    @Test
    void resetReturns403WhenSwitchedOff() {
        given().post("/admin/reset").then().statusCode(403)
                .body("status", equalTo(403))
                .body("error", equalTo("Forbidden"))
                .body("message", containsString("disabled"));
    }
}
