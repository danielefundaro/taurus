package com.fundaro.zodiac.taurus.service.convocation;

import com.fundaro.zodiac.taurus.domain.Users;
import com.fundaro.zodiac.taurus.repository.convocation.ConvocationRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Erases the convocations of a person who leaves with their data: the invitations, removed ones included, and the
 * criteria that name them. The events keep their answers and presences, anonymized with the profile.
 */
@Component
public class ConvocationErasure {
    private static final Logger LOG = LoggerFactory.getLogger(ConvocationErasure.class);

    private final ConvocationRepository repository;

    public ConvocationErasure(ConvocationRepository repository) {
        this.repository = repository;
    }

    public void erase(Users user) {
        int erased = repository.erase(user.getId());
        if (erased > 0) LOG.info("Erased the convocations of user {}: {} rows", user.getId(), erased);
    }
}
