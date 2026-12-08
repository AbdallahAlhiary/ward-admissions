package io.github.abdallahalhiary.wardadmissions.auth.application;

/** One-way password hashing. Implemented with Spring Security's delegating encoder (bcrypt). */
public interface PasswordHasher {

    String hash(String password);

    boolean matches(String password, String hash);

    /**
     * A valid hash of a random secret, checked when the username is unknown so that the response takes as long as for
     * a real account.
     */
    String unusableHash();
}
