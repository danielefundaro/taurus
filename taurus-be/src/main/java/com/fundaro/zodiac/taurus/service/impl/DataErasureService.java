package com.fundaro.zodiac.taurus.service.impl;

import com.fundaro.zodiac.taurus.config.ApplicationProperties;
import com.fundaro.zodiac.taurus.domain.CalendarEvents;
import com.fundaro.zodiac.taurus.domain.QueueUploadFiles;
import com.fundaro.zodiac.taurus.domain.Users;
import com.fundaro.zodiac.taurus.domain.inventory.InventoryErasureRequest;
import com.fundaro.zodiac.taurus.domain.inventory.InventoryErasureStatus;
import com.fundaro.zodiac.taurus.multitenancy.TenantSchemaProvisioningService;
import com.fundaro.zodiac.taurus.multitenancy.TenantTransactionExecutor;
import com.fundaro.zodiac.taurus.repository.CalendarEventsRepository;
import com.fundaro.zodiac.taurus.repository.LastResearchRepository;
import com.fundaro.zodiac.taurus.repository.NoticesRepository;
import com.fundaro.zodiac.taurus.repository.PreferencesRepository;
import com.fundaro.zodiac.taurus.repository.PushReminderRepository;
import com.fundaro.zodiac.taurus.repository.PushSubscriptionRepository;
import com.fundaro.zodiac.taurus.repository.QueueUploadFilesRepository;
import com.fundaro.zodiac.taurus.repository.UserLegalAcceptanceRepository;
import com.fundaro.zodiac.taurus.repository.UsersRepository;
import com.fundaro.zodiac.taurus.repository.inventory.InventoryAssignmentRepository;
import com.fundaro.zodiac.taurus.repository.inventory.InventoryErasureRequestRepository;
import com.fundaro.zodiac.taurus.repository.notification.NotificationProfileRepository;
import com.fundaro.zodiac.taurus.repository.notification.NotificationPushDeliveryRepository;
import com.fundaro.zodiac.taurus.repository.scoreplayback.ScoreErrorReportRepository;
import com.fundaro.zodiac.taurus.domain.notification.NotificationStatus;
import com.fundaro.zodiac.taurus.service.MediaService;

import java.io.IOException;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.Date;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import com.fundaro.zodiac.taurus.repository.calendarfeed.CalendarFeedTokenRegistryRepository;
import com.fundaro.zodiac.taurus.repository.guidedtour.GuidedTourProfileRepository;
import com.fundaro.zodiac.taurus.service.calendarfeed.CalendarFeedOwnerRevocationService;
import com.fundaro.zodiac.taurus.service.convocation.ConvocationErasure;
import com.fundaro.zodiac.taurus.service.finance.MembershipFeeErasure;
import com.fundaro.zodiac.taurus.repository.signature.SignatureLinkRegistryRepository;
import com.fundaro.zodiac.taurus.repository.TenantsRepository;

@Service
@Transactional
public class DataErasureService {

    private static final Logger log = LoggerFactory.getLogger(DataErasureService.class);

    private final NoticesRepository noticesRepository;
    private final LastResearchRepository lastResearchRepository;
    private final PreferencesRepository preferencesRepository;
    private final PushSubscriptionRepository pushSubscriptionRepository;
    private final PushReminderRepository pushReminderRepository;
    private final UserLegalAcceptanceRepository userLegalAcceptanceRepository;
    private final UsersRepository usersRepository;
    private final QueueUploadFilesRepository uploadRepository;
    private final CalendarEventsRepository calendarRepository;
    private final MediaService mediaService;
    private final TenantStorageService tenantStorageService;
    private final ApplicationProperties.RetentionProperties retentionProperties;
    private final ApplicationProperties.NotificationPushDeliveryProperties pushDeliveryProperties;
    private final InventoryAssignmentRepository inventoryAssignmentRepository;
    private final InventoryErasureRequestRepository inventoryErasureRequestRepository;
    private final TenantSchemaProvisioningService tenantSchemaProvisioningService;
    private final TenantTransactionExecutor tenantTransactionExecutor;
    private NotificationProfileRepository notificationProfileRepository;
    private NotificationPushDeliveryRepository notificationPushDeliveryRepository;
    private CalendarFeedTokenRegistryRepository calendarFeedTokenRegistryRepository;
    private CalendarFeedOwnerRevocationService calendarFeedRevocationService;
    private SignatureLinkRegistryRepository signatureLinkRegistryRepository;
    private TenantsRepository tenantsRepository;
    private ScoreErrorReportRepository scoreErrorReportRepository;
    private GuidedTourProfileRepository guidedTourProfileRepository;
    private MembershipFeeErasure membershipFeeErasure;
    private ConvocationErasure convocationErasure;
    private ApplicationEventPublisher events;

