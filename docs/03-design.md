# 03 · System Design

## 1. Architecture overview

Two parts:

1. **The Android app.** It does everything at question time, offline.
2. **The pack builder (Python CLI).** It runs on a laptop or server to turn reviewed content into a signed knowledge pack.

```mermaid
flowchart TB
    subgraph Phone["Android phone (offline)"]
        UI["UI · Jetpack Compose<br/>Chat · Survey · Performance · Settings<br/>ગુ/EN · Offline badge"]
        VM["AppViewModel<br/>state + orchestration"]
        AS["Assistant (RAG)<br/>retrieve → guardrail → prompt → stream"]
        PB["PromptBuilder<br/>token-budget fitting"]
        LLM["MediaPipe LLM Inference<br/>Gemma 2B quantised (CPU/GPU)"]
        RM["ResourceMonitor<br/>battery · heat · memory"]
        KP["KnowledgePack<br/>signed pack → in-memory vector index"]
        FA["FormAssist<br/>text → CropTrack fields"]
        ST[("App storage<br/>packs · model · surveys")]
        SY["UpdateManager · Telemetry<br/>(only when online)"]
    end
    subgraph Tools["Content pipeline (laptop/server)"]
        C["Content en/gu (JSON)"] --> BLD["build_pack.py<br/>embed · IDF · sign"]
        K[("Signing private key")] --> BLD
        BLD --> PK["pack-vN.pack + latest.json"]
    end
    UI --> VM --> AS --> KP
    AS --> PB --> LLM
    AS --> RM
    VM --> FA
    KP --> ST
    LLM --> ST
    VM --> SY
    PK -. HTTPS when online .-> SY
    PK -. bundled in APK .-> KP
```

### Layers (app)

| Package | Responsibility |
|---|---|
| `ui/` | Compose screens, i18n strings. No business logic. |
| `AppViewModel` | Screen state, lifecycle, coordination, concurrency guards |
| `ai/` | Runtime (`LlmEngine`), RAG (`Assistant`), prompts (`PromptBuilder`), throttling (`ResourceMonitor`) |
| `data/` | Pack format, signature verification, embeddings, vector search, pack install and rollback |
| `form/` | Form schema, bilingual extraction, offline survey store |
| `sync/` | Connectivity, OTA updates, telemetry, settings |

## 2. Key flows

### 2.1 Asking a question (offline)

```mermaid
sequenceDiagram
    actor U as Field worker
    participant UI as Chat screen
    participant VM as AppViewModel
    participant A as Assistant
    participant R as ResourceMonitor
    participant K as KnowledgePack
    participant M as Gemma (MediaPipe)
    U->>UI: "મગફળીની વાવણી ક્યારે કરવી?"
    UI->>VM: ask(question)
    VM->>A: ask(question, lang, pack, engine)
    A->>R: snapshot()
    alt PAUSED (hot / battery critical / low memory)
        A-->>UI: polite refusal with reason
    end
    A->>K: search(question, k=3)
    alt best similarity below 0.12
        A-->>UI: "Not in the offline knowledge pack"
    else
        A-->>UI: Sources [1] [2] [3]
        A->>M: prompt sized to token budget
        loop streaming
            M-->>UI: tokens
        end
        A-->>UI: metrics (tok/s, TTFT, retrieval ms)
    end
```

If no model is installed, step "Gemma" is replaced by **extractive mode**: the best passage in the chosen language,
cited as [1].

### 2.2 Signed pack update (back online)

```mermaid
sequenceDiagram
    participant S as Settings
    participant U as UpdateManager
    participant H as Pack server
    participant P as PackStore
    S->>U: checkAndInstall(serverUrl, currentVersion)
    U->>H: GET /latest.json
    H-->>U: latest.json (version 2, pack-v2.pack)
    alt not newer than current
        U-->>S: up to date
    else newer
        U->>H: GET /pack-v2.pack
        U->>P: install(file)
        P->>P: verify ECDSA signature + embedder + version
        P->>P: active → previous, new → active
        P-->>S: installed v2 (rollback available)
    end
```

### 2.3 Form assist

