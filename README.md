# Orion model engine

This branch adds a free-first model router to the existing Android app.

## What is implemented

- Task routing for everyday chat, deeper reasoning, and coding.
- Configurable model names for each task.
- An OpenAI-compatible chat-completions client.
- Local-first integration with Ollama. No paid API key is required when using a local Ollama server.
- Existing Gemini code is no longer required for normal text answers on this branch.

## Important limitation

The Android app does not contain model weights yet. It connects to a model server that you control. A phone-only, fully offline model runtime is a separate integration and needs a smaller quantized model plus native Android inference support. Do not treat the default model names as downloaded models or as guaranteed to run on the phone.

## Suggested free model setup

On a computer with Ollama installed, download models such as:

```bash
ollama pull qwen2.5:3b
ollama pull deepseek-r1:8b
ollama pull qwen2.5-coder:7b
```

Run Ollama so the phone can reach it over the same Wi-Fi network. In Orion Setup, enter the computer's LAN address, for example:

```
http://192.168.1.20:11434/v1
```

Use the exact model tags shown by `ollama list` in the three model fields. The example models need enough RAM and storage on the computer; choose smaller quantized models for weaker hardware.

## Model routing

- Chat: default `qwen2.5:3b`
- Reasoning: default `deepseek-r1:8b`
- Coding: default `qwen2.5-coder:7b`

These are practical open-weight starting points, not claims of equivalence to proprietary GPT, Claude, or DeepSeek frontier systems. Output quality and speed depend on the hardware and model quantization.

## Network and privacy

The app sends prompts to the configured endpoint. With a local Ollama server, prompts remain on your local network unless that server is configured to forward them elsewhere. The app allows cleartext HTTP for local-network endpoints; use a trusted private network and do not expose an unauthenticated Ollama server to the public internet.
