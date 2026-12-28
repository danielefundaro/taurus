package com.fundaro.zodiac.taurus.repository.convocation;

import com.fundaro.zodiac.taurus.domain.convocation.ConvocationMode;
import com.fundaro.zodiac.taurus.domain.convocation.ConvocationRuleType;
import com.fundaro.zodiac.taurus.domain.convocation.InviteeOrigin;
import com.fundaro.zodiac.taurus.domain.convocation.ConvocationMember;
import com.fundaro.zodiac.taurus.domain.convocation.ResolvedInvitee;
import com.fundaro.zodiac.taurus.domain.convocation.ConvocationRule;
import com.fundaro.zodiac.taurus.domain.convocation.EventPeople;
import com.fundaro.zodiac.taurus.domain.convocation.PastMember;
import com.fundaro.zodiac.taurus.domain.CalendarEventAvailability.Availability;
import com.fundaro.zodiac.taurus.domain.convocation.StaffingRequirement;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Repository;

/**
 * Criteria, invitees and staffing of the events and of the series. Every change of a list is one statement on all the
 * events it touches, so a series of hundreds of occurrences costs as many statements as a single event.
 */
@Repository
public class ConvocationRepository {
    /** An event that people can see and that is not over: the only ones a notice of convocation can concern. */
    private static final String NOTIFIABLE = "e.deleted = false and e.state in ('COMPLETE', 'PUBLIC') and e.end_date > current_timestamp";
    private static final String ACTIVE_USER = "u.deleted = false and u.active = true";
    /** The columns of a {@link ConvocationMember}, one row per instrument, for the users aliased {@code u}. */
    private static final String MEMBER_COLUMNS = """
        u.id as user_id, u.keycloak_id as keycloak_id, u.name as first_name, u.last_name as last_name, u.active as active,
        exists (select 1 from app_user_role r where r.user_id = u.id and r.deleted = false and r.role = 'ROLE_USER') as internal,
        exists (select 1 from app_user_role r where r.user_id = u.id and r.deleted = false and r.role = 'ROLE_USER_EXTERNAL') as external,
        i.id as instrument_id, i.name as instrument_name
        """;
    private static final String MEMBER_INSTRUMENTS = """
        left join user_instrument ui on ui.user_id = u.id and ui.deleted = false
        left join instrument i on i.id = ui.instrument_id and i.deleted = false
        """;
    private static final String MEMBER_ORDER = " order by u.name, u.last_name, u.id, ui.display_order";

    private final EntityManager entityManager;

