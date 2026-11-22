package com.fundaro.zodiac.taurus.repository.projection;

import java.time.ZonedDateTime;

/** Number and oldest request of the erasures waiting for the return of the material, without personal data. */
public interface InventoryErasureSummaryProjection {
    long getRequestCount();

    ZonedDateTime getOldestRequestedAt();
}
