package io.github.abdallahalhiary.wardadmissions.platform.web;

import org.springframework.boot.health.actuate.endpoint.HealthEndpoint;
import org.springframework.boot.health.contributor.Status;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The readiness check, under /api so that the browser can reach it through the Pages Function (which only forwards
 * /api/*). The app calls it on start to tell "the server is waking up" apart from "the server is broken". Unlike the
 * actuator probes it sits behind the proxy secret like the rest of the API, and it says only UP or DOWN.
 */
@RestController
class HealthController {

    private final HealthEndpoint health;

    HealthController(HealthEndpoint health) {
        this.health = health;
    }

    @GetMapping("/api/v1/health")
    ResponseEntity<HealthResponse> readiness() {
        var component = health.healthForPath("readiness");
        boolean up = component != null && Status.UP.equals(component.getStatus());
        return ResponseEntity.status(up ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE)
                .cacheControl(CacheControl.noStore())
                .body(new HealthResponse(up ? "UP" : "DOWN"));
    }

    record HealthResponse(String status) {}
}
