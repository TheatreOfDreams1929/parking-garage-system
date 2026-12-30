package com.example.parking.model;

/** A subsection of a floor, e.g. bay "A" on floor 1. Bay names are unique within a floor. */
public record Bay(long id, long floorId, String name) {
}
