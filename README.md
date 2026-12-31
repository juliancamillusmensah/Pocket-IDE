# Pocket IDE

**A full-featured Android IDE, on-device Java/Kotlin/Compose APK builder, console runner, and interactive coding studio — on your phone or tablet.**

> **Original Project & Attribution:** Pocket IDE is evolved from [**PocketSyntax**](https://github.com/hasan-sakib-builds/PocketSyntax), originally created by [**Hasan Sakib (`@hasan-sakib-builds`)**](https://github.com/hasan-sakib-builds). Huge credit and thanks to `@hasan-sakib-builds` for the foundational mobile build pipeline and editor architecture!

[![Original Repo](https://img.shields.io/badge/upstream-hasan--sakib--builds%2FPocketSyntax-181717?logo=github)](https://github.com/hasan-sakib-builds/PocketSyntax)
[![Original Stars](https://img.shields.io/github/stars/hasan-sakib-builds/PocketSyntax?style=social)](https://github.com/hasan-sakib-builds/PocketSyntax)
[![License](https://img.shields.io/badge/license-MIT-blue)](LICENSE)
[![Version](https://img.shields.io/badge/version-v2.23-orange)](#)
[![Platform](https://img.shields.io/badge/platform-Android%207.0%2B%20(API%2024%2B)-3DDC84?logo=android&logoColor=white)](#)
[![Languages](https://img.shields.io/badge/Java%20%7C%20Kotlin%20%7C%20Compose%20%7C%20Web-FF6D00)](#)

---

## 📱 What is Pocket IDE?

**Pocket IDE** (`com.pocketide.julian`, evolved from `@hasan-sakib-builds/PocketSyntax`) lets you **write, learn, run, inspect, compile, and package real Android and multi-language projects directly on your Android phone or tablet** — no laptop required.

It includes a real on-device compilation pipeline (**ECJ** for Java, **Kotlinc + Compose Compiler** for Kotlin/Jetpack Compose, **AIDL**, **aapt2** resource packaging, **D8/R8** dexing, **apksig** APK verification & signing, plus Maven/BOM & `libs.versions.toml` resolution), instant console execution for **Java, Kotlin, and JavaScript**, an **AI Coding Studio**, **Android visual builders**, and a **GitHub Actions cloud fallback** when projects need a full Gradle runner.

> 🎯 **The goal:** turn "I want to build, learn, or ship an Android app" into a complete mobile IDE experience right in your pocket.

---

## ✨ Features (v2.23)

### 🖥️ Adaptive Editor & Tablet Workspace
- **Liquid Glass UI & Themes:** Clean translucent panels, custom dark/light themes, rainbow brackets, floating sticky scope header, code folding, and error scrollbar markers.
- **Adaptive Tablet & Landscape Layout:** Persistent docked File Explorer sidebar on tablets and wide landscape displays, plus overlay drawer on phones.
- **Tabs, Breadcrumbs & Split View:** Clickable breadcrumb path bar (`project › app › src › ...`), tab pinning (`Close Others` / `Close All` preserve pinned tabs), split code panes, and **draggable split resize handles** (double-tap resets 50/50).
- **Hardware Keyboard Shortcuts:** Categorized **Keyboard Shortcuts & Quick Actions** overlay with 1-tap execution (`Ctrl+P`, `Ctrl+Shift+P`, `Ctrl+F`, `Ctrl+Shift+F`, `Ctrl+K`, `Alt+Enter`, `Shift+F12`, `Alt+O`, and more).

### 🧠 Smart Autocomplete, Navigation & Cleanup
- **Floating Live Autocomplete:** Cursor-anchored autocomplete with member access (`console.`, `document.`, `Log.`, `R.`, `list.`), parameter hints, quick-fix lightbulb actions, and a **Custom Snippets Manager** (`$0` placeholders).
- **Project-Wide Navigation:** **Jump to Definition** (`Alt+Enter`), **Find All References** grouped by file with highlighted previews, **Safe Symbol Rename**, and **Code Outline**.
- **In-Editor Inline Search:** Live match highlights, `current / total` counter, Prev/Next stepping, plus project-wide regex Find & Replace.
- **Code Cleanup & Task Tracking:** **Unused Imports & Dead-Code Analyzer** with 1-tap cleanup for Java/Kotlin, smart document formatter, and project-wide **TODO / FIXME** tracker.

### ⚙️ On-Device Build Pipeline & Cloud Fallback
- **On-Device Java, Kotlin & Compose Builds:** Compiles Java with **ECJ**, Kotlin with **K2JVMCompiler**, and `@Composable` UIs with the **Compose Compiler Plugin** via **Build Tools Manager** (`buildFeatures { compose true }` auto-detected).
- **Full APK Packaging & Verification:** Native **`aapt2`**, **AIDL** compilation, **D8/R8** shrinking, custom **PKCS12/BKS release keystore signing**, and **`apksig`** verification — plus **Visual Dependency Manager** supporting Maven Central, Google Maven, BOMs, and `gradle/libs.versions.toml`.
- **GitHub Sync & Cloud Actions:** Clone/pull/push repos, 3-way conflict review, local **Version Control** with per-file **Git Commit History & Diff Restore**, pre-commit secret scanning, `.gitignore` templates, and GitHub Actions APK fallback.
- **ZIP Import & Export:** Clean project `.zip` / `.poc` import and export (automatically skips `build/`, `.gradle/`, and `localbuild/` caches).

### ⚡ Instant Runners, Previews & Learn Hub
- **Console Runner (Java, Kotlin & JavaScript):** Run `.java`, `.kt`, and `.js`/`.mjs` snippets instantly on-device with interactive `stdin` / `prompt()`, run history, timing, and stdout/stderr capture.
- **Side-by-Side Web & XML Previews:** Auto-reloading **Docked Split Web Preview** (HTML/CSS/JS with console error badge) and **Visual Android XML Designer** with Material 3 components & Kotlin/Java `findViewById` codegen.
- **Learn Hub & Rich Starters:** 8 tracks / 32 lessons (**Kotlin, Java, HTML, CSS, JavaScript, Python, Jetpack Compose, Android UI**) with quizzes, coding challenges, guided walkthroughs, XP & streaks — plus 19 templates including **Music Player**, **Calendar App**, **Notes App**, **Expression Compiler (Lexer + AST + Stack VM)**, and **Jetpack Compose Starter**.

### 🤖 AI Studio & Developer Utilities
- **AI Studio & Smart Build Fixer:** Inline actions (*Explain, Refactor, Fix Bugs, Write Tests, Docs, Convert Java↔Kotlin*), multi-file task planner with diff review, live **Regex Tester**, and structured **ECJ / Kotlinc / aapt2 / D8** auto-fix prompts.
- **Android Builder Studios:** **App Icon & Splash Studio** (adaptive XML + PNG mipmaps), **Manifest & Permissions Editor**, and **Material 3 Theme Studio** (WCAG contrast & XML/Compose export).
- **Built-in Inspector Utilities:** **Asset & Drawable Browser** (thumbnails, Vector XML creator, SAF image/SVG import), **JSON & SQLite File Viewer**, **REST API Tester** (with Kotlin snippet export), **APK Inspector**, **Logcat Viewer**, and **Build Cache & Storage Cleaner**.

---

## 🛠️ Requirements

### To build Pocket IDE from source
- **Android Studio** (or Gradle CLI)
- **JDK 17+** (compiles Java 11 bytecode target)
- **Gradle:** `9.3.1` (included via wrapper)
- **Android Gradle Plugin:** `9.1.1`
- **Compile / Target SDK:** `37` | **Min SDK:** `24`

### To run Pocket IDE on device
- Android device with **`arm64-v8a`** or **`x86_64`** ABI
- **Android 7.0 (API 24)+**
- Recommended: **4 GB+ RAM** for on-device Kotlin/Compose APK builds

---

## 🚀 Quick Start

1. **Install the APK** — open the `APK/` folder (`app-debug.apk`) or build with `./gradlew :app:assembleDebug`.
2. **Pick a Template or Open a Project** — tap **New Project** (choose Web, Console, Compose, Views, Music Player, Expression Compiler, etc.), **Import ZIP**, or **Clone from GitHub**.
3. **Write & Run** — edit with live autocomplete and diagnostics; tap **Play** (`Ctrl+Enter`) to run Java/Kotlin/JS console output, preview HTML/XML live, or build a signed Android APK locally or via GitHub Actions.
4. **Install Kotlin/Compose (optional)** — open **Menu → Build Tools Manager** to download `kotlinc`, `kotlin-stdlib`, and `kotlin-compose-compiler` for on-device Kotlin & Compose compilation.

---

## 🗺️ Roadmap

- [x] On-device Java (ECJ), D8/R8, native `aapt2`, and `apksig` pipeline
- [x] On-device Kotlin compiler (`K2JVMCompiler`) & Jetpack Compose compiler plugin
- [x] Maven BOM, parent POM & `libs.versions.toml` dependency resolution
- [x] Local Git, GitHub Sync, 3-way conflict resolution & per-file commit history
- [x] Instant Java / Kotlin / JavaScript Console Runner & Docked Web Split Preview
- [x] Interactive Learn Hub (8 tracks / 32 lessons, quizzes & challenges)
- [x] Adaptive tablet docked workspace, tab pinning, inline search & Find References
- [x] Drawable/SVG Asset Browser, JSON/SQLite Viewer, API Tester & APK Inspector

---

## 📄 License

This project is licensed under the **MIT License** — see [LICENSE](LICENSE) for details (`Copyright (c) 2026 Sakib-hasan-builds`).

---

## 🙏 Credits & Attribution

- **Original Creator & Upstream Repository:** [**Hasan Sakib (`@hasan-sakib-builds`)**](https://github.com/hasan-sakib-builds) — [**PocketSyntax**](https://github.com/hasan-sakib-builds/PocketSyntax)
- **Maintainer / Fork (`Pocket IDE`, `com.pocketide.julian`):** Julian
- **Open-Source Toolchain Components:**
  - [Eclipse JDT Compiler (ECJ)](https://github.com/eclipse-jdt/eclipse.jdt.core) — Java compilation
  - [Kotlin Compiler (`kotlinc`) & Compose Compiler](https://github.com/JetBrains/kotlin) — Kotlin & Jetpack Compose compilation
  - [R8 / D8](https://r8.googlesource.com/r8) — DEX compilation & shrinking
  - [apksig](https://github.com/google/apksig) — APK signing & v1/v2/v3 verification
  - [Android Asset Packaging Tool (`aapt2`)](https://developer.android.com/tools/aapt2) — resource compilation

---

<p align="center">
  <b>Pocket IDE</b> — evolved from <a href="https://github.com/hasan-sakib-builds/PocketSyntax">@hasan-sakib-builds/PocketSyntax</a>.
  <br/>
  <sub>Original foundation by <a href="https://github.com/hasan-sakib-builds">Hasan Sakib (@hasan-sakib-builds)</a> · Updated & expanded as Pocket IDE (v2.23)</sub>
</p>
