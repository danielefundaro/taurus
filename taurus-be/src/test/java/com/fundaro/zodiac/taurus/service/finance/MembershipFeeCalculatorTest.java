package com.fundaro.zodiac.taurus.service.finance;

import com.fundaro.zodiac.taurus.service.finance.MembershipFeeCalculator.Result;
import com.fundaro.zodiac.taurus.service.finance.MembershipFeeCalculator.Status;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/** The derived state of a position, on the table of docs/membership-fees-spec.md («Stato derivato»). */
class MembershipFeeCalculatorTest {

    private static final LocalDate DUE = LocalDate.of(2027, 3, 31);
    private static final LocalDate BEFORE = DUE.minusDays(1);
    private static final LocalDate AFTER = DUE.plusDays(1);

    @Test
    void anExemptPositionWithoutPaymentsOwesNothing() {
        Result result = MembershipFeeCalculator.evaluate(true, money("30"), BigDecimal.ZERO, DUE, AFTER);

        assertThat(result.status()).isEqualTo(Status.EXEMPT);
        assertThat(result.due()).isEqualByComparingTo("0");
        assertThat(result.remaining()).isEqualByComparingTo("0");
        assertThat(result.overdue()).isFalse();
    }

    @Test
    void anExemptPositionWithAPaymentIsOverpaid() {
        Result result = MembershipFeeCalculator.evaluate(true, money("30"), money("10"), DUE, BEFORE);

        assertThat(result.status()).isEqualTo(Status.OVERPAID);
        assertThat(result.remaining()).isEqualByComparingTo("-10");
    }

    @Test
    void evaluatesTheRulesInTheOrderOfTheSpecification() {
        assertThat(MembershipFeeCalculator.evaluate(false, money("30"), money("45"), DUE, BEFORE).status()).isEqualTo(Status.OVERPAID);
        assertThat(MembershipFeeCalculator.evaluate(false, money("30"), money("30"), DUE, AFTER).status()).isEqualTo(Status.PAID);
        assertThat(MembershipFeeCalculator.evaluate(false, money("30"), money("10"), DUE, BEFORE).status()).isEqualTo(Status.PARTIALLY_PAID);
        assertThat(MembershipFeeCalculator.evaluate(false, money("30"), null, DUE, BEFORE).status()).isEqualTo(Status.UNPAID);
        // A free rate is paid as soon as it exists: the remaining amount is zero.
        assertThat(MembershipFeeCalculator.evaluate(false, money("0"), null, DUE, AFTER).status()).isEqualTo(Status.PAID);
    }

    @Test
    void onlyAnOpenPositionIsOverdueAndOnlyAfterTheDueDate() {
        assertThat(MembershipFeeCalculator.evaluate(false, money("30"), null, DUE, DUE).overdue()).isFalse();
        assertThat(MembershipFeeCalculator.evaluate(false, money("30"), null, DUE, AFTER).overdue()).isTrue();
        assertThat(MembershipFeeCalculator.evaluate(false, money("30"), money("5"), DUE, AFTER).overdue()).isTrue();
        assertThat(MembershipFeeCalculator.evaluate(false, money("30"), money("30"), DUE, AFTER).overdue()).isFalse();
        assertThat(MembershipFeeCalculator.evaluate(false, money("30"), null, null, AFTER).overdue()).isFalse();
    }

    @Test
    void roundsTheAmountsToTheScaleOfTheDatabase() {
        Result result = MembershipFeeCalculator.evaluate(false, new BigDecimal("30.123456"), new BigDecimal("10"), DUE, BEFORE);

        assertThat(result.due()).isEqualTo(new BigDecimal("30.1235"));
        assertThat(result.paid()).isEqualTo(new BigDecimal("10.0000"));
        assertThat(result.remaining()).isEqualTo(new BigDecimal("20.1235"));
    }

    private static BigDecimal money(String value) {
        return new BigDecimal(value);
    }
}