```mermaid
sequenceDiagram
    actor U as Field worker
    participant F as Survey screen
    participant X as FormExtractor
    participant D as SurveyStore
    U->>F: "મારું નામ રમેશ, ગામ જેતપુર, ૧૦ વીઘામાં મગફળી, ખરીફ, ટપક, આજે વાવણી"
    F->>X: extract(text)
    X-->>F: name, village, crop, area (acres), season, irrigation, date
    U->>F: review / correct, Save
    F->>D: save (offline queue, synced later)
```

## 3. Data design

### 3.1 Knowledge pack (`*.pack`, zip)

| Entry | Content |
|---|---|
| `manifest.json` | `name`, `version`, `createdAt`, `embedder` (`hash-v1`), `dim` (1024), `chunkCount`, `idf` (base64 float32[1024]) |
| `chunks.jsonl` | One passage per line: `id` (`<topic>#<lang>`), `title`, `source`, `lang`, `text`, `vec` (base64 float32[1024], L2-normalised) |
| `signature.sig` | ECDSA P-256 / SHA-256 over `manifest.json` bytes followed by `chunks.jsonl` bytes (DER) |

Each topic exists in English and Gujarati with the same topic id, so the app can show the passage in the user's
language (`KnowledgePack.sibling`).

### 3.2 Embedding: `hash-v1`

Identical implementations in Python ([`embedder.py`](../tools/pack_builder/embedder.py)) and Kotlin
([`HashEmbedder.kt`](../app/src/main/java/com/example/khedut_saathi/data/HashEmbedder.kt)); a unit test pins them
together with golden values.

1. Lower-case. Split into words: letters, combining marks (needed for Gujarati vowel signs) and digits.
2. Features: each word (`w:`) plus character 3- and 4-grams of `#word#` (`n:`).
3. FNV-1a 32-bit hash → bucket `h mod 1024`, sign from bit 16.
4. Multiply by the pack's per-bucket IDF; L2-normalise.
5. Search = dot product with every passage vector; top-k.

### 3.3 Other stores

| Store | Location | Format |
|---|---|---|
| Active / previous pack | `files/packs/active.pack`, `previous.pack` | Pack zip |
| Model | `Android/data/<app>/files/models/*.task \| *.bin` | MediaPipe model (exactly one kept) |
| Surveys | `files/surveys.jsonl` | `{form, savedAt, values{}, synced}` per line |
| Settings | SharedPreferences `settings` | server URL, consent, UI language |
| Telemetry counters | SharedPreferences `telemetry` | `queries`, `q_en`, `q_gu`, `offline`, `refused`, `avgTokensPerSec` |

### 3.4 CropTrack form schema

[`croptrack_form.json`](../app/src/main/assets/croptrack_form.json): `id`, bilingual titles, and fields with
`id`, `label_en`, `label_gu`, `type` (`text|number|date|choice`), `required`, `options`. Fields: farmer name, village,
crop, season, area (acres), sowing date, soil type, irrigation.

## 4. Component design notes

### 4.1 On-device runtime (DOM-01)
- **Engine:** MediaPipe LLM Inference 0.10.27. One `LlmInference` instance (weights + KV cache, 1280 tokens) stays loaded.
- **Per question:** a new `LlmInferenceSession`, so earlier questions can't leak into later answers. Settings:
  temperature 0.2, top-k 20, top-p 0.9, seed 7 (grounded, reproducible).
- **Streaming:** partial results go through a Kotlin `Flow`. Cancelling the flow cancels native generation, and the
  session is closed only after generation stops.
- **Model selection:** `ModelLocator` prefers Gemma 2B int4, then int8, then any Gemma, then other models.
  It takes the CPU/GPU backend and the chat format (Gemma / Qwen / Llama) from the file name.
- **Safe loading (`ModelGuard`):** MediaPipe builds a weight cache next to the app on first load, and a native
  abort can't be caught. So the guard records each load attempt before starting it and clears the record on success.
  If the record is still there on the next start, the last load killed the app: the guard clears the cache and
  retries once, then stops loading automatically. It also checks RAM (model size + 1.5 GB) and free storage first,
  waits until a copied model file stops growing, and remembers models that failed with an error, so start-up
  never loops on a bad model.
