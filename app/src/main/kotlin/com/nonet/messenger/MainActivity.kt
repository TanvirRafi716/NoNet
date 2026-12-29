package com.nonet.messenger

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.nonet.messenger.ui.navigation.NoNetApp
import com.nonet.messenger.ui.theme.NoNetTheme
import com.nonet.messenger.ui.viewmodel.NoNetViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: NoNetViewModel by viewModels {
        NoNetViewModel.Factory((application as NoNetApplication).container)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        setContent {
            NoNetTheme {
                NoNetApp(viewModel = viewModel)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.onPermissionsResult()
    }
}
