# Handoff: getting this into Flux-Egy/Instinct-AR and running CI

Nothing here has been pushed. This archive is the Phase 1 state, committed locally.

## What is in the archive

Source only: Gradle build (`settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, wrapper),
`:core` Kotlin library with the layout spec, scene model, dwell timing, gestures and the shared
painter, `:preview` desktop renderer, `:app` Android application, unit tests, `.github/workflows/android.yml`,
and the docs. No build output, no SDK path, no credentials, no reference video or frames.

## Option A - push the existing history (recommended)

The bundle keeps the commit as it was made here.

```
git clone instinct-ar-phase1.bundle Instinct-AR
cd Instinct-AR
git remote set-url origin https://github.com/Flux-Egy/Instinct-AR.git
git push -u origin main
```

## Option B - push the source tree as a fresh commit

```
unzip instinct-ar-phase1-source.zip -d Instinct-AR
cd Instinct-AR
git init -b main
git add -A
git commit -m "Phase 1: shared scene painter, layout spec, preview renderer, Android shell"
git remote add origin https://github.com/Flux-Egy/Instinct-AR.git
git push -u origin main
```

## What CI does once it runs

`.github/workflows/android.yml`, on every push to `main` and on manual dispatch:

1. `build` job: `:core:test`, `:preview:run`, `:app:assembleDebug`, then uploads three artifacts:
   `app-debug-apk`, `layout-previews` (ten PNGs rendered by the app's own painter), `unit-test-results`.
2. `screenshots` job: boots an Android emulator (API 34, x86_64), installs the debug APK, sets the
   display to 576x1024 at density 160, launches each scene through the screenshot intent extra, runs
   `adb exec-out screencap -p` per scene, repeats it for each of the nine environment
   backdrops through the `env` intent extra, and uploads `app-screenshots`.

Expect roughly 10 to 15 minutes for the emulator job. Artifacts are on the workflow run page.

The repository is public, so standard-runner Actions minutes are free. Keep it free of any reference
video, frame, crop or side-by-side image: `.gitignore` already excludes those patterns.

## Build locally

```
./gradlew :core:test
./gradlew :preview:run
./gradlew :app:assembleDebug
```

Needs JDK 17 and an Android SDK with platform 34 and build-tools 34.0.0.

## What this does not claim

The app has not run on a phone or on an emulator yet. CI screenshots prove the UI paints on an
emulator; they do not prove camera passthrough, hand tracking, latency or heat. Those stay open in
`docs/fidelity/INDEX.md` and `docs/LIMITS.md`.
