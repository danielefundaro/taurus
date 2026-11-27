package com.fundaro.zodiac.taurus.web.rest;

import com.fundaro.zodiac.taurus.domain.enumeration.TenantFeature;
import com.fundaro.zodiac.taurus.service.convocation.ConvocationService;
import com.fundaro.zodiac.taurus.service.dto.convocation.ConvocationDtos.ConvocationRequest;
import com.fundaro.zodiac.taurus.service.dto.convocation.ConvocationDtos.InstrumentRequest;
import com.fundaro.zodiac.taurus.service.dto.convocation.ConvocationDtos.InviteRequest;
import com.fundaro.zodiac.taurus.service.dto.convocation.ConvocationDtos.Preview;
import com.fundaro.zodiac.taurus.service.dto.convocation.ConvocationDtos.PreviewRequest;
import com.fundaro.zodiac.taurus.service.dto.convocation.ConvocationDtos.SeriesConvocationRequest;
import com.fundaro.zodiac.taurus.service.dto.convocation.ConvocationDtos.SeriesView;
import com.fundaro.zodiac.taurus.service.dto.convocation.ConvocationDtos.View;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Convocations and staffing of the events and of their series, for the managers of the tenant. The archivist edits the
 * programme of the events but not the people involved: {@code SecurityConfiguration} keeps these paths to the managers.
 */
@RestController
@RequiresTenantFeature(TenantFeature.EVENT_CONVOCATIONS)
public class CalendarEventConvocationResource {
    private static final String EVENT = "/api/calendar-events/{id}/convocation";
    private static final String SERIES = "/api/calendar-event-series/{id}/convocation";

    private final ConvocationService service;

    public CalendarEventConvocationResource(ConvocationService service) {
        this.service = service;
    }

    @GetMapping(EVENT)
    public ResponseEntity<View> get(@PathVariable Long id) {
        return response(service.get(id));
    }

    @PutMapping(EVENT)
    public ResponseEntity<View> replace(@PathVariable Long id, @RequestBody ConvocationRequest request, AbstractAuthenticationToken token) {
        return response(service.replace(id, request, token));
    }

    @PostMapping(EVENT + "/refresh")
    public ResponseEntity<View> refresh(@PathVariable Long id, AbstractAuthenticationToken token) {
        return response(service.refresh(id, token));
    }

    @PostMapping(EVENT + "/invitees")
    public ResponseEntity<View> invite(@PathVariable Long id, @RequestBody InviteRequest request, AbstractAuthenticationToken token) {
        return response(service.invite(id, request, token));
    }

    @PatchMapping(EVENT + "/invitees/{userId}")
    public ResponseEntity<View> changeInstrument(@PathVariable Long id, @PathVariable Long userId, @RequestBody InstrumentRequest request, AbstractAuthenticationToken token) {
        return response(service.changeInstrument(id, userId, request, token));
    }

    @PostMapping("/api/calendar-events/convocation/preview")
    public ResponseEntity<Preview> preview(@RequestBody PreviewRequest request) {
        return response(service.preview(request));
    }

    @GetMapping(SERIES)
    public ResponseEntity<SeriesView> getSeries(@PathVariable Long id) {
        return response(service.getSeries(id));
    }

    @PutMapping(SERIES)
    public ResponseEntity<SeriesView> replaceSeries(@PathVariable Long id, @RequestBody SeriesConvocationRequest request, AbstractAuthenticationToken token) {
        return response(service.replaceSeries(id, request, token));
    }

    private static <T> ResponseEntity<T> response(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
