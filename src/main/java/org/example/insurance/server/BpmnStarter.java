
package org.example.insurance.server;
import java.util.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import org.eclipse.microprofile.rest.client.inject.RestClient;
import org.example.insurance.client.mvp.CibSevenClient;

import java.util.HashMap;
import java.util.Map;

@Named("bpmnStarter")
@ApplicationScoped
public class BpmnStarter {

    @Inject
    @RestClient
    CibSevenClient cibSevenClient;

    private final ObjectMapper mapper = new ObjectMapper();

    public void start(String body) throws Exception {
        JsonNode applicant = mapper.readTree(body);

        Map<String, Object> variables = new HashMap<>();

        applicant.properties().forEach(entry -> {
            JsonNode value = entry.getValue();

            if (!value.isNull()) {
                Object converted = mapper.convertValue(value, Object.class);
                variables.put(entry.getKey(), Map.of("value", converted));
            }
        });

        Map<String, Object> request = Map.of(
                "messageName", "applicationSubmitted",
                "businessKey", applicant.path("identityDocumentNumber").asText(),
                "processVariables", variables,
                "resultEnabled", true);

        List<Map<String, Object>>  result = cibSevenClient.correlateMessage(request);

        System.out.println("BPMN message correlated: " + result);
    }
}
