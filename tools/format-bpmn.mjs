/**
 * Format embedded engine JavaScript separately from the surrounding BPMN XML.
 * Invocation: npm run format or npm run format:check, from the repository root after npm ci.
 * These npm scripts call this file before Prettier; direct use is node tools/format-bpmn.mjs
 * with optional --check. A developer/CI invokes it while editing or checking model source.
 * No running services or BPMN state are required. It formats inline scripts in the local
 * model (or reports differences with --check); it never deploys models or moves tokens.
 */
import { readFile, writeFile } from "node:fs/promises";
import prettier from "prettier";

const path = "src/main/resources/bpmn/insurance_process_mod.bpmn";
const original = await readFile(path, "utf8");
let formatted = original;

/** Decode XML text entities so the JavaScript parser receives executable source. */
function decodeXml(text) {
    const entities = { lt: "<", gt: ">", amp: "&", quot: '"', apos: "'" };
    return text.replace(/&(lt|gt|amp|quot|apos|#\d+|#x[\da-f]+);/gi, (_, entity) =>
        entity.startsWith("#x")
            ? String.fromCodePoint(parseInt(entity.slice(2), 16))
            : entity.startsWith("#")
              ? String.fromCodePoint(parseInt(entity.slice(1), 10))
              : entities[entity]
    );
}

// Self-closing resource references have no inline source and must stay untouched.
for (const match of original.matchAll(/<camunda:script\b[^>]*>/g)) {
    if (match[0].endsWith("/>")) continue;
    const start = match.index + match[0].length;
    const end = original.indexOf("</camunda:script>", start);
    if (end < 0) throw new Error("Unclosed BPMN script");
    const body = original.slice(start, end).trim();
    const source = body.startsWith("<![CDATA[") ? body.slice(9, -3) : decodeXml(body);
    const javascript = await prettier.format(source, {
        parser: "babel",
        printWidth: 100,
        tabWidth: 2,
        trailingComma: "none"
    });
    // CDATA preserves JavaScript comparisons and HTTP query strings without XML escaping.
    formatted = formatted.replace(
        original.slice(match.index, end + "</camunda:script>".length),
        () => `${match[0]}<![CDATA[\n${javascript}]]></camunda:script>`
    );
}

if (process.argv.includes("--check")) {
    if (formatted !== original) {
        console.error("Embedded BPMN scripts need formatting");
        process.exitCode = 1;
    }
} else if (formatted !== original) {
    await writeFile(path, formatted);
}
