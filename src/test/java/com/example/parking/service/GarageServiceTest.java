package com.example.parking.service;

import com.example.parking.model.Bay;
import com.example.parking.model.Car;
import com.example.parking.model.Floor;
import com.example.parking.model.ParkingSpot;
import com.example.parking.model.SpotStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for every business rule. No Spring, no HTTP - just the service.
 * Tests are grouped in nested classes by behavior: floors, bays, spots, status updates,
 * check-in/out, license plates, reset and concurrency. Time is controlled by {@link TestClock}.
 */
class GarageServiceTest {

    // Fixed start time so timestamps in assertions are predictable
    private static final Instant START = Instant.parse("2026-01-01T09:00:00Z");

    private TestClock clock;
    private GarageService garage;
    private Floor floor1;
    private Bay bayA;

    // Every test starts with a fresh garage that has one floor ("Level 1") and one bay ("A").
    @BeforeEach
    void setUp() {
        clock = new TestClock(START);
        garage = new GarageService(clock);
        floor1 = garage.addFloor("Level 1");
        bayA = garage.addBay(floor1.id(), "A");
    }

    /** Asserts the action fails with an ApiException of the given HTTP status and message text. */
    private static void assertError(Runnable action, HttpStatus status, String messagePart) {
        assertThatThrownBy(action::run)
                .isInstanceOf(ApiException.class)
                .hasMessageContaining(messagePart)
                .extracting(e -> ((ApiException) e).getStatus())
                .isEqualTo(status);
    }

    // ------------------------------------------------------------------ floors

    /** Adding, validating and deleting floors. */
    @Nested
    @DisplayName("Floors")
    class Floors {

        // Name is trimmed; ids are sequential starting after the setUp floor.
        @Test
        void addFloorTrimsNameAndAssignsIncreasingIds() {
            Floor floor2 = garage.addFloor("  Level 2  ");
            assertThat(floor2.name()).isEqualTo("Level 2");
            assertThat(floor2.id()).isEqualTo(floor1.id() + 1);
            assertThat(garage.getFloors()).extracting(Floor::name).containsExactly("Level 1", "Level 2");
        }

