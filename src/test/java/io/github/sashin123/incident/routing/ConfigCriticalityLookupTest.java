package io.github.sashin123.incident.routing;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigCriticalityLookupTest {

    @Test
    void lookupForConfiguredHostReturnsConfiguredCriticality() {
        // given
        ConfigCriticalityLookup lookup = new ConfigCriticalityLookup(Map.of(
                "web-01", Criticality.HIGH,
                "db-01", Criticality.LOW
        ));

        // when
        Criticality actual = lookup.lookup("web-01");

        // then
        assertEquals(Criticality.HIGH, actual);
    }

    @Test
    void lookupForUnconfiguredHostReturnsMedium() {
        // given
        ConfigCriticalityLookup lookup = new ConfigCriticalityLookup(Map.of(
                "web-01", Criticality.HIGH
        ));

        // when
        Criticality actual = lookup.lookup("unknown-host");

        // then
        assertEquals(Criticality.MEDIUM, actual);
    }

    @Test
    void lookupForUnconfiguredHostLogsWarning() {
        // given
        ConfigCriticalityLookup lookup = new ConfigCriticalityLookup(Map.of(
                "web-01", Criticality.HIGH
        ));
        Logger logger = (Logger) LoggerFactory.getLogger(ConfigCriticalityLookup.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);

        try {
            // when
            lookup.lookup("unknown-host");

            // then
            assertEquals(1, appender.list.size());
            ILoggingEvent event = appender.list.getFirst();
            assertEquals(Level.WARN, event.getLevel());
            assertEquals("No criticality configured for host 'unknown-host'; defaulting to MEDIUM", event.getFormattedMessage());
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    @Test
    void lookupForConfiguredHostDoesNotLogWarning() {
        // given
        ConfigCriticalityLookup lookup = new ConfigCriticalityLookup(Map.of(
                "web-01", Criticality.HIGH
        ));
        Logger logger = (Logger) LoggerFactory.getLogger(ConfigCriticalityLookup.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);

        try {
            // when
            lookup.lookup("web-01");

            // then
            assertTrue(appender.list.isEmpty());
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    @Test
    void lookupIgnoresOverwriteToCallerMapAfterConstruction() {
        // given
        Map<String, Criticality> hostCriticalities = new HashMap<>();
        hostCriticalities.put("web-01", Criticality.HIGH);
        ConfigCriticalityLookup lookup = new ConfigCriticalityLookup(hostCriticalities);
        hostCriticalities.put("web-01", Criticality.LOW);

        // when
        Criticality actual = lookup.lookup("web-01");

        // then
        assertEquals(Criticality.HIGH, actual);
    }

    @Test
    void lookupIgnoresAdditionToCallerMapAfterConstruction() {
        // given
        Map<String, Criticality> hostCriticalities = new HashMap<>();
        hostCriticalities.put("web-01", Criticality.HIGH);
        ConfigCriticalityLookup lookup = new ConfigCriticalityLookup(hostCriticalities);
        hostCriticalities.put("web-02", Criticality.HIGH);

        // when
        Criticality actual = lookup.lookup("web-02");

        // then
        assertEquals(Criticality.MEDIUM, actual);
    }
}
