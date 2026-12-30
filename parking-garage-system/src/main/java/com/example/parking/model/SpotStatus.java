package com.example.parking.model;

/** Whether a spot can take a car. OCCUPIED also covers spots blocked by hand (cleaning, reserved). */
public enum SpotStatus {
    AVAILABLE,
    OCCUPIED
}
