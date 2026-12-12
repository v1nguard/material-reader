package com.voicereader

import android.app.Application
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.voicereader.data.AppSettings
import com.voicereader.data.BookRepository
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class VoiceReaderApp : Application() {

    lateinit var repository: BookRepository
        private set
    lateinit var settings: AppSettings
        private set

    override fun onCreate() {
        super.onCreate()
        repository = BookRepository(this)
        settings = AppSettings(this)
        installCrashLog()
        try {
            PDFBoxResourceLoader.init(this)
        } catch (_: Exception) {
            // PDF text extraction will fail gracefully per-book
        }
    }

    /** Writes the last uncaught exception to filesDir/crash.log for diagnosis. */
    private fun installCrashLog() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                    .format(Date())
                File(filesDir, "crash.log").appendText(
                    "\n=== $stamp ${thread.name} ===\n${error.stackTraceToString()}\n"
                )
            }
            previous?.uncaughtException(thread, error)
        }
    }
}
