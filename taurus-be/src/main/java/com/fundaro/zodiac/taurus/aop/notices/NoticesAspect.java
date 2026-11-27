package com.fundaro.zodiac.taurus.aop.notices;

import com.fundaro.zodiac.taurus.domain.convocation.ConvocationMode;
import com.fundaro.zodiac.taurus.domain.enumeration.RoleEnum;
import com.fundaro.zodiac.taurus.domain.enumeration.StateEnum;
import com.fundaro.zodiac.taurus.domain.finance.AccountingYearStatus;
import com.fundaro.zodiac.taurus.domain.finance.FinancialDirection;
import com.fundaro.zodiac.taurus.domain.finance.FinancialMovementNature;
import com.fundaro.zodiac.taurus.domain.inventory.*;
import com.fundaro.zodiac.taurus.domain.notification.NotificationPreferencePolicy;
import com.fundaro.zodiac.taurus.domain.notification.NotificationSeverity;
import com.fundaro.zodiac.taurus.domain.notification.NotificationSource;
import com.fundaro.zodiac.taurus.security.SecurityUtils;
import com.fundaro.zodiac.taurus.service.*;
import com.fundaro.zodiac.taurus.service.convocation.ConvocationService;
import com.fundaro.zodiac.taurus.service.dto.*;
import com.fundaro.zodiac.taurus.service.dto.finance.FinanceDtos.*;
import com.fundaro.zodiac.taurus.service.dto.inventory.*;
import com.fundaro.zodiac.taurus.service.impl.*;
import com.fundaro.zodiac.taurus.service.impl.FinanceNoticeDataService.AttachmentNotice;
import com.fundaro.zodiac.taurus.service.impl.FinanceNoticeDataService.MovementNotice;
import com.fundaro.zodiac.taurus.service.impl.FinanceNoticeDataService.NamedNotice;
import com.fundaro.zodiac.taurus.service.impl.InventoryNoticeDataService.AssignmentNotice;
import com.fundaro.zodiac.taurus.service.impl.InventoryNoticeDataService.ItemNotice;
import com.fundaro.zodiac.taurus.service.impl.InventoryNoticeDataService.PhotoNotice;
import com.fundaro.zodiac.taurus.service.dto.signature.SignatureDtos.Act;
import com.fundaro.zodiac.taurus.service.dto.signature.SignatureDtos.ActSigner;
import com.fundaro.zodiac.taurus.service.notification.NotificationAudience;
import com.fundaro.zodiac.taurus.service.signature.LoanSheetActChange;
import com.fundaro.zodiac.taurus.service.signature.LoanSheetSignatureService.ExpiredLink;
import com.fundaro.zodiac.taurus.service.notification.NotificationCommand;
import com.fundaro.zodiac.taurus.service.notification.NotificationEventKey;
import org.apache.commons.io.FilenameUtils;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.util.*;

@Aspect
@Component
public class NoticesAspect {

    private final NotificationOutboxPublisher notificationPublisher;
    private final CrossTenantNotificationPublisher crossTenantNotificationPublisher;
    private final UsersService usersService;
    private final TenantsService tenantsService;
    private final InstrumentsService instrumentsService;
    private final AlbumsService albumsService;
    private final TracksService tracksService;
    private final CalendarEventsService calendarEventsService;
    private final InventoryNoticeDataService inventoryNoticeDataService;
    private final FinanceNoticeDataService financeNoticeDataService;
    private ConvocationService convocations;

    private static final Set<RoleEnum> FINANCE_NOTIFICATION_ROLES = Set.of(
        RoleEnum.ROLE_ADMIN,
        RoleEnum.ROLE_BOARD,
        RoleEnum.ROLE_SUPER_ADMIN,
        RoleEnum.ROLE_TREASURER
    );

    public NoticesAspect(
        NotificationOutboxPublisher notificationPublisher,
        CrossTenantNotificationPublisher crossTenantNotificationPublisher,
        UsersService usersService,
        TenantsService tenantsService,
        InstrumentsService instrumentsService,
        AlbumsService albumsService,
        TracksService tracksService,
        CalendarEventsService calendarEventsService,
        InventoryNoticeDataService inventoryNoticeDataService,
        FinanceNoticeDataService financeNoticeDataService
    ) {
        this.notificationPublisher = notificationPublisher;
        this.crossTenantNotificationPublisher = crossTenantNotificationPublisher;
        this.usersService = usersService;
        this.tenantsService = tenantsService;
        this.instrumentsService = instrumentsService;
        this.albumsService = albumsService;
        this.tracksService = tracksService;
        this.calendarEventsService = calendarEventsService;
        this.inventoryNoticeDataService = inventoryNoticeDataService;
        this.financeNoticeDataService = financeNoticeDataService;
    }

    @Autowired
    void setConvocations(ConvocationService value) {
        this.convocations = value;
    }

    @Around("execution(public * com.fundaro.zodiac.taurus.service.impl.CommonOpenSearchServiceImpl.save(..))")
    private Object onSave(ProceedingJoinPoint joinPoint) throws Throwable {
        AbstractAuthenticationToken token = getAbstractAuthenticationToken(joinPoint);
        Object result = joinPoint.proceed();

        if (!(result instanceof CommonFieldsOpenSearchDTO dto) || token == null) {
            return result;
        }

        String actor = getActorDisplayName(token);
        if (dto instanceof AlbumsDTO albumsDTO) {
            String name = "Album: creato", message = actor + " ha creato l'album " + quoted(dto.getName()) + ".";

            if (albumsDTO.getState() == StateEnum.PUBLIC) {
                publishWholeTenant(name, message, token);
            } else {
                publishEditorial(name, message, token);
            }
        } else if (dto instanceof TracksDTO tracksDTO) {
            String name = "Traccia: creata", message = actor + " ha creato la traccia " + quoted(dto.getName()) + ".";

            if (tracksDTO.getState() == StateEnum.PUBLIC) {
                publishWholeTenant(name, message, token);
            } else {
                publishEditorial(name, message, token);
            }
        } else if (dto instanceof CalendarEventsDTO calendarEventsDTO) {
            String name = "Evento: creato", message = actor + " ha creato l'evento " + quoted(dto.getName()) + ".";

            if (selective(calendarEventsDTO)) {
                publishSelective(name, message, token, calendarEventsDTO, calendarEventsDTO.getState(), false);
            } else if (calendarEventsDTO.getState() == StateEnum.PUBLIC) {
                publishWholeTenant(name, message, token);
            } else {
                publishEditorial(name, message, token);
            }
        } else if (dto instanceof InstrumentsDTO) {
            publishEditorial("Strumento: creato", actor + " ha creato lo strumento " + quoted(dto.getName()) + ".", token);
        } else if (dto instanceof UsersDTO usersDTO) {
            String user = displayName(usersDTO.getName(), usersDTO.getLastName(), "un utente senza nome");
            publishAdmins("Utente: creato", actor + " ha creato l'utente " + user + ".", token);
        } else if (dto instanceof TenantsDTO tenantsDTO) {
            publishTenant(
                tenantsDTO.getCode(),
                "Tenant: creato",
                actor + " ha creato il tenant " + quoted(tenantsDTO.getName()) + " con codice " + quoted(tenantsDTO.getCode()) + ".",
                token
            );
        }

        return result;
    }

    @Around("execution(public * com.fundaro.zodiac.taurus.service.impl.TracksServiceImpl.uploadFile(..))")
    private Object onUploadFile(ProceedingJoinPoint joinPoint) throws Throwable {
        AbstractAuthenticationToken token = getAbstractAuthenticationToken(joinPoint);
        Object[] args = joinPoint.getArgs();
        Long id = (args.length > 0 && args[0] instanceof Long value) ? value : null;
        MultipartFile file = getMultipartFile(joinPoint);
        Object result = joinPoint.proceed();

        if (token == null) {
            return result;
        }

        String actor = getActorDisplayName(token);
        if (id != null) {
            tracksService.findOne(id, token).ifPresent(tracksDTO ->
                publishEditorial("Traccia: aggiornata", actor + " ha aggiornato la traccia " + quoted(tracksDTO.getName()) + ".", token)
            );
        } else if (file != null) {
            publishEditorial(
                "Traccia: creata",
                actor + " ha creato la traccia " + quoted(FilenameUtils.removeExtension(file.getOriginalFilename())) + ".",
                token
            );
        }

        return result;
    }

