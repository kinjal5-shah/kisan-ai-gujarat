# 06 · Deployment and Release

The deliverable has four parts. Each is deployed differently:

| Part | Where it goes | How |
|---|---|---|
| Android app (APK) | Reference phone(s); submission server | Signed release APK (§2) |
| On-device model (Gemma 2B, quantised) | Each phone, once | Import in the app or `adb push` (§3) |
| Knowledge pack updates | Pack server (HTTPS) | `build_pack.py --publish` + static hosting (§4) |
| Source code + documentation | GitHub repository | §6 |

## 1. Environments

| Environment | Purpose | App build | Pack server |
|---|---|---|---|
| Development | Coding, unit tests | debug | `serve_demo.py` on a laptop (plain HTTP on the LAN; debug build only) |
| Demo / Jury | Live demo on the reference phone | release (or debug for the LAN OTA demo) | Laptop (`serve_demo.py`) or the submission server |
| Production (after selection) | Field use | release, signed | Platform services: MinIO behind the API gateway, HTTPS |

## 2. Build the release APK

1. Run the tests: `./gradlew testDebugUnitTest`. All must pass.
2. Rebuild and check the bundled pack (§4, version 1).
3. In Android Studio choose **Build → Generate Signed App Bundle / APK → APK → release**, and create or choose a
   **release keystore**. Keep the keystore and its passwords **outside the repository** (password manager or
   vault). Losing it means updates can't be installed over the old app.
4. Output: `app/build/outputs/apk/release/app-release.apk`.
5. Install: `adb install -r app-release.apk`, or copy it to the phone and open it.

The release build uses R8 optimisation. MediaPipe classes are kept by `app/src/main/keepRules/rules.keep`, because
native code calls them.

## 3. Model provisioning

The model is **not** in the APK: it is 1.3–2.6 GB, and the Gemma licence requires each user to accept Google's terms.

1. Download, once, a model **converted for the current MediaPipe / LiteRT runtime** (the app uses MediaPipe
   0.10.27), after accepting the Gemma terms:
   - recommended: `gemma3-1b-it-int4.task` (≈ 0.5 GB) from Hugging Face **`litert-community`**. Small and fast,
     the best chance of reaching ≥ 8 tok/s.
   - for a 2B model: a Gemma 2 2B `.task` file from the same `litert-community` organisation.
   - **Known not to work:** `gemma2-2b-it-cpu-int8.task` from Kaggle (Oct 2024 conversion). MediaPipe 0.10.27
     rejects it with "Unsupported model signature" (defect D-10). Older Kaggle `.bin` conversions may be rejected the
     same way, so prefer `litert-community` files.
2. Unpack the download if it is a `.tar.gz`.
3. Put it on the phone, either way:
   - **No computer at the field site:** copy the file to the phone's Downloads, then **Settings → Import model file**.
   - **With adb:**
     `adb push <model file> /sdcard/Android/data/com.example.khedut_saathi/files/models/`, then restart the app.
4. Check: the chat status line shows **"SLM ready: Gemma … · loaded in … ms"**. The **first** load prepares a
   weight cache (about the size of the model) in the app's cache folder and can take a few minutes; later loads are
   faster. Keep at least the model's size free in storage.
5. If the model can't load, the app keeps working in extractive mode and **Settings → Model not loaded** explains
   why (incompatible file, not enough RAM or storage, or repeated crashes). Fix the cause, then tap **Retry**.
   A model that killed the app during loading is retried once with a fresh cache, then no longer loaded
   automatically, so the app can never get stuck closing on start-up.

**Emulator:** set the AVD's RAM to at least 6 GB (Device Manager → Edit → Advanced) and use a CPU model.
Emulator tok/s doesn't count toward FR-001.

## 4. Knowledge pack release

```bash
cd tools/pack_builder
pip install cryptography
# Once per team: creates the signing key pair. Back up keys/ securely; never commit it.
python build_pack.py keygen
# Bundled pack (shipped inside the APK)
python build_pack.py build --version 1 --out ../../app/src/main/assets/packs/bundled.pack
python build_pack.py eval  ../../app/src/main/assets/packs/bundled.pack ../../app/src/main/assets/eval.json
# OTA update (higher version number)
python build_pack.py build --version 2 --content content content_update --out dist/pack-v2.pack --publish dist
python build_pack.py verify dist/pack-v2.pack
```

