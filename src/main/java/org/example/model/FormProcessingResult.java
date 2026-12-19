
package org.example.model;

import java.util.ArrayList;
import java.util.List;

public class FormProcessingResult {

    private InputForm inputForm;
    private List<ValidationIssue> issues = new ArrayList<>();

    public FormProcessingResult() {
        this.inputForm = new InputForm();
    }

    public InputForm getInputForm() {
        return inputForm;
    }

    public void setInputForm(InputForm inputForm) {
        this.inputForm = inputForm;
    }

    public List<ValidationIssue> getIssues() {
        return issues;
    }

    public void setIssues(List<ValidationIssue> issues) {
        this.issues = issues != null
                ? issues
                : new ArrayList<>();
    }

    public void addIssue(ValidationIssue issue) {
        if (issue != null) {
            issues.add(issue);
        }
    }

    public boolean isRequiresReview() {
        return !issues.isEmpty();
    }
}