    @Around("execution(public * com.fundaro.zodiac.taurus.service.impl.CommonOpenSearchServiceImpl.update(..)) || " +
        "execution(public * com.fundaro.zodiac.taurus.service.impl.CommonOpenSearchServiceImpl.partialUpdate(..))")
    private Object onUpdate(ProceedingJoinPoint joinPoint) throws Throwable {
        AbstractAuthenticationToken token = getAbstractAuthenticationToken(joinPoint);
        Long id = getId(joinPoint);

        CommonFieldsOpenSearchDTO oldDto = null;
        if (token != null && id != null) {
            if (joinPoint.getTarget() instanceof AlbumsServiceImpl) {
                oldDto = albumsService.findOne(id, token).orElse(null);
            } else if (joinPoint.getTarget() instanceof TracksServiceImpl) {
                oldDto = tracksService.findOne(id, token).orElse(null);
            } else if (joinPoint.getTarget() instanceof CalendarEventsServiceImpl) {
                oldDto = calendarEventsService.findOne(id, token).orElse(null);
            } else if (joinPoint.getTarget() instanceof InstrumentsServiceImpl) {
                oldDto = instrumentsService.findOne(id, token).orElse(null);
            } else if (joinPoint.getTarget() instanceof UsersServiceImpl) {
                oldDto = usersService.findOne(id, token).orElse(null);
            } else if (joinPoint.getTarget() instanceof TenantsServiceImpl) {
                oldDto = tenantsService.findOne(id, token).orElse(null);
            }
        }

        Object result = joinPoint.proceed();

        if (!(result instanceof CommonFieldsOpenSearchDTO dto) || token == null || oldDto == null) {
            return result;
        }

        final CommonFieldsOpenSearchDTO oldFinal = oldDto;
        String actor = getActorDisplayName(token);

        if (dto instanceof AlbumsDTO albumsDTO) {
            AlbumsDTO oldAlbum = (AlbumsDTO) oldFinal;
            String name = "Album: aggiornato", message = actor + " ha aggiornato l'album " + quoted(dto.getName()) + ".";

            if (oldAlbum.getState() != StateEnum.PUBLIC) {
                if (albumsDTO.getState() != StateEnum.PUBLIC) {
                    publishEditorial(name, message, token);
                } else {
                    String publishedMessage = actor + " ha pubblicato l'album " + quoted(dto.getName()) + ".";
                    publishPublished("Album: pubblicato", publishedMessage, token);
                }
            } else {
                if (albumsDTO.getState() != StateEnum.PUBLIC) {
                    publishUsers(
                        "Album: rimosso",
                        actor + " ha rimosso l'album " + quoted(dto.getName()) + " dai contenuti pubblicati.",
                        token
                    );
                    publishEditorial(name, message, token);
                } else {
                    publishWholeTenant(name, message, token);
                }
            }
        } else if (dto instanceof TracksDTO tracksDTO) {
            TracksDTO oldTrack = (TracksDTO) oldFinal;
            String name = "Traccia: aggiornata", message = actor + " ha aggiornato la traccia " + quoted(dto.getName()) + ".";

            if (oldTrack.getState() != StateEnum.PUBLIC) {
                if (tracksDTO.getState() != StateEnum.PUBLIC) {
                    publishEditorial(name, message, token);
                } else {
                    String publishedMessage = actor + " ha pubblicato la traccia " + quoted(dto.getName()) + ".";
                    publishPublished("Traccia: pubblicata", publishedMessage, token);
                }
            } else {
                if (tracksDTO.getState() != StateEnum.PUBLIC) {
                    publishUsers(
                        "Traccia: rimossa",
                        actor + " ha rimosso la traccia " + quoted(dto.getName()) + " dai contenuti pubblicati.",
                        token
                    );
                    publishEditorial(name, message, token);
                } else {
                    publishWholeTenant(name, message, token);
                }
            }
        } else if (dto instanceof CalendarEventsDTO calendarEventsDTO) {
            CalendarEventsDTO oldCalendar = (CalendarEventsDTO) oldFinal;
            String name = "Evento: aggiornato", message = actor + " ha aggiornato l'evento " + quoted(dto.getName()) + ".";

            if (selective(calendarEventsDTO)) {
                publishSelectiveUpdate(oldCalendar, calendarEventsDTO, name, message, actor, token);
            } else if (oldCalendar.getState() != StateEnum.PUBLIC) {
                if (calendarEventsDTO.getState() != StateEnum.PUBLIC) {
                    publishEditorial(name, message, token);
                } else {
                    String publishedMessage = actor + " ha pubblicato l'evento " + quoted(dto.getName()) + ".";
                    publishPublished("Evento: pubblicato", publishedMessage, token);
                }
            } else {
                if (calendarEventsDTO.getState() != StateEnum.PUBLIC) {
                    publishUsers(
                        "Evento: rimosso",
                        actor + " ha rimosso l'evento " + quoted(dto.getName()) + " dai contenuti pubblicati.",
                        token
                    );
                    publishEditorial(name, message, token);
                } else {
                    publishWholeTenant(name, message, token);
                }
            }
        } else if (dto instanceof InstrumentsDTO) {
            publishEditorial("Strumento: aggiornato", actor + " ha aggiornato lo strumento " + quoted(dto.getName()) + ".", token);
        } else if (dto instanceof UsersDTO usersDTO) {
            String user = displayName(usersDTO.getName(), usersDTO.getLastName(), "un utente senza nome");
            publishAdmins("Utente: aggiornato", actor + " ha aggiornato l'utente " + user + ".", token);
        } else if (dto instanceof TenantsDTO tenantsDTO) {
            publishTenant(
                tenantsDTO.getCode(),
                "Tenant: aggiornato",
                actor + " ha aggiornato il tenant " + quoted(tenantsDTO.getName()) + " con codice " + quoted(tenantsDTO.getCode()) + ".",
                token
            );
        }

        return result;
    }

    @Around("execution(public * com.fundaro.zodiac.taurus.service.impl.CommonOpenSearchServiceImpl.delete(..))")
    private Object onDelete(ProceedingJoinPoint joinPoint) throws Throwable {
        AbstractAuthenticationToken token = getAbstractAuthenticationToken(joinPoint);
        Object result = joinPoint.proceed();

        if (!(result instanceof CommonFieldsOpenSearchDTO dto) || token == null) {
            return result;
        }

        String actor = getActorDisplayName(token);
        if (dto instanceof AlbumsDTO albumsDTO) {
            String name = "Album: rimosso", message = actor + " ha rimosso l'album " + quoted(dto.getName()) + ".";

            if (albumsDTO.getState() == StateEnum.PUBLIC) {
                publishWholeTenant(name, message, token);
            } else {
                publishEditorial(name, message, token);
            }
        } else if (dto instanceof TracksDTO tracksDTO) {
            String name = "Traccia: rimossa", message = actor + " ha rimosso la traccia " + quoted(dto.getName()) + ".";

            if (tracksDTO.getState() == StateEnum.PUBLIC) {
                publishWholeTenant(name, message, token);
            } else {
                publishEditorial(name, message, token);
            }
        } else if (dto instanceof CalendarEventsDTO calendarEventsDTO) {
            String name = "Evento: rimosso", message = actor + " ha rimosso l'evento " + quoted(dto.getName()) + ".";

            if (selective(calendarEventsDTO)) {
                publishSelective(name, message, token, calendarEventsDTO, calendarEventsDTO.getState(), true);
            } else if (calendarEventsDTO.getState() == StateEnum.PUBLIC) {
                publishWholeTenant(name, message, token);
            } else {
                publishEditorial(name, message, token);
            }
        } else if (dto instanceof InstrumentsDTO) {
            publishEditorial("Strumento: rimosso", actor + " ha rimosso lo strumento " + quoted(dto.getName()) + ".", token);
        } else if (dto instanceof UsersDTO usersDTO) {
            String user = displayName(usersDTO.getName(), usersDTO.getLastName(), "un utente senza nome");
            publishAdmins("Utente: rimosso", actor + " ha rimosso l'utente " + user + ".", token);
        } else if (dto instanceof TenantsDTO tenantsDTO) {
            // The schema of the removed tenant is dropped: the notification stays in the tenant the super administrator
            // works in.
            String workingTenant = SecurityUtils.getTenantIdFromAuthentication(token);
            if (workingTenant != null && !workingTenant.isBlank() && !workingTenant.equals(tenantsDTO.getCode())) {
                publishTenant(
                    tenantsDTO.getCode(),
                    workingTenant,
                    "Tenant: rimosso",
                    actor + " ha rimosso il tenant " + quoted(tenantsDTO.getName()) + " con codice " + quoted(tenantsDTO.getCode()) + ".",
                    token
                );
            }
        }

        return result;
    }

    @Around("execution(public * com.fundaro.zodiac.taurus.service.impl.CalendarEventsServiceImpl.setAvailability(..))")
    private Object onSetAvailability(ProceedingJoinPoint joinPoint) throws Throwable {
        AbstractAuthenticationToken token = getAbstractAuthenticationToken(joinPoint);
        Boolean available = getBoolean(joinPoint);
        Object result = joinPoint.proceed();

        if (!(result instanceof CalendarEventsDTO dto) || token == null) {
            return result;
        }

        String userName = getUserDisplayName(token);
        if (Boolean.TRUE.equals(available)) {
            publishAdmins(
                "Evento: disponibilità confermata",
                sentenceSubject(userName) + " ha confermato la disponibilità per l'evento " + quoted(dto.getName()) + ".",
                token
            );
        } else {
            publishAdmins(
                "Evento: disponibilità rifiutata",
                sentenceSubject(userName) + " ha indicato di non essere disponibile per l'evento " + quoted(dto.getName()) + ".",
                token
            );
        }

        return result;
    }

    @Around("execution(public * com.fundaro.zodiac.taurus.service.impl.CalendarEventsServiceImpl.cancelAvailability(..))")
    private Object onCancelAvailability(ProceedingJoinPoint joinPoint) throws Throwable {
        AbstractAuthenticationToken token = getAbstractAuthenticationToken(joinPoint);
        Object result = joinPoint.proceed();

        if (!(result instanceof CalendarEventsDTO dto) || token == null) {
            return result;
        }

        String userName = getUserDisplayName(token);
        publishAdmins(
            "Evento: disponibilità annullata",
            sentenceSubject(userName) + " ha annullato la risposta relativa all'evento " + quoted(dto.getName()) + ".",
            token
        );

        return result;
    }

    @Around("execution(public * com.fundaro.zodiac.taurus.service.impl.CalendarEventsServiceImpl.setPresentUsers(..))")
    private Object onSetPresentUsers(ProceedingJoinPoint joinPoint) throws Throwable {
        AbstractAuthenticationToken token = getAbstractAuthenticationToken(joinPoint);
        Object result = joinPoint.proceed();

        if (!(result instanceof CalendarEventsDTO dto) || token == null) {
            return result;
        }

        publishAdmins(
            "Evento: presenze aggiornate",
            getActorDisplayName(token) + " ha aggiornato le presenze dell'evento " + quoted(dto.getName()) + ".",
            token
        );

        return result;
    }

