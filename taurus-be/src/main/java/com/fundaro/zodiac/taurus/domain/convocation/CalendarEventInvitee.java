package com.fundaro.zodiac.taurus.domain.convocation;

import com.fundaro.zodiac.taurus.domain.AuditFields;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

import org.hibernate.annotations.Immutable;

/**
 * A person invited to an event with a selective convocation. The entity only serves the queries that join it: the rows
 * are written by {@code ConvocationRepository}, which changes whole lists with one statement.
 */
@Entity
@Immutable
@Table(name = "calendar_event_invitee")
public class CalendarEventInvitee extends AuditFields {

    @Id
    private Long id;

    @Column(name = "event_id", nullable = false)
    private Long eventId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    /** The instrument the person is invited for; absent when they play none. */
    @Column(name = "instrument_id")
    private Long instrumentId;

    /** True when a manager chose the instrument: a new calculation of the invitees keeps it. */
    @Column(name = "instrument_overridden", nullable = false)
    private boolean instrumentOverridden;

    @Enumerated(EnumType.STRING)
    @Column(name = "origin", nullable = false, length = 16)
    private InviteeOrigin origin;

    @Column(name = "invited_at", nullable = false)
    private Instant invitedAt;

    @Column(name = "invited_by", nullable = false)
    private String invitedBy;

    @Column(name = "notified_at")
    private Instant notifiedAt;

    public Long getId() {
        return id;
    }

    public Long getEventId() {
        return eventId;
    }

    public Long getUserId() {
        return userId;
    }

    public Long getInstrumentId() {
        return instrumentId;
    }

    public boolean isInstrumentOverridden() {
        return instrumentOverridden;
    }

    public InviteeOrigin getOrigin() {
        return origin;
    }

    public Instant getInvitedAt() {
        return invitedAt;
    }

    public String getInvitedBy() {
        return invitedBy;
    }

    public Instant getNotifiedAt() {
        return notifiedAt;
    }
}