Upload the contents of `dist/` (`latest.json` + `pack-v2.pack`) to any HTTPS static host. In the app, set
**Settings → Update server** to that folder's URL.

**Key management:** `keygen` refuses to overwrite an existing key. A new key pair also changes `pack_pub.der` in
the app, so old apps would reject new packs. Rotate keys only together with an app release.

**Demo server (LAN):** `python serve_demo.py dist 8080`, then in the app use `http://<laptop-ip>:8080`. Plain HTTP
works only in the debug build. Packs are signature-checked either way.

## 5. Release checklist

- [ ] `./gradlew testDebugUnitTest`: all pass
- [ ] `build_pack.py eval`: ≥ 85%
- [ ] Release APK built and signed with the team keystore (not in the repo)
- [ ] Release APK installed on the reference phone; model imported; status "SLM ready"
- [ ] TC-01…TC-14 executed ([05-testing.md](05-testing.md)); performance record filled in
- [ ] `dist/` uploaded to the pack server; update check works from the phone
- [ ] No secrets in the repo (§6.2)
- [ ] Documentation pushed to GitHub
- [ ] Deployed and verified on the submission server **before 19 Dec, 11:00 PM**

## 6. Publishing to GitHub

### 6.1 Push the code
Git was not installed on the development machine. Use any one of these:

- **Android Studio:** **VCS → Share Project on GitHub** (Android Studio asks to install Git if it's missing). Or
  **VCS → Enable Version Control (Git)**, then commit and push to the team repository.
- **Git for Windows** (https://git-scm.com), then from the project folder:
  ```bash
  git init
  git add .
  git status           # check §6.2 before committing
  git commit -m "Khedut Saathi: offline on-device AI assistant (UC24) + SDLC docs"
  git branch -M main
  git remote add origin <team repository URL>
  git push -u origin main
  ```

### 6.2 Must NOT be in the repository
| Path | Why | Protected by |
|---|---|---|
| `tools/pack_builder/keys/` | Pack signing private key | `.gitignore` |
| Release keystore (`*.jks`) and passwords | App signing | Keep outside the project folder |
| `local.properties` | Machine-specific SDK path | `.gitignore` |
| Model files (`*.task`, `*.bin`) | 1–3 GB; licence | Not in the project folder |
| `build/`, `.gradle/`, `tools/pack_builder/dist/` | Build output | `.gitignore` |

Before pushing, run `git status` and confirm none of these appear.

## 7. Jury demo runbook

Preparation: phone charged, release app installed, model imported, laptop running `serve_demo.py dist 8080`, both on
the same Wi-Fi, update server URL set in Settings, pack v1 active (roll back if needed).

| Step | Action | What the jury sees |
|---|---|---|
| 1 | Turn on **airplane mode** | Badge: **Offline** |
| 2 | Tap **ગુ**; ask *"મગફળીની વાવણી ક્યારે કરવી?"* | Answer streams in Gujarati |
| 3 | Tap citation **[1]** | The source passage from the pack; tok/s under the answer |
| 4 | **Survey** tab: type *"મારું નામ રમેશ, ગામ જેતપુર, ૧૦ વીઘામાં મગફળી, ખરીફ, ટપક, આજે વાવણી"* → **Fill form** → **Save** | Fields pre-filled; saved offline |
| 5 | Airplane mode **off**; **Settings → Check for update** | "Installed signed pack v2"; Rollback enabled |
| 6 | (optional) Ask about *Tikka leaf spot* | New topic answered with citation |
| 7 | (optional) **Performance** tab | tok/s, pack load, memory, battery, eval result |

## 8. Rollback plan

| Problem | Action |
|---|---|
| Bad pack update | Settings → **Rollback** (previous pack is kept on the device) |
| Model too slow or crashes | Import a smaller model (Gemma 3 1B int4); the app also keeps working in extractive mode |
| Bad app release | Reinstall the previous signed APK (same keystore) |
