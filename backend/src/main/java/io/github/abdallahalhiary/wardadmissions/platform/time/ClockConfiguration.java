package io.github.abdallahalhiary.wardadmissions.platform.time;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Admission dates, discharge times and audit timestamps all read the time from this clock, so tests can fix it
 * instead of depending on the machine's time.
 */
@Configuration(proxyBeanMethods = false)
class ClockConfiguration {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