    @Around(
        "execution(public * com.fundaro.zodiac.taurus.service.impl.InventoryService.createItem(..)) || " +
            "execution(public * com.fundaro.zodiac.taurus.service.impl.InventoryService.updateItem(..)) || " +
            "execution(public * com.fundaro.zodiac.taurus.service.impl.InventoryService.deleteItem(..)) || " +
            "execution(public * com.fundaro.zodiac.taurus.service.impl.InventoryService.assign(..)) || " +
            "execution(public * com.fundaro.zodiac.taurus.service.impl.InventoryService.updateAssignment(..)) || " +
            "execution(public * com.fundaro.zodiac.taurus.service.impl.InventoryService.deleteAssignment(..)) || " +
            "execution(public * com.fundaro.zodiac.taurus.service.impl.InventoryService.reissue(..)) || " +
            "execution(public * com.fundaro.zodiac.taurus.service.impl.InventoryService.decide(..)) || " +
            "execution(public * com.fundaro.zodiac.taurus.service.impl.InventoryService.decideSigned(..)) || " +
            "execution(public * com.fundaro.zodiac.taurus.service.impl.InventoryService.requestReturn(..)) || " +
            "execution(public * com.fundaro.zodiac.taurus.service.impl.InventoryService.completeReturn(..)) || " +
            "execution(public * com.fundaro.zodiac.taurus.service.impl.InventoryService.addPhoto(..)) || " +
            "execution(public * com.fundaro.zodiac.taurus.service.impl.InventoryService.deletePhoto(..)) || " +
            "execution(public * com.fundaro.zodiac.taurus.service.impl.InventoryService.reorderPhotos(..)) || " +
            "execution(public * com.fundaro.zodiac.taurus.service.impl.InventoryService.setPreviewPhoto(..))"
    )
    private Object onInventoryChange(ProceedingJoinPoint joinPoint) throws Throwable {
        String method = joinPoint.getSignature().getName();
        ItemNotice itemBefore = null;
        AssignmentNotice assignmentBefore = null;
        PhotoNotice photoBefore = null;
        boolean selectedPhotoWasAlreadyPreview = false;

        if ("deleteItem".equals(method)) {
            itemBefore = findItemNotice(getLongArgument(joinPoint, 0));
        } else if ("requestReturn".equals(method) || "deleteAssignment".equals(method)) {
            assignmentBefore = inventoryNoticeDataService.findAssignment(getLongArgument(joinPoint, 0));
        } else if ("completeReturn".equals(method)) {
            assignmentBefore = inventoryNoticeDataService.findReturnAssignment(getLongArgument(joinPoint, 0));
        } else if ("deletePhoto".equals(method)) {
            photoBefore = inventoryNoticeDataService.findPhoto(getLongArgument(joinPoint, 0));
        } else if ("setPreviewPhoto".equals(method)) {
            Long itemId = getLongArgument(joinPoint, 0);
            Long photoId = getLongArgument(joinPoint, 1);
            selectedPhotoWasAlreadyPreview = inventoryNoticeDataService.isPreviewPhoto(itemId, photoId);
        }

        Object result = joinPoint.proceed();
        AbstractAuthenticationToken token = getAbstractAuthenticationToken(joinPoint);
        if (token == null) {
            return result;
        }

        String actor = getActorDisplayName(token);
        switch (method) {
            case "createItem" ->
                notifyItem(result, "Inventario: oggetto creato", actor + " ha creato l'oggetto ", token);
            case "updateItem" ->
                notifyItem(result, "Inventario: oggetto aggiornato", actor + " ha aggiornato l'oggetto ", token);
            case "deleteItem" -> {
                if (itemBefore != null) {
                    publishAdmins(
                        "Inventario: oggetto rimosso",
                        actor + " ha rimosso l'oggetto " + itemLabel(itemBefore) + ".",
                        token
                    );
                }
            }
            case "assign" -> {
                if (result instanceof InventoryAssignmentDTO assignment) {
                    publishAdmins(
                        "Inventario: oggetto assegnato",
                        actor + " ha assegnato " + assignment.assignedQuantity() + " unità dell'oggetto " + itemLabel(assignment)
                            + " a " + assignmentOwner(assignment) + ".",
                        token
                    );
                }
            }
            case "updateAssignment" -> notifyAssignment(
                result,
                "Inventario: assegnazione aggiornata",
                actor + " ha aggiornato l'assegnazione dell'oggetto ",
                " a ",
                token
            );
            case "deleteAssignment" -> {
                if (assignmentBefore != null) {
                    publishAdmins(
                        "Inventario: assegnazione rimossa",
                        actor + " ha rimosso l'assegnazione dell'oggetto " + itemLabel(assignmentBefore.item())
                            + " a " + assignmentOwner(assignmentBefore) + ".",
                        token
                    );
                }
            }
            case "reissue" -> notifyAssignment(
                result,
                "Inventario: presa visione riemessa",
                actor + " ha riemesso la presa visione dell'oggetto ",
                " per ",
                token
            );
            case "decide", "decideSigned" -> notifyInventoryDecision(joinPoint, result, token);
            case "requestReturn" -> notifyReturnRequested(assignmentBefore, result, token);
            case "completeReturn" -> notifyReturnCompleted(assignmentBefore, result, actor, token);
            case "addPhoto" -> {
                ItemNotice item = findItemNotice(getLongArgument(joinPoint, 0));
                if (item != null && result instanceof InventoryPhotoDTO photo) {
                    publishAdmins(
                        "Inventario: fotografia aggiunta",
                        actor + " ha aggiunto la fotografia " + quoted(photo.fileName()) + " all'oggetto " + itemLabel(item) + ".",
                        token
                    );
                }
            }
            case "deletePhoto" -> {
                if (photoBefore != null) {
                    publishAdmins(
                        "Inventario: fotografia rimossa",
                        actor + " ha rimosso la fotografia " + quoted(photoBefore.fileName()) + " dall'oggetto " + itemLabel(photoBefore.item()) + ".",
                        token
                    );
                }
            }
            case "reorderPhotos" -> {
                ItemNotice item = findItemNotice(getLongArgument(joinPoint, 0));
                if (item != null) {
                    publishAdmins(
                        "Inventario: fotografie aggiornate",
                        actor + " ha aggiornato l'ordine delle fotografie dell'oggetto " + itemLabel(item) + ".",
                        token
                    );
                }
            }
            case "setPreviewPhoto" -> {
                if (!selectedPhotoWasAlreadyPreview) {
                    ItemNotice item = findItemNotice(getLongArgument(joinPoint, 0));
                    Long selectedId = getLongArgument(joinPoint, 1);
                    if (item != null && result instanceof List<?> photos) {
                        photos.stream()
                            .filter(InventoryPhotoDTO.class::isInstance)
                            .map(InventoryPhotoDTO.class::cast)
                            .filter(photo -> Objects.equals(photo.id(), selectedId))
                            .findFirst()
                            .ifPresent(photo -> publishAdmins(
                                "Inventario: fotografie aggiornate",
                                actor + " ha impostato " + quoted(photo.fileName()) + " come fotografia di anteprima dell'oggetto " + itemLabel(item) + ".",
                                token
                            ));
                    }
                }
            }
            default -> {
                // The pointcut enumerates all supported inventory notification sources.
            }
        }

        return result;
    }

    @Around(
        "execution(public * com.fundaro.zodiac.taurus.service.signature.LoanSheetSignatureService.createIssueAct(..)) || " +
            "execution(public * com.fundaro.zodiac.taurus.service.signature.LoanSheetSignatureService.createVariationAct(..)) || " +
            "execution(public * com.fundaro.zodiac.taurus.service.signature.LoanSheetSignatureService.createReturnAct(..)) || " +
            "execution(public * com.fundaro.zodiac.taurus.service.signature.LoanSheetSignatureService.submitHolderData(..)) || " +
            "execution(public * com.fundaro.zodiac.taurus.service.signature.LoanSheetSignatureService.submitLinkHolderData(..)) || " +
            "execution(public * com.fundaro.zodiac.taurus.service.signature.LoanSheetSignatureService.expiredLinks(..)) || " +
            "execution(public * com.fundaro.zodiac.taurus.service.signature.LoanSheetSignatureService.changeAssociationSigner(..)) || " +
            "execution(public * com.fundaro.zodiac.taurus.service.signature.LoanSheetSignatureService.sheetEnded(..)) || " +
            "execution(public * com.fundaro.zodiac.taurus.service.signature.LoanSheetActCompletion.completeIfSigned(..)) || " +
            "execution(public * com.fundaro.zodiac.taurus.service.signature.LoanSheetActCompletion.completeOnPaper(..))"
    )
    private Object onLoanSheetSignature(ProceedingJoinPoint joinPoint) throws Throwable {
        Object result = joinPoint.proceed();
        String method = joinPoint.getSignature().getName();
        String actor = signatureActor(joinPoint);
        if (result instanceof LoanSheetActChange change) {
            switch (method) {
                case "createIssueAct" -> change.recipients().forEach(userId -> publishSignature(
                    userId,
                    SIGNATURE_REQUESTED,
                    // I metodi citati sono gli stessi dei testi dell'interfaccia: codice via e-mail o app, oppure CieSign.
                    "È stato emesso il foglio di affidamento n. " + change.sheetNumber()
                        + ": inserisci i tuoi dati e firmalo con un codice, via e-mail o dall'app di autenticazione, oppure con CieSign.",
                    actor,
                    change.actId()
                ));
                case "createVariationAct", "createReturnAct" -> change.recipients().forEach(userId -> publishSignature(
                    userId,
                    SIGNATURE_REQUESTED,
                    "È da firmare l'atto «" + change.operation() + "» del foglio di affidamento n. " + change.sheetNumber() + ".",
                    actor,
                    change.actId()
                ));
                case "completeIfSigned", "completeOnPaper" -> {
                    String message = "L'atto «" + change.operation() + "» del foglio di affidamento n. " + change.sheetNumber()
                        + ("completeOnPaper".equals(method) ? " è stato dichiarato firmato su carta." : " è stato firmato da tutte le parti.");
                    change.recipients().forEach(userId -> publishSignature(userId, "Inventario: atto firmato", message, actor, change.actId()));
                    // The last signature can come from the link of a parent, without a token.
                    publishSignatureAdmins("Inventario: atto firmato", message, signatureToken(joinPoint), actor, change.actId());
                }
                case "sheetEnded" -> {
                    if (change.purgeAfter() != null) {
                        publishSignatureAdmins(
                            "Inventario: fascicolo da conservare",
                            "Gli atti firmati del foglio di affidamento n. " + change.sheetNumber() + " saranno eliminati da Taurus il "
                                + formatDate(change.purgeAfter().toLocalDate()) + ": scarica il fascicolo e conservalo negli archivi dell'associazione.",
                            signatureToken(joinPoint),
                            actor,
                            null
                        );
                    }
                }
                default -> {
                }
            }
        } else if (result instanceof Act act) {
            if ("submitHolderData".equals(method) || "submitLinkHolderData".equals(method)) {
                pendingSigners(act, "ASSOCIATION").forEach(userId -> publishSignature(
                    userId,
                    SIGNATURE_REQUESTED,
                    "Il foglio di affidamento n. " + act.sheetNumber() + " è pronto per la firma per l'Associazione.",
                    actor,
                    act.id()
                ));
                pendingSigners(act, "MINOR").forEach(userId -> publishSignature(
                    userId,
                    SIGNATURE_REQUESTED,
                    "Il tuo genitore o tutore ha completato i dati del foglio di affidamento n. " + act.sheetNumber() + ": leggilo e firmane la presa visione.",
                    actor,
                    act.id()
                ));
            } else if ("changeAssociationSigner".equals(method)) {
                pendingSigners(act, "ASSOCIATION").forEach(userId -> publishSignature(
                    userId,
                    SIGNATURE_REQUESTED,
                    "Ti è stata assegnata la firma per l'Associazione dell'atto «" + act.operation() + "» del foglio di affidamento n. " + act.sheetNumber() + ".",
                    actor,
                    act.id()
                ));
                if (act.status() == com.fundaro.zodiac.taurus.domain.signature.SignatureActStatus.AWAITING_DATA) {
                    pendingSigners(act, "HOLDER").forEach(userId -> publishSignature(
                        userId,
                        SIGNATURE_REQUESTED,
                        "È cambiato chi firma per l'Associazione il foglio di affidamento n. " + act.sheetNumber() + ": inserisci di nuovo i tuoi dati e firmalo.",
                        actor,
                        act.id()
                    ));
                }
            }
        } else if (result instanceof List<?> expired && "expiredLinks".equals(method)) {
            for (Object value : expired) {
                if (!(value instanceof ExpiredLink link)) continue;
                publishSignatureAdmins(
                    "Inventario: link di firma scaduto",
                    "Il link inviato a " + link.signerName() + " per l'atto «" + link.operation() + "» del foglio n. " + link.sheetNumber()
                        + " è scaduto senza firma: invia un nuovo link o dichiara l'atto firmato su carta.",
                    null,
                    actor,
                    link.actId()
                );
            }
        }
        return result;
    }