    public ConvocationRepository(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    /** The event or the series that owns criteria and staffing. */
    public enum Owner {
        EVENT("calendar_event", "event_id"),
        SERIES("calendar_event_series", "series_id");

        private final String table;
        private final String column;

        Owner(String table, String column) {
            this.table = table;
            this.column = column;
        }
    }

    public record Head(ConvocationMode mode, long version) {
    }

    /** A criterion with the names shown next to it. */
    public record NamedRule(ConvocationRule rule, String instrumentName, String name, String lastName) {
    }

    public record InviteeRow(Long userId, Long instrumentId, String instrumentName, boolean instrumentOverridden, InviteeOrigin origin,
                             Instant invitedAt, Instant notifiedAt) {
    }

    public record Response(Availability answer, Instant respondedAt, boolean present) {
    }

    /** What one person has to be told about: {@code events} of them, {@code eventId} when it is only one. */
    public record PersonalNotice(String keycloakId, int events, Long eventId, String instrumentName, Instant invitedAt) {
    }

    /** The instrument the caller is invited for, possibly none. */
    public record OwnInvitation(Long instrumentId, String instrumentName) {
    }

    public record StaffingGap(Long eventId, String eventName, Date startDate, int missing) {
    }

    // ---- Mode and version -------------------------------------------------------------------------------------------

    public Optional<Head> head(Owner owner, Long id) {
        return rows(query("select convocation_mode, convocation_version from " + owner.table + " where id = :id and deleted = false").setParameter("id", id))
            .stream().findFirst().map(row -> new Head(ConvocationMode.valueOf((String) row[0]), ((Number) row[1]).longValue()));
    }

    /**
     * Sets the mode and advances the version, only if the client saw the current one when {@code expected} is given: zero
     * rows means a concurrent change. The row stays locked until the end of the transaction, so two changes of the same
     * convocation never interleave.
     */
    public int advance(Owner owner, Long id, Long expected, ConvocationMode mode) {
        return query("update " + owner.table + " set convocation_version = convocation_version + 1, "
            + "convocation_mode = coalesce(nullif(:mode, ''), convocation_mode) "
            + "where id = :id and deleted = false and (:expected = '' or convocation_version = cast(nullif(:expected, '') as bigint))")
            .setParameter("mode", mode == null ? "" : mode.name())
            .setParameter("id", id)
            .setParameter("expected", text(expected))
            .executeUpdate();
    }

    // ---- People and criteria ---------------------------------------------------------------------------------------

    /** Every user of the tenant, active or not, with roles and instruments: one query whatever the criteria ask. */
    public List<ConvocationMember> members() {
        Map<Long, ConvocationMember> result = new LinkedHashMap<>();
        for (Object[] row : rows(query("select " + MEMBER_COLUMNS + " from app_user u " + MEMBER_INSTRUMENTS + " where u.deleted = false" + MEMBER_ORDER)))
            addInstrument(result.computeIfAbsent(id(row[0]), key -> member(row)), row);
        return List.copyOf(result.values());
    }

    /**
     * Every user of the tenant, active or not, with the dates in which they belonged to it: one query. The dates are in
     * the registry shared by the tenants, so the tenant is always part of the condition.
     */
    public List<PastMember> pastMembers(String tenantCode) {
        return pastMembers(tenantCode, "", Function.identity());
    }

    public Optional<PastMember> pastMember(String tenantCode, Long userId) {
        return pastMembers(tenantCode, " and u.id = :user", query -> query.setParameter("user", userId)).stream().findFirst();
    }

    public Optional<PastMember> pastMember(String tenantCode, String keycloakId) {
        return pastMembers(tenantCode, " and u.keycloak_id = :subject", query -> query.setParameter("subject", keycloakId)).stream().findFirst();
    }

    private List<PastMember> pastMembers(String tenantCode, String condition, Function<Query, Query> parameters) {
        Map<Long, PastMember> result = new LinkedHashMap<>();
        for (Object[] row : rows(parameters.apply(query("select " + MEMBER_COLUMNS + ", m.joined_at as joined_at, m.left_at as left_at from app_user u " + MEMBER_INSTRUMENTS
            + " left join public.tenant_user_membership m on m.user_identity_id = u.user_identity_id and m.deleted = false "
            + "and m.tenant_id = (select t.id from public.tenant t where t.code = :tenant and t.deleted = false) "
            + "where u.deleted = false" + condition + MEMBER_ORDER).setParameter("tenant", tenantCode))))
            addInstrument(result.computeIfAbsent(id(row[0]), key -> new PastMember(member(row), instant(row[9]), instant(row[10]))).member(), row);
        return List.copyOf(result.values());
    }

    private static ConvocationMember member(Object[] row) {
        return new ConvocationMember(id(row[0]), (String) row[1], (String) row[2], (String) row[3], Boolean.TRUE.equals(row[4]), Boolean.TRUE.equals(row[5]),
            Boolean.TRUE.equals(row[6]), new LinkedHashMap<>());
    }

    private static void addInstrument(ConvocationMember member, Object[] row) {
        if (row[7] != null) member.instruments().putIfAbsent(id(row[7]), (String) row[8]);
    }

    /** The criteria whose instrument or person is still in the tenant: the others no longer mean anyone. */
    public List<NamedRule> rules(Owner owner, Long id) {
        return rows(query("select r.rule_type as rule_type, r.instrument_id as instrument_id, i.name as instrument_name, r.user_id as user_id, "
            + "u.name as first_name, u.last_name as last_name from " + owner.table + "_convocation_rule r "
            + "left join instrument i on i.id = r.instrument_id left join app_user u on u.id = r.user_id "
            + "where r." + owner.column + " = :id and r.deleted = false and coalesce(i.deleted, u.deleted) = false "
            + "order by i.ensemble_position nulls last, i.name, u.name, u.last_name, r.id").setParameter("id", id))
            .stream()
            .map(row -> new NamedRule(new ConvocationRule(ConvocationRuleType.valueOf((String) row[0]), id(row[1]), id(row[3])),
                (String) row[2], (String) row[4], (String) row[5]))
            .toList();
    }

    public void replaceRules(Owner owner, Long id, List<ConvocationRule> rules, String actor) {
        String table = owner.table + "_convocation_rule";
        String wanted = "unnest(string_to_array(:types, ','), cast(string_to_array(:instruments, ',', '') as bigint[]), "
            + "cast(string_to_array(:users, ',', '') as bigint[])) as wanted(rule_type, instrument_id, user_id)";
        String same = "r.rule_type = wanted.rule_type and r.instrument_id is not distinct from wanted.instrument_id and r.user_id is not distinct from wanted.user_id";
        bindRules(query("update " + table + " r set deleted = true, edit_by = :actor, edit_date = current_timestamp "
            + "where r." + owner.column + " = :id and r.deleted = false and not exists (select 1 from " + wanted + " where " + same + ")"), id, rules, actor)
            .executeUpdate();
        bindRules(query("insert into " + table + " (" + owner.column + ", rule_type, instrument_id, user_id, insert_by, edit_by) "
            + "select :id, wanted.rule_type, wanted.instrument_id, wanted.user_id, :actor, :actor from " + wanted
            + " where not exists (select 1 from " + table + " r where r." + owner.column + " = :id and r.deleted = false and " + same + ")"), id, rules, actor)
            .executeUpdate();
    }

    private static Query bindRules(Query query, Long id, List<ConvocationRule> rules, String actor) {
        return query.setParameter("id", id).setParameter("actor", actor)
            .setParameter("types", rules.stream().map(rule -> rule.type().name()).collect(Collectors.joining(",")))
            .setParameter("instruments", csv(rules, ConvocationRule::instrumentId))
            .setParameter("users", csv(rules, ConvocationRule::userId));
    }

    // ---- Staffing --------------------------------------------------------------------------------------------------

    /** The staffing in the order of the ensemble. */
    public List<StaffingRequirement> staffing(Owner owner, Long id) {
        return rows(query("select s.instrument_id as instrument_id, i.name as instrument_name, s.required_count as required_count from " + owner.table + "_staffing s "
            + "join instrument i on i.id = s.instrument_id and i.deleted = false where s." + owner.column + " = :id "
            + "order by i.ensemble_position nulls last, i.name, i.id").setParameter("id", id))
            .stream().map(row -> new StaffingRequirement(id(row[0]), (String) row[1], ((Number) row[2]).intValue())).toList();
    }

    public void replaceStaffing(Owner owner, Long id, Map<Long, Integer> required, String actor) {
        query("delete from " + owner.table + "_staffing where " + owner.column + " = :id").setParameter("id", id).executeUpdate();
        if (required.isEmpty()) return;
        query("insert into " + owner.table + "_staffing (" + owner.column + ", instrument_id, required_count, insert_by) "
            + "select :id, wanted.instrument_id, wanted.required_count, :actor "
            + "from unnest(cast(string_to_array(:instruments, ',') as bigint[]), cast(string_to_array(:counts, ',') as integer[])) as wanted(instrument_id, required_count)")
            .setParameter("id", id).setParameter("actor", actor)
            .setParameter("instruments", csv(required.keySet(), Function.identity()))
            .setParameter("counts", csv(required.values(), Function.identity()))
            .executeUpdate();
    }

    /** Copies mode, criteria and staffing of the series on its occurrences. */
    public void copySeries(Long seriesId, Collection<Long> eventIds, String actor) {
        query("update calendar_event e set convocation_mode = s.convocation_mode, convocation_version = e.convocation_version + 1 "
            + "from calendar_event_series s where s.id = :series and e.id in (:events)")
            .setParameter("series", seriesId).setParameter("events", eventIds).executeUpdate();
        query("""
            update calendar_event_convocation_rule r set deleted = true, edit_by = :actor, edit_date = current_timestamp
            where r.event_id in (:events) and r.deleted = false and not exists (
                select 1 from calendar_event_series_convocation_rule s
                where s.series_id = :series and s.deleted = false and s.rule_type = r.rule_type
                  and s.instrument_id is not distinct from r.instrument_id and s.user_id is not distinct from r.user_id
            )
            """).setParameter("series", seriesId).setParameter("events", eventIds).setParameter("actor", actor).executeUpdate();
        query("""
            insert into calendar_event_convocation_rule (event_id, rule_type, instrument_id, user_id, insert_by, edit_by)
            select e.id, s.rule_type, s.instrument_id, s.user_id, :actor, :actor
            from calendar_event e join calendar_event_series_convocation_rule s on s.series_id = :series and s.deleted = false
            where e.id in (:events) and not exists (
                select 1 from calendar_event_convocation_rule r
                where r.event_id = e.id and r.deleted = false and r.rule_type = s.rule_type
                  and r.instrument_id is not distinct from s.instrument_id and r.user_id is not distinct from s.user_id
            )
            """).setParameter("series", seriesId).setParameter("events", eventIds).setParameter("actor", actor).executeUpdate();
        query("delete from calendar_event_staffing where event_id in (:events)").setParameter("events", eventIds).executeUpdate();
        query("""
            insert into calendar_event_staffing (event_id, instrument_id, required_count, insert_by)
            select e.id, s.instrument_id, s.required_count, :actor
            from calendar_event e join calendar_event_series_staffing s on s.series_id = :series
            where e.id in (:events)
            """).setParameter("series", seriesId).setParameter("events", eventIds).setParameter("actor", actor).executeUpdate();
    }

    /** Whether the series has a selective mode, criteria or staffing to copy on its occurrences. */
    public boolean seriesConfigured(Long seriesId) {
        return !query(configured(Owner.SERIES)).setParameter("ids", List.of(seriesId)).getResultList().isEmpty();
    }

    /** Whether one of the events has a selective mode, criteria or staffing. */
    public boolean eventsConfigured(Collection<Long> eventIds) {
        return !query(configured(Owner.EVENT)).setParameter("ids", eventIds).getResultList().isEmpty();
    }

    private static String configured(Owner owner) {
        return "select 1 from " + owner.table + " o where o.id in (:ids) and (o.convocation_mode <> 'ALL' "
            + "or exists (select 1 from " + owner.table + "_convocation_rule r where r." + owner.column + " = o.id and r.deleted = false) "
            + "or exists (select 1 from " + owner.table + "_staffing s where s." + owner.column + " = o.id)) limit 1";
    }

    // ---- Invitees --------------------------------------------------------------------------------------------------

    /** The invitees still in the tenant, in the order of the ensemble and then by name. */
    public List<InviteeRow> invitees(Long eventId) {
        return rows(query("""
            select v.user_id as user_id, i.id as instrument_id, i.name as instrument_name, v.instrument_overridden as overridden, v.origin as origin,
                   v.invited_at as invited_at, v.notified_at as notified_at
            from calendar_event_invitee v
            join app_user u on u.id = v.user_id and u.deleted = false
            left join instrument i on i.id = v.instrument_id and i.deleted = false
            where v.event_id = :event and v.deleted = false
            order by i.ensemble_position nulls last, i.name nulls last, u.name, u.last_name, u.id
            """).setParameter("event", eventId))
            .stream()
            .map(row -> new InviteeRow(id(row[0]), id(row[1]), (String) row[2], Boolean.TRUE.equals(row[3]), InviteeOrigin.valueOf((String) row[4]),
                instant(row[5]), instant(row[6])))
            .toList();
    }

    /** Answers and presences of an event by user, whoever gave them. */
    public Map<Long, Response> responses(Long eventId) {
        Map<Long, Response> result = new HashMap<>();
        for (Object[] row : rows(query("""
            select coalesce(a.user_id, p.user_id) as user_id, a.availability as availability, a.response_date as response_date, p.user_id is not null as present
            from (select user_id, availability, response_date from calendar_event_availability where event_id = :event and deleted = false) a
            full join (select user_id from calendar_event_presence where event_id = :event and deleted = false) p on p.user_id = a.user_id
            """).setParameter("event", eventId)))
            result.put(id(row[0]), new Response(row[1] == null ? null : Availability.valueOf((String) row[1]), instant(row[2]), Boolean.TRUE.equals(row[3])));
        return result;
    }

    /**
     * Removes the invitees that are not in {@code kept}, with their pending reminders, and returns whom to tell: who had
     * been told of the convocation to an event that can still be seen.
     */
    public List<PersonalNotice> keepOnly(Collection<Long> eventIds, Collection<Long> kept, String actor) {
        String removed = "v.event_id in (:events) and v.deleted = false and v.user_id <> all(cast(string_to_array(:kept, ',') as bigint[]))";
        String keptIds = csv(kept, Function.identity());
        List<PersonalNotice> notices = notices("v.notified_at is not null and " + removed, query -> query.setParameter("events", eventIds).setParameter("kept", keptIds));
        query("delete from push_reminders r using calendar_event_invitee v, app_user u where " + removed
            + " and u.id = v.user_id and r.event_id = v.event_id and r.user_id = u.keycloak_id and r.deleted = false and r.status = 'PENDING'")
            .setParameter("events", eventIds).setParameter("kept", keptIds).executeUpdate();
        query("update calendar_event_invitee v set deleted = true, edit_by = :actor, edit_date = current_timestamp where " + removed)
            .setParameter("events", eventIds).setParameter("kept", keptIds).setParameter("actor", actor).executeUpdate();
        return notices;
    }

    /**
     * Drops the list of events that address the whole association again. Nobody is told and no reminder is cancelled,
     * because these people are still expected.
     */
    public void clearInvitees(Collection<Long> eventIds, String actor) {
        query("update calendar_event_invitee set deleted = true, edit_by = :actor, edit_date = current_timestamp where event_id in (:events) and deleted = false")
            .setParameter("events", eventIds).setParameter("actor", actor).executeUpdate();
    }

    /**
     * Invites the resolved people to every event: who is already invited keeps the row, with the instrument chosen by a
     * manager or the one calculated again. With {@code notify}, whoever is about to be told is recorded as such at once:
     * a second write of each new row would double the time of a long series. Returns the new invitations.
     */
    public int invite(Collection<Long> eventIds, List<ResolvedInvitee> resolved, boolean notify, String actor) {
        if (resolved.isEmpty()) return 0;
        String people = "unnest(cast(string_to_array(:users, ',') as bigint[]), cast(string_to_array(:instruments, ',', '') as bigint[]), "
            + "string_to_array(:origins, ',')) as person(user_id, instrument_id, origin)";
        bindPeople(query("update calendar_event_invitee v set origin = person.origin, "
            + "instrument_id = case when v.instrument_overridden then v.instrument_id else person.instrument_id end, edit_by = :actor, edit_date = current_timestamp "
            + "from " + people + " where v.event_id in (:events) and v.deleted = false and v.user_id = person.user_id "
            + "and (v.origin <> person.origin or not v.instrument_overridden and v.instrument_id is distinct from person.instrument_id)"), eventIds, resolved, actor)
            .executeUpdate();
        return bindPeople(query("insert into calendar_event_invitee (event_id, user_id, instrument_id, origin, invited_at, notified_at, invited_by, insert_by, edit_by) "
            + "select e.id, person.user_id, person.instrument_id, person.origin, current_timestamp, " + (notify ? "case when " + NOTIFIABLE + " then current_timestamp end" : "null")
            + ", :actor, :actor, :actor "
            + "from calendar_event e cross join " + people + " where e.id in (:events) and not exists ("
            + "select 1 from calendar_event_invitee v where v.event_id = e.id and v.user_id = person.user_id and v.deleted = false)"), eventIds, resolved, actor)
            .executeUpdate();
    }

    private static Query bindPeople(Query query, Collection<Long> eventIds, List<ResolvedInvitee> resolved, String actor) {
        return query.setParameter("events", eventIds).setParameter("actor", actor)
            .setParameter("users", csv(resolved, ResolvedInvitee::userId))
            .setParameter("instruments", csv(resolved, ResolvedInvitee::instrumentId))
            .setParameter("origins", resolved.stream().map(row -> row.origin().name()).collect(Collectors.joining(",")));
    }

    /** Changes the instrument of an invitee; {@code overridden} false gives it back to the criteria. Zero rows: not invited. */
    public int setInstrument(Long eventId, Long userId, Long instrumentId, boolean overridden, String actor) {
        return query("update calendar_event_invitee set instrument_id = cast(nullif(:instrument, '') as bigint), instrument_overridden = :overridden, "
            + "edit_by = :actor, edit_date = current_timestamp where event_id = :event and user_id = :user and deleted = false")
            .setParameter("instrument", text(instrumentId)).setParameter("overridden", overridden).setParameter("actor", actor)
            .setParameter("event", eventId).setParameter("user", userId).executeUpdate();
    }

    /** Who is invited to an event that can be seen and has not been told before this transaction, whose instant is {@code current_timestamp}. */
    public List<PersonalNotice> pendingNotices(Collection<Long> eventIds) {
        return notices("(v.notified_at is null or v.notified_at = current_timestamp) and v.deleted = false and v.event_id in (:events)", query -> query.setParameter("events", eventIds));
    }

    /** Records that the invitees of the events that can be seen have been told. */
    public void markNotified(Collection<Long> eventIds) {
        query("update calendar_event_invitee v set notified_at = current_timestamp from calendar_event e "
            + "where e.id = v.event_id and v.event_id in (:events) and v.deleted = false and v.notified_at is null and " + NOTIFIABLE)
            .setParameter("events", eventIds).executeUpdate();
    }

    /** An event back in draft is hidden from its invitees: its next publication tells them again. */
    public void forgetNotifiedDrafts(Collection<Long> eventIds) {
        query("update calendar_event_invitee v set notified_at = null from calendar_event e "
            + "where e.id = v.event_id and v.event_id in (:events) and v.deleted = false and v.notified_at is not null and e.state = 'DRAFT'")
            .setParameter("events", eventIds).executeUpdate();
    }

    private List<PersonalNotice> notices(String condition, Function<Query, Query> parameters) {
        return rows(parameters.apply(query("select u.keycloak_id as keycloak_id, count(*) as events, min(v.event_id) as event_id, min(i.name) as instrument_name, "
            + "max(v.invited_at) as invited_at from calendar_event_invitee v join calendar_event e on e.id = v.event_id "
            + "join app_user u on u.id = v.user_id left join instrument i on i.id = v.instrument_id and i.deleted = false "
            + "where " + condition + " and " + NOTIFIABLE + " and " + ACTIVE_USER + " group by u.keycloak_id order by u.keycloak_id")))
            .stream()
            .map(row -> new PersonalNotice((String) row[0], ((Number) row[1]).intValue(), id(row[2]), (String) row[3], instant(row[4])))
            .toList();
    }

    // ---- Reads of the other areas ----------------------------------------------------------------------------------

    /** The invitations of one person among the events, by event. */
    public Map<Long, OwnInvitation> ownInvitations(Collection<Long> eventIds, String keycloakId) {
        if (eventIds.isEmpty() || keycloakId == null) return Map.of();
        Map<Long, OwnInvitation> result = new HashMap<>();
        for (Object[] row : rows(query("""
            select v.event_id as event_id, i.id as instrument_id, i.name as instrument_name
            from calendar_event_invitee v
            join app_user u on u.id = v.user_id and u.deleted = false and u.active = true
            left join instrument i on i.id = v.instrument_id and i.deleted = false
            where v.event_id in (:events) and v.deleted = false and u.keycloak_id = :subject
            """).setParameter("events", eventIds).setParameter("subject", keycloakId)))
            result.put(id(row[0]), new OwnInvitation(id(row[1]), (String) row[2]));
        return result;
    }

    /** The active invitees of an event, read when a notification for them is delivered. */
    public List<String> activeInvitees(Long eventId) {
        return query("select u.keycloak_id from calendar_event_invitee v join app_user u on u.id = v.user_id where v.event_id = :event and v.deleted = false and "
            + ACTIVE_USER + " order by u.id").setParameter("event", eventId).getResultList().stream().map(String.class::cast).toList();
    }

    /** Who said they are coming and can see the event in the given state: they follow its changes even without an invitation. */
    public List<String> available(Long eventId, boolean external) {
        return query("select u.keycloak_id from calendar_event_availability a join app_user u on u.id = a.user_id "
            + "where a.event_id = :event and a.deleted = false and a.availability = 'AVAILABLE' and " + ACTIVE_USER
            + " and exists (select 1 from app_user_role r where r.user_id = u.id and r.deleted = false "
            + "and (r.role = 'ROLE_USER' or :external and r.role = 'ROLE_USER_EXTERNAL')) order by u.id")
            .setParameter("event", eventId).setParameter("external", external).getResultList().stream().map(String.class::cast).toList();
    }

    /**
     * Whether the person was taken off the invitees of a selective event and has not answered since. Their earlier answer
     * stays, but nobody expects them any more: a reminder planned again from it must not leave.
     */
    public boolean uninvited(Long eventId, String keycloakId) {
        return !query("""
            select 1 from calendar_event e
            join app_user u on u.keycloak_id = :subject
            where e.id = :event and e.convocation_mode = 'SELECTED'
              and not exists (select 1 from calendar_event_invitee v where v.event_id = e.id and v.user_id = u.id and v.deleted = false)
              and exists (
                  select 1 from calendar_event_invitee v where v.event_id = e.id and v.user_id = u.id and v.deleted = true
                    and not exists (
                        select 1 from calendar_event_availability a
                        where a.event_id = e.id and a.user_id = u.id and a.deleted = false and a.response_date > v.edit_date
                    )
              )
            """).setParameter("event", eventId).setParameter("subject", keycloakId).getResultList().isEmpty();
    }

    /**
     * The events of the window whose staffing is not covered by the people available, nearest first. An expected person
     * counts once: for the instrument of their invitation, or for the first of their profile that the staffing asks for.
     */
    public List<StaffingGap> staffingGaps(Date from, Date to) {
        return rows(query("""
            with staffed as (
                select e.id, e.name, e.start_date, e.state, e.convocation_mode
                from calendar_event e
                where e.deleted = false and coalesce(e.series_excluded, false) = false and e.state in ('COMPLETE', 'PUBLIC')
                  and e.start_date >= :from and e.start_date <= :to
                  and exists (select 1 from calendar_event_staffing s where s.event_id = e.id)
            ),
            counted as (
                select e.id as event_id,
                       case when e.convocation_mode = 'SELECTED' then v.instrument_id else (
                           select ui.instrument_id from user_instrument ui
                           join calendar_event_staffing s on s.event_id = e.id and s.instrument_id = ui.instrument_id
                           where ui.user_id = u.id and ui.deleted = false
                           order by ui.display_order limit 1
                       ) end as instrument_id
                from staffed e
                join calendar_event_availability a on a.event_id = e.id and a.deleted = false and a.availability = 'AVAILABLE'
                join app_user u on u.id = a.user_id and u.deleted = false and u.active = true
                left join calendar_event_invitee v on v.event_id = e.id and v.user_id = u.id and v.deleted = false
                where case when e.convocation_mode = 'SELECTED' then v.id is not null else exists (
                    select 1 from app_user_role r where r.user_id = u.id and r.deleted = false
                      and (r.role = 'ROLE_USER' or e.state = 'PUBLIC' and r.role = 'ROLE_USER_EXTERNAL')
                ) end
            ),
            available as (select event_id, instrument_id, count(*) as people from counted group by event_id, instrument_id)
            select e.id as event_id, e.name as event_name, e.start_date as start_date,
                   sum(greatest(0, s.required_count - coalesce(a.people, 0))) as missing
            from staffed e
            join calendar_event_staffing s on s.event_id = e.id
            join instrument i on i.id = s.instrument_id and i.deleted = false
            left join available a on a.event_id = e.id and a.instrument_id = s.instrument_id
            group by e.id, e.name, e.start_date
            having sum(greatest(0, s.required_count - coalesce(a.people, 0))) > 0
            order by e.start_date, e.id
            """).setParameter("from", from).setParameter("to", to))
            .stream()
            .map(row -> new StaffingGap(id(row[0]), (String) row[1], Date.from(instant(row[2])), ((Number) row[3]).intValue()))
            .toList();
    }

    /** Answers, active invitees and staffing of many events, with one query whatever their number. */
    public Map<Long, EventPeople> people(Collection<Long> eventIds) {
        Map<Long, EventPeople> result = new HashMap<>();
        if (eventIds.isEmpty()) return result;
        for (Object[] row : rows(query("""
            select 'ANSWER' as kind, a.event_id as event_id, u.keycloak_id as subject, u.id as user_id, cast(null as bigint) as instrument_id,
                   a.availability as label, 0 as amount, 0 as position
            from calendar_event_availability a join app_user u on u.id = a.user_id
            where a.event_id in (:events) and a.deleted = false and u.keycloak_id is not null
            union all
            select 'INVITEE', v.event_id, u.keycloak_id, u.id, i.id, null, 0, 0
            from calendar_event_invitee v
            join calendar_event e on e.id = v.event_id and e.convocation_mode = 'SELECTED'
            join app_user u on u.id = v.user_id and u.deleted = false and u.active = true
            left join instrument i on i.id = v.instrument_id and i.deleted = false
            where v.event_id in (:events) and v.deleted = false and u.keycloak_id is not null
            union all
            select 'STAFFING', s.event_id, null, null, s.instrument_id, i.name, s.required_count, coalesce(i.ensemble_position, 2147483647)
            from calendar_event_staffing s join instrument i on i.id = s.instrument_id and i.deleted = false
            where s.event_id in (:events)
            order by kind, event_id, position, label, user_id
            """).setParameter("events", eventIds))) {
            EventPeople event = result.computeIfAbsent(id(row[1]), key -> new EventPeople());
            switch ((String) row[0]) {
                case "ANSWER" -> event.answers().put((String) row[2], Availability.valueOf((String) row[5]));
                case "INVITEE" -> event.invitees().put((String) row[2], new EventPeople.Invitation(id(row[3]), id(row[4])));
                default -> event.staffing().add(new StaffingRequirement(id(row[4]), (String) row[5], ((Number) row[6]).intValue()));
            }
        }
        return result;
    }

    /** Erases what the convocations know of a person: their invitations, removed ones included, and the rules naming them. */
    public int erase(Long userId) {
        int erased = 0;
        for (String table : List.of("calendar_event_invitee", "calendar_event_convocation_rule", "calendar_event_series_convocation_rule"))
            erased += query("delete from " + table + " where user_id = :user").setParameter("user", userId).executeUpdate();
        return erased;
    }

    // ---- Helpers ---------------------------------------------------------------------------------------------------

    private Query query(String sql) {
        return entityManager.createNativeQuery(sql);
    }

    @SuppressWarnings("unchecked")
    private static List<Object[]> rows(Query query) {
        return new ArrayList<>((List<Object[]>) query.getResultList());
    }

    /** One element per row, empty for a missing identifier: {@code string_to_array(…, ',', '')} reads it as null. */
    private static <T> String csv(Collection<T> rows, Function<T, ?> value) {
        return rows.stream().map(value).map(element -> element == null ? "" : element.toString()).collect(Collectors.joining(","));
    }

    /** An optional number as text: PostgreSQL cannot infer the type of a null parameter. */
    private static String text(Long value) {
        return value == null ? "" : value.toString();
    }

    private static Long id(Object value) {
        return value == null ? null : ((Number) value).longValue();
    }

    private static Instant instant(Object value) {
        return switch (value) {
            case null -> null;
            case Instant instant -> instant;
            case OffsetDateTime offset -> offset.toInstant();
            case ZonedDateTime zoned -> zoned.toInstant();
            case Timestamp timestamp -> timestamp.toInstant();
            default -> throw new IllegalStateException("Unsupported timestamp type: " + value.getClass().getName());
        };
    }
}
