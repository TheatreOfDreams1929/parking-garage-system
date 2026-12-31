package com.example.parking.web;

import com.example.parking.model.Bay;
import com.example.parking.model.Car;
import com.example.parking.model.Floor;
import com.example.parking.model.ParkingSpot;
import com.example.parking.service.GarageService;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * REST API (JSON in, JSON out). The controller only maps URLs to service calls;
 * every rule and validation is in GarageService.
 */
@RestController
@RequestMapping("/api")
@Tag(name = "Parking garage", description = "Floors, bays, parking spots and car check-in/check-out")
public class GarageController {

    // Request bodies (JSON sent by the client). Fields are nullable so the service can report "X is required".
    public record FloorRequest(String name) { }
    public record BayRequest(Long floorId, String name) { }
    public record SpotRequest(Long bayId, Integer spotNumber) { }
    public record StatusRequest(String status) { }
    public record CheckInRequest(String licensePlate, String spotId) { }
    public record CheckOutRequest(String licensePlate) { }

    private final GarageService garage;

    public GarageController(GarageService garage) {
        this.garage = garage;
    }

    // ---------------- floors: GET/POST /api/floors, DELETE /api/floors/{id}

    @GetMapping("/floors")
    public List<Floor> getFloors() {
        return garage.getFloors();
    }

    @PostMapping("/floors")
    @ResponseStatus(HttpStatus.CREATED)
    public Floor addFloor(@RequestBody FloorRequest request) {
        return garage.addFloor(request.name());
    }

    @DeleteMapping("/floors/{floorId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteFloor(@PathVariable long floorId) {
        garage.deleteFloor(floorId);
    }

    // ---------------- bays: optional ?floorId= filter; a bay belongs to one floor

    @GetMapping("/bays")
    public List<Bay> getBays(@RequestParam(required = false) Long floorId) {
        return garage.getBays(floorId);
    }

    @PostMapping("/bays")
    @ResponseStatus(HttpStatus.CREATED)
    public Bay addBay(@RequestBody BayRequest request) {
        return garage.addBay(request.floorId(), request.name());
    }

    @DeleteMapping("/bays/{bayId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteBay(@PathVariable long bayId) {
        garage.deleteBay(bayId);
    }

    // ---------------- spots: list (optional ?status=), available only, create, change status, delete

    @GetMapping("/spots")
    public List<ParkingSpot> getSpots(@RequestParam(required = false) String status) {
        return garage.getSpots(status);
    }

    /** Shortcut for the spots a driver can use right now. Declared before /spots/{spotId} on purpose. */
    @GetMapping("/spots/available")
    public List<ParkingSpot> getAvailableSpots() {
        return garage.getAvailableSpots();
    }

    @GetMapping("/spots/{spotId}")
    public ParkingSpot getSpot(@PathVariable String spotId) {
        return garage.getSpot(spotId);
    }

    @PostMapping("/spots")
    @ResponseStatus(HttpStatus.CREATED)
    public ParkingSpot addSpot(@RequestBody SpotRequest request) {
        return garage.addSpot(request.bayId(), request.spotNumber());
    }

    /** Manually block (OCCUPIED) or free (AVAILABLE) a spot. */
    @PatchMapping("/spots/{spotId}/status")
    public ParkingSpot updateSpotStatus(@PathVariable String spotId, @RequestBody StatusRequest request) {
        return garage.updateSpotStatus(spotId, request.status());
    }

    @DeleteMapping("/spots/{spotId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteSpot(@PathVariable String spotId) {
        garage.deleteSpot(spotId);
    }

    // ---------------- cars: check in (201), check out, currently parked, visit history

    /** Park a car; spotId is optional - when omitted the first free spot is assigned. */
    @PostMapping("/cars/check-in")
    @ResponseStatus(HttpStatus.CREATED)
    public Car checkIn(@RequestBody CheckInRequest request) {
        return garage.checkIn(request.licensePlate(), request.spotId());
    }

    /** Car leaves: records the check-out time and frees its spot. */
    @PostMapping("/cars/check-out")
    public Car checkOut(@RequestBody CheckOutRequest request) {
        return garage.checkOut(request.licensePlate());
    }

    @GetMapping("/cars")
    public List<Car> getParkedCars() {
        return garage.getParkedCars();
    }

    /** Every visit (parked and finished), newest first; ?licensePlate= filters one car. */
    @GetMapping("/cars/history")
    public List<Car> getHistory(@RequestParam(required = false) String licensePlate) {
        return garage.getHistory(licensePlate);
    }

    @GetMapping("/cars/{licensePlate}")
    public Car getParkedCar(@PathVariable String licensePlate) {
        return garage.getParkedCar(licensePlate);
    }
}
