package com.zitel.autofreq

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.zitel.autofreq.ui.HomeScreen
import com.zitel.autofreq.ui.TestScreen
import com.zitel.autofreq.ui.theme.Ink
import com.zitel.autofreq.ui.theme.ZitelTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            ZitelTheme {
                val vm: MainViewModel = viewModel()
                val state by vm.state.collectAsStateWithLifecycle()

                Surface(modifier = Modifier.fillMaxSize().background(Ink), color = Ink) {
                    AnimatedContent(
                        targetState = state.phase == Phase.IDLE,
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                        label = "screen",
                    ) { idle ->
                        if (idle) {
                            HomeScreen(
                                state = state,
                                onSelectTarget = vm::selectTarget,
                                onStart = vm::start,
                                modifier = Modifier.systemBarsPadding(),
                            )
                        } else {
                            TestScreen(
                                state = state,
                                onCancel = vm::cancel,
                                onDone = vm::reset,
                                modifier = Modifier.systemBarsPadding(),
                            )
                        }
                    }
                }
            }
        }
    }
}
