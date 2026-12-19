
package org.example.ocr;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

public class OcrService {

    private static final String SWIFT_OCR = """
            import Foundation
            import Vision

            guard CommandLine.arguments.count > 1 else {
                fputs("Missing image path\\n", stderr)
                exit(1)
            }

            let imageURL = URL(
                fileURLWithPath: CommandLine.arguments[1]
            )

            let request = VNRecognizeTextRequest()
            request.recognitionLevel = .accurate
            request.recognitionLanguages = ["de-DE", "en-US"]
            request.usesLanguageCorrection = true

            do {
                let handler = VNImageRequestHandler(
                    url: imageURL,
                    options: [:]
                )

                try handler.perform([request])

                var observations: [[String: Any]] = []

                for observation in request.results ?? [] {
                    guard let candidate =
                        observation.topCandidates(1).first
                    else {
                        continue
                    }

                    let box = observation.boundingBox

                    observations.append([
                        "text": candidate.string,
                        "confidence": Double(candidate.confidence),
                        "x": Double(box.origin.x),
                        "y": Double(box.origin.y),
                        "width": Double(box.width),
                        "height": Double(box.height)
                    ])
                }

                let result: [String: Any] = [
                    "engine": "Apple Vision",
                    "coordinateSystem": "normalized_bottom_left",
                    "observations": observations
                ]

                let data = try JSONSerialization.data(
                    withJSONObject: result,
                    options: [.prettyPrinted, .sortedKeys]
                )

                guard let json = String(
                    data: data,
                    encoding: .utf8
                ) else {
                    throw NSError(
                        domain: "OCR",
                        code: 1,
                        userInfo: [
                            NSLocalizedDescriptionKey:
                                "Cannot encode JSON as UTF-8"
                        ]
                    )
                }

                print(json)

            } catch {
                fputs("OCR failed: \\(error)\\n", stderr)
                exit(1)
            }
            """;

    /**
     * 执行 Apple Vision OCR，返回包含坐标与置信度的 JSON。
     *
     * 坐标范围：0.0 ~ 1.0
     * 原点：图像左下角
     */
    public String recognizeDetailed(Path imagePath)
            throws IOException, InterruptedException {

        Path image = imagePath.toAbsolutePath();

        if (!Files.isRegularFile(image)) {
            throw new IOException("Image not found: " + image);
        }

        Path swiftFile = Files.createTempFile(
                "insurance-ocr-", ".swift");

        try {
            Files.writeString(
                    swiftFile,
                    SWIFT_OCR,
                    StandardCharsets.UTF_8);

            Process process = new ProcessBuilder(
                    "swift",
                    swiftFile.toString(),
                    image.toString())
                    .redirectErrorStream(true)
                    .start();

            String output;

            try (var stream = process.getInputStream()) {
                output = new String(
                        stream.readAllBytes(),
                        StandardCharsets.UTF_8);
            }

            int exitCode = process.waitFor();

            if (exitCode != 0) {
                throw new IOException(
                        "Apple Vision OCR failed: " + output);
            }

            return output.trim();

        } finally {
            Files.deleteIfExists(swiftFile);
        }
    }

    /**
     * 保留原有接口：返回纯文本。
     *
     * 通过解析详细 OCR JSON 获取每段文字，
     * 避免重复运行 Apple Vision。
     */
    public String recognize(Path imagePath)
            throws IOException, InterruptedException {

        String detailed = recognizeDetailed(imagePath);

        return extractText(detailed);
    }

    /**
     * 从 OCR JSON 中提取文字。
     *
     * 当前实现不依赖 Jackson，
     * 但仅用于本类生成的受控 JSON 格式。
     */
    
    private static String extractText(String json)
            throws IOException {

        com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();

        com.fasterxml.jackson.databind.JsonNode root = mapper.readTree(json);

        com.fasterxml.jackson.databind.JsonNode observations = root.path("observations");

        if (!observations.isArray()) {
            throw new IOException(
                    "Invalid OCR JSON: observations is not an array");
        }

        StringBuilder result = new StringBuilder();

        for (com.fasterxml.jackson.databind.JsonNode item : observations) {
            String text = item.path("text").asText("");

            if (!text.isBlank()) {
                if (result.length() > 0) {
                    result.append('\n');
                }
                result.append(text);
            }
        }

        return result.toString();
    }

    public static void main(String[] args) throws Exception {

        Path image = Path.of(
                args.length > 0
                        ? args[0]
                        : "photos/handwrite2.png");

        OcrService ocr = new OcrService();

        // OCR 只运行一次
        String detailed = ocr.recognizeDetailed(image);

        Files.writeString(
                Path.of("ocr-detailed.json"),
                detailed,
                StandardCharsets.UTF_8);

        String text = extractText(detailed);

        Files.writeString(
                Path.of("ocr.txt"),
                text,
                StandardCharsets.UTF_8);

        System.out.println("=== APPLE VISION OCR ===");
        System.out.println(text);

        System.out.println();
        System.out.println("Saved to:");
        System.out.println("  ocr.txt");
        System.out.println("  ocr-detailed.json");
    }
}
