package com.fundaro.zodiac.taurus.service.dto.finance;

import com.fundaro.zodiac.taurus.service.finance.MembershipFeeCalculator.Status;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Requests and answers of the annual membership fees (docs/membership-fees-spec.md). Presence and ranges are checked
 * by the service, so that each refusal has the key of the specification; the annotations only bound the formats.
 */
public final class MembershipFeeDtos {

    private MembershipFeeDtos() {
    }

    /** A rate of the plan: with the id of an existing rate it changes that rate, without it adds a new one. */
    public record RateRequest(
        Long id,
        @Size(max = 255) String name,
        @Digits(integer = 15, fraction = 2) BigDecimal amount,
        boolean defaultRate
    ) {
    }

    public record PlanRequest(
        Integer year,
        @Size(max = 255) String name,
        @Size(max = 4000) String description,
        LocalDate dueDate,
        Long categoryId,
        @Valid List<RateRequest> rates,
        /** The version read by the client: a concurrent change is refused instead of overwritten. */
        Long version
    ) {
    }

    public record RateDTO(Long id, String name, BigDecimal amount, boolean defaultRate, int displayOrder, boolean inUse) {
    }

    /** The positions of a plan, counted by state, and the money due and paid. */
    public record PlanTotalsDTO(
        int positions,
        BigDecimal due,
        BigDecimal paid,
        BigDecimal remaining,
        int exempt,
        int overpaid,
        int fullyPaid,
        int partiallyPaid,
        int unpaid,
        int overdue
    ) {
    }

    public record PlanDTO(
        Long id,
        int year,
        String name,
        String description,
        LocalDate dueDate,
        Long categoryId,
        String categoryName,
        String currency,
        List<RateDTO> rates,
        PlanTotalsDTO totals,
        long version
    ) {
    }

    public record GenerateResultDTO(int created) {
    }

    /** A user that can be added to a plan: external and inactive users included, as the specification allows. */
    public record MemberOptionDTO(Long id, String name, boolean active, boolean external) {
    }

    /** A movement that pays a position, as the position shows it. */
    public record PaymentLinkDTO(Long id, Long movementId, LocalDate bookingDate, String accountName, BigDecimal amount) {
    }

    public record PositionDTO(
        Long id,
        Long planId,
        Long userId,
        String userName,
        boolean userActive,
        Long rateId,
        String rateName,
        BigDecimal amountDue,
        boolean amountOverridden,
        boolean exempt,
        BigDecimal due,
        BigDecimal paid,
        BigDecimal remaining,
        Status status,
        boolean overdue,
        String notes,
        List<PaymentLinkDTO> payments,
        long version
    ) {
    }

    public record PositionPageDTO(List<PositionDTO> items, long totalItems) {
    }

    public record PositionCreateRequest(Long userId, Long rateId) {
    }

    /**
     * The whole state of a position. Without an amount the position owes the amount of its rate; an amount different
     * from the rate is a manual correction.
     */
    public record PositionUpdateRequest(
        Long rateId,
        @Digits(integer = 15, fraction = 2) BigDecimal amountDue,
        boolean exempt,
        @Size(max = 1000) String notes,
        Long version
    ) {
    }

    public record ApplyRateRequest(Long rateId, List<Long> positionIds) {
    }

    public record ApplyRateResultDTO(int updated) {
    }

    public record AllocationRequest(Long positionId, @Digits(integer = 15, fraction = 2) BigDecimal amount) {
    }

    /** Registers one income movement and splits it over one or more positions of the same plan. */
    public record PaymentRequest(
        UUID requestKey,
        Long accountId,
        LocalDate bookingDate,
        @Size(max = 4000) String description,
        @Size(max = 255) String documentReference,
        @Valid List<AllocationRequest> allocations
    ) {
    }

    /** Links a movement already registered to one or more positions of the same plan. */
    public record LinkRequest(Long movementId, @Valid List<AllocationRequest> allocations) {
    }

    public record PaymentAllocationDTO(Long id, Long positionId, Long userId, String userName, BigDecimal amount) {
    }

    /** The movement of a payment and how it is split over the positions. */
    public record PaymentDTO(
        Long movementId,
        Long planId,
        String planName,
        LocalDate bookingDate,
        String accountName,
        BigDecimal amount,
        String counterparty,
        List<PaymentAllocationDTO> allocations
    ) {
    }

    /** An income movement that a payment can be linked to. */
    public record CandidateDTO(
        Long movementId,
        LocalDate bookingDate,
        String accountName,
        String categoryName,
        BigDecimal amount,
        String description,
        String counterparty
    ) {
    }

    public record ReminderRequest(List<Long> positionIds) {
    }

    public record ReminderResultDTO(int sent) {
    }

    /** The position of the authenticated user, without accounts and notes. */
    public record OwnPositionDTO(
        Long planId,
        int year,
        String planName,
        LocalDate dueDate,
        String rateName,
        BigDecimal due,
        BigDecimal paid,
        BigDecimal remaining,
        Status status,
        boolean overdue,
        List<LocalDate> paymentDates
    ) {
    }
}
