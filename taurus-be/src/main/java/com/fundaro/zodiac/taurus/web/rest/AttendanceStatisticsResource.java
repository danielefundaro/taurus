package com.fundaro.zodiac.taurus.web.rest;

import com.fundaro.zodiac.taurus.domain.enumeration.TenantFeature;
import com.fundaro.zodiac.taurus.service.attendance.AttendanceReportService;
import com.fundaro.zodiac.taurus.service.attendance.AttendanceStatisticsService;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.Overview;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.PersonStatistics;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.StatisticsRequest;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.UncoveredEvent;
import com.fundaro.zodiac.taurus.service.impl.FinanceReportService.ReportContent;

import java.util.List;

import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The attendance statistics of every member (docs/attendance-statistics-spec.md), for the managers of the tenant, who
 * already keep the register of the presences: {@code SecurityConfiguration} keeps the whole path to them.
 */
@RestController
@RequestMapping("/api/calendar-statistics/attendance")
@RequiresTenantFeature(TenantFeature.ATTENDANCE_STATISTICS)
public class AttendanceStatisticsResource {
    private final AttendanceStatisticsService service;
    private final AttendanceReportService reports;

    public AttendanceStatisticsResource(AttendanceStatisticsService service, AttendanceReportService reports) {
        this.service = service;
        this.reports = reports;
    }

    @GetMapping
    public ResponseEntity<Overview> overview(@ParameterObject StatisticsRequest request, @ParameterObject Pageable pageable) {
        return response(service.overview(request, pageable));
    }

    @GetMapping("/members/{userId}")
    public ResponseEntity<PersonStatistics> member(@PathVariable Long userId, @ParameterObject StatisticsRequest request) {
        return response(service.member(userId, request));
    }

    @GetMapping("/uncovered-events")
    public ResponseEntity<List<UncoveredEvent>> uncoveredEvents(@ParameterObject StatisticsRequest request) {
        return response(service.uncoveredEvents(request));
    }

    @GetMapping("/report")
    public ResponseEntity<byte[]> report(@ParameterObject StatisticsRequest request, @ParameterObject Sort sort, @RequestParam(defaultValue = "csv") String format,
                                         AbstractAuthenticationToken token) {
        ReportContent report = reports.export(request, sort, format, token);
        return ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .contentType(MediaType.parseMediaType(report.mimeType()))
            .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(report.fileName()).build().toString())
            .body(report.bytes());
    }

    private static <T> ResponseEntity<T> response(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
