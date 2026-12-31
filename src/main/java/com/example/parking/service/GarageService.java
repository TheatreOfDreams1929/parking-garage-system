package com.example.parking.service;

import com.example.parking.model.Bay;
import com.example.parking.model.Car;
import com.example.parking.model.Floor;
import com.example.parking.model.ParkingSpot;
import com.example.parking.model.SpotStatus;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * All business rules of the garage live in this one class.
 *
 * Data is kept in memory (simple maps). Every public method is "synchronized",
 * so only one request changes the garage at a time - this is what stops two
 * cars from being given the same spot.
 */
@Service
public class GarageService {

    // Validation limits
    private static final int MAX_NAME_LENGTH = 50;
    private static final int MAX_SPOT_NUMBER = 999;
    private static final int MAX_PLATE_LENGTH = 10;
    private static final int MAX_PLATE_NUMBER_DIGITS = 4;

    /**
     * Natural order of spots: floor, then bay, then spot number. (Not by the ID text:
     * as text "F10-A-001" would sort before "F2-A-001".)
     */
    private static final Comparator<ParkingSpot> SPOT_ORDER = Comparator
            .comparingLong(ParkingSpot::getFloorId)
            .thenComparing(ParkingSpot::getBay)
            .thenComparingInt(ParkingSpot::getSpotNumber);

    // Injected clock: lets tests fix "now" for check-in/check-out times
    private final Clock clock;

    // In-memory storage (LinkedHashMap keeps insertion order)
    private final Map<Long, Floor> floors = new LinkedHashMap<>();
    private final Map<Long, Bay> bays = new LinkedHashMap<>();
    private final Map<String, ParkingSpot> spots = new LinkedHashMap<>();
    private final Map<String, Car> parkedCars = new LinkedHashMap<>();   // licensePlate -> car currently inside
    private final List<Car> history = new ArrayList<>();                 // every visit, including finished ones

    // Simple ID counters (no database)
    private long nextFloorId = 1;
    private long nextBayId = 1;

    public GarageService(Clock clock) {
        this.clock = clock;
    }

    // ---------------------------------------------------------------- floors

    /** All floors in creation order. */
    public synchronized List<Floor> getFloors() {
        return List.copyOf(floors.values());
    }

    /** Creates a floor. Name is required, max 50 chars and unique (case-insensitive). */
    public synchronized Floor addFloor(String name) {
        String cleanName = requireText(name, "Floor name");
        boolean duplicate = floors.values().stream().anyMatch(f -> f.name().equalsIgnoreCase(cleanName));
        if (duplicate) {
            throw ApiException.conflict("Floor '" + cleanName + "' already exists");
        }
        Floor floor = new Floor(nextFloorId++, cleanName);
        floors.put(floor.id(), floor);
        return floor;
    }

    /** Deletes an empty floor; refused while it still has bays. */
    public synchronized void deleteFloor(long floorId) {
        findFloor(floorId);
        if (bays.values().stream().anyMatch(b -> b.floorId() == floorId)) {
            throw ApiException.conflict("Floor " + floorId + " still has bays. Delete the bays first");
        }
        floors.remove(floorId);
    }

    // ---------------------------------------------------------------- bays

    /** floorId is optional: null returns the bays of all floors. */
    public synchronized List<Bay> getBays(Long floorId) {
        if (floorId != null) {
            findFloor(floorId);
        }
        return bays.values().stream()
                .filter(b -> floorId == null || b.floorId() == floorId)
                .toList();
    }

