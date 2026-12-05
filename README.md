# sentiment-api

Сервис анализа тональности текста на **Spring Boot 3.5 / Java 21** с локальной
LLM (**Ollama + qwen2.5:0.5b**), словарным fallback, кэшем ответов и метриками
Prometheus. Приложение собрано для развёртывания в Minikube,
но полностью запускается и локально.

## Возможности

- `GET /api/sentiment?text=...&engine=llm|local` — анализ текста.
- `POST /api/sentiment` с JSON `{"text": "...", "engine": "llm"}`.
- `engine=llm` (по умолчанию) — запрос в Ollama с таймаутами, одним повтором,
  валидацией JSON-ответа и fallback на словарь.
- `engine=local` — только словарная эвристика (быстро, CPU-bound); используется
  для демонстрации HPA под нагрузкой.
- Кэш успешных LLM-ответов по SHA-256 текста (LRU, по умолчанию 1000 записей).
- `GET /api/stats` — счётчики запросов, тональностей, LLM, fallback и кэша.
- `GET /` — мини-UI без внешних CDN (нужен для скриншотов).
- Actuator: `/actuator/health/liveness`, `/actuator/health/readiness`,
  `/actuator/prometheus`, `/actuator/info`.

## Стек

| Компонент | Версия |
|---|---|
| Java | 21 (Temurin) |
| Spring Boot | 3.5.16 |
| Maven | 3.9.16 (wrapper) |
| Ollama | alpine/ollama, модель `qwen2.5:0.5b` |
| Метрики | Micrometer + Prometheus registry |
| Runtime-образ | Alpine 3.24 + кастомный `jlink`-runtime |

## Структура

```
pom.xml, mvnw, .mvn/                  Maven-проект и wrapper
src/main/java/ru/mephi/sentiment/
    SentimentApplication.java          точка входа
    SentimentController.java           REST API (GET/POST /api/sentiment, /api/stats)
    SentimentService.java              сценарий: LLM → fallback, кэш
    OllamaClient.java                  HTTP-клиент Ollama + few-shot промпт
    LlmResponseParser.java             извлечение и валидация JSON-ответа LLM
    FallbackLexicon.java               словарная эвристика ru/en + отрицания
    SentimentMetrics.java              метрики Micrometer и /api/stats
    OllamaProperties.java              конфигурация через env
    ApiExceptionHandler.java           JSON-ошибки 400
    dto/                               SentimentRequest/Response, ErrorResponse
src/main/resources/
    application.yml                    конфигурация
    static/index.html                  мини-UI
src/test/java/ru/mephi/sentiment/      JUnit 5 тесты (34 шт.)
Dockerfile                             multi-stage сборка образа приложения
docker/ollama-qwen.Dockerfile          образ Ollama с запечённой моделью
docker/build-minimal-jre.sh            сборка урезанного jlink-runtime
monitoring/values.yaml                 values kube-prometheus-stack
monitoring/dashboard-sentiment.json    собственный дашборд Grafana
monitoring/grafana-dashboard-configmap.yaml  ConfigMap с дашбордом
k8s/                                   манифесты Kubernetes (namespace, ollama,
                                       app, Service, Ingress, HPA, ServiceMonitor)
```

## Локальный запуск

Нужны JDK 21, Docker и запущенный Ollama с моделью `qwen2.5:0.5b`.

```bash
# 1. Ollama (если ещё не запущен)
docker run -d --name ollama -p 11434:11434 localhost:5000/ollama-qwen:0.5b

# 2. Приложение из jar
./mvnw -DskipTests package
OLLAMA_URL=http://localhost:11434 java -jar target/sentiment-api-1.0.0.jar

# или сразу контейнером (host network — приложение видит Ollama на localhost)
docker run -d --name sentiment-api --network host \
  -e OLLAMA_URL=http://127.0.0.1:11434 \
  localhost:5000/sentiment-api:1.0.0
```

### Манифесты (`k8s/`)

| Файл | Что создаёт |
|---|---|
| `namespace.yaml` | namespace `sentiment` |
| `ollama-deployment.yaml` | Deployment `ollama`, 1 реплика, стратегия Recreate, образ с моделью, probes `/api/tags` |
| `ollama-service.yaml` | ClusterIP `ollama:11434` |
| `app-deployment.yaml` | Deployment `sentiment-api`, 3 реплики, probes, non-root (uid 10001), RollingUpdate `maxSurge=1/maxUnavailable=0` |
| `app-service.yaml` | Service `app-service`, `LoadBalancer`, порт 80 → `http` (8080) |
| `app-ingress.yaml` | Ingress nginx, host `sentiment.local`, path `/` |
| `app-hpa.yaml` | HPA `autoscaling/v2`, 3..8 реплик, target CPU 50% |
| `loadtest-job.yaml` | Job `fortio` для демонстрации HPA (50 соединений, 180 c, `engine=local`); применяется скриптом, в `kustomization.yaml` не входит |
| `servicemonitor.yaml` | ServiceMonitor для kube-prometheus-stack (фаза 4) |
| `kustomization.yaml` | все ресурсы |

