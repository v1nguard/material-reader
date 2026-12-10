# Material Reader

[![Live Demo](https://img.shields.io/badge/Live_Demo-Try_in_Browser-4CAF50?style=for-the-badge)](https://v1nguard.github.io/material-reader/)

A modern, lightweight Android e-book reader built with **Kotlin** and **Jetpack Compose**, featuring Material You design, smart pagination, intuitive touch gestures, and built-in Text-to-Speech (TTS) playback.

## ✨ Features

* **Multi-Format Support:** Parse and read **EPUB**, **FB2**, **PDF**, and **TXT** files seamlessly.
* **Folder Sync & Deduplication:** Import individual books or link a dedicated books folder with one-tap refresh and automatic duplicate detection.
* **Material You & Custom Themes:** Switch between **System**, **Light**, **Dark**, and **Sepia** modes with Android 12+ **Dynamic Colors** or built-in color presets (**Indigo**, **Green**, **Teal**, and more).
* **Smart Pagination & Typography:** Accurate viewport-measured page rendering (`TextMeasurer`) with customizable **Sans**, **Serif**, **Lora**, and **Mono** fonts, font size, line spacing, alignment (**Left** / **Justify**), and a dedicated **Hyphenation** toggle.
* **Built-in Text-to-Speech (TTS):** Listen to your books hands-free with an integrated TTS playback controller.
* **Intuitive Gestures & Navigation:**
  * **Tap & Hold on Page:** Long-press anywhere on the reading page to quickly add or remove a bookmark.
  * **Tap on Bookmark Icon:** Tap the bookmark icon in the top bar to open the full Bookmarks sheet.
  * **Tap & Hold in Library:** Long-press any book card in your library to manage or remove it.
  * **Table of Contents:** Browse and jump between chapters smoothly via the Chapters sheet.

## 📸 Screenshots

<p align="center">
  <img src="screenshots/library.png" width="270" alt="Library Screen" />
  &nbsp;&nbsp;&nbsp;&nbsp;
  <img src="screenshots/reader-settings.png" width="270" alt="Reader & Settings Sheet" />
</p>

## 🌐 Web Demo

* **To install it as an app**, tap "Add to Home Screen" in Safari (iOS) or "Install App" in Chrome (Android/Desktop).
* **Browser:** Check out the **[Interactive Web Demo](https://v1nguard.github.io/material-reader/)** running directly in your browser
* **Telegram Mini App:** Launch **[Material Reader in Telegram](https://t.me/materialreader_app_bot?startapp)** via @materialreader_app_bot

## 🛠 Tech Stack

* **Language:** Kotlin
* **UI Framework:** Jetpack Compose (Material 3)
* **Architecture:** Single-Activity with Compose Navigation
* **Parsers:** Custom parsers for EPUB, FB2, TXT, and PDF (powered by PdfBox-Android)
* **Audio:** Android native `TextToSpeech` engine

## 🚀 Getting Started

### Download APK
Download the `.apk` from **[Releases](https://github.com/v1nguard/material-reader/releases)**.

### Build from Source
1. **Clone the repository:**
   ```bash
   git clone https://github.com/v1nguard/material-reader.git
   cd material-reader
   ```
2. **Open in Android Studio:**
   Open Android Studio, select **Open**, and navigate to the cloned `material-reader` directory.
3. **Build and Run:**
   Let Gradle sync the dependencies, then select an emulator or physical Android device and click **Run** (`Shift + F10`).

## 📄 License

This project is open-source and available under the [MIT License](LICENSE).