    /** Creates a bay on a floor. Name: 1-5 letters/digits, stored upper-case, unique per floor. */
    public synchronized Bay addBay(Long floorId, String name) {
        if (floorId == null) {
            throw ApiException.badRequest("floorId is required");
        }
        findFloor(floorId);
        // Bay name becomes part of the spot ID, so keep it short and simple: letters/digits only.
        String cleanName = requireText(name, "Bay name").toUpperCase(Locale.ROOT);
        if (!cleanName.matches("[A-Z0-9]{1,5}")) {
            throw ApiException.badRequest("Bay name must be 1-5 letters or digits, e.g. 'A' or 'B2'");
        }
        boolean duplicate = bays.values().stream()
                .anyMatch(b -> b.floorId() == floorId && b.name().equals(cleanName));
        if (duplicate) {
            throw ApiException.conflict("Bay '" + cleanName + "' already exists on floor " + floorId);
        }
        Bay bay = new Bay(nextBayId++, floorId, cleanName);
        bays.put(bay.id(), bay);
        return bay;
    }

    /** Deletes an empty bay; refused while it still has spots. */
    public synchronized void deleteBay(long bayId) {
        findBay(bayId);
        if (spots.values().stream().anyMatch(s -> s.getBayId() == bayId)) {
            throw ApiException.conflict("Bay " + bayId + " still has parking spots. Delete the spots first");
        }
        bays.remove(bayId);
    }

    // ---------------------------------------------------------------- spots

    /** status is optional: null returns every spot. */
    public synchronized List<ParkingSpot> getSpots(String status) {
        SpotStatus wanted = status == null ? null : parseStatus(status);
        return spots.values().stream()
                .filter(s -> wanted == null || s.getStatus() == wanted)
                .sorted(SPOT_ORDER)
                .toList();
    }

    /** Only spots a car can use now. */
    public synchronized List<ParkingSpot> getAvailableSpots() {
        return getSpots(SpotStatus.AVAILABLE.name());
    }

    /** One spot by ID (case-insensitive), 404 if unknown. */
    public synchronized ParkingSpot getSpot(String spotId) {
        return findSpot(spotId);
    }

    /** Creates spot number 1-999 in a bay; the spot ID is built from floor, bay and number. */
    public synchronized ParkingSpot addSpot(Long bayId, Integer spotNumber) {
        if (bayId == null) {
            throw ApiException.badRequest("bayId is required");
        }
        if (spotNumber == null) {
            throw ApiException.badRequest("spotNumber is required");
        }
        if (spotNumber < 1 || spotNumber > MAX_SPOT_NUMBER) {
            throw ApiException.badRequest("spotNumber must be between 1 and " + MAX_SPOT_NUMBER);
        }
        Bay bay = findBay(bayId);
        ParkingSpot spot = new ParkingSpot(findFloor(bay.floorId()), bay, spotNumber);
        if (spots.containsKey(spot.getSpotId())) {
            throw ApiException.conflict("Spot " + spot.getSpotId() + " already exists");
        }
        spots.put(spot.getSpotId(), spot);
        return spot;
    }

    /**
     * Manually mark a spot AVAILABLE or OCCUPIED.
     * OCCUPIED without a car is allowed (e.g. blocked for cleaning or reserved).
     * A spot that has a car in it cannot be made AVAILABLE - the car must be checked out.
     */
    public synchronized ParkingSpot updateSpotStatus(String spotId, String status) {
        ParkingSpot spot = findSpot(spotId);
        if (status == null) {
            throw ApiException.badRequest("status is required (AVAILABLE or OCCUPIED)");
        }
        SpotStatus newStatus = parseStatus(status);
        if (newStatus == SpotStatus.AVAILABLE && carInSpot(spot.getSpotId()) != null) {
            throw ApiException.conflict("Spot " + spot.getSpotId() + " has car "
                    + carInSpot(spot.getSpotId()).getLicensePlate() + " parked. Check the car out instead");
        }
        spot.setStatus(newStatus);
        return spot;
    }

    /** Deletes a spot; refused while it is occupied. */
    public synchronized void deleteSpot(String spotId) {
        ParkingSpot spot = findSpot(spotId);
        if (spot.getStatus() == SpotStatus.OCCUPIED) {
            throw ApiException.conflict("Spot " + spot.getSpotId() + " is occupied. Free it before deleting");
        }
        spots.remove(spot.getSpotId());
    }

