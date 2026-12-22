# 05 · Testing and Quality

## 1. Test strategy

| Level | What | Tool | When |
|---|---|---|---|
| Unit (JVM) | Embedder parity, form extraction, model detection, prompt token budget | JUnit (`./gradlew testDebugUnitTest`) | Every build |
| Content / retrieval | Pack signature, retrieval groundedness on the eval set | `build_pack.py verify` / `eval` | Every pack build |
| In-app evaluation | Same eval set on the device + generation speed | Performance tab → Run evaluation | Every model or pack change |
| Manual / on-device | Functional test cases TC-01…TC-14 on the reference phone | This document | Before release |
| Endurance | 30-minute continuous session | TC-07 | Before release |
| Language quality | Gujarati answers rated by native speakers | Rating sheet (§4.2) | Before release |
| Security | Tampered pack rejected; no secrets in repo; dependency scan | TC-11, repo review, SonarQube/Trivy (planned) | Before release |

**Entry criteria for release:** build green, all unit tests pass, retrieval groundedness ≥ 85%, TC-01…TC-12 passed
on the reference phone.

## 2. Automated unit tests

Run: `./gradlew testDebugUnitTest`. **Result (19 Dec 2026): 10 / 10 passed, 0 failures.**

| Test class | Test | Verifies |
|---|---|---|
| `HashEmbedderTest` | `tokenizesGujaratiWithCombiningMarks` | Gujarati vowel signs stay inside words |
| | `matchesPythonPackBuilder` | Kotlin embedder equals the Python builder (golden values), so query and pack vectors match |
| `FormExtractorTest` | `english` | All 8 fields from an English description, including "today" as a date |
| | `gujarati` | Gujarati digits, vigha → acres (10 vigha = 3.95 acres), dd/mm/yyyy date, Gujarati name and village |
| | `noFalseCropFromSubstring` | "price" is not read as the crop "rice" |
| `ModelLocatorTest` | `recognisesOfficialGemma2bInt4Files` | CPU/GPU, int4/int8, Gemma 2 / Gemma 3 / Qwen detection and labels |
| `ModelGuardTest` | `explainsIncompatibleModelInOneSentence` | MediaPipe's "Unsupported model signature" dump becomes one actionable sentence |
| | `unknownErrorsAreShortened` | Other native errors are cut to their first line |
| `PromptBuilderTest` | `gujaratiPromptStaysWithinTokenBudget` | Long Gujarati sources are trimmed to fit 1280 − 384 tokens and keep a citation |
| | `usesGemmaTurnFormatWithoutIndentation` | Correct Gemma chat format; no wasted whitespace tokens |

**Release build check (19 Dec 2026):** `./gradlew assembleRelease` succeeds with R8 optimisation. Inspecting the
APK confirms the MediaPipe classes (`LlmInference`, `LlmInferenceSession`, `LlmTaskRunner`) are present under their
original names, and the native engine `libllm_inference_engine_jni.so` is packaged for arm64-v8a, armeabi-v7a, x86
and x86_64. The release build can therefore load the on-device model.

**Emulator smoke test (19 Dec 2026, Android 17 x86_64 emulator, 6 GB RAM, extractive mode):** app starts without
crashing; pack signature verified and loaded in **203 ms** (FR-002 ✅); question "When should I sow groundnut in
kharif?" answered with the correct passage and citation [1]; retrieval **17 ms**. The installed model file
(`gemma2-2b-it-cpu-int8.task`) was rejected by the runtime (D-10), so generation speed is still unmeasured.

## 3. Retrieval groundedness (FR-003)

Eval set: [`app/src/main/assets/eval.json`](../app/src/main/assets/eval.json): 26 questions (14 English,
12 Gujarati), 23 covered by the pack and 3 deliberately outside it.
Pass rule: an in-pack question passes if the expected topic is among the retrieved passages above the threshold; an
out-of-pack question passes if the app refuses.

Command: `python build_pack.py eval ../../app/src/main/assets/packs/bundled.pack ../../app/src/main/assets/eval.json`

**Result: 24 / 26 = 92.3% (target ≥ 85%) ✅**