    private static final String SIGNATURE_REQUESTED = "Inventario: firma richiesta";
    /** Aggregate of every notice about the acts of the loan sheets: the feature policy ties it to the electronic signature. */
    private static final String SIGNATURE_ACT = "SIGNATURE_ACT";

    /**
     * A notice about the acts of the loan sheets for the administrators, with the actor of the request when there is a
     * token, otherwise the system.
     */
    private void publishSignatureAdmins(String title, String message, AbstractAuthenticationToken token, String actorId, Long actId) {
        String actor = token == null ? actorId : SecurityUtils.getUserIdFromAuthentication(token);
        notificationPublisher.enqueue(new NotificationCommand(
            notificationKey(NotificationSource.INVENTORY, SIGNATURE_ACT, operationOf(title)),
            NotificationSource.INVENTORY,
            SIGNATURE_ACT,
            actId == null ? null : actId.toString(),
            operationOf(title),
            limitText(title),
            limitMessage(message),
            severityOf(title),
            targetPathOf(NotificationSource.INVENTORY, SIGNATURE_ACT),
            Objects.requireNonNullElse(trimToNull(actor), "system"),
            token == null ? "Sistema" : getActorDisplayName(token),
            Set.of(
                NotificationAudience.role(RoleEnum.ROLE_ADMIN),
                NotificationAudience.role(RoleEnum.ROLE_BOARD),
                NotificationAudience.role(RoleEnum.ROLE_SUPER_ADMIN)
            ),
            null
        ));
    }

    /**
     * A notice about an act to sign, addressed to one signer and opening the own inventory, where the acts to sign are
     * listed. Requests cannot be disabled in the preferences: the signer has to act.
     */
    private void publishSignature(String userId, String title, String message, String actorId, Long actId) {
        if (userId == null) return;
        boolean request = SIGNATURE_REQUESTED.equals(title);
        notificationPublisher.enqueue(new NotificationCommand(
            NotificationEventKey.random(NotificationSource.INVENTORY, SIGNATURE_ACT, operationOf(title)),
            NotificationSource.INVENTORY,
            SIGNATURE_ACT,
            actId == null ? null : actId.toString(),
            operationOf(title),
            limitText(title),
            limitMessage(message),
            request ? NotificationSeverity.INFO : NotificationSeverity.SUCCESS,
            request ? NotificationPreferencePolicy.REQUIRED : NotificationPreferencePolicy.CONFIGURABLE,
            "/inventory?view=mine",
            Objects.requireNonNullElse(trimToNull(actorId), "system"),
            "Sistema",
            Set.of(NotificationAudience.user(userId)),
            null
        ));
    }

    private static List<String> pendingSigners(Act act, String role) {
        return act.signers().stream()
            .filter(signer -> signer.role().name().equals(role) && signer.status() == com.fundaro.zodiac.taurus.domain.signature.SignerStatus.PENDING)
            .map(ActSigner::userId)
            .filter(Objects::nonNull)
            .toList();
    }

    /**
     * The user who caused a change of the acts: the token of the request, or the actor passed to the service.
     */
    private static String signatureActor(ProceedingJoinPoint joinPoint) {
        AbstractAuthenticationToken token = signatureToken(joinPoint);
        if (token != null) return SecurityUtils.getUserIdFromAuthentication(token);
        Object[] args = joinPoint.getArgs();
        return args.length > 0 && args[args.length - 1] instanceof String actor ? actor : null;
    }

    private static AbstractAuthenticationToken signatureToken(ProceedingJoinPoint joinPoint) {
        for (Object argument : joinPoint.getArgs()) {
            if (argument instanceof AbstractAuthenticationToken token) return token;
            if (argument instanceof com.fundaro.zodiac.taurus.service.loansheet.LoanSheetVariationRecorded event) return event.token();
        }
        return null;
    }

    @Around("this(com.fundaro.zodiac.taurus.repository.inventory.InventoryAssignmentRevisionRepository) && execution(* save(..))")
    private Object onInventoryRevisionSaved(ProceedingJoinPoint joinPoint) throws Throwable {
        Object result = joinPoint.proceed();
        if (result instanceof InventoryAssignmentRevision revision) {
            InventoryAssignment assignment = revision.getAssignment();
            publishUser(
                "inventory:assignment:" + assignment.getId() + ":revision:" + revision.getRevisionNumber() + ":user",
                "ASSIGNMENT",
                assignment.getId().toString(),
                "ASSIGNMENT_REVISION_CREATED",
                assignment.getUserKeycloakId(),
                "Inventario: presa visione richiesta",
                "La revisione " + revision.getRevisionNumber() + " della tua assegnazione dell'oggetto "
                    + itemLabel(new ItemNotice(assignment.getItem().getInventoryNumber(), assignment.getItem().getName()))
                    + " è disponibile per la presa visione.",
                revision.getCreatedBy()
            );
        }
        return result;
    }

    @Around("this(com.fundaro.zodiac.taurus.repository.inventory.InventoryExpirationNoticeRepository) && execution(* save(..))")
    private Object onInventoryExpirationNoticeSaved(ProceedingJoinPoint joinPoint) throws Throwable {
        Object result = joinPoint.proceed();
        if (!(result instanceof InventoryExpirationNotice delivery)) {
            return result;
        }

        InventoryAssignment assignment = delivery.getAssignment();
        InventoryExpirationNoticeType type = delivery.getNoticeType();
        String title = expirationTitle(type);
        String item = itemLabel(new ItemNotice(assignment.getItem().getInventoryNumber(), assignment.getItem().getName()));
        String date = formatDate(delivery.getExpirationDate());

        String expirationKey = "inventory:assignment:" + assignment.getId() + ":expiration:"
            + delivery.getExpirationDate() + ":" + type.name().toLowerCase(Locale.ROOT);
        publishUser(
            expirationKey + ":user",
            "ASSIGNMENT",
            assignment.getId().toString(),
            "ASSIGNMENT_EXPIRATION_" + type.name(),
            assignment.getUserKeycloakId(),
            title,
            expirationUserMessage(type, item, date),
            InventoryExpirationNotificationScheduler.SYSTEM_ACTOR
        );

        publishSystemAdmins(
            expirationKey + ":admins",
            "ASSIGNMENT",
            assignment.getId().toString(),
            "ASSIGNMENT_EXPIRATION_" + type.name(),
            title,
            expirationAdminMessage(type, assignment, item, date),
            InventoryExpirationNotificationScheduler.SYSTEM_ACTOR
        );

        return result;
    }

    @Around(
        "execution(* com.fundaro.zodiac.taurus.service.impl.FinanceService.createAccount(..)) || " +
            "execution(* com.fundaro.zodiac.taurus.service.impl.FinanceService.updateAccount(..)) || " +
            "execution(* com.fundaro.zodiac.taurus.service.impl.FinanceService.archiveAccount(..)) || " +
            "execution(* com.fundaro.zodiac.taurus.service.impl.FinanceService.restoreAccount(..)) || " +
            "execution(* com.fundaro.zodiac.taurus.service.impl.FinanceService.deleteAccount(..)) || " +
            "execution(* com.fundaro.zodiac.taurus.service.impl.FinanceService.createCategory(..)) || " +
            "execution(* com.fundaro.zodiac.taurus.service.impl.FinanceService.updateCategory(..)) || " +
            "execution(* com.fundaro.zodiac.taurus.service.impl.FinanceService.archiveCategory(..)) || " +
            "execution(* com.fundaro.zodiac.taurus.service.impl.FinanceService.createMovement(..)) || " +
            "execution(* com.fundaro.zodiac.taurus.service.impl.FinanceService.updateMovement(..)) || " +
            "execution(* com.fundaro.zodiac.taurus.service.impl.FinanceService.deleteMovement(..)) || " +
            "execution(* com.fundaro.zodiac.taurus.service.impl.FinanceService.reconcile(..)) || " +
            "execution(* com.fundaro.zodiac.taurus.service.impl.FinanceService.createTransfer(..)) || " +
            "execution(* com.fundaro.zodiac.taurus.service.impl.FinanceService.addAttachment(..)) || " +
            "execution(* com.fundaro.zodiac.taurus.service.impl.FinanceService.getAttachment(..)) || " +
            "execution(* com.fundaro.zodiac.taurus.service.impl.FinanceService.deleteAttachment(..)) || " +
            "execution(* com.fundaro.zodiac.taurus.service.impl.FinanceService.updateEventBudget(..)) || " +
            "execution(* com.fundaro.zodiac.taurus.service.impl.FinanceService.rollover(..)) || " +
            "execution(* com.fundaro.zodiac.taurus.service.impl.FinanceService.rolloverForActor(..)) || " +
            "execution(* com.fundaro.zodiac.taurus.service.impl.FinanceService.recalculate(..))"
    )
    Object onFinanceOperation(ProceedingJoinPoint joinPoint) throws Throwable {
        String method = joinPoint.getSignature().getName();
        AbstractAuthenticationToken token = getAbstractAuthenticationToken(joinPoint);
        Long id = getLongArgument(joinPoint, 0);
        NamedNotice namedBefore = switch (method) {
            case "updateAccount", "archiveAccount", "restoreAccount", "deleteAccount" -> id == null
                ? null
                : financeNoticeDataService.findAccount(id);
            case "updateCategory", "archiveCategory" -> id == null ? null : financeNoticeDataService.findCategory(id);
            default -> null;
        };
        List<MovementNotice> movementsBefore = "deleteMovement".equals(method) && id != null
            ? financeNoticeDataService.findMovementGroup(id)
            : List.of();
        AttachmentNotice attachmentBefore = ("getAttachment".equals(method) || "deleteAttachment".equals(method)) && id != null
            ? financeNoticeDataService.findAttachment(id)
            : null;
        int year = getIntegerArgument(joinPoint, 0);
        AccountingYearStatus yearBefore = ("rollover".equals(method) || "rolloverForActor".equals(method))
            ? financeNoticeDataService.findYearStatus(year)
            : null;
        MovementRequest movementRequest = getArgument(joinPoint, MovementRequest.class);
        boolean movementAlreadyExisted = "createMovement".equals(method)
            && movementRequest != null
            && financeNoticeDataService.movementExists(movementRequest.requestKey());

        Object result = joinPoint.proceed();

        switch (method) {
            case "createAccount" -> notifyAccountCreated(result, getArgument(joinPoint, AccountRequest.class), token);
            case "updateAccount" -> notifyAccountUpdated(result, namedBefore, token);
            case "archiveAccount" -> notifyNamed(
                namedBefore,
                "ACCOUNT_ARCHIVED",
                "Economia: conto archiviato",
                "ha archiviato il conto ",
                NotificationSeverity.WARNING,
                "/finance?tab=accounts",
                token
            );
            case "restoreAccount" -> notifyNamed(
                namedBefore,
                "ACCOUNT_REACTIVATED",
                "Economia: conto riattivato",
                "ha riattivato il conto ",
                NotificationSeverity.INFO,
                "/finance?tab=accounts",
                token
            );
            case "deleteAccount" -> notifyNamed(
                namedBefore,
                "ACCOUNT_REMOVED",
                "Economia: conto rimosso",
                "ha rimosso il conto ",
                NotificationSeverity.WARNING,
                "/finance?tab=accounts",
                token
            );
            case "createCategory" ->
                notifyCategory(result, "CATEGORY_CREATED", "Economia: categoria creata", "ha creato", token);
            case "updateCategory" -> notifyCategoryUpdated(result, namedBefore, token);
            case "archiveCategory" -> notifyNamed(
                namedBefore,
                "CATEGORY_ARCHIVED",
                "Economia: categoria archiviata",
                "ha archiviato la categoria ",
                NotificationSeverity.WARNING,
                "/finance?tab=categories",
                token
            );
            case "createMovement" -> {
                if (!movementAlreadyExisted && result instanceof MovementDTO movement) {
                    String eventKey = movementRequest == null || movementRequest.requestKey() == null ? null : NotificationEventKey.deterministic(
                        "finance", "movement", movement.id(), "created", movementRequest.requestKey()
                    );
                    notifyMovement(toNotice(movement), "MOVEMENT_CREATED", "Economia: movimento registrato", "ha registrato", token, eventKey);
                }
            }
            case "updateMovement" -> notifyMovementUpdated(result, token);
            case "deleteMovement" -> notifyMovementRemoved(movementsBefore, token);
            case "reconcile" ->
                notifyReconciliation(result, getArgument(joinPoint, ReconciliationRequest.class), token);
            case "createTransfer" -> {
                if (result instanceof TransferDTO transfer) {
                    TransferRequest request = getArgument(joinPoint, TransferRequest.class);
                    String eventKey = request == null || request.requestKey() == null ? null : NotificationEventKey.deterministic(
                        "finance", "transfer", transfer.transferGroup(), "created", request.requestKey()
                    );
                    notifyTransfer(transfer, "TRANSFER_CREATED", "Economia: trasferimento registrato", "ha registrato", token, eventKey);
                }
            }
            case "addAttachment" -> notifyAttachmentAdded(result, token);
            case "getAttachment" ->
                notifyAttachment(attachmentBefore, "ATTACHMENT_DOWNLOADED", "Economia: allegato scaricato", "ha scaricato", NotificationSeverity.INFO, token);
            case "deleteAttachment" ->
                notifyAttachment(attachmentBefore, "ATTACHMENT_REMOVED", "Economia: allegato rimosso", "ha rimosso", NotificationSeverity.WARNING, token);
            case "updateEventBudget" -> notifyEventBudget(result, token);
            case "rollover", "rolloverForActor" -> notifyRollover(joinPoint, result, yearBefore, token);
            case "recalculate" -> notifyRecalculation(result, token);
            default -> {
                // The pointcut enumerates all supported finance notification sources.
            }
        }
        return result;
    }

