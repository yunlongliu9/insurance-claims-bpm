
package org.example.insurance.server;

import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.example.model.InputForm;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

@QuarkusTest
class FormValidationServiceTest {

    @Inject
    FormValidationService validationService;

    @Test
    void emptyFormShouldFailValidation() {
        InputForm form = new InputForm();

        ValidationResult result = validationService.validate(form);

        assertFalse(result.valid());
        assertFalse(result.errors().isEmpty());

        System.out.println("Validation errors:");
        result.errors().forEach(System.out::println);
    }

    @Test
    void nullFormShouldFailValidation() {
        ValidationResult result = validationService.validate(null);

        assertFalse(result.valid());
        assertTrue(result.errors().contains("form: Required"));
    }
}
