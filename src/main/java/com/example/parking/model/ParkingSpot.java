package com.example.parking.model;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * One parking spot. spotId is built from floor id, bay name and spot number,
 * e.g. "F1-A-001" = floor 1, bay A, spot 1. It is unique across the garage.
 */
@JsonPropertyOrder({"spotId", "floorId", "floor", "bayId", "bay", "spotNumber", "status"})
public class ParkingSpot {

    private final String spotId;
    private final long floorId;
    private final String floor;
    private final long bayId;
    private final String bay;
    private final int spotNumber;
    // volatile: the controller serializes spots after the service lock is released
    private volatile SpotStatus status = SpotStatus.AVAILABLE;

    /** Builds the unique spotId: F{floorId}-{bayName}-{3-digit number}. New spots start AVAILABLE. */
    public ParkingSpot(Floor floor, Bay bay, int spotNumber) {
        this.spotId = "F%d-%s-%03d".formatted(floor.id(), bay.name(), spotNumber);
        this.floorId = floor.id();
        this.floor = floor.name();
        this.bayId = bay.id();
        this.bay = bay.name();
        this.spotNumber = spotNumber;
    }

    public String getSpotId() {
        return spotId;
    }

    public long getFloorId() {
        return floorId;
    }

    public String getFloor() {
        return floor;
    }

    public long getBayId() {
        return bayId;
    }

    public String getBay() {
        return bay;
    }

    public int getSpotNumber() {
        return spotNumber;
    }

    public SpotStatus getStatus() {
        return status;
    }

    public void setStatus(SpotStatus status) {
        this.status = status;
    }
}
