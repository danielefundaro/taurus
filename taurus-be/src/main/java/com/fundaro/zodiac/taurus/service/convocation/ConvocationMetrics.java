package com.fundaro.zodiac.taurus.service.convocation;

import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

import java.util.concurrent.TimeUnit;

import org.springframework.stereotype.Component;

/** Metrics of the convocations: tags of known cardinality only, never tenants, identifiers or names. */
@Component
public class ConvocationMetrics {
    private static final String PREFIX = "taurus.event_convocations.";

    public enum Scope {EVENT, SERIES}

    public enum Notice {INVITED, CANCELLED}

    private final MeterRegistry registry;

    public ConvocationMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    /** A calculation of the invitees: how many occurrences and invitees it covered and how long it took. */
    public void resolution(Scope scope, int occurrences, int invitees, long elapsedNanos) {
        registry.counter(PREFIX + "resolutions", "scope", scope.name()).increment();
        DistributionSummary.builder(PREFIX + "resolutions.occurrences").tag("scope", scope.name()).register(registry).record(occurrences);
        DistributionSummary.builder(PREFIX + "resolutions.invitees").tag("scope", scope.name()).register(registry).record(invitees);
        Timer.builder(PREFIX + "resolutions.duration").tag("scope", scope.name()).register(registry).record(elapsedNanos, TimeUnit.NANOSECONDS);
    }

    public void notifications(Notice notice, int count) {
        if (count > 0) registry.counter(PREFIX + "notifications", "type", notice.name()).increment(count);
    }
}