        // Null, empty or whitespace-only names -> 400.
        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"   ", "\t"})
        void blankFloorNameIsRejected(String name) {
            assertError(() -> garage.addFloor(name), HttpStatus.BAD_REQUEST, "Floor name is required");
        }

        // Length limit is 50: 51 chars fails (400), exactly 50 passes.
        @Test
        void floorNameLongerThan50CharsIsRejected() {
            assertError(() -> garage.addFloor("x".repeat(51)), HttpStatus.BAD_REQUEST, "at most 50");
        }

        @Test
        void floorNameOfExactly50CharsIsAccepted() {
            assertThat(garage.addFloor("x".repeat(50)).name()).hasSize(50);
        }

        // Floor names are unique, ignoring case -> 409.
        @Test
        void duplicateFloorNameIgnoringCaseIsRejected() {
            assertError(() -> garage.addFloor("level 1"), HttpStatus.CONFLICT, "already exists");
        }

        // Only a floor with no bays can be deleted (409 otherwise, 404 if unknown).
        @Test
        void deleteEmptyFloor() {
            Floor floor2 = garage.addFloor("Level 2");
            garage.deleteFloor(floor2.id());
            assertThat(garage.getFloors()).extracting(Floor::id).containsExactly(floor1.id());
        }

        @Test
        void deleteFloorThatHasBaysIsRejected() {
            assertError(() -> garage.deleteFloor(floor1.id()), HttpStatus.CONFLICT, "still has bays");
        }

        @Test
        void deleteUnknownFloorReturnsNotFound() {
            assertError(() -> garage.deleteFloor(999), HttpStatus.NOT_FOUND, "Floor 999 not found");
        }

        // A deleted floor's id is never handed out again.
        @Test
        void floorIdsAreNotReusedAfterDelete() {
            Floor floor2 = garage.addFloor("Level 2");
            garage.deleteFloor(floor2.id());
            assertThat(garage.addFloor("Level 3").id()).isGreaterThan(floor2.id());
        }
    }

    // ------------------------------------------------------------------ bays

    /** Adding, validating, listing and deleting bays (rows of spots on a floor). */
    @Nested
    @DisplayName("Bays")
    class Bays {

        // Bay names are normalized to trimmed upper case.
        @Test
        void bayNameIsTrimmedAndUpperCased() {
            assertThat(garage.addBay(floor1.id(), " b2 ").name()).isEqualTo("B2");
        }

        // A bay needs an existing floor: missing id -> 400, unknown id -> 404.
        @Test
        void floorIdIsRequired() {
            assertError(() -> garage.addBay(null, "B"), HttpStatus.BAD_REQUEST, "floorId is required");
        }

        @Test
        void bayOnUnknownFloorIsRejected() {
            assertError(() -> garage.addBay(42L, "B"), HttpStatus.NOT_FOUND, "Floor 42 not found");
        }

        // Null, empty or whitespace-only bay names -> 400.
        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"  "})
        void blankBayNameIsRejected(String name) {
            assertError(() -> garage.addBay(floor1.id(), name), HttpStatus.BAD_REQUEST, "Bay name is required");
        }

        // Bay name must be 1-5 ASCII letters/digits: symbols, spaces, non-ASCII, 6+ chars -> 400.
        @ParameterizedTest
        @ValueSource(strings = {"A-1", "B C", "ABCDEF", "#", "Ä"})
        void bayNameWithSymbolsOrTooLongIsRejected(String name) {
            assertError(() -> garage.addBay(floor1.id(), name), HttpStatus.BAD_REQUEST, "1-5 letters or digits");
        }

        // Bay names are unique per floor (ignoring case) but may repeat across floors.
        @Test
        void duplicateBayOnSameFloorIsRejectedIgnoringCase() {
            assertError(() -> garage.addBay(floor1.id(), "a"), HttpStatus.CONFLICT, "already exists");
        }

        @Test
        void sameBayNameOnDifferentFloorIsAllowed() {
            Floor floor2 = garage.addFloor("Level 2");
            assertThat(garage.addBay(floor2.id(), "A").floorId()).isEqualTo(floor2.id());
        }

        // Listing: filter by floor id, or null for all floors; unknown floor -> 404.
        @Test
        void listBaysOfOneFloorOrAllFloors() {
            Floor floor2 = garage.addFloor("Level 2");
            garage.addBay(floor2.id(), "Z");
            assertThat(garage.getBays(floor2.id())).extracting(Bay::name).containsExactly("Z");
            assertThat(garage.getBays(null)).extracting(Bay::name).containsExactly("A", "Z");
        }

        @Test
        void listBaysOfUnknownFloorReturnsNotFound() {
            assertError(() -> garage.getBays(77L), HttpStatus.NOT_FOUND, "Floor 77 not found");
        }

        // Only a bay with no spots can be deleted (409 otherwise, 404 if unknown).
        @Test
        void deleteBayWithSpotsIsRejected() {
            garage.addSpot(bayA.id(), 1);
            assertError(() -> garage.deleteBay(bayA.id()), HttpStatus.CONFLICT, "still has parking spots");
        }

        @Test
        void deleteEmptyBayThenFloor() {
            garage.deleteBay(bayA.id());
            garage.deleteFloor(floor1.id());
            assertThat(garage.getFloors()).isEmpty();
        }

        @Test
        void deleteUnknownBayReturnsNotFound() {
            assertError(() -> garage.deleteBay(500), HttpStatus.NOT_FOUND, "Bay 500 not found");
        }
    }

    // ------------------------------------------------------------------ spots

    /** Creating, identifying, listing, filtering and deleting parking spots. */
    @Nested
    @DisplayName("Parking spots")
    class Spots {

        // Spot id format is F{floorId}-{bay}-{3-digit number}; new spots start AVAILABLE.
        @Test
        void newSpotGetsReadableUniqueIdAndIsAvailable() {
            ParkingSpot spot = garage.addSpot(bayA.id(), 7);
            assertThat(spot.getSpotId()).isEqualTo("F1-A-007");
            assertThat(spot.getFloor()).isEqualTo("Level 1");
            assertThat(spot.getBay()).isEqualTo("A");
            assertThat(spot.getSpotNumber()).isEqualTo(7);
            assertThat(spot.getStatus()).isEqualTo(SpotStatus.AVAILABLE);
        }

        // Same number in different bays is fine; the same number twice in one bay is a 409.
        @Test
        void sameSpotNumberInDifferentBaysGetsDifferentIds() {
            Bay bayB = garage.addBay(floor1.id(), "B");
            assertThat(garage.addSpot(bayA.id(), 1).getSpotId()).isEqualTo("F1-A-001");
            assertThat(garage.addSpot(bayB.id(), 1).getSpotId()).isEqualTo("F1-B-001");
        }

        @Test
        void duplicateSpotNumberInSameBayIsRejected() {
            garage.addSpot(bayA.id(), 1);
            assertError(() -> garage.addSpot(bayA.id(), 1), HttpStatus.CONFLICT, "F1-A-001 already exists");
        }

        // Required fields (400), unknown bay (404).
        @Test
        void bayIdAndSpotNumberAreRequired() {
            assertError(() -> garage.addSpot(null, 1), HttpStatus.BAD_REQUEST, "bayId is required");
            assertError(() -> garage.addSpot(bayA.id(), null), HttpStatus.BAD_REQUEST, "spotNumber is required");
        }

        // Valid spot numbers are 1..999: out-of-range -> 400, both boundaries accepted.
        @ParameterizedTest
        @ValueSource(ints = {0, -1, 1000, Integer.MAX_VALUE, Integer.MIN_VALUE})
        void spotNumberOutsideOneTo999IsRejected(int number) {
            assertError(() -> garage.addSpot(bayA.id(), number), HttpStatus.BAD_REQUEST, "between 1 and 999");
        }

        @ParameterizedTest
        @ValueSource(ints = {1, 999})
        void spotNumberBoundariesAreAccepted(int number) {
            assertThat(garage.addSpot(bayA.id(), number).getSpotNumber()).isEqualTo(number);
        }

        @Test
        void spotOnUnknownBayIsRejected() {
            assertError(() -> garage.addSpot(99L, 1), HttpStatus.NOT_FOUND, "Bay 99 not found");
        }

        // Listing is sorted by floor, bay, then number - numerically, so F2 comes before F10.
        @Test
        void listAllSpotsSortedById() {
            garage.addSpot(bayA.id(), 3);
            garage.addSpot(bayA.id(), 1);
            garage.addSpot(bayA.id(), 2);
            assertThat(garage.getSpots(null)).extracting(ParkingSpot::getSpotId)
                    .containsExactly("F1-A-001", "F1-A-002", "F1-A-003");
        }

        @Test
        void spotsAreOrderedByFloorBayAndNumberNotByIdText() {
            garage.addSpot(bayA.id(), 1);
            for (int level = 2; level <= 10; level++) {
                Floor floor = garage.addFloor("Level " + level);
                garage.addSpot(garage.addBay(floor.id(), "A").id(), 1);
            }
            assertThat(garage.getSpots(null)).extracting(ParkingSpot::getSpotId).containsExactly(
                    "F1-A-001", "F2-A-001", "F3-A-001", "F4-A-001", "F5-A-001",
                    "F6-A-001", "F7-A-001", "F8-A-001", "F9-A-001", "F10-A-001");
        }

        @Test
        void autoAssignmentGoesToFloorTwoBeforeFloorTen() {
            garage.addSpot(bayA.id(), 1);
            for (int level = 2; level <= 10; level++) {
                Floor floor = garage.addFloor("Level " + level);
                garage.addSpot(garage.addBay(floor.id(), "A").id(), 1);
            }
            assertThat(garage.checkIn("CAR1", null).getSpotId()).isEqualTo("F1-A-001");
            assertThat(garage.checkIn("CAR2", null).getSpotId()).isEqualTo("F2-A-001");
            assertThat(garage.checkIn("CAR3", null).getSpotId()).isEqualTo("F3-A-001");
        }

        // Status filters: available/occupied (case- and space-insensitive); unknown value -> 400.
        @Test
        void listOnlyAvailableOrOnlyOccupied() {
            garage.addSpot(bayA.id(), 1);
            garage.addSpot(bayA.id(), 2);
            garage.checkIn("CAR1", "F1-A-001");

            assertThat(garage.getAvailableSpots()).extracting(ParkingSpot::getSpotId).containsExactly("F1-A-002");
            assertThat(garage.getSpots("occupied")).extracting(ParkingSpot::getSpotId).containsExactly("F1-A-001");
            assertThat(garage.getSpots(" AVAILABLE ")).hasSize(1);
        }

        @Test
        void unknownStatusFilterIsRejected() {
            assertError(() -> garage.getSpots("FREE"), HttpStatus.BAD_REQUEST, "Invalid status 'FREE'");
        }

        @Test
        void emptyGarageReturnsEmptyLists() {
            assertThat(garage.getSpots(null)).isEmpty();
            assertThat(garage.getAvailableSpots()).isEmpty();
        }

        // Lookup by spot id ignores case and surrounding spaces; unknown/null id -> 404.
        @Test
        void getSpotIsCaseInsensitiveAndTrimmed() {
            garage.addSpot(bayA.id(), 1);
            assertThat(garage.getSpot(" f1-a-001 ").getSpotId()).isEqualTo("F1-A-001");
        }

        @Test
        void getUnknownSpotReturnsNotFound() {
            assertError(() -> garage.getSpot("NOPE"), HttpStatus.NOT_FOUND, "Spot NOPE not found");
            assertError(() -> garage.getSpot(null), HttpStatus.NOT_FOUND, "not found");
        }

        // A spot can be deleted only while available; an occupied one -> 409.
        @Test
        void deleteAvailableSpot() {
            garage.addSpot(bayA.id(), 1);
            garage.deleteSpot("F1-A-001");
            assertThat(garage.getSpots(null)).isEmpty();
        }

        @Test
        void deleteOccupiedSpotIsRejected() {
            garage.addSpot(bayA.id(), 1);
            garage.checkIn("CAR1", null);
            assertError(() -> garage.deleteSpot("F1-A-001"), HttpStatus.CONFLICT, "is occupied");
        }
    }

    // ------------------------------------------------------------------ status update

    /** Manually setting a spot AVAILABLE/OCCUPIED (e.g. blocking a spot for maintenance). */
    @Nested
    @DisplayName("Spot status update")
    class StatusUpdate {

        @BeforeEach
        void addSpot() {
            garage.addSpot(bayA.id(), 1);
        }

        // Toggle an empty spot both ways; status text is case-insensitive; repeating is a no-op.
        @Test
        void markEmptySpotOccupiedAndBackToAvailable() {
            assertThat(garage.updateSpotStatus("F1-A-001", "OCCUPIED").getStatus()).isEqualTo(SpotStatus.OCCUPIED);
            assertThat(garage.updateSpotStatus("F1-A-001", "available").getStatus()).isEqualTo(SpotStatus.AVAILABLE);
        }

        @Test
        void settingSameStatusAgainIsHarmless() {
            garage.updateSpotStatus("F1-A-001", "AVAILABLE");
            assertThat(garage.getSpot("F1-A-001").getStatus()).isEqualTo(SpotStatus.AVAILABLE);
        }

        // A manually blocked spot is skipped by auto-assignment and refused when requested.
        @Test
        void manuallyOccupiedSpotCannotBeUsedForCheckIn() {
            garage.updateSpotStatus("F1-A-001", "OCCUPIED");
            assertError(() -> garage.checkIn("CAR1", "F1-A-001"), HttpStatus.CONFLICT, "not available");
            assertError(() -> garage.checkIn("CAR1", null), HttpStatus.CONFLICT, "Garage is full");
        }

        // Cannot free a spot that still has a car; it must be checked out instead (409).
        @Test
        void spotWithParkedCarCannotBeMarkedAvailable() {
            garage.checkIn("CAR1", "F1-A-001");
            assertError(() -> garage.updateSpotStatus("F1-A-001", "AVAILABLE"),
                    HttpStatus.CONFLICT, "has car CAR1 parked");
            assertThat(garage.getSpot("F1-A-001").getStatus()).isEqualTo(SpotStatus.OCCUPIED);
        }

        // Validation: missing/unknown status -> 400; unknown spot wins with 404.
        @Test
        void missingOrInvalidStatusIsRejected() {
            assertError(() -> garage.updateSpotStatus("F1-A-001", null), HttpStatus.BAD_REQUEST, "status is required");
            assertError(() -> garage.updateSpotStatus("F1-A-001", ""), HttpStatus.BAD_REQUEST, "Invalid status");
            assertError(() -> garage.updateSpotStatus("F1-A-001", "BROKEN"), HttpStatus.BAD_REQUEST, "Invalid status");
        }

        @Test
        void unknownSpotIsNotFoundEvenWithInvalidStatus() {
            assertError(() -> garage.updateSpotStatus("X", "BROKEN"), HttpStatus.NOT_FOUND, "Spot X not found");
        }
    }

    // ------------------------------------------------------------------ check-in / check-out

    /** Parking a car (auto or chosen spot), leaving, history, and the failure cases. Has 2 spots. */
    @Nested
    @DisplayName("Check-in and check-out")
    class CheckInOut {

        @BeforeEach
        void addSpots() {
            garage.addSpot(bayA.id(), 1);
            garage.addSpot(bayA.id(), 2);
        }

        @Test
        void checkInAssignsFirstAvailableSpotAndRecordsTime() {
            Car car = garage.checkIn("KA01AB1234", null);

            assertThat(car.getLicensePlate()).isEqualTo("KA01AB1234");
            assertThat(car.getSpotId()).isEqualTo("F1-A-001");
            assertThat(car.getCheckInTime()).isEqualTo(START);
            assertThat(car.getCheckOutTime()).isNull();
            assertThat(car.isParked()).isTrue();
            assertThat(garage.getSpot("F1-A-001").getStatus()).isEqualTo(SpotStatus.OCCUPIED);
        }

        @Test
        void blankSpotIdMeansAnySpot() {
            assertThat(garage.checkIn("CAR1", "   ").getSpotId()).isEqualTo("F1-A-001");
        }

        @Test
        void checkInToRequestedSpot() {
            assertThat(garage.checkIn("CAR1", "f1-a-002").getSpotId()).isEqualTo("F1-A-002");
        }

        @Test
        void checkInToUnknownSpotReturnsNotFound() {
            assertError(() -> garage.checkIn("CAR1", "F9-Z-999"), HttpStatus.NOT_FOUND, "not found");
        }

        @Test
        void checkInToOccupiedSpotIsRejected() {
            garage.checkIn("CAR1", "F1-A-001");
            assertError(() -> garage.checkIn("CAR2", "F1-A-001"), HttpStatus.CONFLICT, "not available");
        }

        @Test
        void sameCarCannotBeCheckedInTwice() {
            garage.checkIn("CAR1", null);
            assertError(() -> garage.checkIn("car1", null), HttpStatus.CONFLICT, "already parked in spot F1-A-001");
            assertThat(garage.getAvailableSpots()).hasSize(1);
        }

        @Test
        void fullGarageRejectsCheckIn() {
            garage.checkIn("CAR1", null);
            garage.checkIn("CAR2", null);
            assertError(() -> garage.checkIn("CAR3", null), HttpStatus.CONFLICT, "Garage is full");
        }

        @Test
        void garageWithNoSpotsAtAllIsFull() {
            GarageService empty = new GarageService(clock);
            assertError(() -> empty.checkIn("CAR1", null), HttpStatus.CONFLICT, "Garage is full");
        }

        @Test
        void checkOutFreesSpotAndRecordsTime() {
            garage.checkIn("CAR1", null);
            clock.advance(Duration.ofHours(2));

            Car car = garage.checkOut("CAR1");

            assertThat(car.getCheckOutTime()).isEqualTo(START.plus(Duration.ofHours(2)));
            assertThat(car.isParked()).isFalse();
            assertThat(garage.getSpot("F1-A-001").getStatus()).isEqualTo(SpotStatus.AVAILABLE);
            assertThat(garage.getParkedCars()).isEmpty();
        }

        @Test
        void checkOutOfCarNotInGarageReturnsNotFound() {
            assertError(() -> garage.checkOut("GHOST1"), HttpStatus.NOT_FOUND, "GHOST1 is not parked");
        }

        @Test
        void checkingOutTwiceReturnsNotFound() {
            garage.checkIn("CAR1", null);
            garage.checkOut("CAR1");
            assertError(() -> garage.checkOut("CAR1"), HttpStatus.NOT_FOUND, "is not parked");
        }

        @Test
        void carCanParkAgainAfterCheckOutAndHistoryKeepsBothVisits() {
            garage.checkIn("CAR1", "F1-A-001");
            clock.advance(Duration.ofMinutes(30));
            garage.checkOut("CAR1");
            clock.advance(Duration.ofMinutes(30));
            garage.checkIn("CAR1", "F1-A-002");

            List<Car> history = garage.getHistory("CAR1");
            assertThat(history).extracting(Car::getSpotId).containsExactly("F1-A-002", "F1-A-001"); // newest first
            assertThat(history.get(1).getCheckOutTime()).isNotNull();
            assertThat(history.get(0).getCheckOutTime()).isNull();
        }

        @Test
        void historyWithoutFilterContainsAllCars() {
            garage.checkIn("CAR1", null);
            clock.advance(Duration.ofMinutes(1));
            garage.checkIn("CAR2", null);
            assertThat(garage.getHistory(null)).extracting(Car::getLicensePlate).containsExactly("CAR2", "CAR1");
            assertThat(garage.getHistory("  ")).hasSize(2);
        }

        @Test
        void freedSpotCanBeReusedByAnotherCar() {
            garage.checkIn("CAR1", "F1-A-001");
            garage.checkOut("CAR1");
            assertThat(garage.checkIn("CAR2", "F1-A-001").getSpotId()).isEqualTo("F1-A-001");
        }

        @Test
        void findParkedCarByPlate() {
            garage.checkIn("KA01AB1234", null);
            assertThat(garage.getParkedCar("ka-01-ab-1234").getSpotId()).isEqualTo("F1-A-001");
            assertError(() -> garage.getParkedCar("OTHER1"), HttpStatus.NOT_FOUND, "is not parked");
        }
    }

    // ------------------------------------------------------------------ licence plates

    /** Plate normalisation (case, spaces, hyphens) and validation (length, characters, digits). */
    @Nested
    @DisplayName("License plate rules")
    class LicensePlates {

        @ParameterizedTest
        @ValueSource(strings = {"KA01AB1234", "ka01ab1234", " KA 01 AB 1234 ", "KA-01-AB-1234", "ka01-ab 1234"})
        void differentWritingsOfSamePlateAreNormalized(String input) {
            assertThat(GarageService.normalizePlate(input)).isEqualTo("KA01AB1234");
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"   "})
        void missingPlateIsRejected(String plate) {
            assertError(() -> GarageService.normalizePlate(plate), HttpStatus.BAD_REQUEST, "licensePlate is required");
        }

        @ParameterizedTest
        @ValueSource(strings = {"A", "ABCDEFGHIJK", "ABCDEFGHIJKLM", "AB@12", "<script>", "KA01'; DROP", "---", "ÄB12"})
        void invalidPlatesAreRejected(String plate) {
            assertError(() -> GarageService.normalizePlate(plate), HttpStatus.BAD_REQUEST, "2-10 letters or digits");
        }

        @ParameterizedTest
        @ValueSource(strings = {"AB", "ABCDEFGHIJ", "KA01NG8602"})
        void plateLengthBoundariesAreAccepted(String plate) {
            assertThat(GarageService.normalizePlate(plate)).isEqualTo(plate);
        }

        @Test
        void plateOfElevenCharactersIsRejectedEvenIfWrittenWithSpaces() {
            assertError(() -> GarageService.normalizePlate("KA 01 NG 8602 X"), HttpStatus.BAD_REQUEST, "2-10 letters or digits");
        }

        @ParameterizedTest
        @ValueSource(strings = {"AB1", "AB12", "AB123", "AB1234", "KA01NG8602", "1234", "12AB3456"})
        void numbersOfUpToFourDigitsAreAccepted(String plate) {
            assertThat(GarageService.normalizePlate(plate)).isEqualTo(plate);
        }

        @ParameterizedTest
        @ValueSource(strings = {"AB12345", "KA01N86023", "12345", "12345AB", "KA 01 NG 86 0234", "KA01-NG-86023", "KA01NG860234"})
        void numbersOfMoreThanFourDigitsInARowAreRejected(String plate) {
            assertError(() -> GarageService.normalizePlate(plate), HttpStatus.BAD_REQUEST, "at most 4 digits in a row");
        }

        @Test
        void samePlateWrittenDifferentlyIsTreatedAsSameCar() {
            garage.addSpot(bayA.id(), 1);
            garage.addSpot(bayA.id(), 2);
            garage.checkIn("KA 01 AB 1234", null);
            assertError(() -> garage.checkIn("ka-01-ab-1234", null), HttpStatus.CONFLICT, "already parked");
            assertThat(garage.checkOut("ka01ab1234").getLicensePlate()).isEqualTo("KA01AB1234");
        }
    }

    // ------------------------------------------------------------------ reset (free all spots)

    /** freeAllSpots(): checks out all cars, frees blocked spots, keeps layout and history. */
    @Nested
    @DisplayName("Reset (free all spots)")
    class Reset {

        @BeforeEach
        void addSpots() {
            garage.addSpot(bayA.id(), 1);
            garage.addSpot(bayA.id(), 2);
            garage.addSpot(bayA.id(), 3);
        }

        @Test
        void checksOutParkedCarsAndFreesBlockedSpots() {
            garage.checkIn("CAR1", null);
            garage.checkIn("CAR2", null);
            garage.updateSpotStatus("F1-A-003", "OCCUPIED");

            GarageService.ResetResult result = garage.freeAllSpots();

            assertThat(result.carsCheckedOut()).isEqualTo(2);
            assertThat(result.spotsFreed()).isEqualTo(3);
            assertThat(garage.getAvailableSpots()).hasSize(3);
            assertThat(garage.getParkedCars()).isEmpty();
        }

        @Test
        void keepsLayoutAndHistoryAndStampsCheckOutTime() {
            garage.checkIn("CAR1", null);
            clock.advance(Duration.ofMinutes(90));

            garage.freeAllSpots();

            assertThat(garage.getFloors()).hasSize(1);
            assertThat(garage.getBays(null)).hasSize(1);
            assertThat(garage.getSpots(null)).hasSize(3);
            List<Car> history = garage.getHistory("CAR1");
            assertThat(history).hasSize(1);
            assertThat(history.get(0).getCheckInTime()).isEqualTo(START);
            assertThat(history.get(0).getCheckOutTime()).isEqualTo(START.plus(Duration.ofMinutes(90)));
        }

        @Test
        void carsCanParkAgainAfterTheReset() {
            garage.checkIn("CAR1", null);
            garage.freeAllSpots();

            assertThat(garage.checkIn("CAR1", null).getSpotId()).isEqualTo("F1-A-001");
        }

        @Test
        void onAnAlreadyFreeGarageNothingChanges() {
            GarageService.ResetResult result = garage.freeAllSpots();

            assertThat(result.carsCheckedOut()).isZero();
            assertThat(result.spotsFreed()).isZero();
            assertThat(garage.getAvailableSpots()).hasSize(3);
        }

        @Test
        void onAGarageWithNoSpotsItIsHarmless() {
            GarageService empty = new GarageService(clock);

            assertThat(empty.freeAllSpots()).isEqualTo(new GarageService.ResetResult(0, 0));
        }

        @Test
        void aSecondResetFindsNothingLeftToFree() {
            garage.checkIn("CAR1", null);
            garage.freeAllSpots();

            assertThat(garage.freeAllSpots()).isEqualTo(new GarageService.ResetResult(0, 0));
        }
    }

    // ------------------------------------------------------------------ concurrency

    /** Many threads at once must never get the same spot (service methods are synchronized). */
    @Nested
    @DisplayName("Concurrency")
    class Concurrency {

        @Test
        void fiftyCarsRacingForTenSpotsNeverShareASpot() throws Exception {
            for (int n = 1; n <= 10; n++) {
                garage.addSpot(bayA.id(), n);
            }
            ExecutorService pool = Executors.newFixedThreadPool(16);
            CountDownLatch start = new CountDownLatch(1);
            List<Future<String>> results = new ArrayList<>();
            for (int i = 0; i < 50; i++) {
                String plate = "CAR" + i;
                results.add(pool.submit(() -> {
                    start.await();
                    try {
                        return garage.checkIn(plate, null).getSpotId();
                    } catch (ApiException e) {
                        return null;
                    }
                }));
            }
            start.countDown();

            List<String> assigned = new ArrayList<>();
            for (Future<String> result : results) {
                String spotId = result.get();
                if (spotId != null) {
                    assigned.add(spotId);
                }
            }
            pool.shutdown();

            assertThat(assigned).hasSize(10).doesNotHaveDuplicates();
            assertThat(garage.getAvailableSpots()).isEmpty();
            assertThat(garage.getParkedCars()).hasSize(10);
        }

        @Test
        void sameCarCheckedInFromTwoThreadsOnlyParksOnce() throws Exception {
            garage.addSpot(bayA.id(), 1);
            garage.addSpot(bayA.id(), 2);
            ExecutorService pool = Executors.newFixedThreadPool(2);
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Boolean>> results = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    try {
                        garage.checkIn("SAMECAR", null);
                        return true;
                    } catch (ApiException e) {
                        return false;
                    }
                }));
            }
            start.countDown();
            int successes = 0;
            for (Future<Boolean> r : results) {
                successes += r.get() ? 1 : 0;
            }
            pool.shutdown();

            assertThat(successes).isEqualTo(1);
            assertThat(garage.getAvailableSpots()).hasSize(1);
        }
    }

    // ------------------------------------------------------------------ sample data

    /** Start-up demo data: 2 floors x 2 bays x 5 spots = 20 available spots. */
    @Test
    void sampleDataCreatesTwentyAvailableSpots() {
        garage.reset();
        garage.loadSampleData();
        assertThat(garage.getFloors()).hasSize(2);
        assertThat(garage.getBays(null)).hasSize(4);
        assertThat(garage.getSpots(null)).hasSize(20);
        assertThat(garage.getAvailableSpots()).hasSize(20);
    }

    /** A clock the test can move forward, so timestamps are predictable. */
    static class TestClock extends Clock {
        private Instant now;

        TestClock(Instant start) {
            this.now = start;
        }

        /** Moves "now" forward, e.g. to test check-out later than check-in. */
        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }
}
