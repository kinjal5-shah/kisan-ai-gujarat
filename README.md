# Khedut Saathi – Offline On-Device AI Assistant (Sarjan 2.0 · UC24)

An Android app that answers farming questions in **Gujarati and English** with **no internet**. It runs a quantised
small language model (SLM) on the phone and answers from a signed offline knowledge pack, with citations. It also
pre-fills a crop survey form from a spoken-style description, and when it is back online it installs signed pack updates.

> Standalone system. No Amnex product code was accessed. All content is **synthetic demo data**.

| | |
|---|---|
| Team | _⚠ fill in_ |
| Repository | _⚠ fill in GitHub URL_ |
| Deployed at | _⚠ fill in submission server URL_ |

## Documentation (SDLC)

Full documentation is in [`docs/`](docs/README.md):
[Plan & methodology](docs/01-project-plan.md) ·
[Requirements](docs/02-requirements.md) ·
[Design](docs/03-design.md) ·
[Development](docs/04-development.md) ·
[Testing](docs/05-testing.md) ·
[Deployment](docs/06-deployment.md) ·
[User guide](docs/07-user-guide.md) ·
[Compliance & gaps](docs/08-compliance.md)

## Architecture

```
┌─────────────────────────── Android app (Kotlin, Jetpack Compose) ───────────────────────────┐
│ UI (DOM-03)       Chat + citations · ગુ/EN toggle · Offline badge · Survey · Performance · Settings │
│ AppViewModel      orchestration, state                                                     │
│ Assistant (RAG)   retrieve → guardrail (min similarity) → grounded prompt → stream         │
│ LlmEngine (DOM-01) MediaPipe LLM Inference, Gemma 2B quantised (.bin/.task) · ResourceMonitor│
│                   (battery/heat/memory throttling) · unload on memory pressure              │
│ KnowledgePack (DOM-02) signed zip → ECDSA verify → in-memory vector index (hash-v1 + IDF)   │
│ FormAssist (DOM-04) bilingual conversation → CropTrack form fields · offline survey queue   │
│ UpdateManager (DOM-05) latest.json → download → verify → atomic install · rollback          │
│ Telemetry (DOM-06) consent-gated anonymous counters → POST when online                      │
└─────────────────────────────────────────────────────────────────────────────────────────────┘
tools/pack_builder (Python CLI): content(en/gu) → embeddings → IDF → sign → .pack (+ latest.json)
```

## Requirement traceability

| ID | Requirement | Where | How it is measured |
|---|---|---|---|
| FR-001 | Quantised SLM on device, ≥ 8 tok/s | `ai/LlmEngine.kt` | Performance tab: live tok/s per answer + eval run |
| FR-002 | Offline pack, loads ≤ 10 s | `data/KnowledgePack.kt`, `tools/pack_builder` | Pack load ms shown in chat header and Performance tab |
| FR-003 | Answers with citations, groundedness ≥ 85% | `ai/Assistant.kt` | `eval.json` (26 questions, incl. out-of-pack) → Performance tab / `build_pack.py eval` |
| FR-004 | Gujarati + English in/out | `ui/Strings.kt`, prompt language, bilingual pack | Gujarati eval questions; human rating sheet (to do) |
| FR-005 | Memory, battery, heat limits | `ai/ResourceMonitor.kt`, `onTrimMemory` | Throttle state on Performance tab; 30-min soak (to do) |

**Current retrieval result** (`python build_pack.py eval`): **24/26 = 92.3%**. Two misses: one Gujarati query
("મુંડાનું નિયંત્રણ…") retrieved the wrong topic, and one off-topic question ("capital of France") was not refused.
Retrieval groundedness is a proxy: end-to-end groundedness of the SLM's answers still needs measuring on the device.

## Key design decisions

* **Runtime: MediaPipe LLM Inference, model Gemma 2B-it int4.** MediaPipe is one of the approved options in the
  PDF and needs no native C++ build. Gemma 2B int4 is the default model. Qwen 2.5 and Llama 3.2 files in `.task`
  format also work, because the chat format is chosen from the file name; check the licence first. MediaPipe can't
  load GGUF files, which the PDF's runtime module (DOM-01) asks for. A llama.cpp engine would be needed for that.
* **Embeddings: `hash-v1`** (hashed character 3/4-grams + words, IDF-weighted). It works for Gujarati with **no extra
  model**, loads instantly, and the Python builder and the app compute it identically (a unit test checks this with
  golden values). Trade-off: it is lexical, not semantic, and it does not match across languages. The pack therefore
  stores every topic in both `en` and `gu` (`<topic>#en` / `<topic>#gu`).
