package com.fundaro.zodiac.taurus.service.attendance;

import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.GroupBy;
import com.fundaro.zodiac.taurus.web.rest.errors.RequestAlertException;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

import java.util.Locale;
import java.util.concurrent.TimeUnit;

import org.springframework.stereotype.Component;

/** Requests of the attendance statistics: closed tags only, never tenants, people or their indicators. */
@Component
public class AttendanceStatisticsMetrics {
    private static final String PREFIX = "taurus.attendance_statistics.";

    /** Which of the reads was asked. */
    public enum View {OVERVIEW, MEMBER, UNCOVERED_EVENTS, OWN, REPORT}

    private final MeterRegistry registry;

    public AttendanceStatisticsMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    /** {@code group} is null for the views without a grouping and for a grouping that was refused. */
    void succeeded(View view, GroupBy group, long elapsedNanos) {
        count(view, group, "success");
        Timer.builder(PREFIX + "duration").tag("view", tag(view)).tag("group", tag(group)).register(registry).record(elapsedNanos, TimeUnit.NANOSECONDS);
    }

    void failed(View view, GroupBy group, RuntimeException failure) {
        count(view, group, failure instanceof RequestAlertException ? "refused" : "error");
    }

    private void count(View view, GroupBy group, String outcome) {
        registry.counter(PREFIX + "requests", "view", tag(view), "group", tag(group), "outcome", outcome).increment();
    }

    private static String tag(Enum<?> value) {
        return value == null ? "none" : value.name().toLowerCase(Locale.ROOT);
    }
}
