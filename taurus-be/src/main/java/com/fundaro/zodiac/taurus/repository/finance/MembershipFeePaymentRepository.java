package com.fundaro.zodiac.taurus.repository.finance;

import com.fundaro.zodiac.taurus.domain.finance.FinancialDirection;
import com.fundaro.zodiac.taurus.domain.finance.FinancialMovement;
import com.fundaro.zodiac.taurus.domain.finance.FinancialMovementNature;
import com.fundaro.zodiac.taurus.domain.finance.MembershipFeePayment;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public interface MembershipFeePaymentRepository extends JpaRepository<MembershipFeePayment, Long> {
    List<MembershipFeePayment> findAllByMovementIdAndDeletedFalse(Long movementId);

    List<MembershipFeePayment> findAllByMovementIdInAndDeletedFalse(Collection<Long> movementIds);

    List<MembershipFeePayment> findAllByPositionIdInAndDeletedFalse(Collection<Long> positionIds);

    /** Every link of the positions, removed ones included: the GDPR erasure reaches their movements too. */
    List<MembershipFeePayment> findAllByPositionIdIn(Collection<Long> positionIds);

    boolean existsByPositionIdAndDeletedFalse(Long positionId);

    boolean existsByPositionIdInAndDeletedFalse(Collection<Long> positionIds);

    /** What was paid for each of the given positions, one row per position with at least one active link. */
    @Query("""
        select payment.positionId, sum(payment.amount) from MembershipFeePayment payment
        where payment.deleted = false
          and payment.positionId in :positionIds
        group by payment.positionId
        """)
    List<Object[]> sumByPositionIds(@Param("positionIds") Collection<Long> positionIds);

    /** The movements, among the given ones, that pay at least one fee position. */
    @Query("""
        select distinct payment.movementId from MembershipFeePayment payment
        where payment.deleted = false
          and payment.movementId in :movementIds
        """)
    Set<Long> findLinkedMovementIds(@Param("movementIds") Collection<Long> movementIds);

    /**
     * The movement to link, locked until the end of the transaction: two concurrent links of the same movement cannot
     * both find it without links.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select movement from FinancialMovement movement where movement.id = :id and movement.deleted = false")
    Optional<FinancialMovement> findMovementForUpdate(@Param("id") Long id);

    /** The movements of the links, with their account, read in one query. */
    @Query("""
        select movement from FinancialMovement movement
        join fetch movement.account
        where movement.id in :ids
        """)
    List<FinancialMovement> findMovementsWithAccount(@Param("ids") Collection<Long> ids);

    /**
     * The movements a payment can be linked to: ordinary income of the period, neither linked to a fee nor paying the
     * shares of the participants.
     */
    @Query("""
        select movement from FinancialMovement movement
        join fetch movement.account
        where movement.deleted = false
          and movement.direction = :direction
          and movement.nature = :nature
          and movement.bookingDate between :from and :to
          and not exists (
            select 1 from MembershipFeePayment payment
            where payment.movementId = movement.id and payment.deleted = false
          )
          and not exists (
            select 1 from EventPayoutSettlement settlement
            where settlement.movementId = movement.id and settlement.deleted = false
          )
        order by movement.bookingDate desc, movement.id desc
        """)
    List<FinancialMovement> findLinkCandidates(
        @Param("direction") FinancialDirection direction,
        @Param("nature") FinancialMovementNature nature,
        @Param("from") LocalDate from,
        @Param("to") LocalDate to
    );
}
