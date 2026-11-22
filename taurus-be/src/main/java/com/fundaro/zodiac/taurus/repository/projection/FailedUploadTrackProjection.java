package com.fundaro.zodiac.taurus.repository.projection;

import java.util.Date;

/** A track with at least one failed upload in the window: how many failed and when the last one changed. */
public interface FailedUploadTrackProjection {
    Long getTrackId();

    String getTrackName();

    long getJobCount();

    Date getLastFailure();
}
