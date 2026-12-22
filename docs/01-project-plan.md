# 01 · Project Plan and Methodology

| | |
|---|---|
| Problem statement | SARJAN-2027-T05-UC24: Offline On-Device AI Assistant |
| Business unit | Agriculture BU with Mobile Engineering |
| Aligned products | CropTrack, FarmLive, Field Applications (no product code used) |
| Product name | **Khedut Saathi** ("the farmer's companion") |
| Build sprint | 17–19 Dec 2026 · deploy deadline 19 Dec 2026, 11:00 PM |
| Team | _⚠ fill in: team name and members_ |

## 1. Problem and goal

**Today:** AI help for field staff stops working without internet. Rural Gujarat has patchy coverage, so field
workers and farmers get no AI support in exactly the places they need it.

**Goal:** a mid-range Android phone that, **in airplane mode**:
- answers farming questions in Gujarati or English from an offline knowledge pack, with citations,
- helps fill a CropTrack crop survey form from a plain-language description,
- installs signed knowledge updates and syncs anonymous usage counters when it is back online.

**Users:** Field Worker, Farmer, Mobile Admin (see [02-requirements.md](02-requirements.md#2-users-and-personas)).

## 2. Scope

| Must build (all delivered) | Should have / if time permits | Not in scope |
|---|---|---|
| Quantised SLM (1–4B) running on Android | Form-fill assistant for one CropTrack form ✅ | Training new models |
| Offline knowledge pack with on-device vector search | Pack update over the air ✅ (signed, with rollback) | Online-only features |
| Chat with citations from the pack | Anonymised, consent-based telemetry ✅ | Changes to existing Amnex products |
| Gujarati and English | | Live client data |
| Performance measurement on the reference device | | |

## 3. Methodology: time-boxed iterative delivery

A 3-day sprint leaves no room for a long waterfall. We used **short iterations**. Each increment went through the
full cycle **plan → design → build → test → document** and left a working, buildable app behind it. Because the
must-haves came first, the product was demonstrable from the first increment.

```mermaid
flowchart LR
    P[Plan<br/>scope + acceptance criteria] --> D[Design<br/>architecture, data formats]
    D --> B[Build<br/>small vertical slice]
    B --> T[Test<br/>unit tests + eval set]
    T --> R[Review & document]
    R -->|next increment| P
```

### Principles
1. **Requirement-driven:** every feature traces to an FR or DOM id ([traceability](02-requirements.md#5-traceability-matrix)).
2. **Measure, don't assume:** retrieval quality is measured on an evaluation set; speed and memory are measured in the app.
3. **Offline first:** nothing on the question-answering path may need the network.
4. **Secure by default:** signed packs, no secrets in the repo, telemetry off until the user consents.
5. **Honest status:** anything not yet verified is marked "pending" ([05-testing.md](05-testing.md#6-open-items)).

## 4. Iteration plan and actual delivery

| # | Increment | Content | Exit criteria | Status |
|---|---|---|---|---|
| 1 | Core offline assistant | Pack builder CLI, signed pack, on-device search, RAG pipeline, chat UI with citations, gu/en, offline badge, throttling, form assist, OTA + rollback, telemetry, docs | Pack builds and verifies; eval runs | ✅ Done (18 Dec) |
| 2 | Retrieval quality | IDF weighting in the embedder (Python + Kotlin) | Retrieval groundedness ≥ 85% | ✅ 84.6% → **92.3%** |
| 3 | Build verification | Gradle build, unit tests, encoding fixes | `assembleDebug` + tests green | ✅ 5/5 tests |
| 4 | Gemma 2B integration | Model detection, CPU/GPU backend, per-question sessions, token-budget prompt fitting, in-app model import | Build + tests green | ✅ 8/8 tests (19 Dec) |
| 5 | int8 / Gemma 2 support | Quantisation-aware model labels and selection | Build + tests green | ✅ |
| 6 | On-device validation | Emulator smoke test, then reference phone: tok/s, pack load, 30-min soak, Gujarati rating | FR-001…005 measured | 🔶 Emulator: start-up crash fixed, pack load 203 ms; model speed pending a compatible model file |
| 7 | Release | Signed release APK, OTA server, GitHub push | Live by 19 Dec, 11 PM | ⏳ Pending |

## 5. Timeline

| Day | Phase | Work |
|---|---|---|
| 18 Dec | Plan + design | Problem statement analysis, scope and acceptance criteria, stack choice, architecture, pack format |
| 18 Dec | Build + test | Increments 1–3: core assistant, retrieval tuning, first green build |
| 19 Dec (day) | Build + test | Increments 4–5: Gemma 2B engine, model import, int8 support; documentation |
| 19 Dec (evening) | Test + deploy | Increments 6–7: on-device measurements, release APK, OTA server, GitHub push, **before 11:00 PM** |
| 23–24 Dec | Jury | Demo script in [06-deployment.md](06-deployment.md#7-jury-demo-runbook) |

## 6. Roles and responsibilities

_⚠ Fill in names._

| Role | Responsibility |
|---|---|
| Product owner / lead | Scope, priorities, jury demo |
| Android engineer | App, runtime, UI, performance |
| AI / data engineer | Pack builder, content, evaluation set, retrieval quality |
| QA | Test cases, on-device measurements, soak test |
| DevOps | Release build, OTA server, repository |

## 7. Risks and mitigations

| Risk | Impact | Mitigation | Status |
|---|---|---|---|
| SLM below 8 tok/s on a mid-range phone | FR-001 fails | 4-bit model, GPU variant where available, short prompts, fallback to Gemma 3 1B int4 | Open: measure on device |
| Weak Gujarati from a 2B model | FR-004 fails | Bilingual pack, grounded prompts, Gujarati extractive fallback, human rating | Open |
| Hallucinated answers | Wrong advice to farmers | Similarity guardrail (refuse below threshold), "answer only from sources", low temperature, citations | Mitigated |
| Phone overheats or runs out of memory | Crash (FR-005) | `ResourceMonitor` throttling, model unload on memory pressure | Mitigated; soak test pending |
| Tampered knowledge pack | Bad advice | ECDSA-signed packs, verified before every load | Mitigated |
| Model licence | Legal | Model not redistributed; each user downloads it after accepting the Gemma terms | Mitigated |
| Only int8 model available | Slower | Supported; Gemma 3 1B int4 as fallback | Mitigated |
| Last-minute deploy failure | Disqualification | Deploy early; release checklist in [06-deployment.md](06-deployment.md) | Open |

## 8. Success metrics (from the problem statement)

| Metric | Target | How we measure | Result |
|---|---|---|---|
| AI available without connectivity | 100% for pack topics | Airplane-mode demo; no network call on the answer path | ✅ by design |
| Tokens per second on reference device | ≥ 8 | Performance tab (per-answer metrics + eval run) | ⏳ pending device |
| Answer groundedness | ≥ 85% | Eval set (26 questions, incl. out-of-pack) | Retrieval 92.3% ✅ · answer level ⏳ |
| Data cost per query | Zero | No network on the answer path (code review + airplane mode) | ✅ |
