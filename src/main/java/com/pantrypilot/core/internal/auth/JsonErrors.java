package com.pantrypilot.core.internal.auth;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;

/** Security errors in the same {@code {"error": "..."}} shape as the rest of the API. */
final class JsonErrors {

    private JsonErrors() {
    }

    static void write(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write("{\"error\":\"" + message.replace("\\", "\\\\").replace("\"", "\\\"") + "\"}");
    }
}