* **Vector store:** brute-force cosine over an in-memory array instead of sqlite-vec. For a pack of fewer than 5k
  passages this takes milliseconds and avoids shipping a native extension. Switch to sqlite-vec or ObjectBox if packs
  grow past about 20k passages.
* **Guardrail:** if the best similarity is below `0.12`, the app refuses ("not in the pack") instead of letting the
  model guess.
* **No model on the device?** The app still works in *extractive mode*: it shows the best cited passage in the chosen
  language.
* **Pack signing:** ECDSA P-256 / SHA-256 over `manifest.json || chunks.jsonl`. The public key is in
  `assets/pack_pub.der`, and the private key stays in `tools/pack_builder/keys/` (gitignored). Bundled packs and OTA
  packs are both verified before use. An OTA install must have a higher version number, and the previous pack is
  kept for rollback.
* **Form assist** uses deterministic bilingual slot extraction (Gujarati digits, vigha/acre/hectare conversion, dates).
  It is instant and never invents a value. Required fields that are still missing are highlighted.

## Build & run

```powershell
# 1. Knowledge packs (Python 3.11+, pip install cryptography)
cd tools/pack_builder
python build_pack.py keygen                     # once per team; writes keys/ + app public key
python build_pack.py build --version 1 --out ../../app/src/main/assets/packs/bundled.pack
python build_pack.py eval ../../app/src/main/assets/packs/bundled.pack ../../app/src/main/assets/eval.json
python build_pack.py build --version 2 --content content content_update --out dist/pack-v2.pack --publish dist

# 2. App (JDK 17+, e.g. Android Studio's jbr)
./gradlew testDebugUnitTest assembleDebug
adb install app/build/outputs/apk/debug/app-debug.apk

# 3. Model (not in the APK): a .task file converted for the current MediaPipe/LiteRT runtime,
#    e.g. gemma3-1b-it-int4.task (≈0.5 GB) or a Gemma 2 2B .task from Hugging Face "litert-community"
#    (accept the Gemma terms first). Then EITHER copy it to the phone and use Settings → "Import model file", OR:
adb push gemma3-1b-it-int4.task /sdcard/Android/data/com.example.khedut_saathi/files/models/
```

**Model compatibility:** the Kaggle file `gemma2-2b-it-cpu-int8.task` (Oct 2024) is rejected by MediaPipe 0.10.27
("Unsupported model signature"). Use `litert-community` `.task` files. If a model can't load, the app keeps working
in extractive mode and Settings explains why, with a Retry button. Details:
[docs/06-deployment.md §3](docs/06-deployment.md#3-model-provisioning).

The app picks the CPU or GPU backend from the file name and uses Gemma's chat format. Each question runs in a
fresh session (temperature 0.2, top-k 20, fixed seed) so answers stay close to the sources and eval runs are
repeatable. The prompt is sized with Gemma's own tokenizer to fit a 1280-token window with 384 tokens kept for
the answer. Gujarati uses many more tokens per character, so long Gujarati passages are trimmed automatically.

## Jury demo script

1. **Airplane mode** on. The badge shows *Offline*.
2. Tap **ગુ** and ask *"મગફળીની વાવણી ક્યારે કરવી?"*
3. The answer streams in Gujarati with **[1]** citations. Tap a source to see the passage. The metrics line shows tok/s.
4. Open **Survey** and type *"મારું નામ રમેશ, ગામ જેતપુર, ૧૦ વીઘામાં મગફળી, ખરીફ, ટપક, આજે વાવણી"*, then tap
   **Fill form**. The fields pre-fill. Tap **Save** to keep the survey offline.
5. Turn airplane mode **off**. On a laptop, run `python serve_demo.py dist 8080`. In **Settings**, set
   `http://<laptop-ip>:8080` and tap **Check for update**. Signed pack v2 installs and adds the *Tikka leaf spot*
   topic, and **Rollback** becomes available.

The full jury runbook, including preparation, is in [docs/06-deployment.md §7](docs/06-deployment.md#7-jury-demo-runbook).

## Not yet done / next steps

On-device measurements (tok/s, pack load, 30-min soak, Gujarati rating) are still pending. Known gaps (in-app
sign-in, server-side services, CI and security scans, real content) and the plan for each are listed in
[docs/08-compliance.md §4](docs/08-compliance.md#4-known-gaps-and-plan).
