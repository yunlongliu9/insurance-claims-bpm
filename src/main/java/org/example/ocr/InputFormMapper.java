
package org.example.ocr;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.example.model.FormProcessingResult;
import org.example.model.InputForm;
import org.example.model.ValidationIssue;

import java.io.IOException;
import java.nio.file.Path;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

public class InputFormMapper {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd.MM.uuuu")
            .withResolverStyle(ResolverStyle.STRICT);

    private static final Set<String> EXPECTED_FIELDS = Set.of(
            "name",
            "dateOfBirth",
            "street",
            "postalCode",
            "city",
            "gender",
            "phoneNumber",
            "residenceGermany",
            "employmentStatus",
            "grossAnnualIncome",
            "chronicConditionFlag",
            "inpatientTreatmentFlag",
            "psychotherapyFlag",
            "outpatientTreatment",
            "dentalTreatmentFlag",
            "spinalHistory",
            "allergyFlag",
            "medicationOngoing",
            "heightCm",
            "weightKg",
            "identityDocumentNumber",
            "identityDocumentCountry",
            "tariffBenefitLevel",
            "deductible",
            "priorAdverseDecision");

    /**
     * 将 Python v11 的 JSON 转换为 Java 业务对象。
     *
     * 注意：
     * MAPPED 只是候选有效值。
     * 这里还会进行 Java 类型及基本格式校验。
     *
     * 此方法不包含 AI 一致性检查。
     */
    public FormProcessingResult map(JsonNode root) {

        if (root == null || !root.path("fields").isObject()) {
            throw new IllegalArgumentException(
                    "Invalid v11 JSON: fields must be an object");
        }

        FormProcessingResult result = new FormProcessingResult();

        InputForm form = result.getInputForm();
        JsonNode fields = root.path("fields");

        // 逐一处理全部 25 个预期字段。
        // 不依赖 JSON 中字段的排列顺序。
        for (String field : EXPECTED_FIELDS) {

            JsonNode item = fields.get(field);

            if (item == null || !item.isObject()) {
                result.addIssue(new ValidationIssue(
                        field,
                        "FIELD_MISSING",
                        null,
                        null));
                continue;
            }

            String status = item.path("status").asText("");
            JsonNode value = item.path("value");

            // REVIEW / UNMAPPED 不允许进入 InputForm。
            if (!"MAPPED".equals(status)) {

                String reason = item.path("reason")
                        .asText("UNKNOWN_REASON");

                result.addIssue(new ValidationIssue(
                        field,
                        reason,
                        jsonValue(value),
                        null));

                continue;
            }

            // 即使状态为 MAPPED，也必须有实际值。
            if (value.isMissingNode() || value.isNull()) {

                result.addIssue(new ValidationIssue(
                        field,
                        "MAPPED_WITHOUT_VALUE",
                        null,
                        null));

                continue;
            }

            try {
                setField(form, field, value);

            } catch (IllegalArgumentException ex) {

                result.addIssue(new ValidationIssue(
                        field,
                        "INVALID_VALUE: " + ex.getMessage(),
                        jsonValue(value),
                        null));
            }
        }

        Iterator<Map.Entry<String, JsonNode>> iterator = fields.properties().iterator();

        while (iterator.hasNext()) {
            String field = iterator.next().getKey();

            if (!EXPECTED_FIELDS.contains(field)) {
                result.addIssue(new ValidationIssue(
                        field,
                        "UNKNOWN_FIELD",
                        null,
                        null));
            }
        }

        return result;
    }

    /**
     * 读取 JSON 文件并执行映射。
     */
    public FormProcessingResult map(Path jsonPath)
            throws IOException {

        JsonNode root = OBJECT_MAPPER.readTree(
                jsonPath.toFile());

        return map(root);
    }

    /**
     * 根据字段名称，将值填入 InputForm。
     *
     * 所有赋值都必须经过类型校验。
     */
    private void setField(
            InputForm form,
            String field,
            JsonNode value) {

        switch (field) {

            // A. Personal information

            case "name" ->
                form.setName(readText(value));

            case "dateOfBirth" ->
                form.setDateOfBirth(readDate(value));

            case "street" ->
                form.setStreet(readText(value));

            case "postalCode" ->
                form.setPostalCode(readPostalCode(value));

            case "city" ->
                form.setCity(readText(value));

            case "gender" ->
                form.setGender(readGender(value));

            case "phoneNumber" ->
                form.setPhoneNumber(readPhone(value));

            // B. Employment and residence

            case "residenceGermany" ->
                form.setResidenceGermany(readBoolean(value));

            case "employmentStatus" ->
                form.setEmploymentStatus(readText(value));

            case "grossAnnualIncome" ->
                form.setGrossAnnualIncome(
                        readNonNegativeInteger(value));

            // C. Medical information

            case "chronicConditionFlag" ->
                form.setChronicConditionFlag(
                        readBoolean(value));

            case "inpatientTreatmentFlag" ->
                form.setInpatientTreatmentFlag(
                        readBoolean(value));

            case "psychotherapyFlag" ->
                form.setPsychotherapyFlag(
                        readBoolean(value));

            case "outpatientTreatment" ->
                form.setOutpatientTreatment(
                        readBoolean(value));

            case "dentalTreatmentFlag" ->
                form.setDentalTreatmentFlag(
                        readBoolean(value));

            case "spinalHistory" ->
                form.setSpinalHistory(
                        readBoolean(value));

            case "allergyFlag" ->
                form.setAllergyFlag(
                        readBoolean(value));

            case "medicationOngoing" ->
                form.setMedicationOngoing(
                        readBoolean(value));

            // D. Additional information

            case "heightCm" ->
                form.setHeightCm(
                        readIntegerInRange(value, 50, 250));

            case "weightKg" ->
                form.setWeightKg(
                        readIntegerInRange(value, 2, 400));

            case "identityDocumentNumber" ->
                form.setIdentityDocumentNumber(
                        readDocumentNumber(value));

            case "identityDocumentCountry" ->
                form.setIdentityDocumentCountry(
                        readCountry(value));

            // E. Insurance information

            case "tariffBenefitLevel" ->
                form.setTariffBenefitLevel(
                        readText(value));

            case "deductible" ->
                form.setDeductible(
                        readNonNegativeInteger(value));

            case "priorAdverseDecision" ->
                form.setPriorAdverseDecision(
                        readBoolean(value));

            default ->
                throw new IllegalArgumentException(
                        "Unsupported field: " + field);
        }
    }

