package com.fundaro.zodiac.taurus.repository.finance;

import com.fundaro.zodiac.taurus.domain.finance.MembershipFeePlan;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface MembershipFeePlanRepository extends JpaRepository<MembershipFeePlan, Long> {
    @Query("""
        select plan from MembershipFeePlan plan
        join fetch plan.accountingYear
        join fetch plan.category
        where plan.id = :id
          and plan.deleted = false
        """)
    Optional<MembershipFeePlan> findActiveById(@Param("id") Long id);

    @Query("""
        select plan from MembershipFeePlan plan
        join fetch plan.accountingYear year
        join fetch plan.category
        where plan.deleted = false
        order by year.year desc
        """)
    List<MembershipFeePlan> findAllActive();

    @Query("""
        select plan from MembershipFeePlan plan
        join fetch plan.accountingYear
        join fetch plan.category
        where plan.id in :ids
          and plan.deleted = false
        """)
    List<MembershipFeePlan> findAllActiveByIdIn(@Param("ids") Collection<Long> ids);

    boolean existsByAccountingYear_IdAndDeletedFalse(Long accountingYearId);

    boolean existsByAccountingYear_IdAndIdNotAndDeletedFalse(Long accountingYearId, Long id);
}
