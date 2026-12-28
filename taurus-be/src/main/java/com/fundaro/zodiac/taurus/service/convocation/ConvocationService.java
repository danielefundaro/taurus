package com.fundaro.zodiac.taurus.service.convocation;

import com.fundaro.zodiac.taurus.domain.CalendarEventSeries;
import com.fundaro.zodiac.taurus.domain.CalendarEvents;
import com.fundaro.zodiac.taurus.domain.enumeration.StateEnum;
import com.fundaro.zodiac.taurus.domain.enumeration.TenantFeature;
import com.fundaro.zodiac.taurus.repository.CalendarEventSeriesRepository;
import com.fundaro.zodiac.taurus.repository.CalendarEventsRepository;
import com.fundaro.zodiac.taurus.repository.InstrumentsRepository;
import com.fundaro.zodiac.taurus.repository.convocation.ConvocationRepository;
import com.fundaro.zodiac.taurus.repository.convocation.ConvocationRepository.Head;
import com.fundaro.zodiac.taurus.repository.convocation.ConvocationRepository.InviteeRow;
import com.fundaro.zodiac.taurus.repository.convocation.ConvocationRepository.NamedRule;
import com.fundaro.zodiac.taurus.repository.convocation.ConvocationRepository.OwnInvitation;
import com.fundaro.zodiac.taurus.repository.convocation.ConvocationRepository.Owner;
import com.fundaro.zodiac.taurus.repository.convocation.ConvocationRepository.PersonalNotice;
import com.fundaro.zodiac.taurus.repository.convocation.ConvocationRepository.Response;
import com.fundaro.zodiac.taurus.security.SecurityUtils;
import com.fundaro.zodiac.taurus.service.TenantFeatureService;
import com.fundaro.zodiac.taurus.service.convocation.ConvocationNotifier.Actor;
import com.fundaro.zodiac.taurus.service.convocation.ConvocationNotifier.Event;
import com.fundaro.zodiac.taurus.service.convocation.ConvocationNotifier.Series;
import com.fundaro.zodiac.taurus.domain.CalendarEventAvailability.Availability;
import com.fundaro.zodiac.taurus.domain.convocation.ConvocationMember;
import com.fundaro.zodiac.taurus.domain.convocation.ConvocationMode;
import com.fundaro.zodiac.taurus.domain.convocation.ConvocationRule;
import com.fundaro.zodiac.taurus.domain.convocation.ConvocationRuleType;
import com.fundaro.zodiac.taurus.domain.convocation.EventAudience;
import com.fundaro.zodiac.taurus.domain.convocation.ResolvedInvitee;
import com.fundaro.zodiac.taurus.domain.convocation.StaffingRequirement;
import com.fundaro.zodiac.taurus.service.dto.convocation.ConvocationDtos.ConvocationRequest;
import com.fundaro.zodiac.taurus.service.dto.convocation.ConvocationDtos.InstrumentRequest;
import com.fundaro.zodiac.taurus.service.dto.convocation.ConvocationDtos.InviteRequest;
import com.fundaro.zodiac.taurus.service.dto.convocation.ConvocationDtos.Invitee;
import com.fundaro.zodiac.taurus.service.dto.convocation.ConvocationDtos.Person;
import com.fundaro.zodiac.taurus.service.dto.convocation.ConvocationDtos.Preview;
import com.fundaro.zodiac.taurus.service.dto.convocation.ConvocationDtos.PreviewRequest;
import com.fundaro.zodiac.taurus.service.dto.convocation.ConvocationDtos.Rule;
import com.fundaro.zodiac.taurus.service.dto.convocation.ConvocationDtos.RuleRequest;
import com.fundaro.zodiac.taurus.service.dto.convocation.ConvocationDtos.SeriesConvocationRequest;
import com.fundaro.zodiac.taurus.service.dto.convocation.ConvocationDtos.SeriesView;
import com.fundaro.zodiac.taurus.service.dto.convocation.ConvocationDtos.Staffing;
import com.fundaro.zodiac.taurus.service.dto.convocation.ConvocationDtos.StaffingRequest;
import com.fundaro.zodiac.taurus.service.dto.convocation.ConvocationDtos.View;
import com.fundaro.zodiac.taurus.web.rest.errors.RequestAlertException;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.fundaro.zodiac.taurus.service.dto.convocation.ConvocationDtos.MAX_REQUIRED;
import static com.fundaro.zodiac.taurus.service.dto.convocation.ConvocationDtos.MAX_RULES;
import static com.fundaro.zodiac.taurus.service.dto.convocation.ConvocationDtos.MAX_STAFFING;

