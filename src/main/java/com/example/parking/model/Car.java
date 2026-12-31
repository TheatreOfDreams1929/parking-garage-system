package com.example.parking.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

/**
 * One visit of a car: created at check-in, closed at check-out.
 * Records are kept after check-out so the visit history is not lost.
 */
@JsonPropertyOrder({"licensePlate", "spotId", "checkInTime", "checkOutTime"})
public class Car {

    private final String licensePlate;   // normalized form, e.g. KA01AB1234
    private final String spotId;         // spot used for this visit
    private final Instant checkInTime;
    // volatile: set by the service, read by the controller after the service lock is released
    private volatile Instant checkOutTime;

    public Car(String licensePlate, String spotId, Instant checkInTime) {
        this.licensePlate = licensePlate;
        this.spotId = spotId;
        this.checkInTime = checkInTime;
    }

    public String getLicensePlate() {
        return licensePlate;
    }

    public String getSpotId() {
        return spotId;
    }

    public Instant getCheckInTime() {
        return checkInTime;
    }

    @Schema(nullable = true, description = "Empty while the car is still inside")
    public Instant getCheckOutTime() {
        return checkOutTime;
    }

    public void setCheckOutTime(Instant checkOutTime) {
        this.checkOutTime = checkOutTime;
    }

    /** True while the car is still inside. Hidden from JSON (derived from checkOutTime). */
    @JsonIgnore
    public boolean isParked() {
        return checkOutTime == null;
    }
}
