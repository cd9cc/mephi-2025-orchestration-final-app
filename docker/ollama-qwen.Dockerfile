# syntax=docker/dockerfile:1
#
# Ollama image with the qwen2.5:0.5b model baked in, so the Kubernetes
# deployment does not need to download ~400 MB at runtime.
#
# Build:
#   docker build -f docker/ollama-qwen.Dockerfile -t localhost:5000/ollama-qwen:0.5b .
#
FROM alpine/ollama

ENV OLLAMA_KEEP_ALIVE=24h \
    OLLAMA_MODELS=/root/.ollama/models

# Start the server, wait for it, pull the model, then stop the server.
# The layers keep the downloaded weights; the entrypoint of the base image
# (ollama serve) is preserved.
RUN ollama serve > /tmp/ollama-serve.log 2>&1 & \
    pid=$!; \
    ready=0; \
    for i in $(seq 1 60); do \
        if ollama list >/dev/null 2>&1; then ready=1; break; fi; \
        sleep 1; \
    done; \
    if [ "$ready" != "1" ]; then cat /tmp/ollama-serve.log; exit 1; fi; \
    ollama pull qwen2.5:0.5b; \
    ollama list; \
    kill "$pid"; \
    wait "$pid" 2>/dev/null || true; \
    rm -f /tmp/ollama-serve.log

EXPOSE 11434