| Question | Top passage (similarity) | Result |
|---|---|---|
| મગફળીની વાવણી ક્યારે કરવી? | groundnut-sowing-time#gu (0.30) | ✅ |
| When should I sow groundnut in kharif? | groundnut-sowing-time#en (0.30) | ✅ |
| What is the seed rate for bunch groundnut varieties? | groundnut-seed-rate-spacing#en (0.35) | ✅ |
| મગફળીમાં બે હાર વચ્ચે કેટલું અંતર રાખવું? | groundnut-seed-rate-spacing#gu (0.20) | ✅ |
| How to treat groundnut seed before sowing? | groundnut-seed-treatment#en (0.42) | ✅ |
| મગફળીના બીજને ટ્રાઇકોડર્માનો પટ કેટલો આપવો? | groundnut-seed-treatment#gu (0.38) | ✅ |
| How much gypsum should be applied to groundnut? | groundnut-fertilizer-gypsum#en (0.26) | ✅ |
| મગફળીમાં જીપ્સમ ક્યારે આપવું? | groundnut-fertilizer-gypsum#gu (0.39) | ✅ |
| How to control white grub in groundnut? | groundnut-white-grub#en (0.34) | ✅ |
| મુંડાનું નિયંત્રણ કેવી રીતે કરવું? | cumin-blight#gu (0.19) | ❌ wrong topic |
| At which stages does groundnut need irrigation? | groundnut-irrigation#en (0.50) | ✅ |
| કપાસની વાવણી ક્યારે કરવી? | cotton-sowing#gu (0.29) | ✅ |
| How to manage pink bollworm in cotton? | cotton-pink-bollworm#en (0.41) | ✅ |
| ગુલાબી ઇયળ માટે ફેરોમોન ટ્રેપ કેટલા લગાવવા? | cotton-pink-bollworm#gu (0.38) | ✅ |
| What is the right time to sow wheat? | wheat-sowing#en (0.33) | ✅ |
| ઘઉંનો બિયારણ દર કેટલો? | wheat-sowing#gu (0.18) | ✅ |
| How do I control blight in cumin? | cumin-blight#en (0.22) | ✅ |
| જીરુંમાં કાળિયો રોગ આવે તો શું કરવું? | cumin-blight#gu (0.36) | ✅ |
| Castor sowing spacing for hybrids? | castor-sowing#en (0.55) | ✅ |
| How to take a soil sample from my field? | soil-testing#en (0.47) | ✅ |
| જમીનનો નમૂનો કેવી રીતે લેવો? | soil-testing#gu (0.50) | ✅ |
| What are the benefits of drip irrigation? | drip-irrigation#en (0.45) | ✅ |
| ટપક પિયતથી કેટલું પાણી બચે? | drip-irrigation#gu (0.22) | ✅ |
| Who won the cricket world cup? | refused | ✅ |
| What is the capital of France? | groundnut-sowing-time#en (0.13) | ❌ not refused |
| આજે શેરબજાર કેવું છે? | refused | ✅ |

**Analysis of the two failures**
- *મુંડાનું નિયંત્રણ…*: the inflected form "મુંડાનું" shares few character n-grams with "મુંડા", while the generic
  words "નિયંત્રણ / કેવી રીતે" match another topic. Fix options: add common inflections or synonyms to the content,
  or add a Gujarati suffix-stripping step to the embedder.
- *Capital of France*: scored just above the 0.12 threshold. The prompt still tells the model to say "don't know"
  when the sources don't contain the answer. We kept the threshold at 0.12 rather than tuning it on the eval set
  itself.

**Note:** this measures retrieval. Answer-level groundedness (whether every sentence of a generated answer is
supported by its cited passage) is measured on the device with the model (TC-05).

## 4. Manual / on-device test cases

Reference device: _⚠ fill in model, RAM, Android version._ Model: _⚠ fill in file name._

| ID | Requirement | Steps | Expected | Result |
|---|---|---|---|---|
| TC-01 | FR-001 | Import the model; ask 5 questions in airplane mode | Status "SLM ready"; each answer shows tok/s | ⏳ |
| TC-02 | FR-001 | Performance → Run evaluation | Average tok/s ≥ 8 | ⏳ _value:_ |
| TC-03 | FR-002 | Fresh install, open the app | Pack load ≤ 10 s (shown under the chat welcome text) | ⏳ _value:_ |
| TC-04 | FR-003, DOM-03 | Ask "When should I sow groundnut in kharif?" | Answer with [1]; tapping the citation shows the sowing passage | ⏳ |
| TC-05 | FR-003 | Ask the 23 in-pack eval questions; check each answer sentence against its citation | ≥ 85% of answers fully supported | ⏳ _value:_ |
| TC-06 | FR-004 | Switch to ગુ; ask "મગફળીની વાવણી ક્યારે કરવી?" | UI and answer in Gujarati, with citation | ⏳ |
| TC-07 | FR-005 | 30 minutes of continuous questions; record battery temp and memory every 5 min | No crash; state moves to REDUCED/PAUSED instead of failing | ⏳ |
| TC-08 | DOM-03 | Toggle airplane mode | Badge switches Offline ↔ Online; answers keep working offline | ⏳ |
| TC-09 | DOM-04 | Survey: enter the Gujarati demo sentence; Fill form; Save | 7 fields pre-filled; save succeeds; counter increases | ⏳ |
| TC-10 | DOM-05 | Online; run `serve_demo.py dist 8080`; Settings → set URL → Check for update | "Installed signed pack v2"; Tikka leaf spot question now answered | ⏳ |
| TC-11 | DOM-05, security | Serve a pack with one byte changed | Install rejected ("Signature invalid"); old pack still active | ⏳ |
| TC-12 | DOM-06 | Consent off → ask; consent on → ask, update check | Counters only after consent; server log shows counts, no text | ⏳ |
| TC-13 | DOM-05 | Settings → Rollback | Previous pack version active | ⏳ |
| TC-14 | Guardrail | Ask "Who won the cricket world cup?" | Polite "not in the pack" refusal; no model call | ⏳ |

