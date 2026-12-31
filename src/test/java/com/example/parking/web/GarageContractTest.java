package com.example.parking.web;

import com.atlassian.oai.validator.restassured.OpenApiValidationFilter;
import com.example.parking.service.GarageService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import io.restassured.specification.RequestSpecification;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Contract tests. The API is described in openapi/parking-garage.openapi.json. Here every real
 * request AND response is checked against that file: a wrong field name, type or status code
 * (or an undocumented response) fails the test. Consumers of the API can rely on the file.
 *
 * If the API changes on purpose, regenerate the file:
 *   curl localhost:8080/v3/api-docs  (then delete the "servers" part) and commit it.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "app.sample-data=false")
class GarageContractTest {

    private static final Path SPEC = Path.of("openapi", "parking-garage.openapi.json");

    private final OpenApiValidationFilter contract = new OpenApiValidationFilter(SPEC.toUri().toString());

    @LocalServerPort
    int port;

    @Autowired
    GarageService garage;

    @BeforeEach
    void cleanGarage() {
        garage.reset();
    }

    /** A request that is checked against the contract (explicit settings, so other tests' static settings do not matter). */
    private RequestSpecification api() {
        return RestAssured.given().port(port).basePath("").contentType(ContentType.JSON).filter(contract);
    }

    private void createGarageWithTwoSpots() {
        api().body("{\"name\":\"Level 1\"}").post("/api/floors").then().statusCode(201);
        api().body("{\"floorId\":1,\"name\":\"A\"}").post("/api/bays").then().statusCode(201);
        api().body("{\"bayId\":1,\"spotNumber\":1}").post("/api/spots").then().statusCode(201);
        api().body("{\"bayId\":1,\"spotNumber\":2}").post("/api/spots").then().statusCode(201);
    }

    @Test
    void layoutEndpointsMatchTheContract() {
        createGarageWithTwoSpots();

        api().get("/api/floors").then().statusCode(200);
        api().get("/api/bays").then().statusCode(200);
        api().get("/api/bays?floorId=1").then().statusCode(200);
        api().get("/api/spots").then().statusCode(200);
        api().get("/api/spots?status=AVAILABLE").then().statusCode(200);
        api().get("/api/spots/available").then().statusCode(200);
        api().get("/api/spots/F1-A-001").then().statusCode(200);
        api().body("{\"status\":\"OCCUPIED\"}").patch("/api/spots/F1-A-002/status").then().statusCode(200);
        api().body("{\"status\":\"AVAILABLE\"}").patch("/api/spots/F1-A-002/status").then().statusCode(200);

        api().delete("/api/spots/F1-A-002").then().statusCode(204);
        api().delete("/api/spots/F1-A-001").then().statusCode(204);
        api().delete("/api/bays/1").then().statusCode(204);
        api().delete("/api/floors/1").then().statusCode(204);
    }

    @Test
    void carEndpointsMatchTheContract() {
        createGarageWithTwoSpots();

        api().body("{\"licensePlate\":\"KA01NG8602\"}").post("/api/cars/check-in").then().statusCode(201);
        api().body("{\"licensePlate\":\"AB1234\",\"spotId\":\"F1-A-002\"}").post("/api/cars/check-in").then().statusCode(201);
        api().get("/api/cars").then().statusCode(200);
        api().get("/api/cars/KA01NG8602").then().statusCode(200);
        api().get("/api/cars/history").then().statusCode(200);
        api().get("/api/cars/history?licensePlate=AB1234").then().statusCode(200);
        api().body("{\"licensePlate\":\"KA01NG8602\"}").post("/api/cars/check-out").then().statusCode(200);
        api().get("/api/cars/history?licensePlate=KA01NG8602").then().statusCode(200);
    }

    @Test
    void errorResponsesMatchTheContract() {
        createGarageWithTwoSpots();
        api().body("{\"licensePlate\":\"KA01NG8602\"}").post("/api/cars/check-in").then().statusCode(201);

        // 400 bad input
        api().body("{\"licensePlate\":\"KA01NG860234\"}").post("/api/cars/check-in").then().statusCode(400);
        api().body("{\"name\":\"\"}").post("/api/floors").then().statusCode(400);
        api().body("{\"status\":\"BROKEN\"}").patch("/api/spots/F1-A-002/status").then().statusCode(400);
        api().get("/api/spots?status=FREE").then().statusCode(400);
        // 404 not found
        api().get("/api/spots/NOPE").then().statusCode(404);
        api().body("{\"licensePlate\":\"GHOST1\"}").post("/api/cars/check-out").then().statusCode(404);
        api().delete("/api/floors/99").then().statusCode(404);
        // 409 state does not allow it
        api().body("{\"licensePlate\":\"ka01ng8602\"}").post("/api/cars/check-in").then().statusCode(409);
        api().body("{\"name\":\"level 1\"}").post("/api/floors").then().statusCode(409);
        api().delete("/api/floors/1").then().statusCode(409);
    }

    @Test
    void adminResetMatchesTheContract() {
        createGarageWithTwoSpots();
        api().body("{\"licensePlate\":\"CAR1\"}").post("/api/cars/check-in").then().statusCode(201);

        api().post("/api/admin/reset").then().statusCode(200);
    }

    @Test
    void committedSpecIsUpToDateWithTheRunningApi() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        JsonNode live = mapper.readTree(RestAssured.given().port(port).basePath("").get("/v3/api-docs").asString());
        ((ObjectNode) live).remove("servers");
        JsonNode committed = mapper.readTree(Files.readString(SPEC));
        // "x-..." keys are hand-written notes (e.g. x-quick-reference) that the app does not generate
        List<String> notes = new ArrayList<>();
        committed.fieldNames().forEachRemaining(name -> {
            if (name.startsWith("x-")) {
                notes.add(name);
            }
        });
        ((ObjectNode) committed).remove(notes);

        assertThat(live)
                .as("The API no longer matches openapi/parking-garage.openapi.json. "
                        + "If the change is intended, regenerate the file from /v3/api-docs (without the \"servers\" part).")
                .isEqualTo(committed);
    }
}
