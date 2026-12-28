package com.fundaro.zodiac.taurus.repository.finance;

import com.fundaro.zodiac.taurus.domain.finance.MembershipFeePosition;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public interface MembershipFeePositionRepository extends JpaRepository<MembershipFeePosition, Long> {
    Optional<MembershipFeePosition> findByIdAndDeletedFalse(Long id);

    List<MembershipFeePosition> findAllByPlanIdAndDeletedFalseOrderByIdAsc(Long planId);

    List<MembershipFeePosition> findAllByPlanIdInAndDeletedFalse(Collection<Long> planIds);

    List<MembershipFeePosition> findAllByIdInAndDeletedFalse(Collection<Long> ids);

    List<MembershipFeePosition> findAllByUserIdAndDeletedFalse(Long userId);

    /** Every position of a user, deleted ones included: the GDPR erasure clears them all. */
    List<MembershipFeePosition> findAllByUserId(Long userId);

    boolean existsByPlanIdAndUserIdAndDeletedFalse(Long planId, Long userId);

    boolean existsByRateIdAndDeletedFalse(Long rateId);

    @Query("""
        select position.userId from MembershipFeePosition position
        where position.planId = :planId
          and position.deleted = false
        """)
    Set<Long> findUserIdsByPlanId(@Param("planId") Long planId);

    /**
     * The overdue positions of the plans not deleted, for the dashboard: not exempt, due date passed and something still
     * to pay. One row with the count and the oldest due date; the count is zero when nothing is overdue.
     */
    @Query("""
        select count(position), min(plan.dueDate) from MembershipFeePosition position, MembershipFeePlan plan
        where plan.id = position.planId
          and plan.deleted = false
          and position.deleted = false
          and position.exempt = false
          and plan.dueDate < :today
          and position.amountDue > coalesce(
              (select sum(payment.amount) from MembershipFeePayment payment
               where payment.positionId = position.id and payment.deleted = false), 0)
        """)
    List<Object[]> summarizeOverdue(@Param("today") LocalDate today);
}
