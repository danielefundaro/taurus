package com.fundaro.zodiac.taurus.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.ConfigurationPropertiesAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;

/** I limiti delle statistiche sono verificati all'avvio: un periodo più lungo della storia leggibile non parte. */
class AttendanceStatisticsPropertiesValidationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(ConfigurationPropertiesAutoConfiguration.class))
        .withUserConfiguration(PropertiesConfiguration.class);

    @Test
    void theDefaultLimitsAreTheOnesOfTheSpecification() {
        contextRunner.run(context -> {
            assertThat(context).hasNotFailed();
            ApplicationProperties.AttendanceStatisticsProperties limits = context.getBean(ApplicationProperties.class).getAttendanceStatistics();
            assertThat(limits.getMaxPeriodMonths()).isEqualTo(12);
            assertThat(limits.getMaxHistoryMonths()).isEqualTo(36);
        });
    }

    @Test
    void aPeriodLongerThanTheHistoryStopsTheStartup() {
        contextRunner
            .withPropertyValues("application.attendance-statistics.max-period-months=13", "application.attendance-statistics.max-history-months=12")
            .run(context -> {
                assertThat(context).hasFailed();
                assertThat(context.getStartupFailure()).rootCause().hasMessageContaining("max-period-months must not exceed max-history-months");
            });
        contextRunner
            .withPropertyValues("application.attendance-statistics.max-period-months=12", "application.attendance-statistics.max-history-months=12")
            .run(context -> assertThat(context).hasNotFailed());
    }

    @Test
    void limitsOutsideTheirDomainStopTheStartup() {
        contextRunner.withPropertyValues("application.attendance-statistics.max-period-months=0").run(context -> assertThat(context).hasFailed());
        contextRunner.withPropertyValues("application.attendance-statistics.max-history-months=121").run(context -> assertThat(context).hasFailed());
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(ApplicationProperties.class)
    static class PropertiesConfiguration {}
}
