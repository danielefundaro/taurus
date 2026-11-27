package com.fundaro.zodiac.taurus.config;

import com.fundaro.zodiac.taurus.multitenancy.TenantProvisioningStatus;
import com.fundaro.zodiac.taurus.security.AuthoritiesConstants;
import com.fundaro.zodiac.taurus.service.TenantFeatureService;
import com.fundaro.zodiac.taurus.service.convocation.ConvocationService;
import com.fundaro.zodiac.taurus.web.rest.CalendarEventConvocationResource;
import com.fundaro.zodiac.taurus.web.rest.errors.SecurityProblemSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tech.jhipster.config.JHipsterProperties;

import java.util.List;
import java.util.Map;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Il confine HTTP delle convocazioni: elenchi e criteri restano a chi gestisce l'associazione. L'archivista, che
 * modifica gli eventi, e i soci, che rispondono, non li raggiungono. Le regole sono quelle vere di
 * {@link SecurityConfiguration}; la funzionalità spenta è provata in {@code TenantFeatureServiceTest}.
 */
@WebMvcTest(controllers = CalendarEventConvocationResource.class)
@Import({ SecurityConfiguration.class, SecurityProblemSupport.class, CalendarEventConvocationResource.class })
@EnableConfigurationProperties(JHipsterProperties.class)
@TestPropertySource(properties = "spring.security.oauth2.client.provider.oidc.issuer-uri=https://issuer.example")
class CalendarEventConvocationSecurityConfigurationTest {

    private static final String EVENT = "/api/calendar-events/1/convocation";
    private static final Map<String, List<HttpMethod>> ENDPOINTS = Map.of(
        EVENT, List.of(HttpMethod.GET, HttpMethod.PUT),
        EVENT + "/refresh", List.of(HttpMethod.POST),
        EVENT + "/invitees", List.of(HttpMethod.POST),
        EVENT + "/invitees/2", List.of(HttpMethod.PATCH),
        "/api/calendar-events/convocation/preview", List.of(HttpMethod.POST),
        "/api/calendar-event-series/1/convocation", List.of(HttpMethod.GET, HttpMethod.PUT)
    );

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ConvocationService service;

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
        mockMvc.perform(get(EVENT)).andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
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
    void onlyTheManagersReachTheConvocations(String authority, int expected) throws Exception {
        for (Map.Entry<String, List<HttpMethod>> endpoint : ENDPOINTS.entrySet()) {
            for (HttpMethod method : endpoint.getValue()) {
                mockMvc.perform(request(method, endpoint.getKey()).contentType(MediaType.APPLICATION_JSON).content("{}")
                    .with(user("someone").authorities(new SimpleGrantedAuthority(authority)))).andExpect(status().is(expected));
            }
        }
        if (expected != 200) verifyNoInteractions(service);
    }

    @ParameterizedTest
    @ValueSource(strings = { EVENT, "/api/calendar-event-series/1/convocation" })
    void theListsOfPeopleAreNeverCached(String path) throws Exception {
        mockMvc.perform(get(path).with(user("someone").authorities(new SimpleGrantedAuthority(AuthoritiesConstants.ADMIN))))
            .andExpect(header().string("Cache-Control", "no-store"));
    }
}
