package com.example

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.cockpit.CockpitViewModel
import com.example.garage.GarageViewModel
import com.example.ui.IntercomViewModel
import com.example.ui.MainAppShell
import com.example.ui.theme.BoncengTalkTheme

class MainActivity : ComponentActivity() {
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
                MainAppShell(
                    intercomViewModel = intercomViewModel,
                    garageViewModel = garageViewModel,
                    cockpitViewModel = cockpitViewModel
                )
            }
        }
    }
}