### 4.1 Performance record (fill in on the device)

| Metric | Target | Measured | Pass |
|---|---|---|---|
| Tokens/s (average of eval run) | ≥ 8 | | |
| Time to first token | (info) | | |
| Pack load | ≤ 10 s | | |
| Model load | (info) | | |
| App memory (PSS) during generation | (info) | | |
| Max battery temperature in 30 min | < 45 °C | | |
| Crashes in 30 min | 0 | | |

### 4.2 Gujarati understandability rating (FR-004)

At least 2 native Gujarati speakers rate each of the 12 Gujarati eval answers: **1 = understandable and correct
Gujarati, 0 = not**. Target: ≥ 80% rated 1.

| # | Question | Rater A | Rater B |
|---|---|---|---|
| 1–12 | (Gujarati questions from `eval.json`) | | |

## 5. Defect log

| # | Found in | Defect | Root cause | Fix | Status |
|---|---|---|---|---|---|
| D-01 | Retrieval eval | Groundedness 84.6% (< 85%); off-topic questions answered | Common words dominated similarity | IDF weighting computed at build time, stored in the signed manifest | ✅ Fixed (92.3%) |
| D-02 | Code review | Crop "rice" matched inside "price"; "til" inside "until" | Substring matching for English keywords | Word-boundary matching for ASCII keywords; removed "til" | ✅ Fixed + test |
| D-03 | Code review | "I am from Rajkot" filled name = "from rajkot" | Over-broad name pattern | Removed the "I am" pattern | ✅ Fixed |
| D-04 | Build | Gradle rejected `libs.versions.toml` | Windows PowerShell 5.1 wrote UTF-8 BOMs into 8 files | Stripped BOMs; files written without BOM | ✅ Fixed |
| D-05 | Code review | Every prompt line padded with 12 spaces (wasted tokens) | `trimIndent()` with multi-line interpolation | `PromptBuilder` builds lines explicitly | ✅ Fixed + test |
| D-06 | Design review | Long Gujarati prompts could overflow the model context | Gujarati is token-heavy | Token-budget fitting with the model's tokenizer | ✅ Fixed + test |
| D-09 | Emulator | **App closed immediately on every launch** | First model load was interrupted (emulator had 2 GB RAM) and left a half-written 2 GB XNNPack cache; each start auto-loaded the model, MediaPipe aborted natively on the broken cache ("Cannot reserve space in a cache that isn't building") | `ModelGuard`: records each load attempt before starting it; after a load that killed the app, clears the cache and retries once, then stops auto-loading; checks RAM and free storage first; waits until a copied model file stops growing | ✅ Fixed, verified on emulator |
| D-10 | Emulator | Model `gemma2-2b-it-cpu-int8.task` (Oct 2024 conversion) fails: "Unsupported model signature" | File converted for an older MediaPipe release; rejected by MediaPipe 0.10.27 | Failure remembered (no reload on every start), 2.5 GB cache freed, one-line explanation + Retry in Settings. **Use a current LiteRT `.task` model** ([06 §3](06-deployment.md#3-model-provisioning)) | ✅ App fixed · model to be replaced |
| D-11 | Emulator | Extractive answers showed "91.8 tok/s" | Word count was reported as tokens | tok/s shown only for model answers | ✅ Fixed |
| D-07 | Retrieval eval | "મુંડાનું નિયંત્રણ…" retrieves the wrong topic | Inflected Gujarati word form | See §3 | ⏳ Open (minor) |
| D-08 | Retrieval eval | "Capital of France" not refused | Similarity just above threshold | Prompt instructs "don't know"; threshold review after on-device test | ⏳ Open (minor) |

## 6. Open items

| Item | Owner | Due |
|---|---|---|
| Install a compatible model (current LiteRT `.task`) and run TC-01/TC-02 | Android | 19 Dec |
| TC-01…TC-14 on the reference phone | QA | 19 Dec |
| Gujarati rating (§4.2) | Gujarati-speaking team members | 19 Dec |
| 30-minute soak (TC-07) | QA | 19 Dec |
| SonarQube + Trivy scans in CI | DevOps | After selection |
| Instrumented UI tests (Compose) | Android | After selection |
