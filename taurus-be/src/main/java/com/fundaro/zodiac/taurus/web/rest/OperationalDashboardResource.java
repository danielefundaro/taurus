package com.fundaro.zodiac.taurus.web.rest;

import com.fundaro.zodiac.taurus.domain.enumeration.TenantFeature;
import com.fundaro.zodiac.taurus.service.OperationalDashboardService;
import com.fundaro.zodiac.taurus.service.dto.dashboard.OperationalDashboardDTO;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/dashboard")
public class OperationalDashboardResource {

    private final OperationalDashboardService service;

    public OperationalDashboardResource(OperationalDashboardService service) {
        this.service = service;
    }

    @GetMapping("/operations")
    public ResponseEntity<OperationalDashboardDTO> getOperations(AbstractAuthenticationToken authentication) {
        return ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(service.getOperations(authentication));
    }

    /**
     * Identifiers of the events counted by a row of the calendar or of the preparation, for
     * {@code /calendar?attention=missing-availability}, {@code staffing-incomplete}, {@code event-preparation} and
     * {@code event-follow-up}. Reserved to administrators by {@code SecurityConfiguration}.
     */
    @GetMapping("/operations/calendar-events")
    @RequiresTenantFeature(TenantFeature.CALENDAR)
    public ResponseEntity<List<Long>> getAttentionEvents(
        @RequestParam("attention") String attention,
        AbstractAuthenticationToken authentication
    ) {
        return ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(service.getAttentionEvents(authentication, attention));
    }

    /**
     * Identifiers of the tracks counted by the row of the failed uploads, for {@code /tracks?attention=upload-failed}.
     * Reserved to the catalogue managers by {@code SecurityConfiguration}.
     */
    @GetMapping("/operations/tracks")
    public ResponseEntity<List<Long>> getAttentionTracks(
        @RequestParam("attention") String attention,
        AbstractAuthenticationToken authentication
    ) {
        return ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(service.getAttentionTracks(authentication, attention));
    }
}
