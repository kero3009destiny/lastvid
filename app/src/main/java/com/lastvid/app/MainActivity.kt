package com.lastvid.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModelProvider
import com.lastvid.app.ui.LastVidApp
import com.lastvid.app.ui.LastVidViewModel
import com.lastvid.app.ui.theme.LastVidTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val app = application as LastVidApplication
        val viewModel = ViewModelProvider(
            this,
            LastVidViewModel.Factory(
                configRepository = app.configRepository,
                videoUploader = app.videoUploader,
                webhookDispatcher = app.webhookDispatcher
            )
        )[LastVidViewModel::class.java]

        setContent {
            LastVidTheme {
                LastVidApp(viewModel = viewModel)
            }
        }
    }
}
