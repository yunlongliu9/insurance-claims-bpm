package org.example.insurance.service;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.BadRequestException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.HashMap;
import java.util.Map;
import org.eclipse.microprofile.rest.client.inject.RestClient;
import org.example.insurance.client.CibSevenClient;

@ApplicationScoped
public class ProcessService {

    @Inject
    @RestClient
    CibSevenClient client;

    /**
     * Convert validated scalar inputs to engine variable envelopes, use applicationId as the
     * business key when present, and start the configured process definition.
     */
    public Map<String, Object> start(String key, Map<String, Object> input) {
        if (input == null || input.isEmpty()) {
            throw new BadRequestException("Process variables are required");
        }
        Map<String, Object> variables = new HashMap<>();
        input.forEach((name, value) -> variables.put(name, variable(value)));
        Map<String, Object> request = new HashMap<>();
        request.put("variables", variables);
        if (input.get("applicationId") != null) request.put(
            "businessKey",
            input.get("applicationId").toString()
        );
        return client.startProcess(key, request);
    }

    /**
     * Map a supported Java scalar to its engine REST type. Reject oversized integers and nested
     * or unsupported values before calling the engine.
     */
    private Map<String, Object> variable(Object value) {
        String type;
        if (value instanceof Boolean) {
            type = "Boolean";
        } else if (value instanceof Integer || value instanceof Short || value instanceof Byte) {
            type = "Integer";
        } else if (value instanceof Long) {
            type = "Long";
        } else if (
            value instanceof Float || value instanceof Double || value instanceof BigDecimal
        ) {
            type = "Double";
        } else if (value instanceof BigInteger) {
            throw new BadRequestException("Integer value exceeds the supported range");
        } else if (value instanceof String) {
            type = "String";
        } else {
            throw new BadRequestException(
                "Process variables must be strings, numbers, or booleans"
            );
        }
        return Map.of("value", value, "type", type);
    }
}
