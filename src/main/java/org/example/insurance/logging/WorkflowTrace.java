package org.example.insurance.logging;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.*;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

@ApplicationScoped
public class WorkflowTrace {

    private static final Logger LOG = Logger.getLogger("insurance.bpm");
    private static final Set<String> PRIVATE = Set.of(
        "name",
        "email",
        "doctorEmail",
        "phoneNumber",
        "dateOfBirth",
        "identityDocumentNumber",
        "identityDocumentCountry",
        "gender",
        "reason",
        "comments",
        "reviewComments",
        "grossAnnualIncome",
        "priorAdverseDecision",
        "reviewPerson",
        "reviewContact",
        "reviewDoctor",
        "reviewIdentity",
        "reviewIncome",
        "reviewPlan",
        "reviewCoverage",
        "reviewHistory",
        "reviewConditions",
        "clientEvidence",
        "doctorEvidence",
        "correlationKeys",
        "processVariables",
        "mentalHealthQuestionnaire",
        "recentTherapy",
        "spineQuestionnaire",
        "allergyQuestionnaire",
        "medicationList",
        "labResults",
        "medicalExamination",
        "incomeProof",
        "priorDecisionDetails",
        "dentalReport",
        "physicianReport",
        "dischargeLetter",
        "therapyReport",
        "exclusions",
        "contractText"
    );
    private final Map<String, Map<String, Object>> previousVariables = Collections.synchronizedMap(
        new LinkedHashMap<>() {
            /**
             * Bound remembered execution-variable snapshots to 2,048 scopes so trace state cannot grow
             * indefinitely.
             */
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, Map<String, Object>> entry) {
                return size() > 2048;
            }
        }
    );

    @Inject
    ObjectMapper json;

    @ConfigProperty(name = "insurance.trace.include-sensitive", defaultValue = "false")
    boolean sensitive;

    /**
     * Redact sensitive fields and emit one structured event. For BPMN steps, compare variables
     * within the process/execution scope and log only changes. Serialization failure emits a
     * warning rather than failing the workflow.
     */
    public void log(String event, Map<String, ?> data) {
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("event", event);
        data.forEach((key, value) -> line.put(key, clean(key, value)));
        if (event.equals("BPM_STEP") && line.get("variables") instanceof Map<?, ?> variables) {
            String scope =
                String.valueOf(data.get("processInstanceId")) +
                ":" +
                String.valueOf(data.get("tokenId"));
            Map<String, Object> changed = new LinkedHashMap<>();
            synchronized (previousVariables) {
                Map<String, Object> previous = previousVariables.computeIfAbsent(scope, k ->
                    new HashMap<>()
                );
                variables.forEach((key, value) -> {
                    if (
                        !previous.containsKey(key.toString()) ||
                        !Objects.equals(previous.get(key.toString()), value)
                    ) changed.put(key.toString(), value);
                    previous.put(key.toString(), value);
                });
            }
            line.remove("variables");
            line.put("variablesChanged", changed);
        }
        try {
            LOG.info(json.writeValueAsString(line));
        } catch (Exception e) {
            LOG.warnf("event=%s traceSerializationFailed=true", event);
        }
    }

    /**
     * Recursively redact credentials, workflow responses and configured personal or medical fields,
     * then truncate long string values for concise logs.
     */
    private Object clean(String key, Object value) {
        String lower = key.toLowerCase(Locale.ROOT);
        if (
            lower.contains("password") ||
            (lower.contains("token") && !lower.equals("tokenid")) ||
            lower.contains("authorization") ||
            lower.equals("content")
        ) return "[redacted]";
        if (
            !sensitive &&
            (PRIVATE.contains(key) ||
                lower.endsWith("flag") ||
                Set.of("bmi", "medicationOngoing", "spinalHistory", "outpatientTreatment").contains(
                    key
                ))
        ) return "[redacted]";
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> result = new LinkedHashMap<>();
            map.forEach((k, v) -> result.put(k.toString(), clean(k.toString(), v)));
            return result;
        }
        if (value instanceof Collection<?> values) return values
            .stream()
            .map(v -> clean(key, v))
            .toList();
        if (value instanceof String s) return s.length() > 300 ? s.substring(0, 300) + "…" : s;
        return value;
    }
}
