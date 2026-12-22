package com.example

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import com.example.engine.ShortcutHelper
import com.example.ui.LibraryViewModel
import com.example.ui.MerlotApp
import com.example.ui.theme.MerlotTheme

class MainActivity : ComponentActivity() {
    private val viewModel: LibraryViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )

        handleShortcutIntent(intent)

        setContent {
            MerlotTheme {
                val installerPicker = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument()
                ) { uri ->
                    if (uri != null) {
                        viewModel.onInstallerPicked(uri)
                    }
                }

                val runtimeArchivePicker = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument()
                ) { uri ->
                    if (uri != null) {
                        viewModel.onRuntimeArchivePicked(uri)
                    }
                }

                MerlotApp(
                    viewModel = viewModel,
                    onPickInstaller = {
                        installerPicker.launch(
                            arrayOf(
                                "application/x-msdownload",
                                "application/x-msi",
                                "application/octet-stream",
                                "*/*"
                            )
                        )
                    },
                    onPickRuntimeArchive = {
                        runtimeArchivePicker.launch(
                            arrayOf(
                                "application/x-xz",
                                "application/zstd",
                                "application/gzip",
                                "application/zip",
                                "application/octet-stream",
                                "*/*"
                            )
                        )
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShortcutIntent(intent)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (viewModel.activeSessionGame.value != null &&
            viewModel.gamepadController.handleKeyEvent(event)
        ) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (viewModel.activeSessionGame.value != null &&
            viewModel.gamepadController.handleMotionEvent(event)
        ) {
            return true
        }
        return super.dispatchGenericMotionEvent(event)
    }

    private fun handleShortcutIntent(intent: Intent?) {
        if (intent?.action == ShortcutHelper.ACTION_LAUNCH_GAME) {
            val gameId = intent.getStringExtra(ShortcutHelper.EXTRA_GAME_ID)
            if (!gameId.isNullOrBlank()) {
                viewModel.launchGameById(gameId)
            }
        }
    }
}
