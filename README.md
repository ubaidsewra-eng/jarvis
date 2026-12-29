# Orion model engine

This branch extends the existing Orion Android app with a three-task model router, a GGUF model downloader, and a CPU-first llama.cpp Android inference integration.

## Model catalogue

Open **Setup → Manage on-device AI models** in Orion.

| Purpose | Model | Approximate download |
|---|---|---:|
| Chat | Qwen 2.5 1.5B Instruct Q4_K_M | 1.12 GB |
| Reasoning | DeepSeek R1 Distill Qwen 1.5B Q4_K_M | 1.12 GB |
| Coding | Qwen 2.5 Coder 1.5B Instruct Q4_K_M | 1.12 GB |

These are pretrained third-party open-weight models, not models trained by this project. The GGUF files are downloaded on demand from their official model repositories. The three sources and filenames are checked by `scripts/check-model-downloads.sh`.

Download only the model you need first. All three require roughly 3.4 GB plus temporary storage. Wi-Fi is recommended.

## Local inference

The Android app includes a JNI/Kotlin integration based on the official llama.cpp Android example. The current native configuration is CPU-first, arm64-v8a, with a conservative 2,048-token context and one model loaded at a time to reduce memory pressure.

**Validation status:** Android build and device inference are separate tests. A successful APK build proves compilation only. The model still needs to be downloaded on a phone and exercised on physical hardware to measure memory use, speed, and stability. GPU offload is not enabled in this initial integration.

## Hybrid operating modes

Open **Settings → AI mode** to choose how Orion handles prompts:

- **Hybrid (default):** try the matching on-device model first. If it is not downloaded or local inference fails, use the configured OpenAI-compatible server.
- **Local only:** use downloaded GGUF files on the phone. No prompt is sent to the configured server.
- **Online only:** send prompts to the configured OpenAI-compatible server. This requires a reachable server URL and the selected model names.

Hybrid mode does not provide a hosted AI service by itself. To use its online fallback, configure a reachable Ollama-compatible or other OpenAI-compatible endpoint in Settings. If no server is configured, hybrid mode uses local inference whenever the required model is present.

## Model routing

Orion routes prompts to one of the three local model files:

- Chat → Qwen 2.5 1.5B Instruct
- Reasoning → DeepSeek R1 Distill Qwen 1.5B
- Coding → Qwen 2.5 Coder 1.5B Instruct

The app loads only the selected model, rather than holding all three in RAM at once.

## Optional network model server

The existing OpenAI-compatible local server path remains available. For example, on a separate computer with Ollama:

```bash
ollama pull qwen2.5:3b
ollama pull deepseek-r1:8b
ollama pull qwen2.5-coder:7b
```

Enter that computer's LAN address in Orion Setup, for example:

```
http://192.168.1.20:11434/v1
```

Use the exact model tags shown by `ollama list`. This path is optional; the on-device runtime does not require Ollama.

## Privacy and network

When using downloaded GGUF files, prompts are processed locally on the phone after the model is downloaded. The first download requires internet. If the optional Ollama path is configured, prompts are sent to that configured server. The app allows cleartext HTTP for local-network endpoints; use a trusted private network and do not expose an unauthenticated Ollama server to the public internet.

## Third-party runtime

The Android inference binding is based on [ggml-org/llama.cpp](https://github.com/ggml-org/llama.cpp), which is licensed under MIT. See the upstream repository for its license and Android implementation notes.