    @Around(
        "execution(* com.fundaro.zodiac.taurus.service.impl.FinanceReportService.cashbook(..)) || " +
            "execution(* com.fundaro.zodiac.taurus.service.impl.FinanceReportService.accountStatement(..)) || " +
            "execution(* com.fundaro.zodiac.taurus.service.impl.FinanceReportService.events(..)) || " +
            "execution(* com.fundaro.zodiac.taurus.service.impl.FinanceReportService.categories(..)) || " +
            "execution(* com.fundaro.zodiac.taurus.service.impl.FinanceReportService.eventStatement(..)) || " +
            "execution(* com.fundaro.zodiac.taurus.service.impl.FinanceReportService.annual(..))"
    )
    Object onFinanceReportExport(ProceedingJoinPoint joinPoint) throws Throwable {
        Object result = joinPoint.proceed();
        AbstractAuthenticationToken token = getAbstractAuthenticationToken(joinPoint);
        if (token == null) return result;
        // I rendiconti hanno firme diverse: il periodo si legge dai parametri
        // dichiarati, non dalla posizione, cosi un estremo assente resta assente.
        Class<?>[] parameterTypes = ((MethodSignature) joinPoint.getSignature()).getParameterTypes();
        Object[] args = joinPoint.getArgs();
        LocalDate from = null;
        LocalDate to = null;
        Integer year = null;
        int seenDates = 0;
        for (int index = 0; index < parameterTypes.length; index++) {
            // Il registro cassa riceve i filtri dell'elenco in un record: il periodo sta dentro.
            if (args[index] instanceof FinanceReportService.MovementFilter filter) {
                from = filter.from();
                to = filter.to();
                year = filter.year();
                seenDates = 2;
            } else if (parameterTypes[index] == LocalDate.class) {
                if (seenDates == 0) from = (LocalDate) args[index];
                else if (seenDates == 1) to = (LocalDate) args[index];
                seenDates++;
            } else if (year == null && (parameterTypes[index] == int.class || parameterTypes[index] == Integer.class)) {
                year = (Integer) args[index];
            }
        }
        if (seenDates == 0 && year != null) {
            from = LocalDate.of(year, 1, 1);
            to = LocalDate.of(year, 12, 31);
        }
        LocalDate effectiveTo = Objects.requireNonNullElse(to, LocalDate.now());
        LocalDate effectiveFrom = Objects.requireNonNullElse(from, effectiveTo.withDayOfYear(1));
        String format = getArgument(joinPoint, String.class);
        publishFinance(
            null,
            "REPORT",
            null,
            "REPORT_EXPORTED",
            "Economia: rendiconto esportato",
            financeActor(token) + " ha esportato " + financeReportLabel(joinPoint.getSignature().getName()) + " in "
                + Objects.requireNonNullElse(format, "csv").toUpperCase(Locale.ROOT)
                + " per il periodo " + formatDate(effectiveFrom) + "–" + formatDate(effectiveTo) + ".",
            NotificationSeverity.INFO,
            "/finance?tab=movements",
            token,
            null,
            null
        );
        return result;
    }

    private static String financeReportLabel(String methodName) {
        return switch (methodName) {
            case "accountStatement" -> "l'estratto conto";
            case "events" -> "il rendiconto per evento";
            case "categories" -> "il rendiconto per categoria";
            case "annual" -> "il rendiconto annuale";
            case "eventStatement" -> "il rendiconto dell'evento";
            default -> "il registro cassa";
        };
    }

    private void notifyAccountCreated(Object result, AccountRequest request, AbstractAuthenticationToken token) {
        if (!(result instanceof AccountDTO account) || request == null || token == null) return;
        String detail = request.initialBalance() == null || request.initialBalance().signum() == 0
            ? "."
            : " con saldo iniziale " + money(request.initialBalance(), account.currency()) + ".";
        publishFinance(null, "ACCOUNT", account.id(), "ACCOUNT_CREATED", "Economia: conto creato",
            financeActor(token) + " ha creato il conto " + quoted(account.name()) + detail,
            NotificationSeverity.INFO, "/finance?tab=accounts", token, null, null);
    }

    private void notifyAccountUpdated(Object result, NamedNotice before, AbstractAuthenticationToken token) {
        if (!(result instanceof AccountDTO account) || token == null) return;
        boolean reactivated = before != null && !before.active();
        publishFinance(null, "ACCOUNT", account.id(), reactivated ? "ACCOUNT_REACTIVATED" : "ACCOUNT_UPDATED",
            reactivated ? "Economia: conto riattivato" : "Economia: conto aggiornato",
            financeActor(token) + (reactivated ? " ha riattivato il conto " : " ha aggiornato il conto ") + quoted(account.name()) + ".",
            NotificationSeverity.INFO, "/finance?tab=accounts", token, null, null);
    }

    private void notifyCategory(Object result, String operation, String title, String action, AbstractAuthenticationToken token) {
        if (!(result instanceof CategoryDTO category) || token == null) return;
        publishFinance(null, "CATEGORY", category.id(), operation, title,
            financeActor(token) + " " + action + " la categoria " + quoted(category.name()) + ".",
            NotificationSeverity.INFO, "/finance?tab=categories", token, null, null);
    }

    private void notifyCategoryUpdated(Object result, NamedNotice before, AbstractAuthenticationToken token) {
        if (!(result instanceof CategoryDTO category) || token == null) return;
        boolean reactivated = before != null && !before.active();
        notifyCategory(result, reactivated ? "CATEGORY_REACTIVATED" : "CATEGORY_UPDATED",
            reactivated ? "Economia: categoria riattivata" : "Economia: categoria aggiornata",
            reactivated ? "ha riattivato" : "ha aggiornato", token);
    }

    private void notifyNamed(
        NamedNotice value,
        String operation,
        String title,
        String action,
        NotificationSeverity severity,
        String targetPath,
        AbstractAuthenticationToken token
    ) {
        if (value == null || token == null) return;
        publishFinance(null, operation.startsWith("ACCOUNT") ? "ACCOUNT" : "CATEGORY", value.id(), operation, title,
            financeActor(token) + " " + action + quoted(value.name()) + ".", severity, targetPath, token, null, null);
    }

    private void notifyMovementUpdated(Object result, AbstractAuthenticationToken token) {
        if (!(result instanceof MovementDTO movement) || token == null) return;
        if (movement.nature() == FinancialMovementNature.TRANSFER) {
            List<MovementNotice> pair = financeNoticeDataService.findMovementGroup(movement.id());
            notifyTransfer(pair, "TRANSFER_UPDATED", "Economia: trasferimento aggiornato", "ha aggiornato", token);
        } else {
            notifyMovement(toNotice(movement), "MOVEMENT_UPDATED", "Economia: movimento aggiornato", "ha aggiornato", token);
        }
    }

    private void notifyMovementRemoved(List<MovementNotice> movements, AbstractAuthenticationToken token) {
        if (movements.isEmpty() || token == null) return;
        if (movements.get(0).nature() == FinancialMovementNature.TRANSFER) {
            notifyTransfer(movements, "TRANSFER_REMOVED", "Economia: trasferimento rimosso", "ha rimosso", token);
        } else {
            notifyMovement(movements.get(0), "MOVEMENT_REMOVED", "Economia: movimento rimosso", "ha rimosso", token);
        }
    }

