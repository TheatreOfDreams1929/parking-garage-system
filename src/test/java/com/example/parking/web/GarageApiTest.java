package com.example.parking.web;

import com.example.parking.service.GarageService;
import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;

/**
 * API tests: real HTTP calls (RestAssured) against the running app on a random port.
 * Checks status codes, JSON bodies and the shared error format end to end.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "app.sample-data=false")
class GarageApiTest {

    // Random port of the embedded server
    @LocalServerPort
    int port;

    // Used only to empty the garage before each test
    @Autowired
    GarageService garage;

    /** Point RestAssured at the app and start every test with an empty garage. */
    @BeforeEach
    void setUp() {
        RestAssured.port = port;
        RestAssured.basePath = "/api";
        garage.reset();
    }

    // ---- helpers: build a garage through the API (each call must return 201) ----
    private long createFloor(String name) {
        return given().contentType(ContentType.JSON).body("{\"name\":\"" + name + "\"}")
                .post("/floors").then().statusCode(201).extract().jsonPath().getLong("id");
    }

    private long createBay(long floorId, String name) {
        return given().contentType(ContentType.JSON).body("{\"floorId\":" + floorId + ",\"name\":\"" + name + "\"}")
                .post("/bays").then().statusCode(201).extract().jsonPath().getLong("id");
    }

    private String createSpot(long bayId, int number) {
        return given().contentType(ContentType.JSON).body("{\"bayId\":" + bayId + ",\"spotNumber\":" + number + "}")
                .post("/spots").then().statusCode(201).extract().jsonPath().getString("spotId");
    }

    /** Level 1 / bay A / spots F1-A-001 and F1-A-002. */
    private long createGarageWithTwoSpots() {
        long bayId = createBay(createFloor("Level 1"), "A");
        createSpot(bayId, 1);
        createSpot(bayId, 2);
        return bayId;
    }

    // ------------------------------------------------------------------ happy path

    /** Whole flow: build garage, check in (plate normalised), list/filter, check out, history kept. */
    @Test
    void fullJourneySetupCheckInListCheckOut() {
        createGarageWithTwoSpots();

        given().get("/spots").then().statusCode(200)
                .body("$", hasSize(2))
                .body("[0].spotId", equalTo("F1-A-001"))
                .body("[0].floor", equalTo("Level 1"))
                .body("[0].bay", equalTo("A"))
                .body("[0].spotNumber", equalTo(1))
                .body("[0].status", equalTo("AVAILABLE"));

        given().contentType(ContentType.JSON).body("{\"licensePlate\":\"ka 01 ab 1234\"}")
                .post("/cars/check-in").then().statusCode(201)
                .body("licensePlate", equalTo("KA01AB1234"))
                .body("spotId", equalTo("F1-A-001"))
                .body("checkInTime", notNullValue())
                .body("checkOutTime", nullValue());

        given().get("/spots/available").then().statusCode(200).body("$", hasSize(1)).body("[0].spotId", equalTo("F1-A-002"));
        given().get("/spots?status=OCCUPIED").then().statusCode(200).body("$", hasSize(1));
        given().get("/cars").then().statusCode(200).body("$", hasSize(1));
        given().get("/cars/KA01AB1234").then().statusCode(200).body("spotId", equalTo("F1-A-001"));

        given().contentType(ContentType.JSON).body("{\"licensePlate\":\"KA01AB1234\"}")
                .post("/cars/check-out").then().statusCode(200)
                .body("checkOutTime", notNullValue());

        given().get("/spots/available").then().body("$", hasSize(2));
        given().get("/cars").then().body("$", hasSize(0));
        given().get("/cars/history?licensePlate=KA01AB1234").then().body("$", hasSize(1));
    }

    /** Choose a spot at check-in; block and free a spot by hand with PATCH. */
    @Test
    void checkInToSpecificSpotAndManualStatusUpdate() {
        createGarageWithTwoSpots();

        given().contentType(ContentType.JSON).body("{\"licensePlate\":\"CAR1\",\"spotId\":\"F1-A-002\"}")
                .post("/cars/check-in").then().statusCode(201).body("spotId", equalTo("F1-A-002"));

        given().contentType(ContentType.JSON).body("{\"status\":\"OCCUPIED\"}")
                .patch("/spots/F1-A-001/status").then().statusCode(200).body("status", equalTo("OCCUPIED"));

        given().contentType(ContentType.JSON).body("{\"licensePlate\":\"CAR2\"}")
                .post("/cars/check-in").then().statusCode(409).body("message", equalTo("Garage is full - no available spots"));
    }

    /** Deleting spot, bay and floor (in that order) returns 204 No Content. */
    @Test
    void deleteEndpointsReturn204() {
        long bayId = createGarageWithTwoSpots();
        given().delete("/spots/F1-A-001").then().statusCode(204);
        given().delete("/spots/F1-A-002").then().statusCode(204);
        given().delete("/bays/" + bayId).then().statusCode(204);
        given().delete("/floors/1").then().statusCode(204);
        given().get("/floors").then().body("$", hasSize(0));
    }

    // ------------------------------------------------------------------ business errors -> 400 / 404 / 409

    /** Every error has timestamp, status, error, message and path. */
    @Test
    void errorResponseHasConsistentShape() {
        given().contentType(ContentType.JSON).body("{\"licensePlate\":\"GHOST1\"}")
                .post("/cars/check-out").then().statusCode(404)
                .contentType(ContentType.JSON)
                .body("status", equalTo(404))
                .body("error", equalTo("Not Found"))
                .body("message", equalTo("Car GHOST1 is not parked in the garage"))
                .body("path", equalTo("/api/cars/check-out"))
                .body("timestamp", notNullValue());
    }

    /** Bad input (missing/invalid fields) -> 400. */
    @Test
    void validationErrorsReturn400() {
        createGarageWithTwoSpots();
        given().contentType(ContentType.JSON).body("{\"name\":\"\"}").post("/floors").then().statusCode(400);
        given().contentType(ContentType.JSON).body("{\"name\":\"A\"}").post("/bays").then().statusCode(400)
                .body("message", equalTo("floorId is required"));
        given().contentType(ContentType.JSON).body("{\"bayId\":1,\"spotNumber\":0}").post("/spots").then().statusCode(400);
        given().contentType(ContentType.JSON).body("{\"licensePlate\":\"\"}").post("/cars/check-in").then().statusCode(400);
        given().contentType(ContentType.JSON).body("{\"licensePlate\":\"<script>\"}").post("/cars/check-in").then().statusCode(400);
        given().contentType(ContentType.JSON).body("{\"status\":\"BROKEN\"}").patch("/spots/F1-A-001/status").then().statusCode(400);
        given().get("/spots?status=FREE").then().statusCode(400);
    }

    /** Valid input but the state forbids it (duplicates, full garage, delete non-empty) -> 409. */
    @Test
    void duplicatesAndStateConflictsReturn409() {
        long bayId = createGarageWithTwoSpots();
        given().contentType(ContentType.JSON).body("{\"name\":\"LEVEL 1\"}").post("/floors").then().statusCode(409);
        given().contentType(ContentType.JSON).body("{\"floorId\":1,\"name\":\"a\"}").post("/bays").then().statusCode(409);
        given().contentType(ContentType.JSON).body("{\"bayId\":" + bayId + ",\"spotNumber\":1}").post("/spots").then().statusCode(409);

        given().contentType(ContentType.JSON).body("{\"licensePlate\":\"CAR1\"}").post("/cars/check-in").then().statusCode(201);
        given().contentType(ContentType.JSON).body("{\"licensePlate\":\"CAR1\"}").post("/cars/check-in").then().statusCode(409);
        given().contentType(ContentType.JSON).body("{\"licensePlate\":\"CAR2\",\"spotId\":\"F1-A-001\"}").post("/cars/check-in").then().statusCode(409);
        given().contentType(ContentType.JSON).body("{\"status\":\"AVAILABLE\"}").patch("/spots/F1-A-001/status").then().statusCode(409);
        given().delete("/spots/F1-A-001").then().statusCode(409);
        given().delete("/bays/" + bayId).then().statusCode(409);
        given().delete("/floors/1").then().statusCode(409);
    }

    /** Unknown floor/bay/spot/car -> 404. */
    @Test
    void unknownResourcesReturn404() {
        given().get("/spots/NOPE").then().statusCode(404);
        given().delete("/floors/99").then().statusCode(404);
        given().delete("/bays/99").then().statusCode(404);
        given().get("/bays?floorId=99").then().statusCode(404);
        given().get("/cars/NOTPARKED").then().statusCode(404);
        given().contentType(ContentType.JSON).body("{\"status\":\"OCCUPIED\"}").patch("/spots/NOPE/status").then().statusCode(404);
    }

    // ------------------------------------------------------------------ HTTP-level edge cases

    /** Broken JSON text -> 400 with a clear message. */
    @Test
    void malformedJsonReturns400() {
        given().contentType(ContentType.JSON).body("{\"licensePlate\": ").post("/cars/check-in").then().statusCode(400)
                .body("message", equalTo("Request body is missing or is not valid JSON"));
    }

    /** POST without a body -> 400. */
    @Test
    void missingBodyReturns400() {
        given().contentType(ContentType.JSON).post("/cars/check-in").then().statusCode(400);
    }

    /** {} body -> 400 naming the missing field. */
    @Test
    void emptyJsonObjectReturns400WithFieldMessage() {
        given().contentType(ContentType.JSON).body("{}").post("/cars/check-in").then().statusCode(400)
                .body("message", equalTo("licensePlate is required"));
    }

    /** A string where a number is expected -> 400. */
    @Test
    void wrongJsonTypeReturns400() {
        given().contentType(ContentType.JSON).body("{\"bayId\":1,\"spotNumber\":\"ten\"}").post("/spots").then().statusCode(400);
    }

    /** /floors/abc -> 400 (not a number). */
    @Test
    void nonNumericPathIdReturns400() {
        given().delete("/floors/abc").then().statusCode(400).body("message", containsString("abc"));
    }

    /** Body not sent as JSON -> 415. */
    @Test
    void wrongContentTypeReturns415() {
        given().contentType(ContentType.TEXT).body("CAR1").post("/cars/check-in").then().statusCode(415);
    }

    /** Right URL, wrong verb -> 405. */
    @Test
    void wrongHttpMethodReturns405() {
        given().put("/floors").then().statusCode(405);
    }

    /** Unknown URL -> 404 in the same JSON error format. */
    @Test
    void unknownEndpointReturns404Json() {
        given().get("/does-not-exist").then().statusCode(404).body("status", equalTo(404));
    }

    /** Extra, unknown JSON fields do not break the request. */
    @Test
    void unknownJsonFieldsAreIgnored() {
        given().contentType(ContentType.JSON).body("{\"name\":\"Level 9\",\"extra\":true}").post("/floors").then().statusCode(201);
    }

    /** Admin reset: cars out, blocked spots freed, history kept. */
    @Test
    void resetFreesEveryCarAndBlockedSpotAndKeepsHistory() {
        createGarageWithTwoSpots();
        given().contentType(ContentType.JSON).body("{\"licensePlate\":\"CAR1\"}").post("/cars/check-in").then().statusCode(201);
        given().contentType(ContentType.JSON).body("{\"status\":\"OCCUPIED\"}").patch("/spots/F1-A-002/status").then().statusCode(200);

        given().post("/admin/reset").then().statusCode(200)
                .body("carsCheckedOut", equalTo(1))
                .body("spotsFreed", equalTo(2));

        given().get("/spots/available").then().body("$", hasSize(2));
        given().get("/cars").then().body("$", hasSize(0));
        given().get("/cars/history?licensePlate=CAR1").then()
                .body("$", hasSize(1))
                .body("[0].checkOutTime", notNullValue());
    }

    /** Plate rules: at most 4 digits in a row, at most 10 characters. */
    @Test
    void plateNumberMustHaveAtMostFourDigitsAndPlateAtMostTenCharacters() {
        createGarageWithTwoSpots();

        given().contentType(ContentType.JSON).body("{\"licensePlate\":\"KA01NG860234\"}")
                .post("/cars/check-in").then().statusCode(400)
                .body("message", containsString("at most 4 digits in a row"));
        given().contentType(ContentType.JSON).body("{\"licensePlate\":\"KA01NG860234\"}")
                .post("/cars/check-out").then().statusCode(400)
                .body("message", containsString("at most 4 digits in a row"));
        given().contentType(ContentType.JSON).body("{\"licensePlate\":\"ABCDEFGHIJK\"}")
                .post("/cars/check-in").then().statusCode(400)
                .body("message", containsString("2-10 letters or digits"));

        given().contentType(ContentType.JSON).body("{\"licensePlate\":\"KA01NG8602\"}")
                .post("/cars/check-in").then().statusCode(201)
                .body("licensePlate", equalTo("KA01NG8602"));
    }

    /** The server sets check-in time; a time sent by the client is ignored. */
    @Test
    void clientSuppliedTimestampIsIgnored() {
        createGarageWithTwoSpots();
        given().contentType(ContentType.JSON)
                .body("{\"licensePlate\":\"CAR1\",\"checkInTime\":\"2000-01-01T00:00:00Z\"}")
                .post("/cars/check-in").then().statusCode(201)
                .body("checkInTime", org.hamcrest.Matchers.not(org.hamcrest.Matchers.startsWith("2000")));
    }

    /** The web page (/) and the health check (/actuator/health) respond. */
    @Test
    void uiPageAndHealthCheckAreServed() {
        RestAssured.basePath = "";
        given().get("/").then().statusCode(200).body(containsString("Parking Garage Management"));
        given().get("/actuator/health").then().statusCode(200).body("status", equalTo("UP"));
    }
}
