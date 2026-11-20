package com.fundaro.zodiac.taurus.aop.logging;

import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.AfterThrowing;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Pointcut;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import tech.jhipster.config.JHipsterConstants;

import java.lang.reflect.Array;
import java.util.Arrays;
import java.util.stream.Collectors;

/**
 * Aspect for logging execution of service and repository Spring components.
 * <p>
 * By default, it only runs with the "dev" profile.
 */
@Aspect
public class LoggingAspect {

    private final Environment env;

    public LoggingAspect(Environment env) {
        this.env = env;
    }

    /**
     * Pointcut that matches all repositories, services and Web REST endpoints.
     */
    @Pointcut(
        "within(@org.springframework.stereotype.Repository *)" +
            " || within(@org.springframework.stereotype.Service *)" +
            " || within(@org.springframework.web.bind.annotation.RestController *)"
    )
    public void springBeanPointcut() {
        // Method is empty as this is just a Pointcut, the implementations are in the advices.
    }

    /**
     * Pointcut that matches all Spring beans in the application's main packages.
     */
    @Pointcut(
        "within(com.fundaro.zodiac.taurus.repository..*)" +
            " || within(com.fundaro.zodiac.taurus.service..*)" +
            " || within(com.fundaro.zodiac.taurus.web.rest..*)"
    )
    public void applicationPackagePointcut() {
        // Method is empty as this is just a Pointcut, the implementations are in the advices.
    }

    /**
     * Pointcut that matches the beans handling the secret links of the calendar feeds and of the signatures, the codes
     * printed on the inventory labels, the confirmation codes and the personal data of the signers: their arguments and
     * results never reach the log.
     */
    @Pointcut(
        "within(com.fundaro.zodiac.taurus.service.calendarfeed..*)" +
            " || within(com.fundaro.zodiac.taurus.service.signature..*)" +
            " || within(com.fundaro.zodiac.taurus.web.rest.CalendarSubscriptionResource)" +
            " || within(com.fundaro.zodiac.taurus.web.rest.CalendarFeedResource)" +
            " || within(com.fundaro.zodiac.taurus.web.rest.AdminCalendarFeedResource)" +
            " || within(com.fundaro.zodiac.taurus.web.rest.InventoryScanResource)" +
            " || within(com.fundaro.zodiac.taurus.web.rest.SignatureLinkResource)" +
            " || within(com.fundaro.zodiac.taurus.web.rest.InventorySignatureResource)" +
            " || within(com.fundaro.zodiac.taurus.web.rest.user.UserSignatureResource)"
    )
    public void secretPointcut() {
        // Method is empty as this is just a Pointcut, the implementations are in the advices.
    }

    /**
     * Retrieves the {@link Logger} associated to the given {@link JoinPoint}.
     *
     * @param joinPoint join point we want the logger for.
     * @return {@link Logger} associated to the given {@link JoinPoint}.
     */
    private Logger logger(JoinPoint joinPoint) {
        return LoggerFactory.getLogger(joinPoint.getSignature().getDeclaringTypeName());
    }

    /**
     * Advice that logs methods throwing exceptions.
     *
     * @param joinPoint join point for advice.
     * @param e         exception.
     */
    @AfterThrowing(pointcut = "applicationPackagePointcut() && springBeanPointcut()", throwing = "e")
    public void logAfterThrowing(JoinPoint joinPoint, Throwable e) {
        if (env.acceptsProfiles(Profiles.of(JHipsterConstants.SPRING_PROFILE_DEVELOPMENT))) {
            logger(joinPoint).error(
                "Exception in {}() with cause = '{}' and exception = '{}'",
                joinPoint.getSignature().getName(),
                e.getCause() != null ? e.getCause() : "NULL",
                e.getMessage(),
                e
            );
        } else {
            logger(joinPoint).error(
                "Exception in {}() with cause = {}",
                joinPoint.getSignature().getName(),
                e.getCause() != null ? String.valueOf(e.getCause()) : "NULL"
            );
        }
    }

    /**
     * Advice that logs when a method is entered and exited.
     *
     * @param joinPoint join point for advice.
     * @return result.
     * @throws Throwable throws {@link IllegalArgumentException}.
     */
    @Around("applicationPackagePointcut() && springBeanPointcut() && !secretPointcut()")
    public Object logAround(ProceedingJoinPoint joinPoint) throws Throwable {
        Logger log = logger(joinPoint);
        if (log.isDebugEnabled()) {
            log.debug("Enter: {}() with argument[s] = {}", joinPoint.getSignature().getName(), loggableArguments(joinPoint.getArgs()));
        }
        try {
            Object result = joinPoint.proceed();
            if (log.isDebugEnabled()) {
                log.debug("Exit: {}() with result = {}", joinPoint.getSignature().getName(), loggable(result));
            }
            return result;
        } catch (IllegalArgumentException e) {
            log.error("Illegal argument: {} in {}()", loggableArguments(joinPoint.getArgs()), joinPoint.getSignature().getName());
            throw e;
        }
    }

    /**
     * A value as the log shows it. An array becomes its type and length: SLF4J would print every element, and the content
     * of a file read from the storage, tens of MB, would become a line of hundreds of millions of characters, built and
     * written while every other thread waits to log.
     */
    static Object loggable(Object value) {
        if (value == null || !value.getClass().isArray()) return value;
        return value.getClass().getComponentType().getSimpleName() + "[" + Array.getLength(value) + "]";
    }

    /** The arguments of a method as the log shows them, with each array reduced to its type and length. */
    static String loggableArguments(Object[] arguments) {
        return Arrays.stream(arguments).map(argument -> String.valueOf(loggable(argument))).collect(Collectors.joining(", ", "[", "]"));
    }
}
