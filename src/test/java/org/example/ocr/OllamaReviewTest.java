
package org.example.ocr;


import java.nio.file.Path;
import java.nio.file.Paths;
import org.junit.jupiter.api.Test;
import org.example.model.InputForm;
public class OllamaReviewTest {

    @Test
    void test() throws Exception {
        Path photo = Path.of("photos/handwrite2.png");

        String ocrJson = new OcrService()
                .recognizeDetailed(photo);

        var result = new OllamaReviewService()
                .review(java.nio.file.Files.readAllBytes(photo), ocrJson);

        System.out.println("=== INPUT FORM ===");
        System.out.println(
                new com.fasterxml.jackson.databind.ObjectMapper()
                        .writerWithDefaultPrettyPrinter()
                        .writeValueAsString(result.inputForm()));

        System.out.println("=== REQUIRES REVIEW ===");
        System.out.println(result.requiresReview());
    }
}
