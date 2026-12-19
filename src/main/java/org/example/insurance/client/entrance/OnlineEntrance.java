
package org.example.insurance.client.entrance;

import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import org.example.model.InputForm;
import org.example.insurance.server.ApplicantController;

@jakarta.ws.rs.Path("/client/send")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public class OnlineEntrance {

        @Inject
        ApplicantController applicantController;

        @POST
        public Response submit(InputForm form) throws Exception {
                if (form == null) {
                        throw new BadRequestException("Application form is required");
                }

                applicantController.createApplicant(form);

                return Response.accepted()
                                .entity(new SubmitResponse("Application submitted"))
                                .build();
        }

        public record SubmitResponse(String message) {
        }
}
