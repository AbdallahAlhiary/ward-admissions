package io.github.abdallahalhiary.wardadmissions.auth.application;

/**
 * @param clientAddress the caller's IP address as established by the server (proxy-verified or the socket address),
 *     never a header value the client chose
 */
public record LoginAttempt(String username, String password, String clientAddress) {

    @Override
    public String toString() {
        return "LoginAttempt[" + clientAddress + "]"; // never print the password or the typed username
    }
}
