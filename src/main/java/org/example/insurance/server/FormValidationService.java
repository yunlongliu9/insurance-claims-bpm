
package org.example.insurance.server;

import jakarta.enterprise.context.ApplicationScoped;
import org.example.model.InputForm;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

@ApplicationScoped
public class FormValidationService {

    private static final Pattern NAME_PATTERN = Pattern.compile("^[\\p{IsLatin}]+(?: [\\p{IsLatin}]+)*$");

    private static final Pattern STREET_PATTERN = Pattern.compile("^[\\p{IsLatin}0-9 .'/\\-]+$");

    private static final Pattern POSTAL_CODE_PATTERN = Pattern.compile("^[0-9]{3,10}$");

    private static final Pattern CITY_PATTERN = Pattern.compile("^[\\p{IsLatin}]+(?: [\\p{IsLatin}]+)*$");

    private static final Pattern ID_NUMBER_PATTERN = Pattern.compile("^[A-Za-z0-9]+$");

    private static final Pattern COUNTRY_PATTERN = Pattern.compile("^[A-Z]{2}$");

    private static final Pattern PHONE_PATTERN = Pattern.compile("^\\+[1-9][0-9]{1,14}$");

    private static final Pattern DATE_PATTERN = Pattern.compile("^[0-9]{2}\\.[0-9]{2}\\.[0-9]{4}$");

    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd.MM.uuuu")
            .withResolverStyle(ResolverStyle.STRICT);

    public enum Gender {
        male,
        female,
        diverse
    }

    public enum EmploymentStatus {
        EMPLOYED,
        SELF_EMPLOYED,
        UNEMPLOYED,
        STUDENT,
        RETIRED,
        OTHER
    }

    public ValidationResult validate(InputForm form) {
        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        if (form == null) {
            errors.add("form: Required");
            return new ValidationResult(false, errors, warnings);
        }

        // Normalize and validate all enum fields
        String gender = normalizeRequiredEnum(
                "gender",
                form.getGender(),
                Gender.class,
                errors);

        if (gender != null) {
            form.setGender(gender);
        }

        String employmentStatus = normalizeRequiredEnum(
                "employmentStatus",
                form.getEmploymentStatus(),
                EmploymentStatus.class,
                errors);

        if (employmentStatus != null) {
            form.setEmploymentStatus(employmentStatus);
        }

        // Personal information
        validateRequiredPattern(
                "name", form.getName(), NAME_PATTERN, errors);

        validateDateOfBirth(form.getDateOfBirth(), errors);

        validateRequiredPattern(
                "street", form.getStreet(), STREET_PATTERN, errors);

        validateRequiredPattern(
                "postalCode", form.getPostalCode(), POSTAL_CODE_PATTERN, errors);

        validateRequiredPattern(
                "city", form.getCity(), CITY_PATTERN, errors);

        String normalizedPhone = validateAndNormalizePhone(
                form.getPhoneNumber(), errors);

        if (normalizedPhone != null) {
            form.setPhoneNumber(normalizedPhone);
        }

        validateRequiredBoolean(
                "residenceGermany", form.getResidenceGermany(), errors);

        // Employment and income
        validateRequiredNumber(
                "grossAnnualIncome", form.getGrossAnnualIncome(), errors);

        // Medical information
        validateRequiredBoolean(
                "chronicConditionFlag", form.getChronicConditionFlag(), errors);

        validateRequiredBoolean(
                "inpatientTreatmentFlag", form.getInpatientTreatmentFlag(), errors);

        validateRequiredBoolean(
                "psychotherapyFlag", form.getPsychotherapyFlag(), errors);

        validateRequiredBoolean(
                "outpatientTreatment", form.getOutpatientTreatment(), errors);

        validateRequiredBoolean(
                "dentalTreatmentFlag", form.getDentalTreatmentFlag(), errors);

        validateRequiredBoolean(
                "spinalHistory", form.getSpinalHistory(), errors);

        validateRequiredBoolean(
                "allergyFlag", form.getAllergyFlag(), errors);

        validateRequiredBoolean(
                "medicationOngoing", form.getMedicationOngoing(), errors);

        validateRequiredNumber(
                "heightCm", form.getHeightCm(), errors);

        validateRequiredNumber(
                "weightKg", form.getWeightKg(), errors);

        // Identity information
        validateRequiredPattern(
                "identityDocumentNumber",
                form.getIdentityDocumentNumber(),
                ID_NUMBER_PATTERN,
                errors);

        validateRequiredPattern(
                "identityDocumentCountry",
                form.getIdentityDocumentCountry(),
                COUNTRY_PATTERN,
                errors);

        // Insurance information
        validateRequiredString(
                "tariffBenefitLevel",
                form.getTariffBenefitLevel(),
                errors);

        validateRequiredNumber(
                "deductible", form.getDeductible(), errors);

        validateRequiredBoolean(
                "priorAdverseDecision",
                form.getPriorAdverseDecision(),
                errors);

        return new ValidationResult(
                errors.isEmpty(),
                errors,
                warnings);
    }

