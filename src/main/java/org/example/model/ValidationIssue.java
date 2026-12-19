
package org.example.model;

public class ValidationIssue {

    private String field;
    private String reason;
    private Object ocrValue;
    private Object aiValue;

    public ValidationIssue() {
    }

    public ValidationIssue(
            String field,
            String reason,
            Object ocrValue,
            Object aiValue) {

        this.field = field;
        this.reason = reason;
        this.ocrValue = ocrValue;
        this.aiValue = aiValue;
    }

    public String getField() {
        return field;
    }

    public void setField(String field) {
        this.field = field;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public Object getOcrValue() {
        return ocrValue;
    }

    public void setOcrValue(Object ocrValue) {
        this.ocrValue = ocrValue;
    }

    public Object getAiValue() {
        return aiValue;
    }

    public void setAiValue(Object aiValue) {
        this.aiValue = aiValue;
    }
}
