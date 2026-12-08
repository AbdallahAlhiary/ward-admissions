package io.github.abdallahalhiary.wardadmissions.platform.security;

import io.github.abdallahalhiary.wardadmissions.auth.application.PasswordHasher;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.HexFormat;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * The core's hashing port on Spring Security's delegating encoder: new hashes are {@code {bcrypt}...}, and hashes made
 * with another supported algorithm keep working. bcrypt reads at most 72 bytes; longer input is refused by the
 * password policy, and here a longer candidate simply does not match (after the same amount of work).
 */
public final class BcryptPasswordHasher implements PasswordHasher {

    private static final int BCRYPT_MAX_BYTES = 72;

    private final PasswordEncoder encoder;
    private final String unusable;

    public BcryptPasswordHasher(PasswordEncoder encoder) {
        this.encoder = encoder;
        byte[] random = new byte[24];
        new SecureRandom().nextBytes(random);
        this.unusable = encoder.encode(HexFormat.of().formatHex(random));
    }

    @Override
    public String hash(String password) {
        return encoder.encode(password);
    }

    @Override
    public boolean matches(String password, String hash) {
        if (password == null || hash == null) {
            return false;
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES) {
            encoder.matches("x", unusable);
            return false;
        }
        try {
            return encoder.matches(password, hash);
        } catch (IllegalArgumentException malformedHash) {
            return false;
        }
    }

    @Override
    public String unusableHash() {
        return unusable;
    }
}
