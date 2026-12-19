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

# 保持与原 A/B 测试相同的 OCR 输入
full_prompt = (
    prompt
    + "\n\nOCR-Referenzdaten:\n"
    + ocr
    + "\n\nNutze diese OCR-Daten gemäß den "
      "OCR-Entscheidungsregeln im Prompt."
)

payload = {
    "model": MODEL,
    "prompt": full_prompt,
    "images": [image],
    "think": False,
    "stream": True,
    "keep_alive": "10m",
    "options": {
        "temperature": 0,
        "seed": 42,
        "num_predict": 4096
    }
}

request = urllib.request.Request(
    API,
    data=json.dumps(payload).encode("utf-8"),
    headers={"Content-Type": "application/json"}
)

thinking_parts = []
answer_parts = []
stats = {}
start = time.monotonic()

# 流式写入：即使 Ctrl+C，也保留已生成内容
thinking_file = Path("debug-ocr-thinking.txt")
answer_file = Path("debug-ocr-answer.json")

print("=== Vision + OCR 实时调试 ===", flush=True)
print("Thinking 将实时显示；按 Ctrl+C 可停止。", flush=True)

try:
    with (
        thinking_file.open("w", encoding="utf-8") as tf,
        answer_file.open("w", encoding="utf-8") as af,
        urllib.request.urlopen(request, timeout=900) as r
    ):
        for line in r:
            if not line.strip():
                continue

            event = json.loads(line)

            thought = event.get("thinking", "")
            response = event.get("response", "")

            if thought:
                thinking_parts.append(thought)
                tf.write(thought)
                tf.flush()
                print(thought, end="", flush=True)

            if response:
                answer_parts.append(response)
                af.write(response)
                af.flush()

            if event.get("done"):
                stats = event
                break

except KeyboardInterrupt:
    print("\n\n[用户手动停止]", flush=True)

except Exception as exc:
    print(f"\n\n[运行异常] {exc}", flush=True)

elapsed = time.monotonic() - start
answer = "".join(answer_parts)

try:
    parsed = json.loads(answer)
    valid = True
except json.JSONDecodeError:
    parsed = {}
    valid = False

summary = {
    "duration_seconds": round(elapsed, 2),
    "input_tokens": stats.get("prompt_eval_count"),
    "output_tokens": stats.get("eval_count"),
    "done_reason": stats.get("done_reason"),
    "thinking_characters": sum(
        len(x) for x in thinking_parts
    ),
    "json_valid": valid,
    "weightKg": parsed.get("weightKg"),
    "allergyFlag": parsed.get("allergyFlag")
}

Path("debug-ocr-summary.json").write_text(
    json.dumps(summary, ensure_ascii=False, indent=2),
    encoding="utf-8"
)

print("\n\n=== 运行摘要 ===")
print(json.dumps(summary, ensure_ascii=False, indent=2))
print("\nThinking 已保存到 debug-ocr-thinking.txt")
print("模型回答已保存到 debug-ocr-answer.json")
