
package org.example.model;

import java.time.LocalDate;
import jakarta.validation.constraints.Pattern;
public class InputForm {

    // A. Personal information
    private String name;
    @Pattern(regexp = "\\d{2}\\.\\d{2}\\.\\d{4}")
    private String dateOfBirth;
    private String street;
    private String postalCode;
    private String city;
    private String gender;
    private String phoneNumber;

    // B. Employment and residence
    private Boolean residenceGermany;
    private String employmentStatus;
    private Integer grossAnnualIncome;

    // C. Medical information
    private Boolean chronicConditionFlag;
    private Boolean inpatientTreatmentFlag;
    private Boolean psychotherapyFlag;
    private Boolean outpatientTreatment;
    private Boolean dentalTreatmentFlag;
    private Boolean spinalHistory;
    private Boolean allergyFlag;
    private Boolean medicationOngoing;

    // D. Additional information
    private Integer heightCm;
    private Integer weightKg;
    private String identityDocumentNumber;
    private String identityDocumentCountry;

    // E. Insurance information
    private String tariffBenefitLevel;
    private Integer deductible;
    private Boolean priorAdverseDecision;

    public InputForm() {
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    @Pattern(regexp = "\\d{2}\\.\\d{2}\\.\\d{4}")
    public String getDateOfBirth() {
        return dateOfBirth;
    }

    public void setDateOfBirth(String dateOfBirth) {
        this.dateOfBirth = dateOfBirth;
    }

    public String getStreet() {
        return street;
    }

    public void setStreet(String street) {
        this.street = street;
    }

    public String getPostalCode() {
        return postalCode;
    }

    public void setPostalCode(String postalCode) {
        this.postalCode = postalCode;
    }

    public String getCity() {
        return city;
    }

    public void setCity(String city) {
        this.city = city;
    }

    public String getGender() {
        return gender;
    }

    public void setGender(String gender) {
        this.gender = gender;
    }

    public String getPhoneNumber() {
        return phoneNumber;
    }

    public void setPhoneNumber(String phoneNumber) {
        this.phoneNumber = phoneNumber;
    }

    public Boolean getResidenceGermany() {
        return residenceGermany;
    }

    public void setResidenceGermany(Boolean residenceGermany) {
        this.residenceGermany = residenceGermany;
    }

    public String getEmploymentStatus() {
        return employmentStatus;
    }

    public void setEmploymentStatus(String employmentStatus) {
        this.employmentStatus = employmentStatus;
    }

    public Integer getGrossAnnualIncome() {
        return grossAnnualIncome;
    }

    public void setGrossAnnualIncome(Integer grossAnnualIncome) {
        this.grossAnnualIncome = grossAnnualIncome;
    }

    public Boolean getChronicConditionFlag() {
        return chronicConditionFlag;
    }

    public void setChronicConditionFlag(Boolean chronicConditionFlag) {
        this.chronicConditionFlag = chronicConditionFlag;
    }

    public Boolean getInpatientTreatmentFlag() {
        return inpatientTreatmentFlag;
    }

    public void setInpatientTreatmentFlag(Boolean inpatientTreatmentFlag) {
        this.inpatientTreatmentFlag = inpatientTreatmentFlag;
    }

    public Boolean getPsychotherapyFlag() {
        return psychotherapyFlag;
    }

    public void setPsychotherapyFlag(Boolean psychotherapyFlag) {
        this.psychotherapyFlag = psychotherapyFlag;
    }

    public Boolean getOutpatientTreatment() {
        return outpatientTreatment;
    }

    public void setOutpatientTreatment(Boolean outpatientTreatment) {
        this.outpatientTreatment = outpatientTreatment;
    }

    public Boolean getDentalTreatmentFlag() {
        return dentalTreatmentFlag;
    }

    public void setDentalTreatmentFlag(Boolean dentalTreatmentFlag) {
        this.dentalTreatmentFlag = dentalTreatmentFlag;
    }

    public Boolean getSpinalHistory() {
        return spinalHistory;
    }

    public void setSpinalHistory(Boolean spinalHistory) {
        this.spinalHistory = spinalHistory;
    }

    public Boolean getAllergyFlag() {
        return allergyFlag;
    }

    public void setAllergyFlag(Boolean allergyFlag) {
        this.allergyFlag = allergyFlag;
    }

    public Boolean getMedicationOngoing() {
        return medicationOngoing;
    }

    public void setMedicationOngoing(Boolean medicationOngoing) {
        this.medicationOngoing = medicationOngoing;
    }

    public Integer getHeightCm() {
        return heightCm;
    }

    public void setHeightCm(Integer heightCm) {
        this.heightCm = heightCm;
    }

    public Integer getWeightKg() {
        return weightKg;
    }

    public void setWeightKg(Integer weightKg) {
        this.weightKg = weightKg;
    }

    public String getIdentityDocumentNumber() {
        return identityDocumentNumber;
    }

    public void setIdentityDocumentNumber(String identityDocumentNumber) {
        this.identityDocumentNumber = identityDocumentNumber;
    }

    public String getIdentityDocumentCountry() {
        return identityDocumentCountry;
    }

    public void setIdentityDocumentCountry(String identityDocumentCountry) {
        this.identityDocumentCountry = identityDocumentCountry;
    }

    public String getTariffBenefitLevel() {
        return tariffBenefitLevel;
    }

    public void setTariffBenefitLevel(String tariffBenefitLevel) {
        this.tariffBenefitLevel = tariffBenefitLevel;
    }

    public Integer getDeductible() {
        return deductible;
    }

    public void setDeductible(Integer deductible) {
        this.deductible = deductible;
    }

    public Boolean getPriorAdverseDecision() {
        return priorAdverseDecision;
    }

    public void setPriorAdverseDecision(Boolean priorAdverseDecision) {
        this.priorAdverseDecision = priorAdverseDecision;
    }
}
