package com.xscanner.app

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.WindowManager.LayoutParams.FLAG_SECURE
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.xscanner.app.ui.App
import com.xscanner.app.ui.XTheme

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        vm.rewards.start(this)
        if (savedInstanceState == null) vm.incoming(intent)
        setContent {
            val dark = when (vm.settings.theme) { Theme.LIGHT -> false; Theme.DARK -> true; Theme.SYSTEM -> isSystemInDarkTheme() }
            LaunchedEffect(dark) {
                // The bar icons follow the app's theme, which may differ from the phone's.
                enableEdgeToEdge(
                    SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
                    SystemBarStyle.auto(Color.argb(0xe6, 0xff, 0xff, 0xff), Color.argb(0x80, 0x1b, 0x1b, 0x1b)) { dark },
                )
                window.setBackgroundDrawable(ColorDrawable(if (dark) 0xFF0D121C.toInt() else 0xFFF7F9FD.toInt()))
            }
            LaunchedEffect(vm.settings.hideScreen) { window.setFlags(if (vm.settings.hideScreen) FLAG_SECURE else 0, FLAG_SECURE) }
            XTheme(dark) { App(vm) }
        }
    }

    override fun onStart() {
        super.onStart()
        vm.appEntered()
        vm.premium.refresh()
    }

    override fun onStop() {
        super.onStop()
        vm.appLeft()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        vm.incoming(intent)
    }
}