    // ---------------------------------------------------------------- cars

    /**
     * Park a car. If spotId is given that exact spot is used,
     * otherwise the first available spot (lowest spot ID) is assigned.
     */
    public synchronized Car checkIn(String licensePlate, String spotId) {
        String plate = normalizePlate(licensePlate);
        // Rule 1: the same car cannot be parked twice
        if (parkedCars.containsKey(plate)) {
            throw ApiException.conflict("Car " + plate + " is already parked in spot "
                    + parkedCars.get(plate).getSpotId());
        }

        // Rule 2: pick the requested spot, or auto-assign the first free one
        ParkingSpot spot;
        if (spotId == null || spotId.isBlank()) {
            spot = spots.values().stream()
                    .filter(s -> s.getStatus() == SpotStatus.AVAILABLE)
                    .min(SPOT_ORDER)
                    .orElseThrow(() -> ApiException.conflict("Garage is full - no available spots"));
        } else {
            spot = findSpot(spotId);
            if (spot.getStatus() != SpotStatus.AVAILABLE) {
                throw ApiException.conflict("Spot " + spot.getSpotId() + " is not available");
            }
        }

        // Rule 3: occupy the spot and record the visit (current list + permanent history)
        spot.setStatus(SpotStatus.OCCUPIED);
        Car car = new Car(plate, spot.getSpotId(), clock.instant());
        parkedCars.put(plate, car);
        history.add(car);
        return car;
    }

    /** Car leaves: stamps the check-out time and makes its spot AVAILABLE again. */
    public synchronized Car checkOut(String licensePlate) {
        String plate = normalizePlate(licensePlate);
        Car car = parkedCars.remove(plate);
        if (car == null) {
            throw ApiException.notFound("Car " + plate + " is not parked in the garage");
        }
        car.setCheckOutTime(clock.instant());
        ParkingSpot spot = spots.get(car.getSpotId());
        if (spot != null) {
            spot.setStatus(SpotStatus.AVAILABLE);
        }
        return car;
    }

    /** Cars currently inside. */
    public synchronized List<Car> getParkedCars() {
        return List.copyOf(parkedCars.values());
    }

    /** One car that is currently inside, 404 if it is not parked. */
    public synchronized Car getParkedCar(String licensePlate) {
        String plate = normalizePlate(licensePlate);
        Car car = parkedCars.get(plate);
        if (car == null) {
            throw ApiException.notFound("Car " + plate + " is not parked in the garage");
        }
        return car;
    }

    /** All visits, newest first. licensePlate is optional to filter one car. */
    public synchronized List<Car> getHistory(String licensePlate) {
        String plate = (licensePlate == null || licensePlate.isBlank()) ? null : normalizePlate(licensePlate);
        return history.stream()
                .filter(c -> plate == null || c.getLicensePlate().equals(plate))
                .sorted(Comparator.comparing(Car::getCheckInTime).reversed())
                .toList();
    }

    // ---------------------------------------------------------------- sample data / tests

    /** Creates 2 floors x 2 bays x 5 spots = 20 spots, so the UI has something to show. */
    public synchronized void loadSampleData() {
        for (int f = 1; f <= 2; f++) {
            Floor floor = addFloor("Level " + f);
            for (String bayName : List.of("A", "B")) {
                Bay bay = addBay(floor.id(), bayName);
                for (int n = 1; n <= 5; n++) {
                    addSpot(bay.id(), n);
                }
            }
        }
    }

    /** Empties the garage. Used by automated tests so each test starts clean. */
    public synchronized void reset() {
        floors.clear();
        bays.clear();
        spots.clear();
        parkedCars.clear();
        history.clear();
        nextFloorId = 1;
        nextBayId = 1;
    }

    /** What a "free all spots" reset changed. */
    public record ResetResult(int carsCheckedOut, int spotsFreed) {
    }

