package com.fundaro.zodiac.taurus.service.finance;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Objects;

/**
 * The derived state of a membership fee position (docs/membership-fees-spec.md, «Stato derivato»). Nothing here is
 * stored: the state follows the amount due, the exemption and the payments linked to the position.
 */
public final class MembershipFeeCalculator {

    public static final int SCALE = 4;
    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(SCALE);

    private MembershipFeeCalculator() {
    }

    public enum Status {
        EXEMPT,
        OVERPAID,
        PAID,
        PARTIALLY_PAID,
        UNPAID
    }

    /** The amounts and the state of one position. */
    public record Result(BigDecimal due, BigDecimal paid, BigDecimal remaining, Status status, boolean overdue) {
    }

    /**
     * Evaluates the rules in the order of the specification: exempt without payments, overpaid, paid, partially paid,
     * unpaid. A position partially paid or unpaid is overdue only after its due date.
     */
    public static Result evaluate(boolean exempt, BigDecimal amountDue, BigDecimal paid, LocalDate dueDate, LocalDate today) {
        BigDecimal due = exempt ? ZERO : money(amountDue);
        BigDecimal versed = money(paid);
        BigDecimal remaining = due.subtract(versed);
        Status status;
        if (exempt && versed.signum() == 0) status = Status.EXEMPT;
        else if (remaining.signum() < 0) status = Status.OVERPAID;
        else if (remaining.signum() == 0) status = Status.PAID;
        else if (versed.signum() > 0) status = Status.PARTIALLY_PAID;
        else status = Status.UNPAID;
        boolean open = status == Status.PARTIALLY_PAID || status == Status.UNPAID;
        boolean overdue = open && dueDate != null && today != null && today.isAfter(dueDate);
        return new Result(due, versed, remaining, status, overdue);
    }

    public static BigDecimal money(BigDecimal value) {
        return Objects.requireNonNullElse(value, BigDecimal.ZERO).setScale(SCALE, RoundingMode.HALF_UP);
    }
}
