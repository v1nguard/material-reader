# Material Reader

A modern, lightweight Android e-book reader built with **Kotlin** and **Jetpack Compose**, featuring Material You design and built-in Text-to-Speech (TTS) playback.

## ✨ Features

*   **Multi-Format Support:** Parse and read **EPUB**, **FB2**, **PDF**, and **TXT** files seamlessly.
*   **Material You & Custom Themes:** Dynamic color support alongside carefully crafted reading styles and custom typography (including Lora font).
*   **Built-in Text-to-Speech (TTS):** Listen to your books on the go with an integrated TTS controller.
*   **Smart Navigation:** Easily jump between chapters using the Table of Contents sheet and save your favorite spots with bookmarks.
*   **Customizable Reading Experience:** Adjust font sizes, themes, and layout preferences directly from the reader settings sheet.
*   **Personal Library:** Manage your imported books in a clean, responsive library interface.

## 🛠 Tech Stack

*   **Language:** Kotlin
*   **UI Framework:** Jetpack Compose (Material 3)
*   **Architecture:** Single-Activity with Compose Navigation
*   **Parsers:** Custom parsers for EPUB, FB2, TXT, and PDF (powered by PdfBox-Android)
*   **Audio:** Android native `TextToSpeech` engine

## 🚀 Getting Started

### Prerequisites

*   Android Studio Ladybug (or newer)
*   JDK 17+
*   Android SDK (API 26+)

### Installation

1.  **Clone the repository:**
    ```bash
    git clone https://github.com
    cd material-reader
    ```

2.  **Open in Android Studio:**
    Open Android Studio, select **Open**, and navigate to the cloned `material-reader` directory.

3.  **Build and Run:**
    Let Gradle sync the dependencies, then select an emulator or physical Android device and click **Run** (`Shift + F10`).

## 📸 Screenshots

<p align="center">
  <img src="screenshots/settings-look.png" width="260" alt="Look & Theme Settings" />
  &nbsp;&nbsp;&nbsp;&nbsp;
  <img src="screenshots/settings-text.png" width="260" alt="Typography & Text Settings" />
</p>

## 📄 License

This project is open-source and available under the [MIT License](LICENSE).