    public DataErasureService(
        NoticesRepository noticesRepository,
        LastResearchRepository lastResearchRepository,
        PreferencesRepository preferencesRepository,
        PushSubscriptionRepository pushSubscriptionRepository,
        PushReminderRepository pushReminderRepository,
        UserLegalAcceptanceRepository userLegalAcceptanceRepository,
        UsersRepository usersRepository,
        QueueUploadFilesRepository uploadRepository,
        CalendarEventsRepository calendarRepository,
        MediaService mediaService,
        TenantStorageService tenantStorageService,
        ApplicationProperties applicationProperties,
        InventoryAssignmentRepository inventoryAssignmentRepository,
        InventoryErasureRequestRepository inventoryErasureRequestRepository,
        TenantSchemaProvisioningService tenantSchemaProvisioningService,
        TenantTransactionExecutor tenantTransactionExecutor
    ) {
        this.noticesRepository = noticesRepository;
        this.lastResearchRepository = lastResearchRepository;
        this.preferencesRepository = preferencesRepository;
        this.pushSubscriptionRepository = pushSubscriptionRepository;
        this.pushReminderRepository = pushReminderRepository;
        this.userLegalAcceptanceRepository = userLegalAcceptanceRepository;
        this.usersRepository = usersRepository;
        this.uploadRepository = uploadRepository;
        this.calendarRepository = calendarRepository;
        this.mediaService = mediaService;
        this.tenantStorageService = tenantStorageService;
        this.retentionProperties = applicationProperties.getRetention();
        this.pushDeliveryProperties = applicationProperties.getNotificationPushDelivery();
        this.inventoryAssignmentRepository = inventoryAssignmentRepository;
        this.inventoryErasureRequestRepository = inventoryErasureRequestRepository;
        this.tenantSchemaProvisioningService = tenantSchemaProvisioningService;
        this.tenantTransactionExecutor = tenantTransactionExecutor;
    }

    @Autowired
    void setNotificationErasureRepositories(
        NotificationProfileRepository notificationProfileRepository,
        NotificationPushDeliveryRepository notificationPushDeliveryRepository
    ) {
        this.notificationProfileRepository = notificationProfileRepository;
        this.notificationPushDeliveryRepository = notificationPushDeliveryRepository;
    }

    @Autowired
    void setCalendarFeedErasureRepositories(CalendarFeedTokenRegistryRepository registry, TenantsRepository tenantsRepository) {
        this.calendarFeedTokenRegistryRepository = registry;
        this.tenantsRepository = tenantsRepository;
    }

    @Autowired
    void setCalendarFeedRevocationService(CalendarFeedOwnerRevocationService calendarFeedRevocationService) {
        this.calendarFeedRevocationService = calendarFeedRevocationService;
    }

    @Autowired
    void setSignatureLinkRegistryRepository(SignatureLinkRegistryRepository signatureLinkRegistryRepository) {
        this.signatureLinkRegistryRepository = signatureLinkRegistryRepository;
    }

    @Autowired
    void setEvents(ApplicationEventPublisher events) {
        this.events = events;
    }

    @Autowired
    void setScoreErrorReportRepository(ScoreErrorReportRepository scoreErrorReportRepository) {
        this.scoreErrorReportRepository = scoreErrorReportRepository;
    }

    @Autowired
    void setGuidedTourProfileRepository(GuidedTourProfileRepository guidedTourProfileRepository) {
        this.guidedTourProfileRepository = guidedTourProfileRepository;
    }

