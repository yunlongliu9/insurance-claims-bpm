package org.example.insurance.security;

import jakarta.annotation.Priority;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.Provider;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/** Credentials identify trusted calling services; do not expose service keys in a browser. */
@Provider
@Priority(Priorities.AUTHENTICATION)
public class ApiAccessFilter implements ContainerRequestFilter {

    @ConfigProperty(name = "insurance.access.client-token")
    String client;

    @ConfigProperty(name = "insurance.access.staff-token")
    String staff;

    @ConfigProperty(name = "insurance.access.engine-token")
    String engine;

    /** Compare sufficiently long configured credentials with a constant-time byte comparison. */
    private boolean matches(String supplied, String expected) {
        return (
            supplied != null &&
            expected.length() >= 32 &&
            MessageDigest.isEqual(
                supplied.getBytes(StandardCharsets.UTF_8),
                expected.getBytes(StandardCharsets.UTF_8)
            )
        );
    }

    /**
     * Select the required service role from the request path and method. Require the engine token
     * for callbacks, staff credentials for privileged operations, and client or staff credentials
     * elsewhere; reject unauthorized calls with HTTP 401.
     */
    @Override
    public void filter(ContainerRequestContext request) {
        String header = request.getHeaderString("Authorization");
        String token = header != null && header.startsWith("Bearer ") ? header.substring(7) : null;
        String path = request.getUriInfo().getPath().replaceFirst("^/", ""),
            method = request.getMethod();
        boolean internal = path.startsWith("internal/") || path.startsWith("applicants");
        boolean staffOnly =
            (path.equals("products") && !method.equals("GET")) || path.startsWith("operations/");
        boolean allowed = internal
            ? matches(token, engine)
            : staffOnly
              ? matches(token, staff)
              : matches(token, staff) || matches(token, client);
        if (!allowed) request.abortWith(
            Response.status(401)
                .header("WWW-Authenticate", "Bearer")
                .entity(Map.of("error", "A valid credential for this operation is required"))
                .build()
        );
    }
}
