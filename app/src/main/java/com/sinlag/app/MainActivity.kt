package com.sinlag.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.sinlag.app.ui.MainScreen
import com.sinlag.app.ui.MainViewModel
import com.sinlag.app.ui.SinLagTheme

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SinLagTheme { MainScreen(vm) }
        }
    }

    override fun onResume() {
        super.onResume()
        vm.refresh()
    }
}