- **Token budget:** `PromptBuilder.fit` measures the prompt with the model's tokenizer and trims passages (shorter
  first, then fewer) until prompt + answer reserve (384 tokens, 256 when throttled) fits.

### 4.2 Resource throttling (FR-005)

| State | Trigger (any) | Behaviour |
|---|---|---|
| NORMAL | none | 3 passages, full answer budget |
| REDUCED | battery temp ≥ 41 °C · battery 6–20% unplugged · free RAM < 800 MB | 2 passages, shorter passages and answers |
| PAUSED | battery temp ≥ 45 °C · battery ≤ 5% unplugged · system low-memory or free RAM < 300 MB | No generation; user sees the reason |

When Android reports memory pressure (`onTrimMemory` ≥ RUNNING_LOW) and the app is idle, the model is unloaded and
reloaded on the next question.

### 4.3 Guardrails
- Similarity threshold 0.12: below it, the app refuses instead of answering (no ungrounded answers).
- The prompt says: answer only from the sources, cite [n], say "don't know" otherwise, max 5 sentences.
- Citations always show the passages the answer was built from.

### 4.4 Concurrency
Only one generation at a time: chat, evaluation and model import exclude each other (`busy`, `evalRunning`,
`importProgress`). Model load and unload are serialised with a mutex.

## 5. Security design

| Threat | Control |
|---|---|
| Tampered or fake knowledge pack | ECDSA P-256 signature verified before every load; public key in the APK, private key never in the repo |
| Downgrade attack | OTA install requires a strictly higher version |
| Broken update | Verify before swap; previous pack kept; one-tap rollback |
| Leaking personal data | No question text in telemetry; telemetry opt-in; surveys stay on the device |
| Plain-HTTP interception | Release build allows HTTPS only; plain HTTP is enabled in the debug build only, for the LAN demo; packs are signed either way |
| Secrets in code | None in the repo; `.gitignore` covers `tools/pack_builder/keys/` |
| Backup extraction | `allowBackup="false"` |

## 6. Architecture decisions (ADR summary)

| # | Decision | Alternatives considered | Why |
|---|---|---|---|
| ADR-1 | **MediaPipe LLM Inference** as the runtime | llama.cpp (GGUF) via JNI, MLC LLM | Listed in the problem statement; Maven dependency, no NDK build, CPU+GPU, streaming. Trade-off: `.task/.bin` instead of GGUF. |
| ADR-2 | **Gemma 2B-it**, 4-bit preferred, int8 supported | Qwen 2.5 1.5B, Llama 3.2 1–3B | Listed model; official MediaPipe builds; multilingual. Gemma 3 1B int4 as the speed fallback. |
| ADR-3 | **`hash-v1` lexical embeddings with IDF** | Neural embedding model (e.g. multilingual MiniLM) | Works for Gujarati with no extra model, deterministic, tiny, instant. Retrieval 92.3% on the eval set. Trade-off: no cross-language or synonym matching, handled by storing both languages. |
| ADR-4 | **In-memory brute-force vector search** | sqlite-vec, ObjectBox | Milliseconds for packs under ~5k passages; no native extension. Switch to sqlite-vec when packs exceed ~20k passages. |
| ADR-5 | **ECDSA P-256 signed zip packs** | Unsigned, checksum only | Integrity and authenticity offline; verifiable with the standard Android crypto API (minSdk 24). |
| ADR-6 | **Deterministic form extraction** | Ask the SLM to fill the JSON | Instant, offline, never invents values, testable. The SLM can be added later for free-form cases. |
| ADR-7 | **Python only for the pack builder** | Java CLI | Allowed by the stack rule ("Python only for AI"); the pack builder is the AI/content pipeline. The phone runs no Python. |

## 7. Integration path (after selection)

The system is standalone. To connect it to CropTrack:
1. Replace `croptrack_form.json` with the real schema; add a sync adapter that posts `surveys.jsonl` to the
   CropTrack API through the API gateway, with Keycloak sign-in.
2. Host packs and models in MinIO behind the gateway; `latest.json` becomes an API endpoint.
3. Telemetry goes to the platform's observability stack.
