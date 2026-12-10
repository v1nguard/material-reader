package com.voicereader.ui

import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.voicereader.VoiceReaderApp
import com.voicereader.ui.library.LibraryScreen
import com.voicereader.ui.reader.ReaderScreen
import com.voicereader.ui.theme.VoiceReaderTheme
import kotlinx.coroutines.CancellationException

@Composable
fun AppNav(app: VoiceReaderApp, pendingOpenUri: MutableState<String?>) {
    val settings = app.settings
    val navController = rememberNavController()
    val context = LocalContext.current

    // "Open with" (ACTION_VIEW): copy the shared file into the library —
    // the repository reuses the entry when it is already there — then open
    // its reader right away. The request is consumed as the LAST statement:
    // clearing it earlier would change this effect's key and cancel its own
    // import mid-copy. A replaced request (a second file opened while the
    // first imports) cancels via CancellationException, which must escape
    // so it can't swallow the newer request either.
    LaunchedEffect(pendingOpenUri.value) {
        val uriStr = pendingOpenUri.value ?: return@LaunchedEffect
        val id = try {
            app.repository.importSharedBook(Uri.parse(uriStr)).getOrThrow().id
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            null // unreadable, unsupported, or permission already gone
        }
        if (id != null) {
            // replace any open reader — Back always lands on the library
            navController.navigate("reader/$id") {
                popUpTo("library") { inclusive = false }
            }
        } else {
            Toast.makeText(context, "Couldn't open this file", Toast.LENGTH_SHORT).show()
        }
        pendingOpenUri.value = null // consumed
    }

    VoiceReaderTheme(
        mode = settings.themeMode,
        colorPreset = settings.colorPreset,
        dynamicColor = settings.dynamicColor
    ) {
        NavHost(navController = navController, startDestination = "library") {
            // library fades under/over the book so opening feels continuous
            composable(
                route = "library",
                enterTransition = { fadeIn(tween(220)) },
                exitTransition = { fadeOut(tween(160)) },
                popEnterTransition = { fadeIn(tween(220)) },
                popExitTransition = { fadeOut(tween(160)) }
            ) {
                LibraryScreen(
                    app = app,
                    onOpenBook = { id -> navController.navigate("reader/$id") }
                )
            }
            // opening a book scales it up like unfolding it; closing scales it
            // back down into the library
            composable(
                route = "reader/{bookId}",
                arguments = listOf(navArgument("bookId") { type = NavType.StringType }),
                enterTransition = {
                    fadeIn(tween(240)) + scaleIn(initialScale = 0.93f, animationSpec = tween(280))
                },
                exitTransition = { fadeOut(tween(160)) },
                popEnterTransition = { fadeIn(tween(220)) },
                popExitTransition = {
                    fadeOut(tween(240)) + scaleOut(targetScale = 0.93f, animationSpec = tween(260))
                }
            ) { entry ->
                val bookId = entry.arguments?.getString("bookId")
                if (bookId != null) {
                    ReaderScreen(
                        app = app,
                        bookId = bookId,
                        onBack = { navController.popBackStack() }
                    )
                }
            }
        }
    }
}
