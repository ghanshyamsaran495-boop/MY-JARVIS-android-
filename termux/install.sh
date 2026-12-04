#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail
pkg update -y
pkg install -y python termux-api
mkdir -p "$HOME/.myjarvis"
cp jarvis.py "$HOME/.myjarvis/jarvis.py"
cp config.example.json "$HOME/.myjarvis/config.json"
echo
echo "MY JARVIS Termux starter installed."
echo "Run: python $HOME/.myjarvis/jarvis.py"
echo "Optional: export GEMINI_API_KEY='your-private-key'"