    /**
     * 字符串校验。
     */
    private String readText(JsonNode value) {

        if (!value.isTextual()) {
            throw new IllegalArgumentException(
                    "Expected string");
        }

        String text = value.asText().trim();

        if (text.isEmpty() || text.length() > 100) {
            throw new IllegalArgumentException(
                    "Empty or oversized text");
        }

        return text;
    }

    /**
     * Boolean 必须是真正的 JSON Boolean，
     * 不允许将未知值默认成 false。
     */
    private Boolean readBoolean(JsonNode value) {

        if (!value.isBoolean()) {
            throw new IllegalArgumentException(
                    "Expected boolean");
        }

        return value.booleanValue();
    }

    /**
     * 整数校验。
     */
    private Integer readNonNegativeInteger(JsonNode value) {

        if (!value.isIntegralNumber() || !value.canConvertToInt()) {
            throw new IllegalArgumentException(
                    "Expected 32-bit integer");
        }

        int number = value.intValue();

        if (number < 0) {
            throw new IllegalArgumentException(
                    "Negative number");
        }

        return number;
    }

    /**
     * 带范围的整数校验。
     */
    private Integer readIntegerInRange(
            JsonNode value,
            int min,
            int max) {

        int number = readNonNegativeInteger(value);

        if (number < min || number > max) {
            throw new IllegalArgumentException(
                    "Out of range: " + number);
        }

        return number;
    }

    /**
     * 德国邮编：5 位数字。
     */
    private String readPostalCode(JsonNode value) {

        String postalCode = readText(value);

        if (!postalCode.matches("\\d{5}")) {
            throw new IllegalArgumentException(
                    "Invalid postal code");
        }

        return postalCode;
    }

    /**
     * 电话号码基本格式校验。
     */
    private String readPhone(JsonNode value) {

        String phone = readText(value);

        if (!phone.matches("\\+?\\d{6,16}")) {
            throw new IllegalArgumentException(
                    "Invalid phone number");
        }

        return phone;
    }

    /**
     * 日期格式：dd.MM.yyyy。
     * 严格验证日期合法性，拒绝未来日期。
     */
    private String readDate(JsonNode value) {

        String raw = readText(value);

        try {
            LocalDate date = LocalDate.parse(raw, DATE_FORMAT);

            if (date.isAfter(LocalDate.now())) {
                throw new IllegalArgumentException(
                        "Date of birth is in the future");
            }

            return raw;

        } catch (DateTimeException ex) {
            throw new IllegalArgumentException(
                    "Invalid date: " + raw, ex);
        }
    }

    /**
     * 性别枚举值。
     */
    private String readGender(JsonNode value) {

        String gender = readText(value);

        if (!Set.of("male", "female", "diverse")
                .contains(gender)) {

            throw new IllegalArgumentException(
                    "Invalid gender");
        }

        return gender;
    }

    /**
     * 证件号码基本格式。
     */
    private String readDocumentNumber(JsonNode value) {

        String number = readText(value);

        if (!number.matches("[A-Za-z0-9 -]{5,30}")) {
            throw new IllegalArgumentException(
                    "Invalid document number");
        }

        return number;
    }

    /**
     * 两位国家代码。
     */
    private String readCountry(JsonNode value) {

        String country = readText(value);

        if (!country.matches("[A-Z]{2}")) {
            throw new IllegalArgumentException(
                    "Invalid country code");
        }

        return country;
    }

    /**
     * 将 JSON 值转换为普通 Java 对象，
     * 用于 ValidationIssue。
     */
    private Object jsonValue(JsonNode value) {

        if (value == null ||
                value.isNull() ||
                value.isMissingNode()) {
            return null;
        }

        return OBJECT_MAPPER.convertValue(
                value,
                Object.class);
    }

    /**
     * 本地测试入口：
     *
     * 直接读取已有的 v11-result.json。
     * 不会重新执行 Apple Vision OCR。
     */
    public static void main(String[] args)
            throws Exception {

        Path jsonPath = Path.of(
                args.length > 0
                        ? args[0]
                        : "ocr/v11-result.json");

        InputFormMapper mapper = new InputFormMapper();

        FormProcessingResult result = mapper.map(jsonPath);

        System.out.println("=== INPUT FORM ===");

        System.out.println(
                OBJECT_MAPPER.writerWithDefaultPrettyPrinter()
                        .writeValueAsString(result.getInputForm()));

        System.out.println();
        System.out.println("=== VALIDATION ISSUES ===");

        System.out.println(
                OBJECT_MAPPER.writerWithDefaultPrettyPrinter()
                        .writeValueAsString(result.getIssues()));

        System.out.println();
        System.out.println(
                "Requires review: " + result.isRequiresReview());
    }
}
