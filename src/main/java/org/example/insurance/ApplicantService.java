
package org.example.insurance;

import java.sql.ResultSet;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import java.sql.ResultSet;
import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Date;

@Named("applicantService")
@ApplicationScoped
public class ApplicantService {

    @Inject
    DataSource dataSource;

    private final ObjectMapper objectMapper = new ObjectMapper();

    public boolean applicantExists(
            String name,
            String dateOfBirth,
            String identityDocumentNumber,
            String identityDocumentCountry) throws Exception {

        String sql = """
                SELECT EXISTS (
                    SELECT 1 FROM applicant
                    WHERE name = ?
                      AND date_of_birth = ?
                      AND identity_document_number = ?
                      AND identity_document_country = ?
                )
                """;

        try (Connection conn = dataSource.getConnection();
                PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setString(1, name);
            LocalDate parsedDate = LocalDate.parse(
                    dateOfBirth,
                    DateTimeFormatter.ofPattern("dd.MM.uuuu")
                );
                stmt.setDate(2, Date.valueOf(parsedDate));
            stmt.setString(3, identityDocumentNumber);
            stmt.setString(4, identityDocumentCountry);

            try (ResultSet rs = stmt.executeQuery()) {
                rs.next();
                return rs.getBoolean(1);
            }
        }
    }

    public void renewApplicant(String body) throws Exception {
        JsonNode applicant = objectMapper.readTree(body);

        String sql = """
                UPDATE applicant
                SET name = ?, gender = ?, phone_number = ?, date_of_birth = ?,
                    residence_germany = ?, employment_status = ?,
                    gross_annual_income = ?, dental_treatment_flag = ?,
                    chronic_condition_flag = ?, inpatient_treatment_flag = ?,
                    psychotherapy_flag = ?, spinal_history = ?, allergy_flag = ?,
                    medication_ongoing = ?, bmi = ?, tariff_benefit_level = ?,
                    prior_adverse_decision = ?
                WHERE identity_document_country = ?
  AND identity_document_number = ?
                """;

        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setString(1, applicant.path("name").asText());
            stmt.setString(2, applicant.path("gender").asText());
            stmt.setString(3, applicant.path("phoneNumber").asText());
            stmt.setDate(4, Date.valueOf(
                    LocalDate.parse(applicant.path("dateOfBirth").asText(),
                            DateTimeFormatter.ofPattern("dd.MM.uuuu"))));
            stmt.setBoolean(5, applicant.path("residenceGermany").asBoolean());
            stmt.setString(6, applicant.path("employmentStatus").asText());
            stmt.setInt(7, applicant.path("grossAnnualIncome").asInt());
            stmt.setBoolean(8, applicant.path("dentalTreatmentFlag").asBoolean());
            stmt.setBoolean(9, applicant.path("chronicConditionFlag").asBoolean());
            stmt.setBoolean(10, applicant.path("inpatientTreatmentFlag").asBoolean());
            stmt.setBoolean(11, applicant.path("psychotherapyFlag").asBoolean());
            stmt.setBoolean(12, applicant.path("spinalHistory").asBoolean());
            stmt.setBoolean(13, applicant.path("allergyFlag").asBoolean());
            stmt.setBoolean(14, applicant.path("medicationOngoing").asBoolean());
            stmt.setDouble(15, applicant.path("bmi").asDouble());
            stmt.setString(16, applicant.path("tariffBenefitLevel").asText());
            stmt.setBoolean(17, applicant.path("priorAdverseDecision").asBoolean());
            stmt.setString(18, applicant.path("identityDocumentCountry").asText());
            stmt.setString(19, applicant.path("identityDocumentNumber").asText());
            int rowsUpdated = stmt.executeUpdate();
            if (rowsUpdated == 0) {
                throw new Exception("No rows updated. Applicant not found.");
            }
        }
    }

    public String saveApplicant(String body) throws Exception {

        JsonNode applicant = objectMapper.readTree(body);

        String sql = """
                INSERT INTO applicant (
                    name, gender, phone_number, date_of_birth,
                    residence_germany, employment_status,
                    gross_annual_income, dental_treatment_flag,
                    chronic_condition_flag, inpatient_treatment_flag,
                    psychotherapy_flag, spinal_history, allergy_flag,
                    medication_ongoing, bmi, tariff_benefit_level,
                    prior_adverse_decision, identity,
identity_document_number, identity_document_country
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'applicant', ?, ?)
                ON CONFLICT (identity_document_country, identity_document_number)
                DO NOTHING
                RETURNING applicant_id""";

        try (Connection conn = dataSource.getConnection();
                PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setString(1, applicant.path("name").asText());
            stmt.setString(2, applicant.path("gender").asText());
            stmt.setString(3, applicant.path("phoneNumber").asText());
                    stmt.setDate(4, Date.valueOf(
                    LocalDate.parse(applicant.path("dateOfBirth").asText(),
                            DateTimeFormatter.ofPattern("dd.MM.uuuu"))));
            stmt.setBoolean(5, applicant.path("residenceGermany").asBoolean());
            stmt.setString(6, applicant.path("employmentStatus").asText());
            stmt.setInt(7, applicant.path("grossAnnualIncome").asInt());
            stmt.setBoolean(8, applicant.path("dentalTreatmentFlag").asBoolean());
            stmt.setBoolean(9, applicant.path("chronicConditionFlag").asBoolean());
            stmt.setBoolean(10, applicant.path("inpatientTreatmentFlag").asBoolean());
            stmt.setBoolean(11, applicant.path("psychotherapyFlag").asBoolean());
            stmt.setBoolean(12, applicant.path("spinalHistory").asBoolean());
            stmt.setBoolean(13, applicant.path("allergyFlag").asBoolean());
            stmt.setBoolean(14, applicant.path("medicationOngoing").asBoolean());
            stmt.setDouble(15, applicant.path("bmi").asDouble());
            stmt.setString(16, applicant.path("tariffBenefitLevel").asText());
            stmt.setBoolean(17, applicant.path("priorAdverseDecision").asBoolean());
            stmt.setString(18, applicant.path("identityDocumentNumber").asText());
            stmt.setString(19, applicant.path("identityDocumentCountry").asText());
            try (ResultSet rs = stmt.executeQuery()) {
                if (!rs.next()) {
                    System.out.println("Application rejected: applicant already exists");
                    return null;
                }

                String id = rs.getString("applicant_id");

                ((com.fasterxml.jackson.databind.node.ObjectNode) applicant)
                        .put("applicantId", id);

                return objectMapper.writeValueAsString(applicant);
            }
        }
    }
}