    @Autowired(required = false)
    void setMembershipFeeErasure(MembershipFeeErasure membershipFeeErasure) {
        this.membershipFeeErasure = membershipFeeErasure;
    }

    @Autowired(required = false)
    void setConvocationErasure(ConvocationErasure convocationErasure) {
        this.convocationErasure = convocationErasure;
    }

    public boolean requestInventoryAwareErasure(
        String userId,
        Long userIndex,
        String tenantCode,
        String displayName,
        String email,
        String requestedBy
    ) {
        return tenantTransactionExecutor.execute(tenantCode, () -> {
            boolean outstanding = inventoryAssignmentRepository.hasOutstanding(
                userId,
                InventoryService.OUTSTANDING_ASSIGNMENT_STATUSES
            );
            if (outstanding && !inventoryErasureRequestRepository.existsByUserKeycloakIdAndStatus(
                userId,
                InventoryErasureStatus.PENDING_INVENTORY_RESOLUTION
            )) {
                InventoryErasureRequest request = new InventoryErasureRequest();
                request.initializeAudit(requestedBy);
                request.setUserIndex(userIndex);
                request.setUserKeycloakId(userId);
                request.setDisplayName(displayName == null || displayName.isBlank() ? "Utente" : displayName);
                request.setEmail(email);
                request.setStatus(InventoryErasureStatus.PENDING_INVENTORY_RESOLUTION);
                request.setRequestedAt(ZonedDateTime.now());
                request.setRequestedBy(requestedBy);
                inventoryErasureRequestRepository.save(request);
            }
            // Without material to return the erasure is complete now: loan sheets and signed acts are removed at once,
            // as when an administrator completes a pending request.
            if (!outstanding && events != null) events.publishEvent(new UserErasureCompleted(userId, tenantCode, requestedBy));
            eraseUserDataInCurrentTenant(userId);
            return outstanding;
        });
    }

    public void eraseUserData(String userId, String tenantCode) {
        if (isBlank(userId) || isBlank(tenantCode)) return;
        tenantTransactionExecutor.execute(tenantCode, () -> eraseUserDataInCurrentTenant(userId));
    }

    public void softDeleteUserAccount(String userId, String tenantCode) {
        if (isBlank(userId) || isBlank(tenantCode)) return;
        tenantTransactionExecutor.execute(tenantCode, () -> usersRepository.findByKeycloakIdAndDeletedFalse(userId).ifPresent(user -> {
            user.setDeleted(true);
            user.setActive(false);
            user.setEditBy(userId);
            user.setEditDate(new Date());
            usersRepository.save(user);
            // The account is closed: its calendar links stop working now, not at the next download.
            if (calendarFeedRevocationService != null) calendarFeedRevocationService.revokeAll(user, userId);
        }));
    }

    public void eraseTenantData(String tenantCode) {
        if (calendarFeedTokenRegistryRepository != null && tenantsRepository != null) {
            tenantsRepository.findByCodeAndDeletedFalse(tenantCode).ifPresent(tenant -> calendarFeedTokenRegistryRepository.deleteAllByTenantId(tenant.getId()));
        }
        if (signatureLinkRegistryRepository != null && tenantsRepository != null) {
            tenantsRepository.findByCodeAndDeletedFalse(tenantCode).ifPresent(tenant -> signatureLinkRegistryRepository.deleteAllByTenantId(tenant.getId()));
        }
        try {
            tenantStorageService.deleteTenantDirectory(tenantCode);
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to delete files for tenant " + tenantCode, exception);
        }
        dropTenantSchemaAfterCommit(tenantCode);
    }

