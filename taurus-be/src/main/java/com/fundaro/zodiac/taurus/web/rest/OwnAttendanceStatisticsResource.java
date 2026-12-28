package com.fundaro.zodiac.taurus.web.rest;

import com.fundaro.zodiac.taurus.domain.enumeration.TenantFeature;
import com.fundaro.zodiac.taurus.service.attendance.AttendanceStatisticsService;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.PersonStatistics;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.StatisticsRequest;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The attendance statistics of the authenticated user, on the events their calendar shows them. The person is always the
 * caller: no parameter names another one.
 */
@RestController
@RequestMapping("/api/users/me/attendance-statistics")
@RequiresTenantFeature(TenantFeature.ATTENDANCE_STATISTICS)
public class OwnAttendanceStatisticsResource {
    private final AttendanceStatisticsService service;

    public OwnAttendanceStatisticsResource(AttendanceStatisticsService service) {
        this.service = service;
    }

    @GetMapping
    public ResponseEntity<PersonStatistics> own(@RequestParam(required = false) String from, @RequestParam(required = false) String to, AbstractAuthenticationToken token) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.own(new StatisticsRequest(from, to, null, null, null), token));
    }
}