Особенности:

- у контейнера приложения и у Service **именованный порт `http`** — по этому
  имени ServiceMonitor находит endpoint;
- у всех контейнеров заданы `requests`/`limits` (нода маленькая, без лимитов
  есть риск OOM-kill); суммарные limits ≈ 6.8 ГиБ;
- приложение работает non-root (`runAsNonRoot`, uid 10001) с
  `allowPrivilegeEscalation: false` и `capabilities.drop: [ALL]`;
- Ollama — официальный образ, работает от root: допустимо для локального
  кластера, томов хоста и лишних capabilities у контейнера нет;
- `topologySpreadConstraints` распределяет реплики по двум нодам, но не
  блокирует планирование, если одна нода заполнена;
- у образа приложения `imagePullPolicy: Always`: локальный registry использует
  изменяемый тег `1.0.0`, и после пересборки `rollout restart` должен подхватить
  новый digest, а не закешированный старый образ.

## API

### `GET /api/sentiment`

Параметры: `text` (обязательный, 1..2000 символов), `engine` (`llm` по
умолчанию или `local`).

```json
{
  "text": "Отличный сервис, всё быстро!",
  "sentiment": "positive",
  "confidence": 0.9,
  "model": "qwen2.5:0.5b",
  "source": "llm",
  "latency_ms": 191
}
```

`source`: `llm` — ответ модели, `fallback` — словарь после ошибки/таймаута/
невалидного ответа LLM, `local` — `engine=local`.

### `POST /api/sentiment`

```bash
curl -s -X POST -H 'Content-Type: application/json' \
  -d '{"text":"The package arrived on Tuesday.","engine":"llm"}' \
  http://localhost:8080/api/sentiment
```

### `GET /api/stats`

```json
{
  "total": 11,
  "bySentiment": {"positive": 4, "negative": 5, "neutral": 2},
  "llm": {"ok": 7, "error": 1, "timeout": 0, "invalid": 0},
  "cache": {"hits": 1, "misses": 8, "size": 7},
  "fallback": 1
}
```

### Ошибки

Пустой текст, текст длиннее 2000 символов, неизвестный `engine` и битый JSON
возвращают `400` с телом:

```json
{
  "timestamp": "2026-12-05T13:53:32.750Z",
  "status": 400,
  "error": "Bad Request",
  "message": "text must be at most 2000 characters",
  "path": "/api/sentiment"
}
```

## Переменные окружения

| Переменная | По умолчанию | Назначение |
|---|---|---|
| `OLLAMA_URL` | `http://localhost:11434` | базовый URL Ollama |
| `OLLAMA_MODEL` | `qwen2.5:0.5b` | имя модели |
| `OLLAMA_CONNECT_TIMEOUT_MS` | `3000` | TCP connect timeout |
| `OLLAMA_TIMEOUT_SECONDS` | `20` | read timeout запроса |
| `OLLAMA_MAX_RETRIES` | `1` | повторов после первой ошибки |
| `SENTIMENT_CACHE_SIZE` | `1000` | максимум записей кэша |
| `SERVER_PORT` | `8080` | порт HTTP |

## Метрики Prometheus

| Метрика | Тип | Описание |
|---|---|---|
| `sentiment_requests_total{result}` | counter | запросы по итоговой тональности |
| `sentiment_llm_calls_total{outcome}` | counter | LLM: `ok`, `error`, `timeout`, `invalid` |
| `sentiment_llm_latency_seconds` | timer | время ожидания Ollama |
| `sentiment_fallback_total` | counter | ответы из словаря |
| `sentiment_cache_hits_total` | counter | попадания в кэш |
| `sentiment_cache_misses_total` | counter | промахи кэша |
| `sentiment_cache_size` | gauge | текущий размер кэша |
| `http_server_requests_seconds` | timer | стандартные HTTP-метрики |
| `jvm_memory_used_bytes` | gauge | стандартные JVM-метрики |

Все метрики имеют тег `application="sentiment-api"`.

## Тесты

```bash
./mvnw test
# Tests run: 34, Failures: 0, Errors: 0, Skipped: 0
```

Покрыты: словарь (ru/en, отрицания, нейтраль), парсер ответа LLM (валидный JSON,
текст вокруг JSON, markdown, double-encoded JSON, невалидное значение),
`@WebMvcTest` контроллера (200/400, GET/POST, stats) и сценарии сервиса
(кэш, fallback при ошибке/таймауте, `engine=local`).

## Поведение LLM и fallback

- Промпт: few-shot на русском и английском, три примера, требование вернуть
  только `{"sentiment":"positive|negative|neutral"}`; `temperature=0`,
  `num_predict=24`, фиксированный `seed=42` для воспроизводимости.
- `format=json`, ответ валидируется по трём классам (плюс синонимы);
  всё остальное — `invalid` и fallback.
- 1 повтор при сетевой ошибке/таймауте; connect timeout 3 с, read timeout 20 с.
- Успешные ответы кэшируются по SHA-256; fallback не кэшируется, чтобы после
  восстановления Ollama сервис снова отвечал моделью.
