#!/usr/bin/env python3
"""MY JARVIS Termux starter: local commands, optional Termux:API voice, Gemini chat."""
from __future__ import annotations

import json
import os
import subprocess
import sys
import urllib.error
import urllib.request
from pathlib import Path

HOME = Path.home()
APP_DIR = HOME / ".myjarvis"
CONFIG_PATH = APP_DIR / "config.json"
DEFAULT_CONFIG = {
    "model": os.getenv("GEMINI_MODEL", "gemini-2.5-flash"),
    "language": "hi-IN",
    "speak_replies": True,
    "memory_file": "~/.myjarvis/memory.json",
}
SYSTEM_PROMPT = (
    "You are MY JARVIS, a helpful Android personal assistant. "
    "Reply naturally and concisely. Use Hindi by default, and English when the user does. "
    "Never claim you performed phone actions unless a connected tool confirms it. "
    "Do not request passwords, OTPs, API keys, or private credentials."
)


def load_json(path: Path, fallback):
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError):
        return fallback


def run_termux(command: list[str]) -> str | None:
    try:
        result = subprocess.run(command, capture_output=True, text=True, timeout=45)
        if result.returncode == 0:
            return result.stdout.strip()
    except (FileNotFoundError, subprocess.TimeoutExpired):
        pass
    return None


class Jarvis:
    def __init__(self):
        APP_DIR.mkdir(parents=True, exist_ok=True)
        self.config = load_json(CONFIG_PATH, DEFAULT_CONFIG.copy())
        self.memory_path = Path(os.path.expanduser(self.config.get("memory_file", "~/.myjarvis/memory.json")))
        self.memory = load_json(self.memory_path, [])
        self.history = []
        self.speak_enabled = bool(self.config.get("speak_replies", True))

    def say(self, text: str):
        print(f"JARVIS: {text}")
        if self.speak_enabled:
            run_termux(["termux-tts-speak", "-l", "hi", "-r", "1.0", text[:3500]])

    def save_memory(self):
        self.memory_path.parent.mkdir(parents=True, exist_ok=True)
        self.memory_path.write_text(json.dumps(self.memory[-100:], ensure_ascii=False, indent=2), encoding="utf-8")

    def listen_once(self) -> str | None:
        print("Listening… बोलिए।")
        result = run_termux(["termux-speech-to-text"])
        if result:
            print(f"YOU: {result}")
        else:
            self.say("आवाज़ पहचान उपलब्ध नहीं है। Termux:API ऐप और पैकेज जाँचें।")
        return result

    def gemini(self, prompt: str) -> str:
        api_key = os.getenv("GEMINI_API_KEY", "").strip()
        if not api_key:
            return "Gemini चलाने के लिए GEMINI_API_KEY सेट करें। API key को किसी के साथ साझा न करें।"
        model = self.config.get("model", "gemini-2.5-flash")
        url = f"https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent?key={api_key}"
        contents = []
        for item in self.history[-12:]:
            contents.append({"role": item["role"], "parts": [{"text": item["text"]}]})
        contents.append({"role": "user", "parts": [{"text": prompt}]})
        payload = {
            "systemInstruction": {"parts": [{"text": SYSTEM_PROMPT}]},
            "contents": contents,
            "generationConfig": {"temperature": 0.6, "maxOutputTokens": 700},
        }
        request = urllib.request.Request(
            url,
            data=json.dumps(payload).encode("utf-8"),
            headers={"Content-Type": "application/json"},
            method="POST",
        )
        try:
            with urllib.request.urlopen(request, timeout=35) as response:
                data = json.loads(response.read().decode("utf-8"))
            answer = data["candidates"][0]["content"]["parts"][0]["text"].strip()
            self.history.extend([
                {"role": "user", "text": prompt},
                {"role": "model", "text": answer},
            ])
            self.memory.extend([
                {"role": "user", "text": prompt},
                {"role": "assistant", "text": answer},
            ])
            self.save_memory()
            return answer
        except urllib.error.HTTPError as exc:
            detail = exc.read().decode("utf-8", errors="replace")[:500]
            return f"Gemini API error ({exc.code}): {detail}"
        except (urllib.error.URLError, TimeoutError, KeyError, IndexError, json.JSONDecodeError) as exc:
            return f"Gemini से कनेक्शन/उत्तर में समस्या: {exc}"

    def handle(self, raw: str) -> bool:
        command = raw.strip()
        lower = command.lower()
        if not command:
            return True
        if lower in {"/exit", "exit", "quit", "बंद हो जाओ"}:
            self.say("ठीक है। फिर मिलेंगे!")
            return False
        if lower == "/voice":
            spoken = self.listen_once()
            if spoken:
                self.say(self.gemini(spoken))
            return True
        if lower == "/speak on":
            self.speak_enabled = True
            self.say("आवाज़ चालू कर दी है।")
            return True
        if lower == "/speak off":
            self.speak_enabled = False
            print("JARVIS: आवाज़ बंद कर दी है।")
            return True
        if lower == "/clear":
            self.history.clear()
            self.say("इस चैट का संदर्भ साफ़ कर दिया है। स्थानीय memory file सुरक्षित है।")
            return True
        if lower == "/memory":
            self.say(f"स्थानीय memory: {self.memory_path}")
            return True
        self.say(self.gemini(command))
        return True


def main():
    APP_DIR.mkdir(parents=True, exist_ok=True)
    if not CONFIG_PATH.exists():
        CONFIG_PATH.write_text(json.dumps(DEFAULT_CONFIG, indent=2), encoding="utf-8")
    jarvis = Jarvis()
    jarvis.say("नमस्ते! MY JARVIS तैयार है। /voice बोलकर आवाज़ से बात करें।")
    while True:
        try:
            raw = input("YOU (/voice, /speak on/off, /memory, /clear, /exit): ")
        except (EOFError, KeyboardInterrupt):
            print()
            break
        if not jarvis.handle(raw):
            break


if __name__ == "__main__":
    main()
