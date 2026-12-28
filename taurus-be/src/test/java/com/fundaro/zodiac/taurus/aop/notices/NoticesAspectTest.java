package com.fundaro.zodiac.taurus.aop.notices;

import com.fundaro.zodiac.taurus.domain.convocation.ConvocationMode;
import com.fundaro.zodiac.taurus.domain.enumeration.RoleEnum;
import com.fundaro.zodiac.taurus.domain.enumeration.StateEnum;
import com.fundaro.zodiac.taurus.domain.finance.FinancialDirection;
import com.fundaro.zodiac.taurus.domain.finance.FinancialMovementNature;
import com.fundaro.zodiac.taurus.domain.inventory.InventoryAssignment;
import com.fundaro.zodiac.taurus.domain.inventory.InventoryAssignmentRevision;
import com.fundaro.zodiac.taurus.domain.inventory.InventoryCondition;
import com.fundaro.zodiac.taurus.domain.inventory.InventoryItem;
import com.fundaro.zodiac.taurus.domain.notification.NotificationAudienceType;
import com.fundaro.zodiac.taurus.domain.notification.NotificationSeverity;
import com.fundaro.zodiac.taurus.domain.notification.NotificationSource;
import com.fundaro.zodiac.taurus.service.*;
import com.fundaro.zodiac.taurus.service.convocation.ConvocationService;
import com.fundaro.zodiac.taurus.service.dto.AlbumsDTO;
import com.fundaro.zodiac.taurus.service.dto.CalendarEventsDTO;
import com.fundaro.zodiac.taurus.service.dto.TenantsDTO;
import com.fundaro.zodiac.taurus.service.dto.UsersDTO;
import com.fundaro.zodiac.taurus.service.dto.finance.FinanceDtos.MovementDTO;
import com.fundaro.zodiac.taurus.service.dto.finance.FinanceDtos.MovementRequest;
import com.fundaro.zodiac.taurus.service.dto.inventory.InventoryItemDTO;
import com.fundaro.zodiac.taurus.service.impl.*;
import com.fundaro.zodiac.taurus.service.notification.NotificationAudience;
import com.fundaro.zodiac.taurus.service.notification.NotificationCommand;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.reflect.MethodSignature;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class NoticesAspectTest {

    @Mock
    NotificationOutboxPublisher publisher;
    @Mock
    CrossTenantNotificationPublisher crossTenantPublisher;
    @Mock
    UsersService usersService;
    @Mock
    TenantsService tenantsService;
    @Mock
    InstrumentsService instrumentsService;
    @Mock
    AlbumsService albumsService;
    @Mock
    TracksService tracksService;
    @Mock
    CalendarEventsService calendarEventsService;
    @Mock
    InventoryNoticeDataService inventoryNoticeDataService;
    @Mock
    FinanceNoticeDataService financeNoticeDataService;
    private NoticesAspect aspect;
    private JwtAuthenticationToken authentication;

    @BeforeEach
    void setUp() {
        aspect = new NoticesAspect(
            publisher,
            crossTenantPublisher,
            usersService,
            tenantsService,
            instrumentsService,
            albumsService,
            tracksService,
            calendarEventsService,
            inventoryNoticeDataService,
            financeNoticeDataService
        );
        authentication = authentication();
    }

    @Test
    void composesContentCreationWithCanonicalFields() throws Throwable {
        AlbumsDTO album = album(12L, "Concerto d'estate", StateEnum.PUBLIC);

        invoke("onSave", joinPoint("save", album, authentication));

        NotificationCommand command = capturePublisherCommand();
        assertCommand(
            command,
            NotificationSource.CONTENT,
            "ALBUM",
            null,
            "ALBUM_CREATO",
            "Album: creato",
            "Mario Rossi ha creato l'album “Concerto d'estate”.",
            NotificationSeverity.SUCCESS,
            "/albums",
            Set.of(NotificationAudience.allActiveUsers(), NotificationAudience.role(RoleEnum.ROLE_SUPER_ADMIN))
        );
        assertThat(command.eventKey()).startsWith("content:album:album_creato:");
    }

    @Test
    void composesContentUpdateAndRemovalFromTheCompletedOperation() throws Throwable {
        AlbumsDTO before = album(12L, "Concerto", StateEnum.DRAFT);
        AlbumsDTO after = album(12L, "Concerto", StateEnum.PUBLIC);
        AlbumsServiceImpl target = mock(AlbumsServiceImpl.class);
        when(albumsService.findOne(12L, authentication)).thenReturn(Optional.of(before));

        invoke("onUpdate", targetJoinPoint("update", after, target, 12L, after, authentication));
        NotificationCommand update = capturePublisherCommand();
        assertThat(update.title()).isEqualTo("Album: pubblicato");
        assertThat(update.operation()).isEqualTo("ALBUM_PUBBLICATO");
        assertThat(update.source()).isEqualTo(NotificationSource.CONTENT);
        assertThat(update.targetPath()).isEqualTo("/albums");
        assertThat(update.actorId()).isEqualTo("actor-1");
        assertThat(update.actorDisplayName()).isEqualTo("Mario Rossi");
        assertThat(update.audiences()).contains(NotificationAudience.role(RoleEnum.ROLE_USER), NotificationAudience.role(RoleEnum.ROLE_ARCHIVIST));

        org.mockito.Mockito.reset(publisher);
        invoke("onDelete", joinPoint("delete", after, 12L, authentication));
        NotificationCommand removal = capturePublisherCommand();
        assertThat(removal.title()).isEqualTo("Album: rimosso");
        assertThat(removal.message()).isEqualTo("Mario Rossi ha rimosso l'album “Concerto”.");
        assertThat(removal.severity()).isEqualTo(NotificationSeverity.WARNING);
        assertThat(removal.audiences()).contains(NotificationAudience.allActiveUsers());
        assertThat(removal.eventKey()).startsWith("content:album:album_rimosso:");
    }

    @Test
    void composesCalendarAvailability() throws Throwable {
        CalendarEventsDTO event = new CalendarEventsDTO();
        event.setId(23L);
        event.setName("Prova generale");

        invoke("onSetAvailability", joinPoint("setAvailability", event, 23L, true, authentication));

        NotificationCommand command = capturePublisherCommand();
        assertCommand(
            command,
            NotificationSource.CALENDAR,
            "EVENTO",
            null,
            "EVENTO_DISPONIBILITA_CONFERMATA",
            "Evento: disponibilità confermata",
            "Mario Rossi ha confermato la disponibilità per l'evento “Prova generale”.",
            NotificationSeverity.SUCCESS,
            "/calendar",
            Set.of(
                NotificationAudience.role(RoleEnum.ROLE_ADMIN),
                NotificationAudience.role(RoleEnum.ROLE_BOARD),
                NotificationAudience.role(RoleEnum.ROLE_SUPER_ADMIN)
            )
        );
    }

    private static final Set<NotificationAudience> MANAGERS_AND_INVITEES = Set.of(
        NotificationAudience.role(RoleEnum.ROLE_ADMIN),
        NotificationAudience.role(RoleEnum.ROLE_BOARD),
        NotificationAudience.role(RoleEnum.ROLE_SUPER_ADMIN),
        NotificationAudience.role(RoleEnum.ROLE_ARCHIVIST),
        NotificationAudience.eventInvitees(42L)
    );

    @Test
    void aSelectiveEventIsAnnouncedToItsInviteesAlsoWhenItIsNotPublic() throws Throwable {
        for (StateEnum state : List.of(StateEnum.COMPLETE, StateEnum.PUBLIC)) {
            org.mockito.Mockito.reset(publisher);
            invoke("onSave", joinPoint("save", event(state, "Teatro", ConvocationMode.SELECTED), authentication));
            assertThat(capturePublisherCommand().audiences()).as(state.name()).containsExactlyInAnyOrderElementsOf(MANAGERS_AND_INVITEES);
        }
    }

    @Test
    void aGeneralEventIsAnnouncedAsBefore() throws Throwable {
        invoke("onSave", joinPoint("save", event(StateEnum.COMPLETE, "Teatro", ConvocationMode.ALL), authentication));
        assertThat(capturePublisherCommand().audiences()).doesNotContain(NotificationAudience.eventInvitees(42L)).hasSize(4);

        org.mockito.Mockito.reset(publisher);
        invoke("onSave", joinPoint("save", event(StateEnum.PUBLIC, "Teatro", null), authentication));
        assertThat(capturePublisherCommand().audiences()).contains(NotificationAudience.allActiveUsers());
    }

    @Test
    void aSelectiveDraftStaysBetweenTheManagers() throws Throwable {
        invoke("onSave", joinPoint("save", event(StateEnum.DRAFT, "Teatro", ConvocationMode.SELECTED), authentication));
        assertThat(capturePublisherCommand().audiences()).hasSize(4).doesNotContain(NotificationAudience.eventInvitees(42L));
    }

    @Test
    void aRelevantChangeOfASelectiveEventReachesWhoIsComingToo() throws Throwable {
        ConvocationService convocations = mock(ConvocationService.class);
        when(convocations.available(42L, StateEnum.COMPLETE)).thenReturn(List.of("coming"));
        aspect.setConvocations(convocations);

        NotificationCommand moved = update(event(StateEnum.COMPLETE, "Teatro", ConvocationMode.SELECTED), event(StateEnum.COMPLETE, "Piazza", ConvocationMode.SELECTED));
        assertThat(moved.title()).isEqualTo("Evento: aggiornato");
        assertThat(moved.audiences()).containsAll(MANAGERS_AND_INVITEES).contains(NotificationAudience.user("coming"));

        NotificationCommand renamed = update(event(StateEnum.COMPLETE, "Teatro", ConvocationMode.SELECTED), event(StateEnum.COMPLETE, "Teatro", ConvocationMode.SELECTED));
        assertThat(renamed.audiences()).hasSize(4);
    }

    @Test
    void theStateOfASelectiveEventDecidesWhoHearsOfItsUpdate() throws Throwable {
        ConvocationService convocations = mock(ConvocationService.class);
        when(convocations.available(42L, StateEnum.PUBLIC)).thenReturn(List.of("coming"));
        aspect.setConvocations(convocations);

        NotificationCommand published = update(event(StateEnum.DRAFT, "Teatro", ConvocationMode.SELECTED), event(StateEnum.COMPLETE, "Teatro", ConvocationMode.SELECTED));
        assertThat(published.title()).isEqualTo("Evento: pubblicato");
        assertThat(published.audiences()).containsExactlyInAnyOrderElementsOf(MANAGERS_AND_INVITEES);

        NotificationCommand withdrawn = update(event(StateEnum.PUBLIC, "Teatro", ConvocationMode.SELECTED), event(StateEnum.DRAFT, "Teatro", ConvocationMode.SELECTED));
        assertThat(withdrawn.title()).isEqualTo("Evento: rimosso");
        assertThat(withdrawn.audiences()).containsAll(MANAGERS_AND_INVITEES).contains(NotificationAudience.user("coming"));

        org.mockito.Mockito.reset(publisher);
        invoke("onDelete", joinPoint("delete", event(StateEnum.PUBLIC, "Teatro", ConvocationMode.SELECTED), 42L, authentication));
        assertThat(capturePublisherCommand().audiences()).containsAll(MANAGERS_AND_INVITEES).contains(NotificationAudience.user("coming"))
            .doesNotContain(NotificationAudience.allActiveUsers());
    }

    private NotificationCommand update(CalendarEventsDTO before, CalendarEventsDTO after) throws Throwable {
        org.mockito.Mockito.reset(publisher);
        when(calendarEventsService.findOne(42L, authentication)).thenReturn(Optional.of(before));
        invoke("onUpdate", targetJoinPoint("update", after, mock(CalendarEventsServiceImpl.class), 42L, after, authentication));
        return capturePublisherCommand();
    }

    private static CalendarEventsDTO event(StateEnum state, String location, ConvocationMode mode) {
        CalendarEventsDTO event = new CalendarEventsDTO();
        event.setId(42L);
        event.setName("Prova di sezione");
        event.setState(state);
        event.setStartDate(new Date(1_800_000_000_000L));
        event.setEndDate(new Date(1_800_007_200_000L));
        event.setLocation(location);
        event.setConvocationMode(mode);
        return event;
    }

    @Test
    void lowPermissionAvailabilityWrapperDoesNotPublishTheNotificationTwice() {
        CalendarEventsDTO event = new CalendarEventsDTO();
        event.setId(23L);
        event.setName("Prova generale");
        CalendarEventsService delegate = mock(CalendarEventsService.class);
        when(delegate.setAvailability(23L, true, authentication)).thenReturn(event);
        var target = new com.fundaro.zodiac.taurus.service.user.impl.CalendarEventsServiceImpl(delegate);
        AspectJProxyFactory proxyFactory = new AspectJProxyFactory(target);
        proxyFactory.addAspect(aspect);
        com.fundaro.zodiac.taurus.service.user.CalendarEventsService proxy = proxyFactory.getProxy();

        CalendarEventsDTO result = proxy.setAvailability(23L, true, authentication);

        assertThat(result).isSameAs(event);
        verify(delegate).setAvailability(23L, true, authentication);
        verifyNoInteractions(publisher);
    }

    @Test
    void composesIdentityNotification() throws Throwable {
        UsersDTO user = new UsersDTO();
        user.setId(31L);
        user.setName("Luisa");
        user.setLastName("Bianchi");

        invoke("onSave", joinPoint("save", user, authentication));

        NotificationCommand command = capturePublisherCommand();
        assertCommand(
            command,
            NotificationSource.IDENTITY,
            "UTENTE",
            null,
            "UTENTE_CREATO",
            "Utente: creato",
            "Mario Rossi ha creato l'utente Luisa Bianchi.",
            NotificationSeverity.SUCCESS,
            "/users",
            Set.of(
                NotificationAudience.role(RoleEnum.ROLE_ADMIN),
                NotificationAudience.role(RoleEnum.ROLE_BOARD),
                NotificationAudience.role(RoleEnum.ROLE_SUPER_ADMIN)
            )
        );
    }

    @Test
    void composesCrossTenantNotification() throws Throwable {
        TenantsDTO tenant = new TenantsDTO();
        tenant.setId(41L);
        tenant.setName("Associazione Aurora");
        tenant.setCode("AURORA");

        invoke("onSave", joinPoint("save", tenant, authentication));

        ArgumentCaptor<NotificationCommand> captor = ArgumentCaptor.forClass(NotificationCommand.class);
        verify(crossTenantPublisher).enqueue(captor.capture());
        NotificationCommand command = captor.getValue();
        assertThat(command.source()).isEqualTo(NotificationSource.TENANT);
        assertThat(command.aggregateType()).isEqualTo("TENANT");
        assertThat(command.aggregateId()).isEqualTo("AURORA");
        assertThat(command.operation()).isEqualTo("TENANT_CREATO");
        assertThat(command.title()).isEqualTo("Tenant: creato");
        assertThat(command.message()).isEqualTo("Mario Rossi ha creato il tenant “Associazione Aurora” con codice “AURORA”.");
        assertThat(command.targetPath()).isNull();
        assertThat(command.actorId()).isEqualTo("actor-1");
        assertThat(command.actorDisplayName()).isEqualTo("Mario Rossi");
        assertThat(command.audiences()).containsExactly(NotificationAudience.role(RoleEnum.ROLE_SUPER_ADMIN));
        assertThat(command.targetTenantCode()).isEqualTo("AURORA");
        assertThat(command.eventKey()).startsWith("tenant:tenant:tenant_creato:");
    }

    @Test
    void keepsTheRemovalOfATenantInTheTenantOfTheSuperAdministrator() throws Throwable {
        TenantsDTO tenant = new TenantsDTO();
        tenant.setId(41L);
        tenant.setName("Associazione Aurora");
        tenant.setCode("AURORA");
        Jwt jwt = new Jwt(
            "token",
            Instant.now(),
            Instant.now().plusSeconds(300),
            Map.of("alg", "none"),
            Map.of("sub", "actor-1", "given_name", "Mario", "family_name", "Rossi", "tenant", "BMCDG")
        );

        invoke("onDelete", joinPoint("delete", tenant, 41L, new JwtAuthenticationToken(jwt)));

        ArgumentCaptor<NotificationCommand> captor = ArgumentCaptor.forClass(NotificationCommand.class);
        verify(crossTenantPublisher).enqueue(captor.capture());
        NotificationCommand command = captor.getValue();
        assertThat(command.title()).isEqualTo("Tenant: rimosso");
        assertThat(command.aggregateId()).isEqualTo("AURORA");
        assertThat(command.targetTenantCode()).isEqualTo("BMCDG");
        assertThat(command.audiences()).containsExactly(NotificationAudience.role(RoleEnum.ROLE_SUPER_ADMIN));
    }

    @Test
    void composesInventoryCreation() throws Throwable {
        InventoryItemDTO item = new InventoryItemDTO(
            51L,
            "INV-51",
            "Leggio",
            null,
            4,
            0,
            4,
            null,
            "EUR",
            InventoryCondition.GOOD,
            null,
            0,
            List.of(),
            List.of(),
            null,
            null,
            null
        );

        invoke("onInventoryChange", joinPoint("createItem", item, new Object(), authentication));

        NotificationCommand command = capturePublisherCommand();
        assertCommand(
            command,
            NotificationSource.INVENTORY,
            "INVENTARIO",
            null,
            "INVENTARIO_OGGETTO_CREATO",
            "Inventario: oggetto creato",
            "Mario Rossi ha creato l'oggetto “INV-51 — Leggio”.",
            NotificationSeverity.SUCCESS,
            "/inventory",
            Set.of(
                NotificationAudience.role(RoleEnum.ROLE_ADMIN),
                NotificationAudience.role(RoleEnum.ROLE_BOARD),
                NotificationAudience.role(RoleEnum.ROLE_SUPER_ADMIN)
            )
        );
    }

    @Test
    void composesPersonalInventoryRevisionWithDeterministicKey() throws Throwable {
        InventoryItem item = new InventoryItem();
        item.setInventoryNumber("INV-51");
        item.setName("Leggio");
        InventoryAssignment assignment = new InventoryAssignment();
        assignment.setId(61L);
        assignment.setItem(item);
        assignment.setUserKeycloakId("recipient-1");
        InventoryAssignmentRevision revision = new InventoryAssignmentRevision();
        revision.setAssignment(assignment);
        revision.setRevisionNumber(3);
        revision.setCreatedBy("system-actor");

        invoke("onInventoryRevisionSaved", joinPoint("save", revision, revision));

        NotificationCommand command = capturePublisherCommand();
        assertThat(command.eventKey()).isEqualTo("inventory:assignment:61:revision:3:user");
        assertThat(command.source()).isEqualTo(NotificationSource.INVENTORY);
        assertThat(command.aggregateType()).isEqualTo("ASSIGNMENT");
        assertThat(command.aggregateId()).isEqualTo("61");
        assertThat(command.operation()).isEqualTo("ASSIGNMENT_REVISION_CREATED");
        assertThat(command.title()).isEqualTo("Inventario: presa visione richiesta");
        assertThat(command.targetPath()).isEqualTo("/inventory");
        assertThat(command.actorId()).isEqualTo("system-actor");
        assertThat(command.actorDisplayName()).isEqualTo("Sistema");
        assertThat(command.audiences()).containsExactly(new NotificationAudience(NotificationAudienceType.USER, "recipient-1"));
    }

    @Test
    void composesFinanceMovementAndUsesRequestKeyForIdempotency() throws Throwable {
        UUID requestKey = UUID.fromString("12345678-1234-1234-1234-1234567890ab");
        MovementRequest request = new MovementRequest(
            1L,
            null,
            null,
            FinancialDirection.EXPENSE,
            LocalDate.of(2026, 9, 3),
            null,
            new BigDecimal("25.00"),
            "Acquisto spartiti",
            null,
            null,
            null,
            requestKey,
            null
        );
        MovementDTO movement = new MovementDTO(
            71L,
            2026,
            1L,
            "Cassa",
            null,
            null,
            null,
            null,
            FinancialDirection.EXPENSE,
            FinancialMovementNature.ORDINARY,
            LocalDate.of(2026, 9, 3),
            null,
            new BigDecimal("25.00"),
            "EUR",
            "Acquisto spartiti",
            null,
            null,
            null,
            null,
            false,
            null,
            null,
            0,
            1
        );

        aspect.onFinanceOperation(joinPoint("createMovement", movement, request, authentication));

        NotificationCommand command = capturePublisherCommand();
        assertCommand(
            command,
            NotificationSource.FINANCE,
            "MOVEMENT",
            "71",
            "MOVEMENT_CREATED",
            "Economia: movimento registrato",
            "Mario Rossi ha registrato un’uscita di 25,00 € sul conto “Cassa” in data 03/09/2026.",
            NotificationSeverity.INFO,
            "/finance?tab=movements&movementId=71",
            Set.of(
                NotificationAudience.role(RoleEnum.ROLE_ADMIN),
                NotificationAudience.role(RoleEnum.ROLE_BOARD),
                NotificationAudience.role(RoleEnum.ROLE_SUPER_ADMIN),
                NotificationAudience.role(RoleEnum.ROLE_TREASURER)
            )
        );
        assertThat(command.eventKey()).isEqualTo("finance:movement:71:created:" + requestKey);
    }

    private Object invoke(String method, ProceedingJoinPoint joinPoint) {
        return ReflectionTestUtils.invokeMethod(aspect, method, joinPoint);
    }

    private NotificationCommand capturePublisherCommand() {
        ArgumentCaptor<NotificationCommand> captor = ArgumentCaptor.forClass(NotificationCommand.class);
        verify(publisher).enqueue(captor.capture());
        return captor.getValue();
    }

    private static void assertCommand(
        NotificationCommand command,
        NotificationSource source,
        String aggregateType,
        String aggregateId,
        String operation,
        String title,
        String message,
        NotificationSeverity severity,
        String targetPath,
        Set<NotificationAudience> audiences
    ) {
        assertThat(command.source()).isEqualTo(source);
        assertThat(command.aggregateType()).isEqualTo(aggregateType);
        assertThat(command.aggregateId()).isEqualTo(aggregateId);
        assertThat(command.operation()).isEqualTo(operation);
        assertThat(command.title()).isEqualTo(title);
        assertThat(command.message()).isEqualTo(message);
        assertThat(command.severity()).isEqualTo(severity);
        assertThat(command.targetPath()).isEqualTo(targetPath);
        assertThat(command.actorId()).isEqualTo("actor-1");
        assertThat(command.actorDisplayName()).isEqualTo("Mario Rossi");
        assertThat(command.audiences()).containsExactlyInAnyOrderElementsOf(audiences);
        assertThat(command.targetTenantCode()).isNull();
    }

    private static AlbumsDTO album(Long id, String name, StateEnum state) {
        AlbumsDTO album = new AlbumsDTO();
        album.setId(id);
        album.setName(name);
        album.setState(state);
        return album;
    }

    private static ProceedingJoinPoint joinPoint(String method, Object result, Object... arguments) throws Throwable {
        return targetJoinPoint(method, result, null, arguments);
    }

    private static ProceedingJoinPoint targetJoinPoint(String method, Object result, Object target, Object... arguments) throws Throwable {
        ProceedingJoinPoint joinPoint = mock(ProceedingJoinPoint.class);
        MethodSignature signature = mock(MethodSignature.class);
        lenient().when(signature.getName()).thenReturn(method);
        lenient().when(joinPoint.getSignature()).thenReturn(signature);
        lenient().when(joinPoint.getArgs()).thenReturn(arguments);
        lenient().when(joinPoint.getTarget()).thenReturn(target);
        lenient().when(joinPoint.proceed()).thenReturn(result);
        return joinPoint;
    }

    private static JwtAuthenticationToken authentication() {
        Jwt jwt = new Jwt(
            "token",
            Instant.now(),
            Instant.now().plusSeconds(300),
            Map.of("alg", "none"),
            Map.of("sub", "actor-1", "given_name", "Mario", "family_name", "Rossi", "preferred_username", "mrossi")
        );
        return new JwtAuthenticationToken(jwt);
    }
}
