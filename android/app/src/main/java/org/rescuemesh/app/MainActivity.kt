package org.rescuemesh.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val viewModel: RescueViewModel = viewModel()
            val state by viewModel.state.collectAsStateWithLifecycle()
            val dark = isSystemInDarkTheme()
            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = !dark
            }
            RescueMeshTheme(dark = dark) {
                RescueScreen(
                    state = state,
                    onTab = viewModel::selectTab,
                    onCategory = viewModel::selectCategory,
                    onNote = viewModel::editNote,
                    onReview = viewModel::review,
                    onDismissReview = viewModel::dismissReview,
                    onSave = viewModel::saveTestRequest,
                )
            }
        }
    }
}
