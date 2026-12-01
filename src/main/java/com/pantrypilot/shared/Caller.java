package com.pantrypilot.shared;

import org.springframework.http.HttpStatus;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.server.ResponseStatusException;

/**
 * Who is making the current request.
 *
 * <p>When login is on, the core module's security filter stores the signed-in
 * user's id on the request. A user id sent in a JSON body must then match it.
 * When login is off (tests, local experiments) the id from the body is trusted.
 */
public final class Caller {

    /** Request attribute holding the signed-in user's id as a {@code Long}. */
    public static final String ATTRIBUTE = "pantrypilot.userId";

    private Caller() {
    }

    /**
     * @param claimed the user id the client sent, may be null when login is on
     * @return the id to act as
     * @throws ResponseStatusException 403 when the claimed id is someone else's,
     *         400 when there is no id at all
     */
    public static long resolve(Long claimed) {
        Long signedIn = signedIn();
        if (signedIn != null) {
            if (claimed != null && !claimed.equals(signedIn)) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You can only act as the signed-in user");
            }
            return signedIn;
        }
        if (claimed == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "userId is required");
        }
        return claimed;
    }

    /** The signed-in user's id, or null when login is off or there is no request. */
    public static Long signedIn() {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes == null) {
            return null;
        }
        Object id = attributes.getAttribute(ATTRIBUTE, RequestAttributes.SCOPE_REQUEST);
        return id instanceof Long l ? l : null;
    }
}
