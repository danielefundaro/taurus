package com.fundaro.zodiac.taurus.config;

import com.fundaro.zodiac.taurus.multitenancy.TenantProvisioningStatus;
import com.fundaro.zodiac.taurus.security.AuthoritiesConstants;
import com.fundaro.zodiac.taurus.service.TenantFeatureService;
import com.fundaro.zodiac.taurus.service.finance.MembershipFeeReportService;
import com.fundaro.zodiac.taurus.service.finance.MembershipFeeService;
import com.fundaro.zodiac.taurus.service.impl.FinanceReportService.ReportContent;
import com.fundaro.zodiac.taurus.web.rest.MembershipFeeResource;
import com.fundaro.zodiac.taurus.web.rest.OwnMembershipFeeResource;
import com.fundaro.zodiac.taurus.web.rest.errors.SecurityProblemSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tech.jhipster.config.JHipsterProperties;

import java.nio.charset.StandardCharsets;
import java.util.stream.Stream;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Il confine HTTP delle quote associative: la gestione resta ai ruoli economici, la consultazione personale a ogni socio
 * tranne gli esterni, le letture e l'esportazione non entrano in cache. Le regole sono quelle vere di
 * {@link SecurityConfiguration} e delle annotazioni delle risorse; la funzionalità spenta è provata in
 * {@code TenantFeatureServiceTest}.
 */
@WebMvcTest(controllers = { MembershipFeeResource.class, OwnMembershipFeeResource.class })
@Import({ SecurityConfiguration.class, SecurityProblemSupport.class, MembershipFeeResource.class, OwnMembershipFeeResource.class })
@EnableConfigurationProperties(JHipsterProperties.class)
@TestPropertySource(properties = "spring.security.oauth2.client.provider.oidc.issuer-uri=https://issuer.example")
class MembershipFeeSecurityConfigurationTest {

    private static final String PLANS = "/api/finance/membership-fees/plans";
    private static final String OWN = "/api/users/me/membership-fees";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private MembershipFeeService service;

    @MockitoBean
    private MembershipFeeReportService reportService;

    @MockitoBean
    private TenantFeatureService tenantFeatureService;

    @MockitoBean
    private ClientRegistrationRepository clientRegistrationRepository;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @MockitoBean
    private TenantProvisioningStatus tenantProvisioningStatus;

    @Test
    void anAnonymousRequestIsRefused() throws Exception {
        mockMvc.perform(get(PLANS)).andExpect(status().isUnauthorized());
        mockMvc.perform(get(OWN)).andExpect(status().isUnauthorized());
        verifyNoInteractions(service, reportService);
    }

    @ParameterizedTest(name = "{0} as {1} -> {2}")
    @MethodSource("boundary")
    void everyRoleReachesOnlyItsOwnFees(String path, String authority, int expected) throws Exception {
        mockMvc.perform(get(path).with(user("someone").authorities(new SimpleGrantedAuthority(authority)))).andExpect(status().is(expected));
    }

    static Stream<Arguments> boundary() {
        return Stream.of(
            Arguments.of(PLANS, AuthoritiesConstants.SUPER_ADMIN, 200),
            Arguments.of(PLANS, AuthoritiesConstants.ADMIN, 200),
            Arguments.of(PLANS, AuthoritiesConstants.BOARD, 200),
            Arguments.of(PLANS, AuthoritiesConstants.TREASURER, 200),
            Arguments.of(PLANS, AuthoritiesConstants.ARCHIVIST, 403),
            Arguments.of(PLANS, AuthoritiesConstants.USER, 403),
            Arguments.of(PLANS, AuthoritiesConstants.USER_EXTERNAL, 403),
            Arguments.of(PLANS + "/1/positions", AuthoritiesConstants.USER, 403),
            Arguments.of(PLANS + "/1/report", AuthoritiesConstants.USER, 403),
            Arguments.of(OWN, AuthoritiesConstants.SUPER_ADMIN, 200),
            Arguments.of(OWN, AuthoritiesConstants.ADMIN, 200),
            Arguments.of(OWN, AuthoritiesConstants.BOARD, 200),
            Arguments.of(OWN, AuthoritiesConstants.TREASURER, 200),
            Arguments.of(OWN, AuthoritiesConstants.ARCHIVIST, 200),
            Arguments.of(OWN, AuthoritiesConstants.USER, 200),
            Arguments.of(OWN, AuthoritiesConstants.USER_EXTERNAL, 403)
        );
    }

    @Test
    void theReadsAndTheExportAreNeverCached() throws Exception {
        var treasurer = user("someone").authorities(new SimpleGrantedAuthority(AuthoritiesConstants.TREASURER));
        var member = user("someone").authorities(new SimpleGrantedAuthority(AuthoritiesConstants.USER));
        when(reportService.export(anyLong(), eq("xlsx"), any())).thenReturn(
            new ReportContent("quote-2026.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "x".getBytes(StandardCharsets.UTF_8))
        );

        mockMvc.perform(get(PLANS).with(treasurer)).andExpect(header().string("Cache-Control", "no-store"));
        mockMvc.perform(get(OWN).with(member)).andExpect(header().string("Cache-Control", "no-store"));
        mockMvc.perform(get(PLANS + "/1/report").param("format", "xlsx").with(treasurer))
            .andExpect(status().isOk())
            .andExpect(header().string("Cache-Control", "no-store"))
            .andExpect(header().string("Content-Disposition", "attachment; filename=\"quote-2026.xlsx\""));
    }
}
