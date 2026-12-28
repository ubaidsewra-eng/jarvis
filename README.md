# Orion model engine

This branch adds a free-first model router and an on-device GGUF model library to the existing Android app.

## Implemented

- Task routing for everyday chat, deeper reasoning, and coding.
- Configurable model names for each task.
- An OpenAI-compatible chat-completions client for a user-controlled local model server.
- An in-app model catalogue with DownloadManager downloads for three small quantized GGUF models.
- Model files are stored in Orion's private app-specific downloads folder; no broad storage permission is required.
- Existing Gemini code is not required for normal text answers on this branch.

## On-device model catalogue

Open **Setup → Manage on-device AI models** in Orion. The catalogue currently offers:

| Purpose | Model | Approximate download |
|---|---|---:|
| Chat | Qwen 2.5 1.5B Instruct Q4_K_M | 1.12 GB |
| Reasoning | DeepSeek R1 Distill Qwen 1.5B Q4_K_M | 1.12 GB |
| Coding | Qwen 2.5 Coder 1.5B Instruct Q4_K_M | 1.12 GB |

These are pretrained third-party open-weight models, not models trained by this project. Download only what you need; all three together require roughly 3.4 GB plus working space. Wi-Fi is recommended.

**Important:** this commit adds the model catalogue and downloader, not the native GGUF inference engine. Downloaded files are not yet loaded to answer prompts inside Orion. The next engineering step is integrating and testing llama.cpp Android inference in the existing app. Do not treat a downloaded file as a working model until that runtime integration is complete.

## Optional network model server

The current text-answer path can also connect to an OpenAI-compatible local model server. For example, on a separate computer with Ollama installed:

```bash
ollama pull qwen2.5:3b
ollama pull deepseek-r1:8b
ollama pull qwen2.5-coder:7b
```

Enter that computer's LAN address in Orion Setup, for example:

```
http://192.168.1.20:11434/v1
```

Use the exact model tags shown by `ollama list`. This server option is not required for the future on-device runtime.

## Model routing

- Chat: default `qwen2.5:3b`
- Reasoning: default `deepseek-r1:8b`
- Coding: default `qwen2.5-coder:7b`

These are open-weight model choices, not claims of equivalence to proprietary frontier systems. Output quality and speed depend on the hardware and model quantization.

## Network and privacy

The app downloads model files directly from their Hugging Face model repositories when the user taps Download. Prompts sent through the configured server go to that endpoint. With a local Ollama server, prompts remain on your local network unless that server is configured to forward them elsewhere. The app allows cleartext HTTP for local-network endpoints; use a trusted private network and do not expose an unauthenticated Ollama server to the public internet.