    private <E extends Enum<E>> String normalizeRequiredEnum(
            String field,
            String value,
            Class<E> enumType,
            List<String> errors) {

        if (value == null || value.isBlank()) {
            errors.add(field + ": Required");
            return null;
        }

        String normalized = value.trim().toLowerCase(Locale.ROOT);

        for (E constant : enumType.getEnumConstants()) {
            if (constant.name().equalsIgnoreCase(normalized)) {
                return constant.name().toLowerCase(Locale.ROOT);
            }
        }

        errors.add(field + ": Invalid value");
        return null;
    }

    private void validateRequiredPattern(
            String field,
            String value,
            Pattern pattern,
            List<String> errors) {

        if (value == null || value.isBlank()) {
            errors.add(field + ": Required");
            return;
        }

        if (!pattern.matcher(value).matches()) {
            errors.add(field + ": Invalid format");
        }
    }

    private void validateRequiredString(
            String field,
            String value,
            List<String> errors) {

        if (value == null || value.isBlank()) {
            errors.add(field + ": Required");
        }
    }

    private void validateRequiredBoolean(
            String field,
            Boolean value,
            List<String> errors) {

        if (value == null) {
            errors.add(field + ": Required");
        }
    }

    private void validateRequiredNumber(
            String field,
            Number value,
            List<String> errors) {

        if (value == null) {
            errors.add(field + ": Required");
            return;
        }

        if ((value instanceof Double d && !Double.isFinite(d))
                || (value instanceof Float f && !Float.isFinite(f))) {
            errors.add(field + ": Invalid number");
        }
    }

    private void validateDateOfBirth(
            String raw,
            List<String> errors) {

        if (raw == null || raw.isBlank()) {
            errors.add("dateOfBirth: Required");
            return;
        }

        if (!DATE_PATTERN.matcher(raw).matches()) {
            errors.add("dateOfBirth: Invalid format");
            return;
        }

        try {
            LocalDate date = LocalDate.parse(raw, DATE_FORMAT);

            if (date.isAfter(LocalDate.now())) {
                errors.add("dateOfBirth: Future date");
            }

        } catch (DateTimeParseException e) {
            errors.add("dateOfBirth: Invalid date");
        }
    }

    private String validateAndNormalizePhone(
            String raw,
            List<String> errors) {

        try {
            return normalizePhone(raw);
        } catch (IllegalArgumentException e) {
            errors.add("phoneNumber: " + e.getMessage());
            return null;
        }
    }

    private String normalizePhone(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Required");
        }

        String phone = raw.replaceAll("\\s+", "");

        if (phone.startsWith("00")) {
            phone = "+" + phone.substring(2);
        } else if (!phone.startsWith("+")) {
            phone = "+49" + (phone.startsWith("0")
                    ? phone.substring(1)
                    : phone);
        }

        if (!PHONE_PATTERN.matcher(phone).matches()) {
            throw new IllegalArgumentException("Invalid format");
        }

        return phone;
    }
}
