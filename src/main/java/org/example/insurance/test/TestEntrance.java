package org.example.insurance.test;

import jakarta.inject.Inject;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import org.example.insurance.server.ApplicationCoordinator;
import org.example.model.InputForm;

import java.util.UUID;

@Path("/test/send")
@Produces(MediaType.APPLICATION_JSON)
public class TestEntrance {

    @Inject
    ApplicationCoordinator coordinator;

    @POST
    public Response send() throws Exception {
        InputForm form = new InputForm();

        form.setName("Anna Schneider");
        form.setDateOfBirth("17.08.1992");
        form.setStreet("Bergstrasse 24");
        form.setPostalCode("90402");
        form.setCity("Nuernberg");
        form.setGender("female");
        form.setPhoneNumber("+4915123456789");

        form.setResidenceGermany(true);
        form.setEmploymentStatus("EMPLOYED");
        form.setGrossAnnualIncome(48000);

        form.setChronicConditionFlag(false);
        form.setInpatientTreatmentFlag(false);
        form.setPsychotherapyFlag(false);
        form.setOutpatientTreatment(false);
        form.setDentalTreatmentFlag(false);
        form.setSpinalHistory(false);
        form.setAllergyFlag(false);
        form.setMedicationOngoing(false);

        form.setHeightCm(168);
        form.setWeightKg(62);

        String documentNumber = "TEST" +
                UUID.randomUUID().toString()
                    .replace("-", "")
                    .substring(0, 12)
                    .toUpperCase();

        form.setIdentityDocumentNumber(documentNumber);
        form.setIdentityDocumentCountry("DE");

        form.setTariffBenefitLevel("Komfort");
        form.setDeductible(500);
        form.setPriorAdverseDecision(false);

        coordinator.submit(form);

        return Response.accepted()
                .entity(new TestResponse(
                        "Application submitted",
                        documentNumber))
                .build();
    }

    public record TestResponse(
            String message,
            String identityDocumentNumber) {}
}
