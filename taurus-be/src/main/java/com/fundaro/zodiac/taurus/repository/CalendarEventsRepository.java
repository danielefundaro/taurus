package com.fundaro.zodiac.taurus.repository;

import com.fundaro.zodiac.taurus.domain.CalendarEvents;
import com.fundaro.zodiac.taurus.domain.enumeration.StateEnum;
import com.fundaro.zodiac.taurus.repository.projection.CalendarAttentionProjection;
import com.fundaro.zodiac.taurus.repository.projection.CalendarResponseProjection;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.Date;
import java.util.List;

public interface CalendarEventsRepository extends CatalogRepository<CalendarEvents> {
    /**
     * Events ended in the window with an amount still to collect or to pay, by the rule of
     * {@code FinanceService.economicStatus}: fee minus incomes, costs minus expenses. With {@code deduplicate} the
     * events already counted by the follow-up of the preparation are left out: ended after {@code followUpFrom}, with a
     * plan that requires the economic closure and no "no movements expected" confirmation.
     */
    String OPEN_POSITIONS = """
        select positions.event_id, positions.event_name, positions.end_date, positions.remaining_income, positions.remaining_expense
        from (
            select e.id as event_id,
                   e.name as event_name,
                   e.end_date as end_date,
                   coalesce(e.fee, 0) - coalesce((
                       select sum(m_in.amount) from financial_movement m_in
                       where m_in.event_id = e.id and m_in.deleted = false and m_in.direction = 'INCOME'
                   ), 0) as remaining_income,
                   coalesce((
                       select sum(c.amount) from calendar_event_cost c
                       where c.event_id = e.id and c.deleted = false
                   ), 0) - coalesce((
                       select sum(m_out.amount) from financial_movement m_out
                       where m_out.event_id = e.id and m_out.deleted = false and m_out.direction = 'EXPENSE'
                   ), 0) as remaining_expense
            from calendar_event e
            where e.deleted = false
              and coalesce(e.series_excluded, false) = false
              and e.end_date < :now
              and e.end_date >= :from
              and not (:deduplicate and e.end_date >= :followUpFrom and exists (
                  select 1 from calendar_event_preparation p
                  where p.event_id = e.id
                    and p.deleted = false
                    and p.financial_closure_required = true
                    and p.no_movements_confirmation_hash is null
              ))
        ) positions
        where positions.remaining_income > 0 or positions.remaining_expense > 0
        """;

    /** The rows of {@link #OPEN_POSITIONS}, oldest end first: event id, name, end, amount to collect, amount to pay. */
    @Query(nativeQuery = true, value = OPEN_POSITIONS + " order by positions.end_date asc, positions.event_id asc")
    List<Object[]> findOpenPositions(
        @Param("now") Date now,
        @Param("from") Date from,
        @Param("followUpFrom") Date followUpFrom,
        @Param("deduplicate") boolean deduplicate
    );

    List<CalendarEvents> findAllBySeries_IdOrderByOriginalStartDateAsc(Long seriesId);

    @Query("""
        select distinct e from CalendarEvents e
        join fetch e.availabilities availability
        join fetch availability.user user
        where e.deleted = false
          and e.startDate > :now
          and user.keycloakId = :userId
          and availability.availability = :availability
        """)
    List<CalendarEvents> findFutureAvailableForUser(
        @Param("userId") String userId,
        @Param("now") Date now,
        @Param("availability") com.fundaro.zodiac.taurus.domain.CalendarEventAvailability.Availability availability
    );

    @Query("""
        select count(e.id) as eventCount, min(e.startDate) as earliestStartDate
        from CalendarEvents e
        where e.deleted = false
          and (e.seriesExcluded = false or e.seriesExcluded is null)
          and e.state in :states
          and e.startDate >= :from
          and e.startDate <= :to
          and not exists (
            select availability.id from CalendarEvents candidate
            join candidate.availabilities availability
            where candidate.id = e.id
              and availability.user.keycloakId = :userId
          )
        """)
    CalendarAttentionProjection summarizeMissingAvailability(
        @Param("userId") String userId,
        @Param("states") Collection<StateEnum> states,
        @Param("from") Date from,
        @Param("to") Date to
    );

    @Query("""
        select e.id as eventId, e.name as eventName, e.startDate as startDate, e.state as state,
               count(distinct availability.user.keycloakId) as responseCount
        from CalendarEvents e
        left join e.availabilities availability on availability.user.keycloakId in :expectedUserIds
        where e.deleted = false
          and (e.seriesExcluded = false or e.seriesExcluded is null)
          and e.state = :state
          and e.startDate >= :from
          and e.startDate <= :to
        group by e.id, e.name, e.startDate, e.state
        order by e.startDate asc, e.id asc
        """)
    List<CalendarResponseProjection> summarizeResponses(
        @Param("state") StateEnum state,
        @Param("expectedUserIds") Collection<String> expectedUserIds,
        @Param("from") Date from,
        @Param("to") Date to
    );

    /** The events where the user is among the present ones: the shares of a member come from these. */
    @Query("""
        select distinct e from CalendarEvents e
        join e.presences presence
        where e.deleted = false
          and (e.seriesExcluded = false or e.seriesExcluded is null)
          and presence.user.id = :userId
        """)
    List<CalendarEvents> findAllWithPresentUser(@Param("userId") Long userId);

    /** The events with at least one present user: the members with shares come from these. */
    @Query("""
        select distinct e from CalendarEvents e
        join e.presences presence
        where e.deleted = false
          and (e.seriesExcluded = false or e.seriesExcluded is null)
        """)
    List<CalendarEvents> findAllWithPresences();

    /** How many events with present users start in the period: a version of the shares parameters may apply to them. */
    @Query("""
        select count(distinct e.id) from CalendarEvents e
        join e.presences presence
        where e.deleted = false
          and (e.seriesExcluded = false or e.seriesExcluded is null)
          and e.startDate >= :from
          and e.startDate < :to
        """)
    long countWithPresencesBetween(@Param("from") Date from, @Param("to") Date to);
}
