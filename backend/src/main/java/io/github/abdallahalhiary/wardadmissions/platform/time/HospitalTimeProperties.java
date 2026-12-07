package io.github.abdallahalhiary.wardadmissions.platform.time;

import java.time.ZoneId;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code ward-admissions.hospital.zone}: the hospital's time zone as an IANA id (default {@code Asia/Amman}). An unknown
 * id stops the application at startup rather than silently falling back to UTC.
 */
@ConfigurationProperties("ward-admissions.hospital")
public record HospitalTimeProperties(
        @DefaultValue("Asia/Amman") ZoneId zone) {}
