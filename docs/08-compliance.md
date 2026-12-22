# 08 · Compliance, Security, Licences and Known Gaps

## 1. Rules of play

| # | Rule | How we comply | Status |
|---|---|---|---|
| 1 | Build it separate | Standalone app + pack builder. No Amnex product code accessed or changed. CropTrack is represented only by a synthetic form schema. | ✅ |
| 2 | Documentation is mandatory | This `docs/` set covers planning, requirements, design, development, testing, deployment, user guide and compliance. | ✅ |
| 3 | Deploy by 19 Dec, 11:00 PM | Release procedure and checklist in [06-deployment.md](06-deployment.md). | ⏳ Team action |
| 4 | Approved technology stack | See §2. | ✅ with notes |
| 5 | No live client data | All content, eval questions and the form schema are synthetic. Models run on the device, no external AI service. | ✅ |
| 6 | Build the whole package (must-haves working and tested) | All 5 must-have scope items and the 3 must-have modules are implemented, plus all 3 should-have modules. Build and unit tests green; retrieval eval 92.3%. On-device measurements pending (TC-01…TC-14). | ✅ built · ⏳ device test |
| 7 | Secure by default | Signed packs, no secrets in the repo, HTTPS-only release build, opt-in telemetry, backups disabled. Sign-in and server-side permission checks: see §4 (gap). | ⚠ Partial |
| 8 | Ask the helpline when unsure | | n/a |

## 2. Technology stack (rule 4)

| Approved | Used | Note |
|---|---|---|
| Tools for this use case: llama.cpp / MLC LLM / **MediaPipe LLM Inference** | MediaPipe LLM Inference 0.10.27 | Listed option |
| SLM: **Gemma 2B**, Qwen 2.5 1.5–3B, Llama 3.2 3B | Gemma 2B-it (int4 preferred, int8 supported) | Listed model |
| sqlite-vec or ObjectBox for on-device vectors | In-memory vector index | Deviation, see ADR-4: simpler and fast at this pack size; sqlite-vec planned for large packs |
| Python 3.13 only for AI | Python for the pack builder (embeddings, signing) | Within the rule: this is the AI/content pipeline. Tested on Python 3.15; requires ≥ 3.11 |
| Java/.NET backend, Angular/React, PostgreSQL + pgvector, Keycloak, Kong/APISIX, Kafka, Valkey, MinIO | Not used in this sprint | UC24 is an on-device app. These belong to the server-side integration after selection (pack hosting in MinIO, telemetry and survey APIs behind the gateway, Keycloak sign-in) |
| Docker, Kubernetes, Helm, GitLab CI/Jenkins, Prometheus/Grafana, Vault, SonarQube, Trivy | Not set up | Planned with the server-side integration |

**Note on DOM-01 "GGUF":** MediaPipe uses its own `.task`/`.bin` format, not GGUF. Both are quantised model
formats. GGUF would require a llama.cpp engine; the `LlmEngine` interface lets one be added without changing the rest
of the app.

## 3. Security and privacy

| Area | Control |
|---|---|
| Content integrity | ECDSA P-256 signatures on every pack, verified before load and before OTA install; version must increase |
| Secrets | Pack signing private key in `tools/pack_builder/keys/` (gitignored); release keystore kept outside the repo; no API keys exist |
| Transport | Release build: HTTPS only (Android default for target SDK 37). Plain HTTP only in the debug build for the LAN demo |
| Personal data | Surveys stay on the device; telemetry is opt-in and contains counts only, no question text, names or locations |
| Device data | `android:allowBackup="false"` |
| Permissions | `INTERNET` and `ACCESS_NETWORK_STATE` only. No location, camera, contacts or storage permissions (the model import uses the system file picker) |
| AI safety | Similarity guardrail (refuse below threshold), answers limited to the cited sources, low temperature, visible citations, disclaimer in the user guide |

## 4. Known gaps and plan

| Gap | Impact | Plan |
|---|---|---|
| No sign-in in the app (rule 7) | Anyone holding the phone can use it | Add Keycloak sign-in (OIDC with offline tokens) when integrating; offline use continues with a cached token / device PIN |
| No server-side services (OTA, telemetry, survey sync) | `serve_demo.py` is a demo stand-in | Java/Spring Boot or .NET service behind the API gateway, packs in MinIO, PostgreSQL for surveys |
| No CI/CD or security scans | Rule 7 "clean security scans" not yet evidenced | GitLab CI / Jenkins pipeline: build, unit tests, SonarQube, Trivy, signed release |
| On-device measurements pending | FR-001, FR-004, FR-005 not yet evidenced | TC-01…TC-14 on the reference phone ([05-testing.md](05-testing.md)) |
| Synthetic content | Not fit for field use | Replace with agronomist-approved package of practices and FAQs |
| Synthetic form schema | Not the real CropTrack form | Swap the JSON when the schema is provided |
| Lexical retrieval | Misses some Gujarati inflections and synonyms (D-07) | Add synonyms to the content, or a Gujarati stemmer, or a small multilingual embedding model |
| Answer-level groundedness not measured | FR-003 evidenced at retrieval level only | TC-05 with the model on the device |

## 5. Third-party components and licences

| Component | Licence | Use |
|---|---|---|
| Gemma 2B model weights | Gemma Terms of Use (Google) | **Not redistributed**. Each user downloads it after accepting the terms |
| MediaPipe LLM Inference | Apache 2.0 | On-device runtime |
| AndroidX, Jetpack Compose, Kotlin, coroutines | Apache 2.0 | App framework |
| Python `cryptography` | Apache 2.0 / BSD | Pack signing |
| Knowledge content | Synthetic, written for this project | Demo only |
