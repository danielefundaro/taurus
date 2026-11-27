package com.fundaro.zodiac.taurus.repository.finance;

import com.fundaro.zodiac.taurus.domain.finance.MembershipFeeRate;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface MembershipFeeRateRepository extends JpaRepository<MembershipFeeRate, Long> {
    List<MembershipFeeRate> findAllByPlanIdAndDeletedFalseOrderByDisplayOrderAscIdAsc(Long planId);

    List<MembershipFeeRate> findAllByPlanIdInAndDeletedFalseOrderByDisplayOrderAscIdAsc(Collection<Long> planIds);
}
