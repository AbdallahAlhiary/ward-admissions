package io.github.abdallahalhiary.wardadmissions.platform.time;

import java.time.Clock;
import java.time.Duration;
import java.time.ZoneId;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The one clock every use case reads.
 *
 * <ul>
 *   <li>Its <b>instant</b> is what gets stored: admission, transfer, discharge and audit times are UTC instants
 *       ({@code timestamptz}), never local wall-clock times.
 *   <li>Its <b>zone</b> is the hospital's, so rules about calendar dates ("planned discharge not before today") use the
 *       hospital's date, not the server's. A server in UTC would otherwise think it is still yesterday for the first
 *       three hours of every day in Amman.
 *   <li>It <b>ticks in microseconds</b>, the precision PostgreSQL stores, so a value read back equals the value written.
 * </ul>
 *
 * Displaying a stored instant in local time is the client's job (the zone is published to it); stored values are
 * never shifted.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(HospitalTimeProperties.class)
class ClockConfiguration {

    @Bean
    Clock clock(HospitalTimeProperties properties) {
        return hospitalClock(properties.zone());
    }

    static Clock hospitalClock(ZoneId zone) {
        return Clock.tick(Clock.system(zone), Duration.ofNanos(1_000));
    }
}
