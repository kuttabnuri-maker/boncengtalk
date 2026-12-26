package com.example

import android.graphics.Color
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.cockpit.CockpitViewModel
import com.example.garage.GarageViewModel
import com.example.network.TalkMode
import com.example.ui.IntercomViewModel
import com.example.ui.MainAppShell
import com.example.ui.theme.BoncengTalkTheme

class MainActivity : ComponentActivity() {
    private var intercomViewModelRef: IntercomViewModel? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        setContent {
            BoncengTalkTheme {
                val intercomViewModel: IntercomViewModel = viewModel()
                val garageViewModel: GarageViewModel = viewModel()
                val cockpitViewModel: CockpitViewModel = viewModel()
                intercomViewModelRef = intercomViewModel
                MainAppShell(
                    intercomViewModel = intercomViewModel,
                    garageViewModel = garageViewModel,
                    cockpitViewModel = cockpitViewModel
                )
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val vm = intercomViewModelRef
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN && vm != null && vm.shouldInterceptVolumeDownPtt()) {
            if (event?.repeatCount == 0) {
                val currentMode = vm.uiState.value.talkMode
                if (currentMode == TalkMode.PTT_TOGGLE) {
                    vm.togglePttLatch()
                } else {
                    if (currentMode == TalkMode.ALWAYS_ON_VOX && vm.uiState.value.isMuted) {
                        vm.toggleMute()
                    }
                    vm.setPttPressed(true)
                }
            }
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        val vm = intercomViewModelRef
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN && vm != null && vm.shouldInterceptVolumeDownPtt()) {
            if (vm.uiState.value.talkMode != TalkMode.PTT_TOGGLE) {
                vm.setPttPressed(false)
            }
            return true
        }
        return super.onKeyUp(keyCode, event)
    }
}