    public void purgeExpiredData() {
        ZonedDateTime now = ZonedDateTime.now();
        long notices = noticesRepository.deleteAllByInsertDateBefore(now.minusDays(retentionProperties.getNoticesDays()));
        long searches = lastResearchRepository.deleteAllByInsertDateBefore(now.minusDays(retentionProperties.getLastResearchDays()));
        long reminders = pushReminderRepository.deleteAllByStatusNotAndSendAtBefore(
            NotificationStatus.PENDING,
            Instant.now().minusSeconds(retentionProperties.getSentPushRemindersDays() * 86_400L)
        );
        // La retention dei job push viene dalla configurazione: ogni stato ha la propria finestra.
        long pushDeliveries = notificationPushDeliveryRepository == null ? 0 :
            notificationPushDeliveryRepository.deleteAllByStatusAndDeliveredAtBefore(
                NotificationStatus.DELIVERED, now.minusDays(pushDeliveryProperties.getDeliveredRetentionDays())) +
                notificationPushDeliveryRepository.deleteAllByStatusAndEditDateBefore(
                    NotificationStatus.SKIPPED, now.minusDays(pushDeliveryProperties.getSkippedRetentionDays())) +
                notificationPushDeliveryRepository.deleteAllByStatusAndEditDateBefore(
                    NotificationStatus.FAILED, now.minusDays(pushDeliveryProperties.getFailedRetentionDays()));
        log.info("Retention cleanup physically deleted {} notices, {} searches, {} sent reminders and {} push jobs", notices, searches, reminders, pushDeliveries);
    }

    private void eraseUserDataInCurrentTenant(String userId) {
        List<QueueUploadFiles> uploads = uploadRepository.findAllByUser_KeycloakId(userId);
        List<Long> sourceMediaIds = uploads.stream().map(QueueUploadFiles::getSourceMediaAssetId).filter(java.util.Objects::nonNull).toList();
        uploadRepository.deleteAll(uploads);
        uploadRepository.flush();
        String tenantCode = com.fundaro.zodiac.taurus.multitenancy.TenantContext.getTenantCode()
            .orElseThrow(() -> new IllegalStateException("Tenant context is required for data erasure"));
        sourceMediaIds.forEach(id -> mediaService.deleteIfUnreferenced(id, tenantCode, userId));

        Users user = usersRepository.findByKeycloakIdAndDeletedFalse(userId).orElse(null);
        if (user != null) {
            for (CalendarEvents event : calendarRepository.findAll()) {
                boolean changed = event.getAvailabilities().removeIf(entry -> entry.getUser().getId().equals(user.getId()));
                changed |= event.getPresences().removeIf(entry -> entry.getUser().getId().equals(user.getId()));
                if (changed) calendarRepository.save(event);
            }
            // Before the anonymization: the name written by the payments is looked for in their descriptions.
            if (membershipFeeErasure != null) membershipFeeErasure.erase(user);
            if (convocationErasure != null) convocationErasure.erase(user);
            user.setDeleted(true);
            user.setActive(false);
            user.setName("Utente");
            user.setLastName("eliminato");
            user.setEmail(null);
            user.setBirthDate(null);
            user.setDescription(null);
            // The managed collections are emptied: replacing them with immutable ones fails when the user is saved.
            user.getRoles().clear();
            user.getInstruments().clear();
            usersRepository.save(user);
            if (calendarFeedRevocationService != null) calendarFeedRevocationService.revokeAll(user, userId);
        }

        long deleted = 0;
        deleted += noticesRepository.deleteAllByUserId(userId);
        deleted += lastResearchRepository.deleteAllByUserId(userId);
        deleted += preferencesRepository.deleteAllByUserId(userId);
        deleted += pushSubscriptionRepository.deleteAllByUserId(userId);
        deleted += pushReminderRepository.deleteAllByUserId(userId);
        deleted += userLegalAcceptanceRepository.deleteAllByUserId(userId);
        if (notificationPushDeliveryRepository != null)
            deleted += notificationPushDeliveryRepository.deleteAllByUserId(userId);
        if (notificationProfileRepository != null)
            deleted += notificationProfileRepository.deleteAllByKeycloakSubject(userId);
        if (scoreErrorReportRepository != null)
            deleted += scoreErrorReportRepository.deleteAllByReportedBy(userId);
        // The progress of every role follows the profile with ON DELETE CASCADE.
        if (guidedTourProfileRepository != null)
            deleted += guidedTourProfileRepository.deleteAllByKeycloakSubject(userId);
        log.info("Physically deleted {} relational records for user {}", deleted, userId);
    }

    private void dropTenantSchemaAfterCommit(String tenantCode) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            tenantSchemaProvisioningService.dropSchema(tenantCode);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                tenantSchemaProvisioningService.dropSchema(tenantCode);
            }
        });
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
