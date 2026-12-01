# NaAi V1 — Personal AI Assistant for Samsung Galaxy (independent app)

Kotlin · Jetpack Compose · Material 3 · Room · MediaPipe LLM Inference (on-device) · PDFBox-Android

## APK build (GitHub Actions)
1. Create a GitHub repo and push this folder (`git init && git add . && git commit -m init && git push`).
2. Open **Actions → Build NaAi APK → Run workflow** (it also runs on every push).
3. Download artifacts **NaAi-debug-apk** / **NaAi-release-apk** (`app-debug.apk`, `app-release.apk`).
   Optional signed release: add secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.
   Without them the release APK is signed with the debug key (still installable).

Local build: Android Studio (JDK 17) → open folder → Run, or `gradle :app:assembleDebug` (Gradle 8.9).

## Install
Copy the APK to the phone → open it → allow "Install unknown apps" for your file manager/browser → Install.

## First run (no API key, no backend)
NaAi runs an open-source language model **on the phone** via Google MediaPipe LLM Inference.
1. Get a MediaPipe `.task` model (e.g. *Gemma 3 1B IT, int4* or a small *Qwen* from huggingface.co/litert-community;
   Gemma is gated: accept the license and, for download inside NaAi, paste a Hugging Face token).
2. NaAi → Settings → **On-device AI** → *Import model file* (or *Download model* with the https URL) → *Load & test model*.
3. Turn on **Floating button** (grant "Display over other apps" + notifications).
Everything (chat, files, memory) stays on the device and works offline after the model is installed.

## Honest limitations
- Overlay needs SYSTEM_ALERT_WINDOW; Android requires a foreground-service notification while it runs.
- The floating button is not restarted after a reboot until NaAi is opened once (Android 14 FGS limits).
- File analysis = local text extraction (PDF text, DOCX/XLSX/PPTX, TXT/CSV/JSON/XML, ZIP listing + small text files),
  capped by "File text limit". Scanned PDFs without text are rejected, not faked.
- The on-device model is text-only: image attachments are rejected with a clear message (no fake answers).
- Small models (1B–2B) are limited: they can be wrong, have short context and are slow on a Galaxy A15. NaAi is instructed to admit uncertainty; it cannot answer "everything" and cannot browse the web.
- Only `.task`/`.bin` MediaPipe models are supported (MediaPipe LLM Inference is in maintenance mode; `.litertlm` needs a LiteRT-LM migration).
- "iOS Transformation" restyles NaAi + its button only; system-wide One UI changes are not possible for an app.
- Default-assistant role needs a VoiceInteractionService (not in V1); NaAi handles the ASSIST intent and links to the settings page.
- This source was written without an Android SDK in the authoring environment; run the workflow and test on device.

## Test checklist
AI chat · image upload · file upload · 100 MB limit · overlay persistence · drag/snap · open/close chat ·
language switch (8 languages) · history/search/delete · permissions · Galaxy A15 / emulator.
