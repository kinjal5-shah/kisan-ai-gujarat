# 04 · Development

## 1. Technology stack

| Area | Technology | Version |
|---|---|---|
| Language (app) | Kotlin | 2.2.10 |
| UI | Jetpack Compose, Material 3 | BOM 2026.02.01 |
| Build | Gradle / Android Gradle Plugin | 9.6.0 / 9.5.3 |
| Android | minSdk 24 (Android 7.0), target/compile SDK 37 | |
| On-device LLM | MediaPipe LLM Inference (`com.google.mediapipe:tasks-genai`) | 0.10.27 |
| Model | Gemma 2B-it, quantised (int4 preferred, int8 supported) | |
| Async | Kotlin coroutines / Flow | 1.10.2 |
| Architecture | AndroidX ViewModel | 2.9.0 |
| Pack builder | Python + `cryptography` | Python ≥ 3.11 |
| JDK for builds | JDK 17+ (Android Studio's bundled JBR) | |

Against the approved stack: the deliverable is a mobile app, so the Java/.NET service, Angular/React and
PostgreSQL items apply to the server-side integration that follows selection (see
[08-compliance.md](08-compliance.md#2-technology-stack-rule-4)). Python is used only in the AI/content pipeline.

## 2. Repository layout

```
Kheedut_Saathi/
├── app/
│   ├── src/main/java/com/example/khedut_saathi/
│   │   ├── MainActivity.kt            entry point; forwards memory pressure to the ViewModel
│   │   ├── AppViewModel.kt            state, orchestration, model import, eval runner
│   │   ├── ai/                        LlmEngine, Assistant (RAG), PromptBuilder, ResourceMonitor
│   │   ├── data/                      HashEmbedder, KnowledgePack (format, verify, search, store)
│   │   ├── form/                      FormAssist (schema, extractor, survey store)
│   │   ├── sync/                      connectivity, UpdateManager, Telemetry, Settings
│   │   └── ui/                        Screens, Strings (en/gu), theme
│   ├── src/main/assets/               bundled pack, public key, eval set, form schema
│   ├── src/debug/AndroidManifest.xml  debug-only: allow plain HTTP for the LAN demo
│   └── src/test/                      JVM unit tests
├── tools/pack_builder/
│   ├── build_pack.py                  CLI: keygen · build · verify · search · eval
│   ├── embedder.py                    hash-v1 (must match HashEmbedder.kt)
│   ├── serve_demo.py                  demo OTA + telemetry endpoint
│   ├── content/                       pack v1 content (en/gu)
│   └── content_update/                extra content for pack v2
├── docs/                              this documentation
└── README.md
```

## 3. Development environment setup

1. Install **Android Studio** (includes JDK 17+ and the Android SDK). Open the project folder; Gradle syncs.
2. Install **Python 3.11+** and run `pip install cryptography` (for the pack builder only).
3. Command-line builds (Windows PowerShell):
   ```powershell
   $env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
   .\gradlew.bat testDebugUnitTest assembleDebug
   ```
4. Model for local testing: see [06-deployment.md §3](06-deployment.md#3-model-provisioning).

## 4. Coding standards

- **Kotlin:** official Kotlin style; one responsibility per file; UI holds no business logic.
- **Offline rule:** code on the question path (`ai/`, `data/`) never touches the network. Network code lives only in `sync/`.
- **Heavy work off the main thread:** model load, pack load and file copies run on `Dispatchers.IO`; generation on `Dispatchers.Default`.
- **Fail safe:** a missing or broken model means extractive mode, not a crash; a bad pack is rejected and the previous one stays.
- **Parity rule:** any change to `embedder.py` must be mirrored in `HashEmbedder.kt`, the golden values in
  `HashEmbedderTest` regenerated, and all packs rebuilt.
- **No secrets:** keys, keystores and `local.properties` are never committed.
- **Comments** explain *why* (decisions, limits), not *what*.

## 5. How-to guides

### 5.1 Add or change knowledge content
1. Edit or add a JSON file in `tools/pack_builder/content/`. Each entry has `topic`, `source`, and `en` / `gu`
   blocks with `title` and `text`. Keep each passage under about 700 characters and write both languages.
2. Build and evaluate:
   ```bash
   cd tools/pack_builder
   python build_pack.py build --version <N> --out ../../app/src/main/assets/packs/bundled.pack
   python build_pack.py eval ../../app/src/main/assets/packs/bundled.pack ../../app/src/main/assets/eval.json
   ```
3. Add eval questions for new topics to `app/src/main/assets/eval.json` (`"expect": ["<topic>"]`).
4. To ship without an app release, build with `--publish dist` and upload `dist/` to the pack server.

### 5.2 Debug retrieval
```bash
python build_pack.py search <pack> "મગફળીમાં જીપ્સમ ક્યારે આપવું?"
```
Shows the top 3 passages, their similarity, and `*` if above the answer threshold.

### 5.3 Change the model
Put a MediaPipe `.task`/`.bin` in the app's `models` folder or use **Settings → Import model file**. Naming drives
detection: `gpu` → GPU backend; `qwen` / `llama` → that chat format; otherwise Gemma.

### 5.4 Replace the form
Swap `app/src/main/assets/croptrack_form.json` (same structure). Add new crops, seasons or units to the
dictionaries in `FormExtractor` and add a test in `FormExtractorTest`.

## 6. Development log

The record of what was built in each increment and why. Defects found along the way are in
[05-testing.md §5](05-testing.md#5-defect-log).

| Increment | Date | What was built | Key decisions |
|---|---|---|---|
| 1 | 18 Dec | Pack format and signing; Python pack builder; `hash-v1` embedder (Python + Kotlin); RAG pipeline with guardrail; MediaPipe engine; resource throttling; chat, survey, performance and settings screens; form extraction; OTA with rollback; telemetry; synthetic bilingual content; eval set; README | ADR-1 to ADR-7 |
| 2 | 18 Dec | IDF weighting stored in the signed manifest | First eval scored 84.6% because common words ("what is", "કેવી રીતે") dominated; IDF raised it to 92.3% and made off-topic questions get refused |
| 3 | 18 Dec | First full Gradle build and unit tests (embedder parity, form extraction) | Golden-value test pins the Python and Kotlin embedders together |
| 4 | 19 Dec | Gemma 2B engine: model detection, CPU/GPU backend, per-question sessions with grounded sampling, cancellation, token-budget prompt fitting, in-app model import with progress | Fresh session per question; prompt sized with the model's own tokenizer because Gujarati is token-heavy |
| 5 | 19 Dec | int8 and Gemma 2 / Gemma 3 1B model labels and selection order | int8 accepted; speed to be checked on the reference phone |
| 6 | 19 Dec | First emulator run. Fixed the start-up crash loop (D-09) with `ModelGuard`: load-attempt tracking, cache recovery, RAM/storage pre-checks, wait for copies to finish, remembered failures with Retry; readable model errors (D-10); no tok/s for extractive answers (D-11) | A native abort can't be caught, so the app records each load attempt before starting it and checks it on the next start |
