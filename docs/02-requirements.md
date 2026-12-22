# 02 · Requirements Specification

Source: problem statement SARJAN-2027-T05-UC24 (sections 02–06). This document turns it into testable requirements
and maps each one to code and tests.

## 1. Context

Field AI assistance today needs the internet. The product must give the same help **without connectivity and
without data cost**, on a mid-range Android phone (6–8 GB RAM).

## 2. Users and personas

| Persona | Needs | Main features |
|---|---|---|
| **Field Worker** (extension staff) | Quick, correct answers during farm visits; fill crop surveys fast, offline | Chat with citations, Survey form assist |
| **Farmer** | Advice in Gujarati, in simple words, without mobile data | Gujarati chat, offline |
| **Mobile Admin** | Keep content current and trustworthy; see usage | Signed pack updates, rollback, telemetry, performance tab |

## 3. Functional requirements

### 3.1 Key requirements (from the problem statement)

| ID | The solution must | Done when | Priority |
|---|---|---|---|
| FR-001 | Load and run a quantised SLM on the device | ≥ 8 tokens/s on the reference device (6–8 GB RAM) | Must |
| FR-002 | Bundle documents and embeddings for offline search | Pack installs and loads in ≤ 10 s | Must |
| FR-003 | Retrieve and answer with citations | Groundedness ≥ 85% on the eval set | Must |
| FR-004 | Gujarati and English input/output | Gujarati answers rated understandable ≥ 80% | Must |
| FR-005 | Limit memory, battery and heat | No crash in a 30-minute session | Must |

### 3.2 Modules

| ID | Module | Scope | Priority |
|---|---|---|---|
| DOM-01 | On-Device Runtime | Quantised SLM loader · streaming generation · resource throttling | Must |
| DOM-02 | Offline Knowledge Pack | Pack builder CLI · on-device vector search · pack signing | Must |
| DOM-03 | Offline Assistant UI | Chat with citations · Gujarati/English · offline indicator | Must |
| DOM-04 | Form Assist | Conversation-to-form field filling for a CropTrack form | Should |
| DOM-05 | OTA Update Manager | Signed model/pack downloads · rollback | Should |
| DOM-06 | Anonymised Telemetry | Consent-based sync of usage metrics | Should |

### 3.3 Detailed functional requirements

| ID | Requirement | Parent |
|---|---|---|
| R-01 | The app loads a MediaPipe `.task`/`.bin` quantised model from app storage and streams tokens to the UI | FR-001, DOM-01 |
| R-02 | The app picks the CPU or GPU backend from the model file and works without a model (extractive mode) | DOM-01 |
| R-03 | The user can import a model file from phone storage without a computer | DOM-01 |
| R-04 | The prompt is sized with the model's tokenizer to fit its context window | FR-001, FR-004 |
| R-05 | A CLI builds a pack from bilingual content, computes embeddings and signs it | DOM-02 |
| R-06 | The app verifies the pack signature before every load and rejects tampered packs | DOM-02 |
| R-07 | Retrieval returns the top passages; below a similarity threshold the app refuses instead of guessing | FR-003 |
| R-08 | Every generated answer shows numbered citations; tapping a citation shows the passage | FR-003, DOM-03 |
| R-09 | The UI language and the answer language can be switched between ગુજરાતી and English | FR-004, DOM-03 |
| R-10 | An Online/Offline badge is always visible | DOM-03 |
| R-11 | A free-text description (Gujarati or English) pre-fills the crop survey form; required fields are highlighted | DOM-04 |
| R-12 | Surveys are saved offline | DOM-04 |
| R-13 | When online, the app checks for a newer signed pack, installs it atomically and keeps the previous one | DOM-05 |
| R-14 | The user can roll back to the previous pack | DOM-05 |
| R-15 | Usage counters are recorded and synced only after explicit consent and never include question text | DOM-06 |
| R-16 | A performance screen shows tok/s, time to first token, pack load time, model load time, memory, battery, temperature | FR-001, FR-002, FR-005 |
| R-17 | An evaluation runner measures groundedness on a bundled question set | FR-003 |
| R-18 | Under heat, low battery or low memory, the app reduces work or pauses; it unloads the model under memory pressure | FR-005 |

## 4. Non-functional requirements

