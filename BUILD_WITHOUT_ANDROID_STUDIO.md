# Kompilacja bez Android Studio

## Wariant A — GitHub Actions

1. Utwórz nowe repozytorium na GitHubie.
2. Wrzuć całą zawartość folderu `DaydreamBridgePrototype`.
3. Wejdź w **Actions**.
4. Uruchom workflow **Build debug APK** albo zrób push do `main`/`master`.
5. Po zakończeniu pobierz artefakt `daydream-bridge-debug-apk`.
6. W środku będzie `app-debug.apk`.

## Wariant B — lokalnie, bez Android Studio

Wymagania: JDK 17, Android SDK Command-line Tools, Gradle 8.x.

```bash
gradle :app:assembleDebug
```

APK będzie tutaj:

```text
app/build/outputs/apk/debug/app-debug.apk
```

Instalacja przez ADB:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```
