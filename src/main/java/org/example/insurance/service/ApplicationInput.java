package org.example.insurance.service;

import static org.example.insurance.config.WorkflowConstants.*;

import jakarta.ws.rs.BadRequestException;
import java.time.*;
import java.util.*;

public final class ApplicationInput {

    /** Prevent construction of this validation-only utility class. */
    private ApplicationInput() {}

    public static final List<String> FLAGS = List.of(
        "dentalTreatmentFlag",
        "chronicConditionFlag",
        "inpatientTreatmentFlag",
        "psychotherapyFlag",
        "spinalHistory",
        "allergyFlag",
        "medicationOngoing",
        "priorAdverseDecision",
        "outpatientTreatment"
    );

    /**
     * Allow only client-owned application fields. Validate required identity, dates, product ID,
     * explicit medical answers and finite numeric values; derive age and normalize employment and
     * tariff categories. Reject internal workflow variables supplied by clients.
     */
    public static Map<String, Object> validate(Map<String, Object> input) {
        if (input == null) throw new BadRequestException("Application is required");
        Set<String> allowed = new HashSet<>(
            List.of(
                "name",
                "gender",
                "phoneNumber",
                "email",
                "doctorEmail",
                "dateOfBirth",
                "residenceGermany",
                "employmentStatus",
                "grossAnnualIncome",
                "bmi",
                "tariffBenefitLevel",
                "deductible",
                "insuranceTypeId",
                "coverageStart",
                "coverageEnd",
                "identityDocumentNumber",
                "identityDocumentCountry"
            )
        );
        allowed.addAll(FLAGS);
        for (String key : input.keySet())
            if (!allowed.contains(key)) throw new BadRequestException(
                "Unsupported application field: " + key
            );
        Map<String, Object> result = new HashMap<>(input);
        for (String key : List.of(
            "name",
            "email",
            "dateOfBirth",
            "employmentStatus",
            "insuranceTypeId",
            "coverageStart",
            "coverageEnd",
            "identityDocumentNumber",
            "identityDocumentCountry"
        )) {
            text(input, key);
        }
        String email = text(input, "email");
        if (!email.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")) throw new BadRequestException(
            "Valid email required"
        );
        try {
            LocalDate birth = LocalDate.parse(text(input, "dateOfBirth"));
            if (!birth.isBefore(LocalDate.now())) throw new IllegalArgumentException();
            result.put("age", Period.between(birth, LocalDate.now()).getYears());
            LocalDate start = LocalDate.parse(text(input, "coverageStart")),
                end = LocalDate.parse(text(input, "coverageEnd"));
            if (end.isBefore(start)) throw new IllegalArgumentException();
            UUID.fromString(text(input, "insuranceTypeId"));
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("Invalid birth date, coverage period, or product ID");
        }
        String employment = text(input, "employmentStatus")
            .toUpperCase(Locale.ROOT)
            .replace('-', '_');
        if (
            !Set.of(EMPLOYED, SELF_EMPLOYED, UNEMPLOYED, STUDENT, RETIRED).contains(employment)
        ) throw new BadRequestException("Unsupported employmentStatus");
        result.put("employmentStatus", employment);
        for (String key : FLAGS)
            if (!(input.get(key) instanceof Boolean)) throw new BadRequestException(
                key + " must be explicitly true or false"
            );
        if (!(input.get("residenceGermany") instanceof Boolean)) throw new BadRequestException(
            "residenceGermany required"
        );
        for (String key : List.of("grossAnnualIncome", "deductible", "bmi")) {
            if (
                !(input.get(key) instanceof Number n) ||
                !Double.isFinite(n.doubleValue()) ||
                n.doubleValue() < 0 ||
                (key.equals("bmi") && n.doubleValue() == 0)
            ) throw new BadRequestException("Invalid " + key);
        }
        String tariff = text(input, "tariffBenefitLevel").toUpperCase(Locale.ROOT);
        if (!Set.of(STANDARD, PREMIUM).contains(tariff)) throw new BadRequestException(
            "Unsupported tariffBenefitLevel"
        );
        result.put("tariffBenefitLevel", tariff);
        if (
            input.containsKey("doctorEmail") &&
            !text(input, "doctorEmail").matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")
        ) throw new BadRequestException("Invalid doctorEmail");
        if (
            ((Number) input.get("grossAnnualIncome")).doubleValue() % 1 != 0
        ) throw new BadRequestException("grossAnnualIncome must be an integer");
        return result;
    }

    /** Require a nonblank string field and return its trimmed value; otherwise report HTTP 400. */
    public static String text(Map<String, ?> data, String key) {
        Object value = data.get(key);
        if (!(value instanceof String s) || s.isBlank()) throw new BadRequestException(
            key + " is required"
        );
        return s.trim();
    }
}
