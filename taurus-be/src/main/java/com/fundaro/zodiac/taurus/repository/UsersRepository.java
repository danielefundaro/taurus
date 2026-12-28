package com.fundaro.zodiac.taurus.repository;

import com.fundaro.zodiac.taurus.domain.Users;
import com.fundaro.zodiac.taurus.domain.enumeration.RoleEnum;
import com.fundaro.zodiac.taurus.repository.projection.UserRoleProjection;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface UsersRepository extends CatalogRepository<Users> {
    Optional<Users> findByKeycloakIdAndDeletedFalse(String keycloakId);

    List<Users> findAllByKeycloakIdIn(Collection<String> keycloakIds);

    /**
     * Quanti utenti hanno assegnato ciascuno degli strumenti indicati.
     * Restituisce una riga per strumento con almeno un utente: gli strumenti
     * senza utenti non compaiono, e il chiamante li tratta come zero.
     */
    @Query("""
        select i.id, count(u.id) from Users u
        join u.instruments i
        where u.deleted = false
          and i.id in :instrumentIds
        group by i.id
        """)
    List<Object[]> countUsersByInstrumentIds(@Param("instrumentIds") Collection<Long> instrumentIds);

    @Query("""
        select distinct u.keycloakId from Users u
        join u.roles role
        where u.deleted = false
          and u.active = true
          and u.keycloakId is not null
          and role in :roles
        """)
    List<String> findActiveKeycloakIdsByRolesIn(@Param("roles") Collection<RoleEnum> roles);

    @Query("""
        select distinct u.keycloakId from Users u
        where u.deleted = false
          and u.active = true
          and u.keycloakId is not null
        """)
    List<String> findAllActiveKeycloakIds();

    @Query("""
        select distinct u.keycloakId as keycloakId, role as role from Users u
        join u.roles role
        where u.deleted = false
          and u.active = true
          and u.keycloakId is not null
          and role in :roles
        """)
    List<UserRoleProjection> findActiveUserRoles(@Param("roles") Collection<RoleEnum> roles);

    /**
     * The active members with at least one role other than the given one. The membership fees pass the external role:
     * an external user is one whose only role is that one (docs/membership-fees-spec.md).
     */
    @Query("""
        select distinct u.id from Users u
        join u.roles role
        where u.deleted = false
          and u.active = true
          and role <> :excluded
        """)
    List<Long> findActiveIdsWithRoleOtherThan(@Param("excluded") RoleEnum excluded);

    /** The users not deleted, active or not, with their roles read in the same query. */
    @Query("select distinct u from Users u left join fetch u.roles where u.deleted = false")
    List<Users> findAllNotDeletedWithRoles();
}
