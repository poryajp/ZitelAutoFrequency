package com.zitel.autofreq

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.zitel.autofreq.ui.HomeScreen
import com.zitel.autofreq.ui.TestScreen
import com.zitel.autofreq.ui.theme.Ink
import com.zitel.autofreq.ui.theme.ScreenBackdrop
import com.zitel.autofreq.ui.theme.ZitelTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )

        setContent {
            ZitelTheme {
                val vm: MainViewModel = viewModel(factory = MainViewModel.factory(applicationContext))
                val state by vm.state.collectAsStateWithLifecycle()

                val lifecycleOwner = LocalLifecycleOwner.current
                LaunchedEffect(lifecycleOwner, vm) {
                    lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                        vm.pollSignal()
                    }
                }

                val view = LocalView.current
                val keepAwake = state.phase == Phase.RUNNING || state.phase == Phase.CANCELLING
                DisposableEffect(view, keepAwake) {
                    view.keepScreenOn = keepAwake
                    onDispose { view.keepScreenOn = false }
                }

                Surface(modifier = Modifier.fillMaxSize(), color = Ink) {
                    Box(modifier = Modifier.fillMaxSize().background(ScreenBackdrop)) {
                        AnimatedContent(
                            targetState = state.phase == Phase.IDLE,
                            transitionSpec = { fadeIn() togetherWith fadeOut() },
                            label = "screen",
                        ) { idle ->
                            if (idle) {
                                HomeScreen(
                                    state = state,
                                    onSelectTarget = vm::selectTarget,
                                    onSaveSettings = vm::updateSettings,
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
}
