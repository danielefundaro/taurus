package com.fundaro.zodiac.taurus.domain.finance;

import com.fundaro.zodiac.taurus.domain.inventory.TenantAuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.math.BigDecimal;

/**
 * The part of an income movement that pays one fee position. The active links of a movement add up exactly to its
 * amount; while they exist, the amount and the direction of the movement are locked.
 */
@Entity
@Table(name = "membership_fee_payment")
public class MembershipFeePayment extends TenantAuditedEntity {

    @Column(name = "position_id", nullable = false)
    private Long positionId;

    @Column(name = "movement_id", nullable = false)
    private Long movementId;

    @Column(name = "amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    public Long getPositionId() {
        return positionId;
    }

    public void setPositionId(Long positionId) {
        this.positionId = positionId;
    }

    public Long getMovementId() {
        return movementId;
    }

    public void setMovementId(Long movementId) {
        this.movementId = movementId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public void setAmount(BigDecimal amount) {
        this.amount = amount;
    }
}
