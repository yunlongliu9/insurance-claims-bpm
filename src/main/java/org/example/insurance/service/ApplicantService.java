package org.example.insurance.service;

import static org.example.insurance.config.WorkflowConstants.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.sql.*;
import java.util.*;
import org.example.insurance.repository.WorkflowRepository;

@ApplicationScoped
public class ApplicantService {

    @Inject
    WorkflowRepository db;

    @Inject
    InsuranceWorkflowService workflow;

    @Inject
    ObjectMapper mapper;

    /**
     * Check identity-document number and issuing country. Name and birth parameters are retained
     * for the endpoint contract but do not determine identity.
     */
    public boolean applicantExists(
        String name,
        String birth,
        String number,
        String country
    ) throws SQLException {
        try (
            Connection c = db.connection();
            PreparedStatement s = c.prepareStatement(
                "SELECT 1 FROM applicant WHERE identity_document_number=? AND identity_document_country=?"
            )
        ) {
            s.setString(1, number);
            s.setString(2, country);
            try (ResultSet r = s.executeQuery()) {
                return r.next();
            }
        }
    }

    /**
     * Map application JSON fields to applicant columns and JDBC scalar types. Atomically insert
     * or update by identity-document country and number, returning the persistent applicant ID
     * for later policy issuance.
     */
    public String persistApplicant(String body) throws Exception {
        JsonNode a = mapper.readTree(body);
        UUID application = workflow.uuid(a.path("applicationId").asText());
        String activity = a.path("activityId").asText("");
        if (activity.isBlank()) throw new jakarta.ws.rs.BadRequestException("Missing activityId");
        try (Connection c = db.connection()) {
            c.setAutoCommit(false);
            // Lock the submission before checking for a replay of either customer-file branch.
            workflow.one(
                db.query(
                    c,
                    "SELECT id FROM insurance_application WHERE id=? AND process_instance_id=? " +
                        "AND payload->>'identityDocumentCountry'=? AND payload->>'identityDocumentNumber'=? FOR UPDATE",
                    application,
                    a.path("processInstanceId").asText(),
                    a.path("identityDocumentCountry").asText(),
                    a.path("identityDocumentNumber").asText()
                )
            );
            // A retry can take the renew path after the original create already committed.
            var prior = db.query(
                c,
                "SELECT result->>'applicantId' AS applicant_id FROM workflow_action WHERE application_id=? AND action_key=?",
                application,
                APPLICANT_FILE
            );
            if (!prior.isEmpty()) {
                c.commit();
                return prior.get(0).get("applicant_id").toString();
            }
            var saved = upsert(c, a);
            String applicantId = saved.get("applicant_id").toString();
            String kind = Boolean.TRUE.equals(saved.get("created"))
                ? APPLICANT_CREATED
                : APPLICANT_UPDATED;
            workflow.event(
                c,
                application,
                kind,
                Map.of("applicantId", applicantId, "activityId", activity)
            );
            db.execute(
                c,
                "INSERT INTO workflow_action(application_id,action_key,result) VALUES(?,?,?::jsonb)",
                application,
                APPLICANT_FILE,
                workflow.encode(Map.of("applicantId", applicantId))
            );
            c.commit();
            return applicantId;
        }
    }

    /** PostgreSQL 18 returns a null OLD primary key only when the upsert inserted a new row. */
    private Map<String, Object> upsert(Connection c, JsonNode a) throws SQLException {
        String[] fields = {
            "name",
            "gender",
            "phoneNumber",
            "dateOfBirth",
            "residenceGermany",
            "employmentStatus",
            "grossAnnualIncome",
            "dentalTreatmentFlag",
            "chronicConditionFlag",
            "inpatientTreatmentFlag",
            "psychotherapyFlag",
            "spinalHistory",
            "allergyFlag",
            "medicationOngoing",
            "bmi",
            "tariffBenefitLevel",
            "priorAdverseDecision",
            "identityDocumentNumber",
            "identityDocumentCountry"
        };
        String[] columns = {
            "name",
            "gender",
            "phone_number",
            "date_of_birth",
            "residence_germany",
            "employment_status",
            "gross_annual_income",
            "dental_treatment_flag",
            "chronic_condition_flag",
            "inpatient_treatment_flag",
            "psychotherapy_flag",
            "spinal_history",
            "allergy_flag",
            "medication_ongoing",
            "bmi",
            "tariff_benefit_level",
            "prior_adverse_decision",
            "identity_document_number",
            "identity_document_country"
        };
        List<Object> values = new ArrayList<>();
        for (String field : fields) {
            JsonNode v = a.get(field);
            if (v == null || v.isNull()) {
                if (Set.of("gender", "phoneNumber").contains(field)) {
                    values.add(null);
                    continue;
                }
                throw new jakarta.ws.rs.BadRequestException("Missing applicant field: " + field);
            }
            values.add(
                field.equals("dateOfBirth")
                    ? java.sql.Date.valueOf(v.asText())
                    : v.isBoolean()
                      ? v.booleanValue()
                      : v.isIntegralNumber()
                        ? v.intValue()
                        : v.isNumber()
                          ? v.doubleValue()
                          : v.asText()
            );
        }
        List<String> updates = new ArrayList<>();
        for (String column : columns) updates.add(column + "=EXCLUDED." + column);
        String sql =
            "INSERT INTO applicant (" +
            String.join(",", columns) +
            ") VALUES (" +
            String.join(",", Collections.nCopies(fields.length, "?")) +
            ") ON CONFLICT(identity_document_country,identity_document_number) DO UPDATE SET " +
            String.join(",", updates) +
            " RETURNING applicant_id, OLD.applicant_id IS NULL AS created";
        return workflow.one(db.query(c, sql, values.toArray()));
    }
}
