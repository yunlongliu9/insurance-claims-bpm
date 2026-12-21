package org.example.insurance.api;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import org.example.insurance.service.ApplicantService;

@Path("/applicants")
public class ApplicantController {

    @Inject
    ApplicantService applicantService;

    /**
     * Expose the engine customer-file identity lookup using the supplied identity-document
     * fields.
     */
    @GET
    @Path("/exists")
    @Produces(MediaType.TEXT_PLAIN)
    public boolean applicantExists(
        @QueryParam("name") String name,
        @QueryParam("dateOfBirth") String dateOfBirth,
        @QueryParam("identityDocumentNumber") String identityDocumentNumber,
        @QueryParam("identityDocumentCountry") String identityDocumentCountry
    ) throws Exception {
        return applicantService.applicantExists(
            name,
            dateOfBirth,
            identityDocumentNumber,
            identityDocumentCountry
        );
    }

    /** Persist customer-file data and return its stable applicant ID to the BPMN process. */
    @POST
    @Produces(MediaType.APPLICATION_JSON)
    public java.util.Map<String, String> createApplicant(String body) throws Exception {
        return java.util.Map.of("applicantId", applicantService.persistApplicant(body));
    }

    /**
     * Update customer-file data through the same identity-based upsert used for new applicants.
     */
    @POST
    @Path("/renew")
    @Produces(MediaType.APPLICATION_JSON)
    public java.util.Map<String, String> renewApplicant(String body) throws Exception {
        return java.util.Map.of("applicantId", applicantService.persistApplicant(body));
    }
}
