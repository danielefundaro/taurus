package com.fundaro.zodiac.taurus.service.notification;

import com.fundaro.zodiac.taurus.domain.enumeration.TenantFeature;
import com.fundaro.zodiac.taurus.domain.notification.NotificationSource;

import java.util.LinkedHashSet;
import java.util.Set;

import org.springframework.stereotype.Component;

@Component
public class NotificationFeaturePolicy {
    public Set<TenantFeature> requiredFeatures(NotificationSource source, String aggregateType, String operation) {
        Set<TenantFeature> result = new LinkedHashSet<>();
        if (source == NotificationSource.FINANCE) result.add(TenantFeature.FINANCE);
        if (source == NotificationSource.INVENTORY) result.add(TenantFeature.INVENTORY);
        // Event notices, preparation and reminders: nothing about the events reaches a tenant without the calendar.
        if (source == NotificationSource.CALENDAR) result.add(TenantFeature.CALENDAR);
        if ("INVENTORY_ISSUE".equals(aggregateType)) result.add(TenantFeature.INVENTORY_QR);
        // The summary of an initial import: it has no meaning for an instance where the import is off.
        if ("ONBOARDING_IMPORT".equals(aggregateType)) result.add(TenantFeature.ONBOARDING_IMPORT);
        // Requests, outcomes and reminders of the acts of the loan sheets, for the signers and the administrators.
        if ("SIGNATURE_ACT".equals(aggregateType)) result.add(TenantFeature.INVENTORY_SIGNATURE);
        // Parameters, factors, fixed payments and settlements of the shares of the participants.
        if ("EVENT_PAYOUT".equals(aggregateType)) result.add(TenantFeature.EVENT_PAYOUTS);
        // Plans, positions, payments and reminders of the annual membership fees.
        if ("MEMBERSHIP_FEE".equals(aggregateType)) result.add(TenantFeature.MEMBERSHIP_FEES);
        // Invitations to the events and their cancellations.
        if ("EVENT_CONVOCATION".equals(aggregateType)) result.add(TenantFeature.EVENT_CONVOCATIONS);
        // Exports of the attendance statistics.
        if ("ATTENDANCE_STATISTICS".equals(aggregateType)) result.add(TenantFeature.ATTENDANCE_STATISTICS);
        if ("EVENT_PREPARATION".equals(aggregateType)) {
            result.add(TenantFeature.EVENT_PREPARATION);
            if ("FINANCE_FOLLOW_UP".equals(operation)) result.add(TenantFeature.FINANCE);
            if ("MATERIALS_UPDATED".equals(operation) || "MATERIAL_CONFIRMATION_INVALIDATED".equals(operation)) result.add(TenantFeature.INVENTORY);
        }
        return Set.copyOf(result);
    }
}
