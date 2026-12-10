package io.github.abdallahalhiary.wardadmissions.platform.demo;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The public demo. Off unless the {@code demo} profile is active.
 *
 * @param password the one password of the three demo accounts, from {@code DEMO_PASSWORD}; it must pass the normal
 *     password policy. It is public by design (the sign-in page shows it), which is why demo accounts cannot change
 *     it, and why only fictional data may ever be entered into a demo deployment.
 * @param resetCron when the demo is put back to its starting state, in hospital time
 * @param minimumResetInterval how soon after one reset the demo administrator may ask for another
 * @param maximumAge how old the demo data may be when the service starts before it is reset; matches the schedule, so
 *     a service woken after sleeping through its resets starts fresh
 * @param writesPerMinute state-changing requests one client address may make per minute
 */
@ConfigurationProperties("ward-admissions.demo")
public record DemoProperties(
        boolean enabled,
        String password,
        String resetCron,
        Duration minimumResetInterval,
        Duration maximumAge,
        int writesPerMinute) {

    public DemoProperties {
        if (minimumResetInterval == null) {
            minimumResetInterval = Duration.ofMinutes(5);
        }
        if (maximumAge == null) {
            maximumAge = Duration.ofHours(6);
        }
        if (writesPerMinute <= 0) {
            writesPerMinute = 30;
        }
    }

    @Override
    public String toString() {
        return "DemoProperties[enabled=" + enabled + ", resetCron=" + resetCron + "]"; // never print the password
    }
}
