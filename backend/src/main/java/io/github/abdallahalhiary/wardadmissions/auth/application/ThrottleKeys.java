package io.github.abdallahalhiary.wardadmissions.auth.application;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;

/** Sign-in throttle keys, hashed, so that whatever was typed as a username is never stored as typed. */
public record ThrottleKeys(String userAndAddress, String user, String address) {

    public static ThrottleKeys of(String username, String address) {
        return new ThrottleKeys(
                hash("user+address\n" + username + "\n" + address), userKey(username), hash("address\n" + address));
    }

    public static String userKey(String username) {
        return hash("user\n" + username.toLowerCase(Locale.ROOT));
    }

    static String hash(String text) {
        try {
            return HexFormat.of()
                    .formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available", e);
        }
    }
}