    /**
     * Frees every spot: all parked cars are checked out (with the current time, so the history
     * stays correct) and spots that were blocked by hand become available again.
     * Floors, bays, spots and history are kept.
     */
    public synchronized ResetResult freeAllSpots() {
        Instant now = clock.instant();
        int carsCheckedOut = parkedCars.size();
        parkedCars.values().forEach(car -> car.setCheckOutTime(now));
        parkedCars.clear();

        int spotsFreed = 0;
        for (ParkingSpot spot : spots.values()) {
            if (spot.getStatus() == SpotStatus.OCCUPIED) {
                spot.setStatus(SpotStatus.AVAILABLE);
                spotsFreed++;
            }
        }
        return new ResetResult(carsCheckedOut, spotsFreed);
    }

    // ---------------------------------------------------------------- helpers

    /**
     * Plates are stored in one standard form so "ka 01-ab 1234" and "KA01AB1234" are the same car:
     * trimmed, upper-case, spaces and hyphens removed, then 2-10 letters/digits.
     * A number in the plate has at most 4 digits in a row ("KA01NG8602" is fine, "KA01NG860234" is not).
     */
    static String normalizePlate(String licensePlate) {
        if (licensePlate == null || licensePlate.isBlank()) {
            throw ApiException.badRequest("licensePlate is required");
        }
        String plate = licensePlate.trim().toUpperCase(Locale.ROOT).replaceAll("[\\s-]", "");
        if (!plate.matches("[A-Z0-9]{2,}")) {
            throw invalidPlateFormat();
        }
        // checked before the length, so "KA01NG860234" gets the more helpful digits message
        if (plate.matches(".*[0-9]{" + (MAX_PLATE_NUMBER_DIGITS + 1) + ",}.*")) {
            throw ApiException.badRequest("licensePlate number must have at most " + MAX_PLATE_NUMBER_DIGITS
                    + " digits in a row, e.g. KA01NG8602 (not KA01NG860234)");
        }
        if (plate.length() > MAX_PLATE_LENGTH) {
            throw invalidPlateFormat();
        }
        return plate;
    }

    /** Shared message for plates that are too short, too long or contain bad characters. */
    private static ApiException invalidPlateFormat() {
        return ApiException.badRequest("licensePlate must be 2-" + MAX_PLATE_LENGTH
                + " letters or digits (spaces and hyphens are ignored)");
    }

    /** Required, trimmed, max-length text (used for floor and bay names). */
    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw ApiException.badRequest(field + " is required");
        }
        String clean = value.trim();
        if (clean.length() > MAX_NAME_LENGTH) {
            throw ApiException.badRequest(field + " must be at most " + MAX_NAME_LENGTH + " characters");
        }
        return clean;
    }

    /** Case-insensitive text -> SpotStatus, 400 when not AVAILABLE/OCCUPIED. */
    private static SpotStatus parseStatus(String status) {
        try {
            return SpotStatus.valueOf(status.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("Invalid status '" + status + "'. Use AVAILABLE or OCCUPIED");
        }
    }

    // find* helpers: look up by ID or throw 404
    private Floor findFloor(long floorId) {
        Floor floor = floors.get(floorId);
        if (floor == null) {
            throw ApiException.notFound("Floor " + floorId + " not found");
        }
        return floor;
    }

    private Bay findBay(long bayId) {
        Bay bay = bays.get(bayId);
        if (bay == null) {
            throw ApiException.notFound("Bay " + bayId + " not found");
        }
        return bay;
    }

    private ParkingSpot findSpot(String spotId) {
        ParkingSpot spot = spotId == null ? null : spots.get(spotId.trim().toUpperCase(Locale.ROOT));
        if (spot == null) {
            throw ApiException.notFound("Spot " + spotId + " not found");
        }
        return spot;
    }

    /** The car parked in this spot, or null. */
    private Car carInSpot(String spotId) {
        return parkedCars.values().stream()
                .filter(c -> c.getSpotId().equals(spotId))
                .findFirst()
                .orElse(null);
    }
}
