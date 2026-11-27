package com.fundaro.zodiac.taurus.repository.projection;

import com.fundaro.zodiac.taurus.domain.convocation.ConvocationMode;
import com.fundaro.zodiac.taurus.domain.enumeration.StateEnum;

import java.util.Date;

public interface CalendarResponseProjection {
    Long getEventId();

    String getEventName();

    Date getStartDate();

    StateEnum getState();

    long getResponseCount();

    ConvocationMode getConvocationMode();

    /** Active people invited to the event, zero for an event of the whole association. */
    long getInviteeCount();

    /** How many of them have answered. */
    long getInviteeResponseCount();
}
