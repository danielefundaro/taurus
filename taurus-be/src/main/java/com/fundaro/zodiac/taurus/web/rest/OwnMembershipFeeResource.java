package com.fundaro.zodiac.taurus.web.rest;

import com.fundaro.zodiac.taurus.domain.enumeration.TenantFeature;
import com.fundaro.zodiac.taurus.service.dto.finance.MembershipFeeDtos.OwnPositionDTO;
import com.fundaro.zodiac.taurus.service.finance.MembershipFeeService;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * The membership fees of the authenticated user (docs/membership-fees-spec.md): plan, due date, rate, amounts, state and
 * payment dates, without accounts nor notes. The security chain admits every member except the external users.
 */
@RestController
@RequestMapping("/api/users/me/membership-fees")
@RequiresTenantFeature(TenantFeature.MEMBERSHIP_FEES)
public class OwnMembershipFeeResource {

    private final MembershipFeeService service;

    public OwnMembershipFeeResource(MembershipFeeService service) {
        this.service = service;
    }

    @GetMapping
    public ResponseEntity<List<OwnPositionDTO>> ownPositions(AbstractAuthenticationToken token) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.findOwnPositions(token));
    }
}
