package com.fundaro.zodiac.taurus.domain.finance;

import com.fundaro.zodiac.taurus.domain.inventory.TenantAuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.math.BigDecimal;

/**
 * What one member owes for one plan. The state (paid, partially paid, unpaid) is never stored: it is derived from the
 * amount due and from the payments linked to the position.
 */
@Entity
@Table(name = "membership_fee_position")
public class MembershipFeePosition extends TenantAuditedEntity {

    @Column(name = "plan_id", nullable = false)
    private Long planId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "rate_id", nullable = false)
    private Long rateId;

    @Column(name = "amount_due", nullable = false, precision = 19, scale = 4)
    private BigDecimal amountDue;

    @Column(name = "amount_overridden", nullable = false)
    private boolean amountOverridden;

    @Column(name = "exempt", nullable = false)
    private boolean exempt;

    @Column(name = "notes")
    private String notes;

    public Long getPlanId() {
        return planId;
    }

    public void setPlanId(Long planId) {
        this.planId = planId;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public Long getRateId() {
        return rateId;
    }

    public void setRateId(Long rateId) {
        this.rateId = rateId;
    }

    public BigDecimal getAmountDue() {
        return amountDue;
    }

    public void setAmountDue(BigDecimal amountDue) {
        this.amountDue = amountDue;
    }

    public boolean isAmountOverridden() {
        return amountOverridden;
    }

    public void setAmountOverridden(boolean amountOverridden) {
        this.amountOverridden = amountOverridden;
    }

    public boolean isExempt() {
        return exempt;
    }

    public void setExempt(boolean exempt) {
        this.exempt = exempt;
    }

    public String getNotes() {
        return notes;
    }

    public void setNotes(String notes) {
        this.notes = notes;
    }
}
