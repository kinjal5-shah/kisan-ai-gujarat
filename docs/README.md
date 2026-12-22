# Khedut Saathi: SDLC Documentation

Sarjan 2.0 · Use Case 24 · Offline On-Device AI Assistant (SARJAN-2027-T05-UC24)

| # | Document | SDLC stage | Contents |
|---|---|---|---|
| 01 | [Project plan and methodology](01-project-plan.md) | **Planning** | Problem, scope, methodology, iterations, timeline, roles, risks, success metrics |
| 02 | [Requirements specification](02-requirements.md) | **Planning / Analysis** | Personas, FR/DOM/NFR requirements, traceability matrix, data used |
| 03 | [System design](03-design.md) | **Design** | Architecture, flows, data formats, throttling, guardrails, security design, ADRs |
| 04 | [Development](04-development.md) | **Development** | Stack, repo layout, setup, coding standards, how-tos, development log |
| 05 | [Testing and quality](05-testing.md) | **Testing** | Strategy, unit tests, retrieval eval results, on-device test cases, defect log |
| 06 | [Deployment and release](06-deployment.md) | **Deployment** | Release APK, model provisioning, pack release, checklist, GitHub, jury runbook, rollback |
| 07 | [User guide (English / ગુજરાતી)](07-user-guide.md) | **Operation** | How field workers, farmers and admins use the app |
| 08 | [Compliance, security and known gaps](08-compliance.md) | **All** | Rules of play, stack compliance, security and privacy, licences, gaps and plan |

## Status at a glance (19 Dec 2026)

| Item | Status |
|---|---|
| Must-have scope (5/5) and modules DOM-01…03 | ✅ Built |
| Should-have modules DOM-04…06 | ✅ Built |
| Debug build + 10 unit tests | ✅ Pass |
| Emulator smoke test (start-up, pack load 203 ms, cited answer) | ✅ Pass. Start-up crash loop found and fixed (D-09) |
| Compatible on-device model | ⏳ Installed Gemma 2 file is rejected by the runtime (D-10); use a `litert-community` `.task` |
| Release build (R8), MediaPipe kept in APK | ✅ Verified (unsigned; sign with the team keystore) |
| Retrieval groundedness on eval set | ✅ 92.3% (target ≥ 85%) |
| On-device: tok/s, pack load, 30-min soak, Gujarati rating | ⏳ To be measured on the reference phone |
| Release APK, pack server, GitHub push | ⏳ See [06-deployment.md §5](06-deployment.md#5-release-checklist) |

## To fill in before submission

- [ ] Team name and members: [01 §6](01-project-plan.md#6-roles-and-responsibilities), and the table at the top of 01
- [ ] Reference device and model file: [05 §4](05-testing.md#4-manual--on-device-test-cases)
- [ ] Results of TC-01…TC-14, the performance record and the Gujarati rating: [05 §4](05-testing.md#4-manual--on-device-test-cases)
- [ ] Repository URL and submission-server URL: root [README](../README.md)