/**
 * Convocations and staffing of the events and of their series. The invitees are a saved list: they change only with a
 * command of a manager, and whoever enters or leaves the list is told once. See docs/event-convocations-spec.md.
 */
@Service
@Transactional
public class ConvocationService {
    private static final Logger LOG = LoggerFactory.getLogger(ConvocationService.class);
    private static final String ENTITY = "CalendarEventConvocation";

    private final ConvocationRepository repository;
    private final CalendarEventsRepository events;
    private final CalendarEventSeriesRepository series;
    private final InstrumentsRepository instruments;
    private final TenantFeatureService tenantFeatures;
    private final ConvocationNotifier notifier;
    private final ConvocationMetrics metrics;

    public ConvocationService(
        ConvocationRepository repository,
        CalendarEventsRepository events,
        CalendarEventSeriesRepository series,
        InstrumentsRepository instruments,
        TenantFeatureService tenantFeatures,
        ConvocationNotifier notifier,
        ConvocationMetrics metrics
    ) {
        this.repository = repository;
        this.events = events;
        this.series = series;
        this.instruments = instruments;
        this.tenantFeatures = tenantFeatures;
        this.notifier = notifier;
        this.metrics = metrics;
    }

    // ---- Single event ----------------------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public View get(Long eventId) {
        return view(event(eventId));
    }

    public View replace(Long eventId, ConvocationRequest request, AbstractAuthenticationToken token) {
        if (request == null || request.version() == null) throw invalid("The version of the convocation is required");
        Definition definition = definition(request.mode(), request.rules(), request.staffing());
        advance(Owner.EVENT, eventId, request.version(), definition.mode());
        CalendarEvents event = event(eventId);
        define(event, definition, true, token);
        return view(event);
    }

    /**
     * The convocation sent with the creation of an event. The notice of the creation already reaches the invitees, so
     * they are not told twice.
     */
    public void initialize(CalendarEvents event, ConvocationRequest request, AbstractAuthenticationToken token) {
        tenantFeatures.requireEnabled(TenantFeature.EVENT_CONVOCATIONS);
        Definition definition = definition(request.mode(), request.rules(), request.staffing());
        // The event must be in the database before its criteria.
        events.flush();
        advance(Owner.EVENT, event.getId(), null, definition.mode());
        define(event, definition, false, token);
        repository.markNotified(List.of(event.getId()));
    }

    /** Calculates the invitees again from the saved criteria. */
    public View refresh(Long eventId, AbstractAuthenticationToken token) {
        advance(Owner.EVENT, eventId, null, null);
        CalendarEvents event = selective(eventId);
        List<ConvocationRule> rules = rules(Owner.EVENT, eventId);
        List<ConvocationMember> members = repository.members();
        requireCompatible(rules, members, event.getState());
        resolve(List.of(event), ConvocationMode.SELECTED, rules, members, null, true, token);
        return view(event);
    }

    /** Invites one person by name, for example one who declared themselves available: the rest of the list stays as it is. */
    public View invite(Long eventId, InviteRequest request, AbstractAuthenticationToken token) {
        if (request == null || request.userId() == null) throw invalid("The person to invite is required");
        Long userId = request.userId();
        advance(Owner.EVENT, eventId, null, null);
        CalendarEvents event = selective(eventId);
        ConvocationMember member = repository.members().stream().filter(value -> value.userId().equals(userId)).findFirst()
            .orElseThrow(ConvocationService::referenceNotFound);
        if (!member.active() || !member.participates(event.getState())) throw audienceInvalid(1);
        List<ConvocationRule> rules = new ArrayList<>(rules(Owner.EVENT, eventId));
        rules.remove(ConvocationRule.excluded(userId));
        if (!rules.contains(ConvocationRule.user(userId))) rules.add(ConvocationRule.user(userId));
        requireRuleLimit(rules.size());
        String actor = actor(token).id();
        repository.replaceRules(Owner.EVENT, eventId, rules, actor);
        repository.invite(List.of(eventId), ConvocationResolver.resolve(rules, List.of(member), event.getState()), true, actor);
        markException(event, token);
        notifyInvited(List.of(event), null, token);
        return view(event);
    }

    /** Changes the instrument an invitee counts for: one of theirs or any other of the tenant. */
    public View changeInstrument(Long eventId, Long userId, InstrumentRequest request, AbstractAuthenticationToken token) {
        advance(Owner.EVENT, eventId, null, null);
        CalendarEvents event = selective(eventId);
        Long instrumentId = request == null ? null : request.instrumentId();
        boolean overridden = instrumentId != null;
        if (overridden) requireInstruments(Set.of(instrumentId));
        else instrumentId = criteriaInstrument(event, userId);
        if (repository.setInstrument(eventId, userId, instrumentId, overridden, actor(token).id()) == 0)
            throw new RequestAlertException(HttpStatus.UNPROCESSABLE_CONTENT, "The person is not invited", ENTITY, "calendar.convocation.notInvited");
        return view(event);
    }

    /** The instrument the criteria give to a person, or the first of their profile when they no longer match any. */
    private Long criteriaInstrument(CalendarEvents event, Long userId) {
        List<ConvocationMember> member = repository.members().stream().filter(value -> value.userId().equals(userId)).toList();
        List<ResolvedInvitee> resolved = ConvocationResolver.resolve(rules(Owner.EVENT, event.getId()), member, event.getState());
        if (!resolved.isEmpty()) return resolved.get(0).instrumentId();
        return member.stream().flatMap(value -> value.instruments().keySet().stream()).findFirst().orElse(null);
    }

    @Transactional(readOnly = true)
    public Preview preview(PreviewRequest request) {
        List<ConvocationRule> rules = parseRules(request == null || request.rules() == null ? List.of() : request.rules());
        StateEnum state = request == null || request.state() == null ? StateEnum.DRAFT : request.state();
        List<ConvocationMember> members = repository.members();
        requireReferences(rules, members);
        List<Person> invitees = ConvocationResolver.resolve(rules, members, state).stream().map(ConvocationService::person).toList();
        return new Preview(invitees.size(), invitees, ConvocationResolver.incompatible(rules, members, state).stream().map(member -> person(member, null)).toList());
    }

    /**
     * Follows a change of state of an event with a selective convocation. An event that becomes visible refuses the
     * named people who would not see it, and drops the invitees who would not; a draft forgets who was told, so that its
     * publication reaches everyone again. Nobody is added: new invitees need a command of a manager.
     */
    public void stateChanged(CalendarEvents event, StateEnum previous, AbstractAuthenticationToken token) {
        if (event.getConvocationMode() != ConvocationMode.SELECTED || previous == event.getState() || !enabled()) return;
        List<Long> ids = List.of(event.getId());
        if (!visible(event.getState())) {
            repository.forgetNotifiedDrafts(ids);
            return;
        }
        List<ConvocationMember> members = repository.members();
        requireCompatible(rules(Owner.EVENT, event.getId()), members, event.getState());
        List<Long> kept = members.stream().filter(member -> member.participates(event.getState())).map(ConvocationMember::userId).toList();
        Actor actor = actor(token);
        notifier.cancelled(repository.keepOnly(ids, kept, actor.id()), null, describe(List.of(event)), actor);
        // The notice of the publication reaches the invitees through their audience.
        if (!visible(previous)) repository.markNotified(ids);
    }

    // ---- Series ----------------------------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public SeriesView getSeries(Long seriesId) {
        return seriesView(seriesId, null, null);
    }

    /**
     * Changes the model of the series and the occurrences it governs: the future ones, or those from the source
     * occurrence on. The exceptions stay as they are, unless the source is one of them.
     */
    public SeriesView replaceSeries(Long seriesId, SeriesConvocationRequest request, AbstractAuthenticationToken token) {
        if (request == null || request.version() == null) throw invalid("The version of the convocation is required");
        Definition definition = definition(request.mode(), request.rules(), request.staffing());
        advance(Owner.SERIES, seriesId, request.version(), definition.mode());
        CalendarEventSeries model = series(seriesId);
        Long sourceId = request.sourceOccurrenceId();
        List<CalendarEvents> occurrences = events.findAllBySeries_IdOrderByOriginalStartDateAsc(seriesId).stream().filter(event -> !event.getDeleted()).toList();
        Integer source = sourceSequence(sourceId, occurrences);
        Instant now = Instant.now();
        List<CalendarEvents> governed = occurrences.stream()
            .filter(event -> source == null
                ? event.getStartDate() != null && !event.getStartDate().toInstant().isBefore(now)
                : event.getSeriesSequence() >= source)
            .toList();
        List<CalendarEvents> changed = governed.stream()
            .filter(event -> !Boolean.TRUE.equals(event.getSeriesException()) || Objects.equals(event.getId(), sourceId))
            .toList();
        defineSeries(model, changed, definition, token);
        return seriesView(seriesId, changed.size(), governed.size() - changed.size());
    }

    /** The convocation sent with the creation of a series, on every occurrence it generated. */
    public void initializeSeries(CalendarEventSeries model, List<CalendarEvents> occurrences, ConvocationRequest request, AbstractAuthenticationToken token) {
        tenantFeatures.requireEnabled(TenantFeature.EVENT_CONVOCATIONS);
        Definition definition = definition(request.mode(), request.rules(), request.staffing());
        advance(Owner.SERIES, model.getId(), null, definition.mode());
        defineSeries(model, occurrences, definition, token);
    }

    /**
     * Copies the convocation of the series on the occurrences that its model has just written: generated, updated or
     * restored. With the feature off the data are kept aligned without telling anyone, because every event addresses the
     * whole association.
     */
    public void applySeries(CalendarEventSeries model, List<CalendarEvents> occurrences, AbstractAuthenticationToken token) {
        if (occurrences.isEmpty()) return;
        if (!repository.seriesConfigured(model.getId()) && !repository.eventsConfigured(ids(occurrences))) return;
        List<ConvocationMember> members = model.getConvocationMode() == ConvocationMode.SELECTED ? repository.members() : List.of();
        copy(model, occurrences, rules(Owner.SERIES, model.getId()), members, enabled(), token);
    }

    private void defineSeries(CalendarEventSeries model, List<CalendarEvents> occurrences, Definition definition, AbstractAuthenticationToken token) {
        List<ConvocationMember> members = repository.members();
        List<ConvocationRule> rules = save(Owner.SERIES, model.getId(), definition, members, token);
        if (definition.mode() == ConvocationMode.SELECTED) requireCompatible(rules, members, model.getState());
        model.setConvocationMode(definition.mode());
        if (!occurrences.isEmpty()) copy(model, occurrences, rules, members, true, token);
    }

    private void copy(
        CalendarEventSeries model,
        List<CalendarEvents> occurrences,
        List<ConvocationRule> rules,
        List<ConvocationMember> members,
        boolean notify,
        AbstractAuthenticationToken token
    ) {
        ConvocationMode mode = model.getConvocationMode();
        if (notify && mode == ConvocationMode.SELECTED)
            occurrences.stream().map(CalendarEvents::getState).distinct().forEach(state -> requireCompatible(rules, members, state));
        repository.copySeries(model.getId(), ids(occurrences), actor(token).id());
        occurrences.forEach(event -> event.setConvocationMode(mode));
        resolve(occurrences, mode, rules, members, model, notify, token);
    }

    // ---- Reads of the other areas ----------------------------------------------------------------------------------

    /** Off, every event addresses the whole association and the saved convocations wait. */
    @Transactional(readOnly = true)
    public boolean enabled() {
        return tenantFeatures.isEnabled(TenantFeature.EVENT_CONVOCATIONS);
    }

    /** Who said they are coming and can see the event in the given state: they follow its changes even without an invitation. */
    @Transactional(readOnly = true)
    public List<String> available(Long eventId, StateEnum state) {
        return repository.available(eventId, state == StateEnum.PUBLIC);
    }

    /** The invitations of one person among the events, by event. */
    @Transactional(readOnly = true)
    public Map<Long, OwnInvitation> ownInvitations(Collection<Long> eventIds, String keycloakId) {
        return repository.ownInvitations(eventIds, keycloakId);
    }

    // ---- Shared steps ----------------------------------------------------------------------------------------------

    /** Criteria and staffing of a request: null keeps the saved ones. */
    private record Definition(ConvocationMode mode, List<ConvocationRule> rules, Map<Long, Integer> staffing) {
    }

    private void define(CalendarEvents event, Definition definition, boolean notify, AbstractAuthenticationToken token) {
        List<ConvocationMember> members = repository.members();
        List<ConvocationRule> rules = save(Owner.EVENT, event.getId(), definition, members, token);
        if (definition.mode() == ConvocationMode.SELECTED) requireCompatible(rules, members, event.getState());
        event.setConvocationMode(definition.mode());
        markException(event, token);
        resolve(List.of(event), definition.mode(), rules, members, null, notify, token);
    }

    /** Validates and saves criteria and staffing, and returns the criteria in force. */
    private List<ConvocationRule> save(Owner owner, Long id, Definition definition, List<ConvocationMember> members, AbstractAuthenticationToken token) {
        List<ConvocationRule> rules = definition.rules() == null ? rules(owner, id) : definition.rules();
        if (definition.mode() == ConvocationMode.SELECTED && rules.stream().allMatch(rule -> rule.type() == ConvocationRuleType.EXCLUDED_USER))
            throw invalid("A selective convocation needs an instrument or a person");
        if (definition.rules() != null) requireReferences(rules, members);
        if (definition.staffing() != null) requireInstruments(definition.staffing().keySet());
        String actor = actor(token).id();
        if (definition.rules() != null) repository.replaceRules(owner, id, rules, actor);
        if (definition.staffing() != null) repository.replaceStaffing(owner, id, definition.staffing(), actor);
        return rules;
    }

    /**
     * Brings the saved lists of the events to the criteria, in the transaction of the command. The events may be in
     * different states, and each state has its own participants.
     */
    private void resolve(
        List<CalendarEvents> targets,
        ConvocationMode mode,
        List<ConvocationRule> rules,
        List<ConvocationMember> members,
        CalendarEventSeries model,
        boolean notify,
        AbstractAuthenticationToken token
    ) {
        long startedAt = System.nanoTime();
        Actor actor = actor(token);
        List<Long> ids = ids(targets);
        int invitees = 0;
        int added = 0;
        List<PersonalNotice> cancelled = new ArrayList<>();
        if (mode == ConvocationMode.SELECTED) {
            Map<StateEnum, List<CalendarEvents>> byState = targets.stream().collect(Collectors.groupingBy(CalendarEvents::getState, LinkedHashMap::new, Collectors.toList()));
            for (Map.Entry<StateEnum, List<CalendarEvents>> group : byState.entrySet()) {
                List<Long> groupIds = ids(group.getValue());
                List<ResolvedInvitee> resolved = ConvocationResolver.resolve(rules, members, group.getKey());
                cancelled.addAll(repository.keepOnly(groupIds, resolved.stream().map(ResolvedInvitee::userId).toList(), actor.id()));
                added += repository.invite(groupIds, resolved, notify, actor.id());
                invitees += resolved.size() * groupIds.size();
            }
            repository.forgetNotifiedDrafts(ids);
        } else repository.clearInvitees(ids, actor.id());
        metrics.resolution(model == null ? ConvocationMetrics.Scope.EVENT : ConvocationMetrics.Scope.SERIES, targets.size(), invitees, System.nanoTime() - startedAt);
        LOG.info("event_convocation_resolved seriesId={} eventId={} occurrences={} mode={} invitees={} added={}", model == null ? null : model.getId(),
            targets.size() == 1 ? ids.get(0) : null, targets.size(), mode, invitees, added);
        if (!notify) return;
        notifier.cancelled(merge(cancelled), origin(model), describe(targets), actor);
        notifyInvited(targets, model, token);
    }

    private void notifyInvited(List<CalendarEvents> targets, CalendarEventSeries model, AbstractAuthenticationToken token) {
        List<Long> ids = ids(targets);
        List<PersonalNotice> pending = repository.pendingNotices(ids);
        if (pending.isEmpty()) return;
        notifier.invited(pending, origin(model), describe(targets), actor(token));
        repository.markNotified(ids);
    }

    /** One notice per person, also when their occurrences were in different states. */
    private static List<PersonalNotice> merge(List<PersonalNotice> notices) {
        Map<String, PersonalNotice> result = new LinkedHashMap<>();
        notices.forEach(notice -> result.merge(notice.keycloakId(), notice, (first, second) -> new PersonalNotice(first.keycloakId(), first.events() + second.events(),
            Math.min(first.eventId(), second.eventId()), first.instrumentName(), first.invitedAt().isAfter(second.invitedAt()) ? first.invitedAt() : second.invitedAt())));
        return List.copyOf(result.values());
    }

    private static Series origin(CalendarEventSeries model) {
        return model == null ? null : new Series(model.getId(), model.getName());
    }

    private static Function<Long, Event> describe(List<CalendarEvents> targets) {
        Map<Long, Event> result = new HashMap<>();
        targets.forEach(event -> result.put(event.getId(), new Event(event.getName(), event.getStartDate())));
        return result::get;
    }

    /** A change of the criteria on one occurrence takes it out of the propagation of its series, like any other change. */
    private void markException(CalendarEvents event, AbstractAuthenticationToken token) {
        if (event.getSeries() == null || Boolean.TRUE.equals(event.getSeriesException())) return;
        event.setSeriesException(true);
        event.setEditBy(actor(token).id());
        event.setEditDate(new Date());
        events.saveAndFlush(event);
    }

    // ---- Views -----------------------------------------------------------------------------------------------------

    private View view(CalendarEvents event) {
        Long id = event.getId();
        Head head = repository.head(Owner.EVENT, id).orElseThrow(ConvocationService::eventNotFound);
        List<NamedRule> rules = repository.rules(Owner.EVENT, id);
        List<ConvocationMember> members = repository.members();
        Map<Long, ConvocationMember> byId = members.stream().collect(Collectors.toMap(ConvocationMember::userId, Function.identity()));
        boolean selected = head.mode() == ConvocationMode.SELECTED;
        List<InviteeRow> rows = selected ? repository.invitees(id) : List.of();
        Map<Long, Response> responses = repository.responses(id);
        Set<Long> invited = rows.stream().map(InviteeRow::userId).collect(Collectors.toSet());

        List<Person> availableNotInvited = List.of();
        List<Person> matchingNotInvited = List.of();
        List<Person> invitedNotMatching = List.of();
        if (selected) {
            List<ResolvedInvitee> matching = ConvocationResolver.resolve(rules.stream().map(NamedRule::rule).toList(), members, event.getState());
            Set<Long> matchingIds = matching.stream().map(ResolvedInvitee::userId).collect(Collectors.toSet());
            matchingNotInvited = matching.stream().filter(value -> !invited.contains(value.userId())).map(ConvocationService::person).toList();
            invitedNotMatching = rows.stream().filter(row -> !matchingIds.contains(row.userId())).map(row -> person(byId.get(row.userId()), row)).toList();
            availableNotInvited = members.stream()
                .filter(member -> member.active() && !invited.contains(member.userId()) && answer(responses, member.userId()) == Availability.AVAILABLE)
                .map(member -> person(member, null))
                .toList();
        }
        List<Invitee> invitees = rows.stream().map(row -> invitee(row, byId.get(row.userId()), responses.get(row.userId()))).toList();
        return new View(head.version(), head.mode(), named(rules), invitees, availableNotInvited, matchingNotInvited, invitedNotMatching,
            coverage(event, selected ? rows : null, members, byId, responses));
    }

    private static Invitee invitee(InviteeRow row, ConvocationMember member, Response response) {
        return new Invitee(row.userId(), member.name(), member.lastName(), row.instrumentId(), row.instrumentName(), row.instrumentOverridden(), row.origin(),
            member.active(), response == null ? null : response.answer(), response == null ? null : response.respondedAt(), response != null && response.present(),
            row.invitedAt(), row.notifiedAt());
    }

    /** @param invitees null when the event addresses the whole association */
    private List<Staffing> coverage(
        CalendarEvents event,
        List<InviteeRow> invitees,
        List<ConvocationMember> members,
        Map<Long, ConvocationMember> byId,
        Map<Long, Response> responses
    ) {
        List<StaffingRequirement> staffing = repository.staffing(Owner.EVENT, event.getId());
        if (staffing.isEmpty()) return List.of();
        Map<Long, Long> people = new LinkedHashMap<>();
        if (invitees != null) invitees.stream().filter(row -> byId.get(row.userId()).active()).forEach(row -> people.put(row.userId(), row.instrumentId()));
        else {
            Set<Long> required = staffing.stream().map(StaffingRequirement::instrumentId).collect(Collectors.toSet());
            members.stream().filter(member -> member.active() && EventAudience.expects(event.getState(), member.internal(), member.external()))
                .forEach(member -> people.put(member.userId(), StaffingCoverage.firstRequired(member.instruments().keySet(), required)));
        }
        boolean started = event.getStartDate() != null && !event.getStartDate().toInstant().isAfter(Instant.now());
        return StaffingCoverage.compute(staffing, people.keySet(), people::get, userId -> answer(responses, userId),
                userId -> responses.containsKey(userId) && responses.get(userId).present())
            .stream()
            .map(row -> new Staffing(row.instrumentId(), row.instrumentName(), row.required(), row.available(), row.unavailable(), row.missing(), started ? row.present() : null))
            .toList();
    }

    private SeriesView seriesView(Long seriesId, Integer updated, Integer keptExceptions) {
        Head head = repository.head(Owner.SERIES, seriesId).orElseThrow(ConvocationService::eventNotFound);
        return new SeriesView(head.version(), head.mode(), named(repository.rules(Owner.SERIES, seriesId)),
            repository.staffing(Owner.SERIES, seriesId).stream().map(row -> new Staffing(row.instrumentId(), row.instrumentName(), row.required(), 0, 0, 0, null)).toList(),
            updated, keptExceptions);
    }

    private static List<Rule> named(List<NamedRule> rules) {
        return rules.stream().map(row -> new Rule(row.rule().type(), row.rule().instrumentId(), row.instrumentName(), row.rule().userId(), row.name(), row.lastName())).toList();
    }

    private static Availability answer(Map<Long, Response> responses, Long userId) {
        Response response = responses.get(userId);
        return response == null ? null : response.answer();
    }

    private static Person person(ResolvedInvitee value) {
        return new Person(value.userId(), value.member().name(), value.member().lastName(), value.instrumentId(), value.member().instruments().get(value.instrumentId()));
    }

    /** With the instrument of the invitation when there is one, otherwise with the first of the profile. */
    private static Person person(ConvocationMember member, InviteeRow row) {
        if (row != null) return new Person(member.userId(), member.name(), member.lastName(), row.instrumentId(), row.instrumentName());
        Optional<Map.Entry<Long, String>> first = member.instruments().entrySet().stream().findFirst();
        return new Person(member.userId(), member.name(), member.lastName(), first.map(Map.Entry::getKey).orElse(null), first.map(Map.Entry::getValue).orElse(null));
    }

    // ---- Validation ------------------------------------------------------------------------------------------------

    private static Definition definition(String mode, List<RuleRequest> rules, List<StaffingRequest> staffing) {
        ConvocationMode parsed = parse(ConvocationMode.class, mode, "Unknown convocation mode");
        return new Definition(parsed, rules == null ? null : parseRules(rules), staffing == null ? null : parseStaffing(staffing));
    }

    private static List<ConvocationRule> parseRules(List<RuleRequest> requests) {
        requireRuleLimit(requests.size());
        Set<ConvocationRule> rules = new LinkedHashSet<>();
        for (RuleRequest request : requests) {
            if (request == null) throw invalid("An empty criterion");
            ConvocationRuleType type = parse(ConvocationRuleType.class, request.type(), "Unknown type of criterion");
            boolean complete = type == ConvocationRuleType.INSTRUMENT
                ? request.instrumentId() != null && request.userId() == null
                : request.userId() != null && request.instrumentId() == null;
            if (!complete) throw invalid("A criterion needs its instrument or its person, and nothing else");
            if (!rules.add(new ConvocationRule(type, request.instrumentId(), request.userId()))) throw invalid("A criterion is repeated");
        }
        return List.copyOf(rules);
    }

    private static Map<Long, Integer> parseStaffing(List<StaffingRequest> requests) {
        if (requests.size() > MAX_STAFFING)
            throw new RequestAlertException(HttpStatus.BAD_REQUEST, "Too many instruments in the staffing", ENTITY, "calendar.staffing.limit").with("maximum", MAX_STAFFING);
        Map<Long, Integer> result = new LinkedHashMap<>();
        for (StaffingRequest request : requests) {
            boolean valid = request != null && request.instrumentId() != null && request.requiredCount() != null
                && request.requiredCount() >= 1 && request.requiredCount() <= MAX_REQUIRED;
            if (!valid || result.putIfAbsent(request.instrumentId(), request.requiredCount()) != null)
                throw new RequestAlertException(HttpStatus.BAD_REQUEST, "A row of the staffing is repeated or out of range", ENTITY, "calendar.staffing.invalid")
                    .with("maximum", MAX_REQUIRED);
        }
        return result;
    }

    private static <E extends Enum<E>> E parse(Class<E> type, String value, String message) {
        for (E candidate : type.getEnumConstants()) if (candidate.name().equals(value)) return candidate;
        throw invalid(message);
    }

    private static void requireRuleLimit(int size) {
        if (size > MAX_RULES)
            throw new RequestAlertException(HttpStatus.BAD_REQUEST, "Too many criteria", ENTITY, "calendar.convocation.limit").with("maximum", MAX_RULES);
    }

    private void requireReferences(List<ConvocationRule> rules, List<ConvocationMember> members) {
        Set<Long> users = members.stream().map(ConvocationMember::userId).collect(Collectors.toSet());
        Set<Long> wanted = new HashSet<>();
        for (ConvocationRule rule : rules)
            if (rule.type() == ConvocationRuleType.INSTRUMENT) wanted.add(rule.instrumentId());
            else if (!users.contains(rule.userId())) throw referenceNotFound();
        requireInstruments(wanted);
    }

    private void requireInstruments(Set<Long> ids) {
        if (!ids.isEmpty() && new HashSet<>(instruments.findActiveIds(ids)).size() != ids.size()) throw referenceNotFound();
    }

    private static void requireCompatible(List<ConvocationRule> rules, List<ConvocationMember> members, StateEnum state) {
        List<ConvocationMember> incompatible = ConvocationResolver.incompatible(rules, members, state);
        if (!incompatible.isEmpty()) throw audienceInvalid(incompatible.size());
    }

    private void advance(Owner owner, Long id, Long expected, ConvocationMode mode) {
        if (repository.advance(owner, id, expected, mode) > 0) return;
        if (repository.head(owner, id).isEmpty()) throw eventNotFound();
        throw new RequestAlertException(HttpStatus.CONFLICT, "The convocation was modified by another request", ENTITY, "calendar.convocation.versionConflict");
    }

    private CalendarEvents event(Long id) {
        return events.findByIdAndDeletedFalse(id).orElseThrow(ConvocationService::eventNotFound);
    }

    private CalendarEvents selective(Long id) {
        CalendarEvents event = event(id);
        if (event.getConvocationMode() != ConvocationMode.SELECTED) throw invalid("The event addresses the whole association");
        return event;
    }

    private CalendarEventSeries series(Long id) {
        return series.findByIdAndDeletedFalse(id).orElseThrow(ConvocationService::eventNotFound);
    }

    private List<ConvocationRule> rules(Owner owner, Long id) {
        return repository.rules(owner, id).stream().map(NamedRule::rule).toList();
    }

    private static Integer sourceSequence(Long sourceOccurrenceId, List<CalendarEvents> occurrences) {
        if (sourceOccurrenceId == null) return null;
        return occurrences.stream().filter(event -> sourceOccurrenceId.equals(event.getId())).findFirst().map(CalendarEvents::getSeriesSequence)
            .orElseThrow(() -> new RequestAlertException(HttpStatus.BAD_REQUEST, "Source occurrence does not belong to the recurring series", ENTITY,
                "calendar.series.sourceOccurrence.invalid"));
    }

    private static boolean visible(StateEnum state) {
        return state == StateEnum.COMPLETE || state == StateEnum.PUBLIC;
    }

    private static List<Long> ids(Collection<CalendarEvents> values) {
        return values.stream().map(CalendarEvents::getId).toList();
    }

    private static Actor actor(AbstractAuthenticationToken token) {
        String id = token == null ? null : SecurityUtils.getUserIdFromAuthentication(token);
        String name = token == null ? "" : Stream.of(Objects.requireNonNullElse(SecurityUtils.getFirstNameFromAuthentication(token), ""),
                Objects.requireNonNullElse(SecurityUtils.getLastNameFromAuthentication(token), ""))
            .map(String::trim).filter(value -> !value.isEmpty()).collect(Collectors.joining(" "));
        String subject = id == null || id.isBlank() ? "system" : id;
        return new Actor(subject, name.isEmpty() ? subject : name);
    }

    private static RequestAlertException invalid(String message) {
        return new RequestAlertException(HttpStatus.BAD_REQUEST, message, ENTITY, "calendar.convocation.invalid");
    }

    private static RequestAlertException audienceInvalid(int people) {
        return new RequestAlertException(HttpStatus.UNPROCESSABLE_CONTENT, "Some of the named people would not see the event", ENTITY, "calendar.convocation.audienceInvalid")
            .with("count", people);
    }

    private static RequestAlertException referenceNotFound() {
        return new RequestAlertException(HttpStatus.NOT_FOUND, "Instrument or person not found in the tenant", ENTITY, "calendar.convocation.referenceNotFound");
    }

    private static RequestAlertException eventNotFound() {
        return new RequestAlertException(HttpStatus.NOT_FOUND, "Entity not found", ENTITY, "id.notFound");
    }
}