    private void notifyMovement(MovementNotice movement, String operation, String title, String action, AbstractAuthenticationToken token) {
        notifyMovement(movement, operation, title, action, token, null);
    }

    private void notifyMovement(
        MovementNotice movement,
        String operation,
        String title,
        String action,
        AbstractAuthenticationToken token,
        String eventKey
    ) {
        if (movement == null || token == null) return;
        String direction = movement.direction() == FinancialDirection.INCOME ? "un’entrata" : "un’uscita";
        publishFinance(eventKey, "MOVEMENT", movement.id(), operation, title,
            financeActor(token) + " " + action + " " + direction + " di " + money(movement.amount(), movement.currency())
                + " sul conto " + quoted(movement.accountName()) + " in data " + formatDate(movement.bookingDate()) + ".",
            operation.endsWith("REMOVED") ? NotificationSeverity.WARNING : NotificationSeverity.INFO,
            operation.endsWith("REMOVED") ? "/finance?tab=movements" : "/finance?tab=movements&movementId=" + movement.id(),
            token, null, null);
    }

    private void notifyReconciliation(Object result, ReconciliationRequest request, AbstractAuthenticationToken token) {
        if (!(result instanceof MovementDTO movement) || request == null || token == null) return;
        boolean reconciled = request.reconciled();
        publishFinance(null, "MOVEMENT", movement.id(), reconciled ? "MOVEMENT_RECONCILED" : "MOVEMENT_UNRECONCILED",
            reconciled ? "Economia: movimento riconciliato" : "Economia: riconciliazione annullata",
            financeActor(token) + (reconciled ? " ha riconciliato il movimento " : " ha annullato la riconciliazione del movimento ")
                + quoted(movement.description()) + " di " + money(movement.amount(), movement.currency()) + ".",
            reconciled ? NotificationSeverity.INFO : NotificationSeverity.WARNING,
            "/finance?tab=movements&movementId=" + movement.id(), token, null, null);
    }

    private void notifyTransfer(TransferDTO transfer, String operation, String title, String action, AbstractAuthenticationToken token) {
        notifyTransfer(transfer, operation, title, action, token, null);
    }

    private void notifyTransfer(
        TransferDTO transfer,
        String operation,
        String title,
        String action,
        AbstractAuthenticationToken token,
        String eventKey
    ) {
        notifyTransfer(List.of(toNotice(transfer.outgoing()), toNotice(transfer.incoming())), operation, title, action, token, eventKey);
    }

    private void notifyTransfer(List<MovementNotice> pair, String operation, String title, String action, AbstractAuthenticationToken token) {
        notifyTransfer(pair, operation, title, action, token, null);
    }

    private void notifyTransfer(
        List<MovementNotice> pair,
        String operation,
        String title,
        String action,
        AbstractAuthenticationToken token,
        String eventKey
    ) {
        if (pair.size() < 2 || token == null) return;
        MovementNotice outgoing = pair.stream().filter(value -> value.direction() == FinancialDirection.EXPENSE).findFirst().orElse(null);
        MovementNotice incoming = pair.stream().filter(value -> value.direction() == FinancialDirection.INCOME).findFirst().orElse(null);
        if (outgoing == null || incoming == null) return;
        boolean removed = operation.endsWith("REMOVED");
        publishFinance(eventKey, "TRANSFER", outgoing.id(), operation, title,
            financeActor(token) + " " + action + " il trasferimento di " + money(outgoing.amount(), outgoing.currency())
                + " da " + quoted(outgoing.accountName()) + " a " + quoted(incoming.accountName()) + ".",
            removed ? NotificationSeverity.WARNING : NotificationSeverity.INFO,
            removed ? "/finance?tab=movements" : "/finance?tab=movements&movementId=" + outgoing.id(), token, null, null);
    }

    private void notifyAttachmentAdded(Object result, AbstractAuthenticationToken token) {
        if (!(result instanceof AttachmentDTO attachment) || token == null) return;
        List<MovementNotice> movements = financeNoticeDataService.findMovementGroup(attachment.movementId());
        if (movements.isEmpty()) return;
        notifyAttachment(new AttachmentNotice(attachment.id(), attachment.fileName(), movements.get(0)), "ATTACHMENT_ADDED",
            "Economia: allegato aggiunto", "ha aggiunto", NotificationSeverity.INFO, token);
    }

    private void notifyAttachment(
        AttachmentNotice attachment,
        String operation,
        String title,
        String action,
        NotificationSeverity severity,
        AbstractAuthenticationToken token
    ) {
        if (attachment == null || token == null) return;
        publishFinance(null, "ATTACHMENT", attachment.id(), operation, title,
            financeActor(token) + " " + action + " l’allegato " + quoted(attachment.fileName()) + " del movimento "
                + quoted(attachment.movement().description()) + ".",
            severity, "/finance?tab=movements&movementId=" + attachment.movement().id(), token, null, null);
    }

    private void notifyEventBudget(Object result, AbstractAuthenticationToken token) {
        if (!(result instanceof EventSummaryDTO event) || token == null) return;
        publishFinance(null, "EVENT", event.eventId(), "EVENT_BUDGET_UPDATED", "Economia: preventivo aggiornato",
            financeActor(token) + " ha aggiornato il preventivo dell’evento " + quoted(event.eventName()) + ": compenso previsto "
                + money(event.expectedFee(), "EUR") + ", costi previsti " + money(event.expectedCosts(), "EUR") + ".",
            NotificationSeverity.INFO, "/finance?tab=events&eventId=" + event.eventId(), token, null, null);
    }

    private void notifyRollover(
        ProceedingJoinPoint joinPoint,
        Object result,
        AccountingYearStatus before,
        AbstractAuthenticationToken token
    ) {
        if (!(result instanceof YearDTO value) || before == AccountingYearStatus.ROLLED_OVER || value.status() != AccountingYearStatus.ROLLED_OVER)
            return;
        if (token != null) {
            publishFinance(null, "ACCOUNTING_YEAR", null, "YEAR_ROLLED_OVER", "Economia: riporto annuale completato",
                financeActor(token) + " ha completato il riporto dell’esercizio " + value.year() + " e aggiornato i saldi iniziali al 01/01/" + (value.year() + 1) + ".",
                NotificationSeverity.SUCCESS, "/finance?tab=years", token, null, null);
            return;
        }
        String systemActor = getArgument(joinPoint, String.class);
        publishFinance("finance-rollover:" + value.year(), "ACCOUNTING_YEAR", null, "YEAR_ROLLED_OVER",
            "Economia: riporto annuale completato",
            "Il riporto dell’esercizio " + value.year() + " è stato completato e i saldi iniziali al 01/01/" + (value.year() + 1) + " sono stati aggiornati.",
            NotificationSeverity.SUCCESS, "/finance?tab=years", null,
            Objects.requireNonNullElse(trimToNull(systemActor), FinanceRolloverScheduler.SYSTEM_ACTOR), "Sistema");
    }

    private void notifyRecalculation(Object result, AbstractAuthenticationToken token) {
        if (!(result instanceof YearDTO value) || token == null) return;
        publishFinance(null, "ACCOUNTING_YEAR", null, "YEAR_RECALCULATED", "Economia: esercizio ricalcolato",
            financeActor(token) + " ha ricalcolato l’esercizio " + value.year() + " e i riporti successivi.",
            NotificationSeverity.WARNING, "/finance?tab=years", token, null, null);
    }

    private void publishFinance(
        String eventKey,
        String aggregateType,
        Long aggregateId,
        String operation,
        String title,
        String message,
        NotificationSeverity severity,
        String targetPath,
        AbstractAuthenticationToken token,
        String actorId,
        String actorDisplayName
    ) {
        String effectiveActorId = token == null ? actorId : SecurityUtils.getUserIdFromAuthentication(token);
        String effectiveDisplayName = token == null ? actorDisplayName : financeActor(token);
        notificationPublisher.enqueue(new NotificationCommand(
            Objects.requireNonNullElse(trimToNull(eventKey), notificationKey(NotificationSource.FINANCE, aggregateType, operation)),
            NotificationSource.FINANCE,
            aggregateType,
            aggregateId == null ? null : aggregateId.toString(),
            operation,
            limitText(title),
            limitMessage(message),
            severity,
            targetPath,
            Objects.requireNonNullElse(trimToNull(effectiveActorId), "system"),
            Objects.requireNonNullElse(trimToNull(effectiveDisplayName), "Sistema"),
            FINANCE_NOTIFICATION_ROLES.stream().map(NotificationAudience::role).collect(java.util.stream.Collectors.toSet()),
            null
        ));
    }

    /** With the feature off the event reaches the service without a mode, and addresses the whole association. */
    private static boolean selective(CalendarEventsDTO event) {
        return event.getConvocationMode() == ConvocationMode.SELECTED;
    }

    private static boolean visible(StateEnum state) {
        return state == StateEnum.COMPLETE || state == StateEnum.PUBLIC;
    }

    /**
     * The changes of an event with a selective convocation never reach the whole tenant: its invitees, and who said they
     * are coming, hear of it when it appears, disappears or changes date, place or state. The managers hear of everything.
     */
    private void publishSelectiveUpdate(
        CalendarEventsDTO before,
        CalendarEventsDTO after,
        String title,
        String message,
        String actor,
        AbstractAuthenticationToken token
    ) {
        boolean wasVisible = visible(before.getState());
        if (!visible(after.getState())) {
            if (wasVisible)
                publishSelective(
                    "Evento: rimosso",
                    actor + " ha rimosso l'evento " + quoted(after.getName()) + " dai contenuti pubblicati.",
                    token,
                    after,
                    before.getState(),
                    true
                );
            else publishEditorial(title, message, token);
            return;
        }
        if (!wasVisible || before.getState() != StateEnum.PUBLIC && after.getState() == StateEnum.PUBLIC) {
            publishSelective(
                "Evento: pubblicato",
                actor + " ha pubblicato l'evento " + quoted(after.getName()) + ".",
                token,
                after,
                after.getState(),
                wasVisible
            );
            return;
        }
        boolean relevant =
            before.getState() != after.getState() ||
                !sameInstant(before.getStartDate(), after.getStartDate()) ||
                !sameInstant(before.getEndDate(), after.getEndDate()) ||
                !Objects.equals(trimToNull(before.getLocation()), trimToNull(after.getLocation()));
        if (relevant) publishSelective(title, message, token, after, after.getState(), true);
        else publishEditorial(title, message, token);
    }

