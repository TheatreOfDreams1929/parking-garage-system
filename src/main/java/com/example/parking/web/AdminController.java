package com.example.parking.web;

import com.example.parking.service.ApiException;
import com.example.parking.service.GarageService;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Maintenance actions. A reset needs no login in this exercise, which is only safe for a demo:
 * switch it off with app.reset-enabled=false (see README).
 */
@RestController
@RequestMapping("/api/admin")
@Tag(name = "Admin", description = "Maintenance actions (disable with app.reset-enabled=false)")
public class AdminController {

    private final GarageService garage;
    // Feature flag read from application.properties (app.reset-enabled)
    private final boolean resetEnabled;

    public AdminController(GarageService garage, @Value("${app.reset-enabled:true}") boolean resetEnabled) {
        this.garage = garage;
        this.resetEnabled = resetEnabled;
    }

    /** POST /api/admin/reset - checks out every car and frees every spot; 403 when switched off. */
    @PostMapping("/reset")
    public GarageService.ResetResult reset() {
        if (!resetEnabled) {
            throw ApiException.forbidden("Reset is disabled on this server (app.reset-enabled=false)");
        }
        return garage.freeAllSpots();
    }
}
