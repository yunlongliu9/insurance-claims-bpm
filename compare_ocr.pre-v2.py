import base64
import json
import time
import urllib.request
from pathlib import Path

MODEL = "qwen3-vl:8b"
API = "http://localhost:11434/api/generate"

image = base64.b64encode(
    Path("photos/handwrite2.png").read_bytes()
).decode("ascii")

prompt = Path(
    "photos/insurance-ocr-prompt.txt"
).read_text(encoding="utf-8")

ocr = Path("ocr.txt").read_text(encoding="utf-8")

ocr_extra = (
    "\n\nZusätzlicher automatisch erkannter OCR-Text:\n"
    + ocr
    + "\n\nDer OCR-Text ist eine unzuverlässige Hilfsquelle."
    + "\nPrüfe ihn anhand des Originalbildes."
    + "\nBei Unsicherheit verwende null und review."
    + "\nDurchgestrichene Zahlen können vom OCR"
    + " fälschlich zusammengefügt worden sein."
)

def run(name, full_prompt):
    payload = {
        "model": MODEL,
        "prompt": full_prompt,
        "images": [image],
        "think": False,
        "stream": True,
        "keep_alive": "10m",
        "options": {
            "temperature": 0,
            "seed": 42
        }
    }

    request = urllib.request.Request(
        API,
        data=json.dumps(payload).encode(),
        headers={"Content-Type": "application/json"}
    )

    print(f"\n=== Running {name} ===", flush=True)

    answer = []
    thinking = []
    stats = {}
    start = time.monotonic()

    with urllib.request.urlopen(request, timeout=900) as r:
        for line in r:
            if not line.strip():
                continue
            event = json.loads(line)
            answer.append(event.get("response", ""))
            thinking.append(event.get("thinking", ""))

            if event.get("done"):
                stats = event

    elapsed = time.monotonic() - start
    response_text = "".join(answer)
    thinking_text = "".join(thinking)

    Path(f"{name}.json").write_text(
        response_text, encoding="utf-8"
    )
    Path(f"{name}-thinking.txt").write_text(
        thinking_text, encoding="utf-8"
    )

    try:
        parsed = json.loads(response_text)
        valid = True
    except json.JSONDecodeError:
        parsed = {}
        valid = False

    result = {
        "input_tokens": stats.get("prompt_eval_count"),
        "cached_input_tokens": stats.get(
            "prompt_eval_cached_count", 0
        ),
        "output_tokens": stats.get("eval_count"),
        "total_tokens": (
            stats.get("prompt_eval_count", 0)
            + stats.get("eval_count", 0)
        ),
        "duration_seconds": round(elapsed, 2),
        "thinking_characters": len(thinking_text),
        "json_valid": valid,
        "done_reason": stats.get("done_reason"),
        "weightKg": parsed.get("weightKg"),
        "allergyFlag": parsed.get("allergyFlag"),
        "gender": parsed.get("gender"),
        "grossAnnualIncome": parsed.get(
            "grossAnnualIncome"
        ),
        "review": parsed.get("review")
    }

    print(json.dumps(
        result, ensure_ascii=False, indent=2
    ), flush=True)

    return result

results = {
    "vision_only": run("vision-only", prompt),
    "vision_plus_ocr": run(
        "vision-plus-ocr", prompt + ocr_extra
    )
}

Path("comparison.json").write_text(
    json.dumps(results, ensure_ascii=False, indent=2),
    encoding="utf-8"
)

print("\n========== COMPARISON ==========")
print(f"{'Metric':<22} {'Vision':>12} {'Vision+OCR':>12}")

for key in [
    "input_tokens",
    "output_tokens",
    "total_tokens",
    "duration_seconds",
    "thinking_characters",
    "json_valid",
    "weightKg",
    "allergyFlag"
]:
    a = results["vision_only"][key]
    b = results["vision_plus_ocr"][key]
    print(f"{key:<22} {str(a):>12} {str(b):>12}")

print("\nSaved comparison.json and model outputs.")