    private static boolean sameInstant(Date first, Date second) {
        return first == null || second == null ? first == second : first.getTime() == second.getTime();
    }

    /** The managers and, while the event is or was visible in {@code state}, its invitees and possibly who is coming. */
    private void publishSelective(
        String title,
        String message,
        AbstractAuthenticationToken token,
        CalendarEventsDTO event,
        StateEnum state,
        boolean withAvailable
    ) {
        if (!visible(state)) {
            publishEditorial(title, message, token);
            return;
        }
        Set<NotificationAudience> audiences = new LinkedHashSet<>(Set.of(
            NotificationAudience.role(RoleEnum.ROLE_ADMIN),
            NotificationAudience.role(RoleEnum.ROLE_BOARD),
            NotificationAudience.role(RoleEnum.ROLE_SUPER_ADMIN),
            NotificationAudience.role(RoleEnum.ROLE_ARCHIVIST)
        ));
        audiences.add(NotificationAudience.eventInvitees(event.getId()));
        if (withAvailable && convocations != null)
            convocations.available(event.getId(), state).forEach(user -> audiences.add(NotificationAudience.user(user)));
        publish(title, message, token, audiences);
    }

    private void publishAdmins(String title, String message, AbstractAuthenticationToken token) {
        publish(title, message, token, Set.of(
            NotificationAudience.role(RoleEnum.ROLE_ADMIN),
            NotificationAudience.role(RoleEnum.ROLE_BOARD),
            NotificationAudience.role(RoleEnum.ROLE_SUPER_ADMIN)
        ));
    }

    private void publishEditorial(String title, String message, AbstractAuthenticationToken token) {
        publish(title, message, token, Set.of(
            NotificationAudience.role(RoleEnum.ROLE_ADMIN),
            NotificationAudience.role(RoleEnum.ROLE_BOARD),
            NotificationAudience.role(RoleEnum.ROLE_SUPER_ADMIN),
            NotificationAudience.role(RoleEnum.ROLE_ARCHIVIST)
        ));
    }

    private void publishWholeTenant(String title, String message, AbstractAuthenticationToken token) {
        publish(title, message, token, Set.of(
            NotificationAudience.allActiveUsers(),
            NotificationAudience.role(RoleEnum.ROLE_SUPER_ADMIN)
        ));
    }

    private void publishUsers(String title, String message, AbstractAuthenticationToken token) {
        publish(title, message, token, Set.of(
            NotificationAudience.role(RoleEnum.ROLE_USER),
            NotificationAudience.role(RoleEnum.ROLE_USER_EXTERNAL)
        ));
    }

    private void publishPublished(String title, String message, AbstractAuthenticationToken token) {
        publish(title, message, token, Set.of(
            NotificationAudience.role(RoleEnum.ROLE_USER),
            NotificationAudience.role(RoleEnum.ROLE_USER_EXTERNAL),
            NotificationAudience.role(RoleEnum.ROLE_ADMIN),
            NotificationAudience.role(RoleEnum.ROLE_BOARD),
            NotificationAudience.role(RoleEnum.ROLE_SUPER_ADMIN),
            NotificationAudience.role(RoleEnum.ROLE_ARCHIVIST)
        ));
    }

    private void publishUser(String userId, String title, String message, AbstractAuthenticationToken token) {
        if (token == null) return;
        publish(title, message, token, Set.of(NotificationAudience.user(userId)));
    }

    private void publishUser(String userId, String title, String message, String actorId) {
        publishUser(
            notificationKey(sourceOf(title), aggregateTypeOf(title), operationOf(title)),
            aggregateTypeOf(title),
            null,
            operationOf(title),
            userId,
            title,
            message,
            actorId
        );
    }

    private void publishUser(
        String eventKey,
        String aggregateType,
        String aggregateId,
        String operation,
        String userId,
        String title,
        String message,
        String actorId
    ) {
        NotificationSource source = sourceOf(title);
        notificationPublisher.enqueue(new NotificationCommand(
            eventKey,
            source,
            aggregateType,
            aggregateId,
            operation,
            limitText(title),
            limitMessage(message),
            severityOf(title),
            targetPathOf(source, aggregateType),
            Objects.requireNonNullElse(trimToNull(actorId), "system"),
            "Sistema",
            Set.of(NotificationAudience.user(userId)),
            null
        ));
    }

    private void publishSystemAdmins(String title, String message, String actorId) {
        publishSystemAdmins(
            notificationKey(sourceOf(title), aggregateTypeOf(title), operationOf(title)),
            aggregateTypeOf(title),
            null,
            operationOf(title),
            title,
            message,
            actorId
        );
    }

    private void publishSystemAdmins(
        String eventKey,
        String aggregateType,
        String aggregateId,
        String operation,
        String title,
        String message,
        String actorId
    ) {
        NotificationSource source = sourceOf(title);
        notificationPublisher.enqueue(new NotificationCommand(
            eventKey,
            source,
            aggregateType,
            aggregateId,
            operation,
            limitText(title),
            limitMessage(message),
            severityOf(title),
            targetPathOf(source, aggregateType),
            Objects.requireNonNullElse(trimToNull(actorId), "system"),
            "Sistema",
            Set.of(
                NotificationAudience.role(RoleEnum.ROLE_ADMIN),
                NotificationAudience.role(RoleEnum.ROLE_BOARD),
                NotificationAudience.role(RoleEnum.ROLE_SUPER_ADMIN)
            ),
            null
        ));
    }

    private void publishTenant(String tenantCode, String title, String message, AbstractAuthenticationToken token) {
        publishTenant(tenantCode, tenantCode, title, message, token);
    }

    private void publishTenant(String tenantCode, String targetTenantCode, String title, String message, AbstractAuthenticationToken token) {
        if (token == null) return;
        String operation = operationOf(title);
        crossTenantNotificationPublisher.enqueue(new NotificationCommand(
            notificationKey(NotificationSource.TENANT, "TENANT", operation),
            NotificationSource.TENANT,
            "TENANT",
            tenantCode,
            operation,
            limitText(title),
            limitMessage(message),
            severityOf(title),
            null,
            Objects.requireNonNullElse(trimToNull(SecurityUtils.getUserIdFromAuthentication(token)), "system"),
            getActorDisplayName(token),
            Set.of(NotificationAudience.role(RoleEnum.ROLE_SUPER_ADMIN)),
            targetTenantCode
        ));
    }

    private void publish(
        String title,
        String message,
        AbstractAuthenticationToken token,
        Set<NotificationAudience> audiences
    ) {
        if (token == null) return;
        NotificationSource source = sourceOf(title);
        String aggregateType = aggregateTypeOf(title);
        String operation = operationOf(title);
        notificationPublisher.enqueue(new NotificationCommand(
            notificationKey(source, aggregateType, operation),
            source,
            aggregateType,
            null,
            operation,
            limitText(title),
            limitMessage(message),
            severityOf(title),
            targetPathOf(source, aggregateType),
            Objects.requireNonNullElse(trimToNull(SecurityUtils.getUserIdFromAuthentication(token)), "system"),
            getActorDisplayName(token),
            audiences,
            null
        ));
    }

    private static NotificationSource sourceOf(String title) {
        String prefix = aggregateTypeOf(title);
        return switch (prefix) {
            case "ALBUM", "TRACCIA", "STRUMENTO" -> NotificationSource.CONTENT;
            case "EVENTO" -> NotificationSource.CALENDAR;
            case "UTENTE" -> NotificationSource.IDENTITY;
            case "TENANT" -> NotificationSource.TENANT;
            case "INVENTARIO" -> NotificationSource.INVENTORY;
            case "ECONOMIA" -> NotificationSource.FINANCE;
            default -> NotificationSource.GENERAL;
        };
    }

    private static String aggregateTypeOf(String title) {
        String value = Objects.requireNonNullElse(trimToNull(title), "GENERAL");
        int separator = value.indexOf(':');
        return code(separator < 0 ? value : value.substring(0, separator), "GENERAL");
    }

    private static String operationOf(String title) {
        String value = Objects.requireNonNullElse(trimToNull(title), "notification");
        int separator = value.indexOf(':');
        String aggregate = aggregateTypeOf(value);
        String action = separator < 0 ? value : value.substring(separator + 1);
        return code(aggregate + "_" + action, "NOTIFICATION");
    }

    private static String code(String value, String fallback) {
        String normalized = Normalizer.normalize(value, Normalizer.Form.NFD)
            .replaceAll("\\p{M}+", "")
            .toUpperCase(Locale.ROOT)
            .replaceAll("[^A-Z0-9]+", "_")
            .replaceAll("^_+|_+$", "");
        if (normalized.isBlank()) normalized = fallback;
        return normalized.length() <= 64 ? normalized : normalized.substring(0, 64);
    }

    private static NotificationSeverity severityOf(String title) {
        String value = Objects.requireNonNullElse(title, "").toLowerCase(Locale.ROOT);
        if (value.contains("rimoss") || value.contains("rifiutat") || value.contains("scadut") || value.contains("annullat")) {
            return NotificationSeverity.WARNING;
        }
        if (value.contains("creat") || value.contains("pubblicat") || value.contains("completat") || value.contains("confermat") || value.contains("accettat")) {
            return NotificationSeverity.SUCCESS;
        }
        return NotificationSeverity.INFO;
    }

    private static String targetPathOf(NotificationSource source, String aggregateType) {
        return switch (source) {
            case CONTENT -> switch (aggregateType) {
                case "TRACCIA" -> "/tracks";
                case "STRUMENTO" -> "/instruments";
                default -> "/albums";
            };
            case CALENDAR -> "/calendar";
            case IDENTITY -> "/users";
            case INVENTORY -> "/inventory";
            case FINANCE -> "/finance";
            case GENERAL, TENANT -> null;
        };
    }

    private static String notificationKey(NotificationSource source, String aggregateType, String operation) {
        return NotificationEventKey.random(source, code(aggregateType, "general"), code(operation, "notification"));
    }

    private static String limitText(String value) {
        if (value == null || value.length() <= 255) return value;
        return value.substring(0, 254) + "…";
    }

    private static String limitMessage(String value) {
        if (value == null || value.length() <= 255) return value;
        return value.substring(0, 253) + "….";
    }

    private static MovementNotice toNotice(MovementDTO movement) {
        return new MovementNotice(
            movement.id(), movement.accountName(), movement.direction(), movement.nature(), movement.bookingDate(), movement.amount(), movement.currency(),
            movement.description(), movement.transferGroup()
        );
    }

