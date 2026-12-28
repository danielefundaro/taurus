package com.fundaro.zodiac.taurus.config;

import com.fundaro.zodiac.taurus.domain.enumeration.TenantFeature;
import com.fundaro.zodiac.taurus.multitenancy.TenantProvisioningStatus;
import com.fundaro.zodiac.taurus.security.AuthoritiesConstants;
import com.fundaro.zodiac.taurus.service.TenantFeatureService;
import com.fundaro.zodiac.taurus.service.attendance.AttendanceReportService;
import com.fundaro.zodiac.taurus.service.attendance.AttendanceStatisticsService;
import com.fundaro.zodiac.taurus.service.dto.attendance.AttendanceStatisticsDtos.StatisticsRequest;
import com.fundaro.zodiac.taurus.service.impl.FinanceReportService.ReportContent;
import com.fundaro.zodiac.taurus.web.rest.AttendanceStatisticsResource;
import com.fundaro.zodiac.taurus.web.rest.OwnAttendanceStatisticsResource;
import com.fundaro.zodiac.taurus.web.rest.errors.RequestAlertException;
import com.fundaro.zodiac.taurus.web.rest.errors.SecurityProblemSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tech.jhipster.config.JHipsterProperties;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Il confine HTTP delle statistiche: quelle di tutti restano a chi gestisce l'associazione, Tesoriere escluso; ognuno
 * legge le proprie. Le regole sono quelle vere di {@link SecurityConfiguration}.
 */
@WebMvcTest(controllers = { AttendanceStatisticsResource.class, OwnAttendanceStatisticsResource.class })
@Import({ SecurityConfiguration.class, SecurityProblemSupport.class, AttendanceStatisticsResource.class, OwnAttendanceStatisticsResource.class })
@EnableConfigurationProperties(JHipsterProperties.class)
@TestPropertySource(properties = "spring.security.oauth2.client.provider.oidc.issuer-uri=https://issuer.example")
class AttendanceStatisticsSecurityConfigurationTest {

    private static final String STATISTICS = "/api/calendar-statistics/attendance";
    private static final String OWN = "/api/users/me/attendance-statistics";
    private static final List<String> MANAGEMENT = List.of(STATISTICS, STATISTICS + "/members/2", STATISTICS + "/uncovered-events", STATISTICS + "/report");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AttendanceStatisticsService service;

    @MockitoBean
    private AttendanceReportService reports;

    @MockitoBean
    private TenantFeatureService tenantFeatureService;

    @MockitoBean
    private ClientRegistrationRepository clientRegistrationRepository;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @MockitoBean
    private TenantProvisioningStatus tenantProvisioningStatus;

    @BeforeEach
    void prepareAReport() {
        when(reports.export(any(), any(), any(), any())).thenReturn(new ReportContent("statistiche.csv", "text/csv;charset=UTF-8", "x".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void anAnonymousRequestIsRefused() throws Exception {
        for (String path : MANAGEMENT) mockMvc.perform(get(path)).andExpect(status().isUnauthorized());
        mockMvc.perform(get(OWN)).andExpect(status().isUnauthorized());
        verifyNoInteractions(service, reports);
    }

    @ParameterizedTest
    @CsvSource({
        AuthoritiesConstants.SUPER_ADMIN + ",200",
        AuthoritiesConstants.ADMIN + ",200",
        AuthoritiesConstants.BOARD + ",200",
        AuthoritiesConstants.TREASURER + ",403",
        AuthoritiesConstants.ARCHIVIST + ",403",
        AuthoritiesConstants.USER + ",403",
        AuthoritiesConstants.USER_EXTERNAL + ",403",
    })
    void onlyTheManagersReadTheStatisticsOfEveryone(String authority, int expected) throws Exception {
        for (String path : MANAGEMENT) mockMvc.perform(as(authority, get(path))).andExpect(status().is(expected));
        if (expected != 200) verifyNoInteractions(service, reports);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        AuthoritiesConstants.SUPER_ADMIN,
        AuthoritiesConstants.ADMIN,
        AuthoritiesConstants.BOARD,
        AuthoritiesConstants.TREASURER,
        AuthoritiesConstants.ARCHIVIST,
        AuthoritiesConstants.USER,
        AuthoritiesConstants.USER_EXTERNAL,
    })
    void everyoneReadsTheirOwnAndNoParameterNamesSomeoneElse(String authority) throws Exception {
        mockMvc.perform(as(authority, get(OWN).param("from", "2026-01-01").param("to", "2026-06-30").param("userId", "2").param("instrumentId", "3")))
            .andExpect(status().isOk());
        verify(service).own(eq(new StatisticsRequest("2026-01-01", "2026-06-30", null, null, null)), any());
    }

    @Test
    void thePathsOnlyRead() throws Exception {
        for (String path : MANAGEMENT) mockMvc.perform(as(AuthoritiesConstants.SUPER_ADMIN, post(path))).andExpect(status().isForbidden());
    }

    @Test
    void personalDataIsNeverCached() throws Exception {
        for (String path : MANAGEMENT) mockMvc.perform(as(AuthoritiesConstants.ADMIN, get(path))).andExpect(header().string("Cache-Control", "no-store"));
        mockMvc.perform(as(AuthoritiesConstants.USER, get(OWN))).andExpect(header().string("Cache-Control", "no-store"));
        mockMvc.perform(as(AuthoritiesConstants.ADMIN, get(STATISTICS + "/report")))
            .andExpect(header().string("Content-Disposition", "attachment; filename=\"statistiche.csv\""));
    }

    @Test
    void withTheFeatureOffNothingAnswers() throws Exception {
        doThrow(new RequestAlertException(HttpStatus.FORBIDDEN, "off", "TenantFeature", "tenantFeature.attendanceStatistics.disabled"))
            .when(tenantFeatureService).requireEnabled(TenantFeature.ATTENDANCE_STATISTICS);

        for (String path : MANAGEMENT) mockMvc.perform(as(AuthoritiesConstants.SUPER_ADMIN, get(path))).andExpect(status().isForbidden());
        mockMvc.perform(as(AuthoritiesConstants.USER, get(OWN))).andExpect(status().isForbidden());
        verifyNoInteractions(service, reports);
    }

    private static MockHttpServletRequestBuilder as(String authority, MockHttpServletRequestBuilder request) {
        return request.with(user("someone").authorities(new SimpleGrantedAuthority(authority)));
    }
}
