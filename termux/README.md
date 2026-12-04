# MY JARVIS — Termux starter

This is the first Termux-native companion for the existing Android project. It provides a local Hindi/English command loop, optional Android speech input/output through Termux:API, Gemini chat, and local conversation memory.

## Requirements
- Android with Termux installed from a trusted source (F-Droid or the official Termux GitHub releases).
- Termux:API app installed from the same source family as Termux, plus the Termux:API package.
- Internet for Gemini chat. Text-only local commands and memory work offline.
- A Gemini API key supplied privately as an environment variable. Never commit API keys.

## Install
Open Termux and run:

```sh
pkg update -y
pkg install -y git python termux-api
git clone --branch termux-jarvis-bootstrap https://github.com/ghanshyamsaran495-boop/MY-JARVIS-android-.git
cd MY-JARVIS-android-/termux
bash install.sh
```

If the repository folder already exists, use `cd MY-JARVIS-android-/termux && bash install.sh` instead.

Set your key for the current Termux session:

```sh
export GEMINI_API_KEY='YOUR_KEY'
```

Then run:

```sh
python jarvis.py
```

To keep the key between sessions, add the export line to `~/.bashrc` using a local editor. Do not share the key in chat or commit it to GitHub.

## Commands
- Type a message and Jarvis sends it to Gemini when a key is configured.
- `/voice` asks Android speech recognition for one utterance (requires Termux:API).
- `/speak on` or `/speak off` toggles spoken replies.
- `/memory` shows the local memory file location.
- `/clear` clears the current chat context.
- `/exit` closes Jarvis.

## Current limitations
This is a working starter, not yet a replacement for the full Android app. Termux cannot silently provide a permanent hotword listener, arbitrary UI tapping, or every Android accessibility action by itself. Those require explicit Android permissions, the companion app/AccessibilityService, and user approval. Background execution is subject to Android battery and process limits. The existing Android project remains separate and is not removed by this Termux starter.
