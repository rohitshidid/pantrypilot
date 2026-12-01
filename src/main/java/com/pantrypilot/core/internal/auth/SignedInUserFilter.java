package com.pantrypilot.core.internal.auth;

import com.pantrypilot.shared.Caller;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Makes the signed-in user the only user a request can act as.
 *
 * <p>Every endpoint was written with a {@code userId} parameter. After the token
 * is checked, this filter fills that parameter from the token, so a client may
 * leave it out, and rejects the request if the client sent a different id.
 * It also stores the id for {@link Caller}, which covers ids sent in a JSON body.
 */
class SignedInUserFilter extends OncePerRequestFilter {

    private static final String PARAM = "userId";
    private static final Pattern USER_PATH = Pattern.compile("^/api/core/users/(\\d+)(/.*)?$");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (!(auth instanceof JwtAuthenticationToken jwt)) {
            chain.doFilter(request, response);
            return;
        }
        long userId;
        try {
            userId = Long.parseLong(jwt.getToken().getSubject());
        } catch (NumberFormatException e) {
            JsonErrors.write(response, HttpServletResponse.SC_UNAUTHORIZED, "Sign in again: the token is not valid");
            return;
        }
        String claimed = request.getParameter(PARAM);
        if (claimed != null && !claimed.equals(Long.toString(userId))) {
            JsonErrors.write(response, HttpServletResponse.SC_FORBIDDEN, "You can only act as the signed-in user");
            return;
        }
        Matcher path = USER_PATH.matcher(request.getRequestURI().substring(request.getContextPath().length()));
        if (path.matches() && !path.group(1).equals(Long.toString(userId))) {
            JsonErrors.write(response, HttpServletResponse.SC_FORBIDDEN, "You can only act as the signed-in user");
            return;
        }
        request.setAttribute(Caller.ATTRIBUTE, userId);
        chain.doFilter(new AsUser(request, Long.toString(userId)), response);
    }

    /** The request with {@code userId} always equal to the signed-in user. */
    private static final class AsUser extends HttpServletRequestWrapper {

        private final String userId;

        AsUser(HttpServletRequest request, String userId) {
            super(request);
            this.userId = userId;
        }

        @Override
        public String getParameter(String name) {
            return PARAM.equals(name) ? userId : super.getParameter(name);
        }

        @Override
        public String[] getParameterValues(String name) {
            return PARAM.equals(name) ? new String[] {userId} : super.getParameterValues(name);
        }

        @Override
        public Map<String, String[]> getParameterMap() {
            Map<String, String[]> all = new LinkedHashMap<>(super.getParameterMap());
            all.put(PARAM, new String[] {userId});
            return Collections.unmodifiableMap(all);
        }

        @Override
        public Enumeration<String> getParameterNames() {
            return Collections.enumeration(getParameterMap().keySet());
        }
    }
}
