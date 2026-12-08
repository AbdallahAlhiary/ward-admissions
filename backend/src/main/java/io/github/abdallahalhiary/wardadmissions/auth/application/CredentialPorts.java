package io.github.abdallahalhiary.wardadmissions.auth.application;

/** The credential ports that staff administration needs (set a password, end sessions, clear throttling). */
public record CredentialPorts(
        CredentialStore credentials, PasswordHasher hasher, SessionTerminator sessions, LoginThrottle throttle) {}