    private static String financeActor(AbstractAuthenticationToken token) {
        String firstName = trimToNull(SecurityUtils.getFirstNameFromAuthentication(token));
        String lastName = trimToNull(SecurityUtils.getLastNameFromAuthentication(token));
        String displayName = String.join(" ", Objects.requireNonNullElse(firstName, ""), Objects.requireNonNullElse(lastName, "")).trim();
        if (!displayName.isBlank()) return displayName;
        if (token instanceof JwtAuthenticationToken jwtToken) {
            Object preferred = jwtToken.getTokenAttributes().get("preferred_username");
            if (preferred instanceof String value && trimToNull(value) != null) return value.trim();
        }
        return "Un utente";
    }

    private static String money(BigDecimal amount, String currency) {
        NumberFormat formatter = NumberFormat.getCurrencyInstance(Locale.ITALY);
        try {
            formatter.setCurrency(Currency.getInstance(Objects.requireNonNullElse(trimToNull(currency), "EUR")));
        } catch (IllegalArgumentException ignored) {
            formatter.setCurrency(Currency.getInstance("EUR"));
        }
        return formatter.format(Objects.requireNonNullElse(amount, BigDecimal.ZERO));
    }

    private void notifyItem(Object result, String title, String messagePrefix, AbstractAuthenticationToken token) {
        if (result instanceof InventoryItemDTO item) {
            publishAdmins(title, messagePrefix + itemLabel(item) + ".", token);
        }
    }

    private void notifyAssignment(
        Object result,
        String title,
        String messagePrefix,
        String ownerConnector,
        AbstractAuthenticationToken token
    ) {
        if (result instanceof InventoryAssignmentDTO assignment) {
            publishAdmins(
                title,
                messagePrefix + itemLabel(assignment) + ownerConnector + assignmentOwner(assignment) + ".",
                token
            );
        }
    }

    private void notifyInventoryDecision(ProceedingJoinPoint joinPoint, Object result, AbstractAuthenticationToken token) {
        if (!(result instanceof InventoryAssignmentDTO assignment)) {
            return;
        }
        InventoryDecisionRequest request = Arrays.stream(joinPoint.getArgs())
            .filter(InventoryDecisionRequest.class::isInstance)
            .map(InventoryDecisionRequest.class::cast)
            .findFirst()
            .orElse(null);
        if (request == null) {
            return;
        }

        boolean accepted = request.decision() == InventoryDecisionType.ACCEPTED;
        String message = sentenceSubject(assignmentOwner(assignment)) + (accepted ? " ha accettato" : " ha rifiutato")
            + " la revisione " + assignment.revision() + " dell'assegnazione dell'oggetto " + itemLabel(assignment) + ".";
        String reason = trimToNull(request.rejectionReason());
        if (!accepted && reason != null) {
            message += " Motivazione: " + reason + ".";
        }
        publishAdmins(
            accepted ? "Inventario: presa visione accettata" : "Inventario: presa visione rifiutata",
            message,
            token
        );
    }

    private void notifyReturnRequested(AssignmentNotice assignment, Object result, AbstractAuthenticationToken token) {
        if (assignment != null && result instanceof InventoryReturnDTO inventoryReturn) {
            publishAdmins(
                "Inventario: riconsegna richiesta",
                sentenceSubject(assignmentOwner(assignment)) + " ha richiesto la riconsegna di " + inventoryReturn.quantity()
                    + " unità dell'oggetto " + itemLabel(assignment.item()) + ".",
                token
            );
        }
    }

    private void notifyReturnCompleted(
        AssignmentNotice assignment,
        Object result,
        String actor,
        AbstractAuthenticationToken token
    ) {
        if (assignment == null || !(result instanceof InventoryReturnDTO inventoryReturn)) {
            return;
        }
        publishUser(
            assignment.userKeycloakId(),
            "Inventario: riconsegna completata",
            "È stata completata la riconsegna di " + inventoryReturn.quantity() + " unità dell'oggetto "
                + itemLabel(assignment.item()) + " assegnato a te.",
            token
        );
        publishAdmins(
            "Inventario: riconsegna completata",
            actor + " ha completato la riconsegna di " + inventoryReturn.quantity() + " unità dell'oggetto "
                + itemLabel(assignment.item()) + " assegnato a " + assignmentOwner(assignment) + ".",
            token
        );
    }

    private ItemNotice findItemNotice(Long id) {
        return inventoryNoticeDataService.findItem(id);
    }

    private static String itemLabel(InventoryItemDTO item) {
        return itemLabel(new ItemNotice(item.inventoryNumber(), item.name()));
    }

    private static String itemLabel(InventoryAssignmentDTO assignment) {
        return itemLabel(new ItemNotice(assignment.inventoryNumber(), assignment.itemName()));
    }

    private static String itemLabel(ItemNotice item) {
        String inventoryNumber = trimToNull(item.inventoryNumber());
        String name = trimToNull(item.name());
        if (inventoryNumber != null && name != null) {
            return quoted(inventoryNumber + " — " + name);
        }
        return quoted(Objects.requireNonNullElse(inventoryNumber, Objects.requireNonNullElse(name, "oggetto senza identificativo")));
    }

    private static String assignmentOwner(InventoryAssignmentDTO assignment) {
        return displayName(assignment.userName(), assignment.userLastName(), "un utente non identificato");
    }

    private static String assignmentOwner(AssignmentNotice assignment) {
        return displayName(assignment.userName(), assignment.userLastName(), "un utente non identificato");
    }

    private static String displayName(String name, String lastName, String fallback) {
        String value = String.join(" ", Objects.requireNonNullElse(name, ""), Objects.requireNonNullElse(lastName, "")).trim();
        return value.isBlank() ? fallback : value;
    }

    private static String quoted(String value) {
        return "“" + Objects.requireNonNullElse(trimToNull(value), "senza nome") + "”";
    }

    private static String sentenceSubject(String value) {
        String subject = Objects.requireNonNullElse(trimToNull(value), "Un utente");
        return Character.toUpperCase(subject.charAt(0)) + subject.substring(1);
    }

    private static String getActorDisplayName(AbstractAuthenticationToken token) {
        String firstName = trimToNull(SecurityUtils.getFirstNameFromAuthentication(token));
        String lastName = trimToNull(SecurityUtils.getLastNameFromAuthentication(token));
        String displayName = String.join(" ", Objects.requireNonNullElse(firstName, ""), Objects.requireNonNullElse(lastName, "")).trim();
        String userId = SecurityUtils.getUserIdFromAuthentication(token);
        return displayName.isBlank() ? Objects.requireNonNullElse(trimToNull(userId), "Un utente") : displayName;
    }

    private static String expirationTitle(InventoryExpirationNoticeType type) {
        return switch (type) {
            case THIRTY_DAYS, SEVEN_DAYS, DUE_TODAY -> "Inventario: assegnazione in scadenza";
            case OVERDUE -> "Inventario: assegnazione scaduta";
        };
    }

    private static String expirationUserMessage(InventoryExpirationNoticeType type, String item, String date) {
        return switch (type) {
            case THIRTY_DAYS, SEVEN_DAYS -> "La tua assegnazione dell'oggetto " + item + " scadrà il " + date + ".";
            case DUE_TODAY -> "La tua assegnazione dell'oggetto " + item + " scade oggi, " + date + ".";
            case OVERDUE -> "La tua assegnazione dell'oggetto " + item + " è scaduta il " + date + ".";
        };
    }

    private static String expirationAdminMessage(
        InventoryExpirationNoticeType type,
        InventoryAssignment assignment,
        String item,
        String date
    ) {
        String owner = displayName(assignment.getUserName(), assignment.getUserLastName(), "un utente non identificato");
        return switch (type) {
            case THIRTY_DAYS, SEVEN_DAYS ->
                "L'assegnazione dell'oggetto " + item + " a " + owner + " scadrà il " + date + ".";
            case DUE_TODAY -> "L'assegnazione dell'oggetto " + item + " a " + owner + " scade oggi, " + date + ".";
            case OVERDUE -> "L'assegnazione dell'oggetto " + item + " a " + owner + " è scaduta il " + date + ".";
        };
    }

    private static String formatDate(LocalDate value) {
        return "%02d/%02d/%04d".formatted(value.getDayOfMonth(), value.getMonthValue(), value.getYear());
    }

    private static Long getLongArgument(ProceedingJoinPoint joinPoint, int index) {
        Object value = joinPoint.getArgs()[index];
        return value instanceof Number number ? number.longValue() : null;
    }

    private static int getIntegerArgument(ProceedingJoinPoint joinPoint, int index) {
        Object value = joinPoint.getArgs()[index];
        return value instanceof Number number ? number.intValue() : 0;
    }

    private static <T> T getArgument(ProceedingJoinPoint joinPoint, Class<T> type) {
        return getArgument(joinPoint, type, 0);
    }

    private static <T> T getArgument(ProceedingJoinPoint joinPoint, Class<T> type, int occurrence) {
        return Arrays.stream(joinPoint.getArgs())
            .filter(type::isInstance)
            .map(type::cast)
            .skip(occurrence)
            .findFirst()
            .orElse(null);
    }

    private static String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static AbstractAuthenticationToken getAbstractAuthenticationToken(ProceedingJoinPoint joinPoint) {
        return Arrays.stream(joinPoint.getArgs())
            .filter(arg -> arg instanceof AbstractAuthenticationToken)
            .map(arg -> (AbstractAuthenticationToken) arg)
            .findFirst().orElse(null);
    }

    private static Long getId(ProceedingJoinPoint joinPoint) {
        return Arrays.stream(joinPoint.getArgs())
            .filter(arg -> arg instanceof Long)
            .map(arg -> (Long) arg)
            .findFirst().orElse(null);
    }

    private static MultipartFile getMultipartFile(ProceedingJoinPoint joinPoint) {
        return Arrays.stream(joinPoint.getArgs())
            .filter(arg -> arg instanceof MultipartFile)
            .map(arg -> (MultipartFile) arg)
            .findFirst().orElse(null);
    }

    private static Boolean getBoolean(ProceedingJoinPoint joinPoint) {
        return Arrays.stream(joinPoint.getArgs())
            .filter(arg -> arg instanceof Boolean)
            .map(arg -> (Boolean) arg)
            .findFirst().orElse(null);
    }

    private static String getUserDisplayName(AbstractAuthenticationToken token) {
        if (token instanceof JwtAuthenticationToken jwtToken) {
            Object given = jwtToken.getTokenAttributes().get("given_name");
            Object family = jwtToken.getTokenAttributes().get("family_name");
            String fullName = displayName(
                given instanceof String value ? value : null,
                family instanceof String value ? value : null,
                null
            );
            if (fullName != null) {
                return fullName;
            }
            Object preferred = jwtToken.getTokenAttributes().get("preferred_username");
            if (preferred instanceof String value && trimToNull(value) != null) return value.trim();
        }
        return Objects.requireNonNullElse(trimToNull(token.getName()), "Un utente");
    }
}
