package com.fundaro.zodiac.taurus.aop.logging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.Signature;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;

class LoggingAspectTest {

    private static final String TYPE = "com.fundaro.zodiac.taurus.aop.logging.StorageProbe";

    @Test
    void logsTheTypeAndLengthOfAnArrayInsteadOfItsContent() throws Throwable {
        Logger logger = (Logger) LoggerFactory.getLogger(TYPE);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        logger.setLevel(Level.DEBUG);
        try {
            ProceedingJoinPoint joinPoint = mock(ProceedingJoinPoint.class);
            Signature signature = mock(Signature.class);
            when(joinPoint.getSignature()).thenReturn(signature);
            when(signature.getDeclaringTypeName()).thenReturn(TYPE);
            when(signature.getName()).thenReturn("read");
            when(joinPoint.getArgs()).thenReturn(new Object[] { "tenant", new byte[] { 37, 80, 68, 70 } });
            when(joinPoint.proceed()).thenReturn(new byte[] { 37, 80, 68, 70, 45 });

            Object result = new LoggingAspect(mock(Environment.class)).logAround(joinPoint);

            assertThat(result).isEqualTo(new byte[] { 37, 80, 68, 70, 45 });
            assertThat(appender.list)
                .extracting(ILoggingEvent::getFormattedMessage)
                .containsExactly("Enter: read() with argument[s] = [tenant, byte[4]]", "Exit: read() with result = byte[5]");
        } finally {
            logger.detachAppender(appender);
            logger.setLevel(null);
        }
    }

    @Test
    void leavesEveryOtherValueAsItIs() {
        assertThat(LoggingAspect.loggable(null)).isNull();
        assertThat(LoggingAspect.loggable("score.pdf")).isEqualTo("score.pdf");
        assertThat(LoggingAspect.loggable(new String[2])).isEqualTo("String[2]");
        assertThat(LoggingAspect.loggableArguments(new Object[] { 7L, null, new char[3] })).isEqualTo("[7, null, char[3]]");
    }
}
