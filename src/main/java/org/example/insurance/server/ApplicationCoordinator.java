
package org.example.insurance.server;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.ServiceUnavailableException;
import java.nio.file.Files;
import java.util.UUID;
import jakarta.inject.Named;
import org.apache.camel.ProducerTemplate;
import org.example.model.InputForm;
import org.example.ocr.OcrService;
import org.example.ocr.OllamaReviewService;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.*;
import java.nio.file.Path;

@Named("applicationCoordinator")
@ApplicationScoped
public class ApplicationCoordinator {
    public record LlmRequest(
            String requestId,
            byte[] image,
            String ocrJson) {
    }

    public record LlmResponse(
            String requestId,
            InputForm inputForm,
            boolean requiresReview) {
    }

    @Inject
    ProducerTemplate producerTemplate;

    @Inject
    FormValidationService validationService;

    private final ObjectMapper mapper = new ObjectMapper();
    private final OcrService ocrService = new OcrService();
    private final OllamaReviewService ollamaService = new OllamaReviewService();

    // 电子申请：Validation → Camel
    public void submit(InputForm form) throws Exception {

        ValidationResult validation = validationService.validate(form);

        if (!validation.valid()) {
            throw new BadRequestException(
                    "Invalid application: " + validation.errors());
        }

        producerTemplate.sendBody(
                "direct:createApplicant",
                mapper.writeValueAsString(form));
    }

    public String runLlm(String body) throws Exception {

        LlmRequest request = mapper.readValue(
                body, LlmRequest.class);

        System.out.println("LLM START: " + request.requestId());

        OllamaReviewService.Result result = ollamaService.review(
                request.image(),
                request.ocrJson());

        LlmResponse response = new LlmResponse(
                request.requestId(),
                result.inputForm(),
                result.requiresReview());

        System.out.println("LLM FINISHED: " + request.requestId());

        return mapper.writeValueAsString(response);
    }

    public void handleLlmResponse(String body) throws Exception {

        LlmResponse response = mapper.readValue(
                body, LlmResponse.class);

        System.out.println(
                "LLM RESPONSE RECEIVED: " + response.requestId());

        InputForm form = response.inputForm();

        ValidationResult validation = validationService.validate(form);

        System.out.println(
                "VALIDATION ERRORS: " + validation.errors());

        if (response.requiresReview() || !validation.valid()) {

            System.out.println(
                    "MANUAL REVIEW REQUIRED: " + response.requestId());

            return;
        }

        producerTemplate.sendBody(
                "direct:createApplicant",
                mapper.writeValueAsString(form));

        System.out.println(
                "APPLICANT SUBMITTED: " + response.requestId());
    }

    // 纸质申请：OCR → Ollama → Validation
    public String submitPaper(Path photo) throws Exception {

        if (!ollamaAvailable()) {
            throw new ServiceUnavailableException(
                    "Local Ollama model qwen3-vl:8b is unavailable");
        }

        String ocrJson = ocrService.recognizeDetailed(photo);

        String requestId = UUID.randomUUID().toString();

        LlmRequest request = new LlmRequest(
                requestId,
                Files.readAllBytes(photo),
                ocrJson);

        producerTemplate.sendBody(
                "jms:queue:llm.request",
                mapper.writeValueAsString(request));

        System.out.println("LLM REQUEST SENT: " + requestId);

        return requestId;
    }

    private boolean ollamaAvailable() {
        try {
            String url = System.getenv().getOrDefault(
                    "OLLAMA_URL",
                    "http://host.docker.internal:11434");

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url + "/api/tags"))
                    .GET()
                    .build();

            HttpResponse<String> response = HttpClient.newHttpClient().send(
                    request,
                    HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() != 200) {
                return false;
            }

            JsonNode models = mapper.readTree(response.body())
                    .path("models");

            for (JsonNode model : models) {
                if ("qwen3-vl:8b".equals(
                        model.path("name").asText())) {
                    return true;
                }
            }

            return false;
        } catch (Exception e) {
            return false;
        }
    }
}