| ID | Category | Requirement |
|---|---|---|
| NFR-01 | Availability | 100% of pack topics answerable in airplane mode |
| NFR-02 | Cost | Zero data use per question |
| NFR-03 | Performance | ≥ 8 tok/s; pack load ≤ 10 s; retrieval in milliseconds |
| NFR-04 | Device | Android 7.0+ (minSdk 24); reference device 6–8 GB RAM |
| NFR-05 | Security | Signed content, no secrets in the repo, clean security scans |
| NFR-06 | Privacy | No live client data; telemetry anonymous and opt-in |
| NFR-07 | Localisation | Full Gujarati UI and answers |
| NFR-08 | Integration | Standalone system that can connect to CropTrack later through its form schema and APIs |
| NFR-09 | Maintainability | Content updates without an app release (OTA packs) |

## 5. Traceability matrix

| Requirement | Implementation | Verification |
|---|---|---|
| FR-001 / DOM-01 | [`ai/LlmEngine.kt`](../app/src/main/java/com/example/khedut_saathi/ai/LlmEngine.kt), [`ai/PromptBuilder.kt`](../app/src/main/java/com/example/khedut_saathi/ai/PromptBuilder.kt) | `ModelLocatorTest`, `PromptBuilderTest`, Performance tab (TC-01, TC-02) |
| FR-002 / DOM-02 | [`data/KnowledgePack.kt`](../app/src/main/java/com/example/khedut_saathi/data/KnowledgePack.kt), [`data/HashEmbedder.kt`](../app/src/main/java/com/example/khedut_saathi/data/HashEmbedder.kt), [`tools/pack_builder`](../tools/pack_builder) | `HashEmbedderTest`, `build_pack.py verify`, TC-03, TC-11 |
| FR-003 | [`ai/Assistant.kt`](../app/src/main/java/com/example/khedut_saathi/ai/Assistant.kt), [`assets/eval.json`](../app/src/main/assets/eval.json) | `build_pack.py eval` (92.3%), in-app eval, TC-04, TC-05 |
| FR-004 | [`ui/Strings.kt`](../app/src/main/java/com/example/khedut_saathi/ui/Strings.kt), bilingual pack content | Gujarati eval questions, TC-06, human rating (pending) |
| FR-005 | [`ai/ResourceMonitor.kt`](../app/src/main/java/com/example/khedut_saathi/ai/ResourceMonitor.kt), [`ai/ModelGuard.kt`](../app/src/main/java/com/example/khedut_saathi/ai/ModelGuard.kt), `AppViewModel.onTrimMemory` | `ModelGuardTest`, emulator crash-recovery check (D-09), TC-07, 30-min soak (pending) |
| DOM-03 | [`ui/Screens.kt`](../app/src/main/java/com/example/khedut_saathi/ui/Screens.kt) | TC-04, TC-06, TC-08 |
| DOM-04 | [`form/FormAssist.kt`](../app/src/main/java/com/example/khedut_saathi/form/FormAssist.kt), [`assets/croptrack_form.json`](../app/src/main/assets/croptrack_form.json) | `FormExtractorTest`, TC-09 |
| DOM-05 | [`sync/Sync.kt`](../app/src/main/java/com/example/khedut_saathi/sync/Sync.kt) (`UpdateManager`), `PackStore` | TC-10, TC-11 |
| DOM-06 | [`sync/Sync.kt`](../app/src/main/java/com/example/khedut_saathi/sync/Sync.kt) (`Telemetry`) | TC-12 |

Test case ids (TC-xx) are defined in [05-testing.md](05-testing.md#4-manual--on-device-test-cases).

## 6. Data used

The rules allow no live client data, so all data is synthetic or public-style:

| Data | File | Notes |
|---|---|---|
| Package of practices and FAQs (en/gu) | [`tools/pack_builder/content/`](../tools/pack_builder/content) | 13 topics × 2 languages, written as synthetic demo content |
| Update content (v2) | [`tools/pack_builder/content_update/`](../tools/pack_builder/content_update) | 1 extra topic for the OTA demo |
| Evaluation questions | [`app/src/main/assets/eval.json`](../app/src/main/assets/eval.json) | 26 questions: 14 en, 12 gu, incl. 3 out-of-pack |
| CropTrack form schema | [`app/src/main/assets/croptrack_form.json`](../app/src/main/assets/croptrack_form.json) | Synthetic stand-in (8 fields); swap for the real schema when provided |

## 7. Assumptions and constraints

- No access to Amnex product code; CropTrack integration happens after selection, through the form schema.
- The model is not bundled in the APK (size and licence). It is provisioned once per device.
- The content is demo content and must be replaced by agronomist-approved material before field use.
