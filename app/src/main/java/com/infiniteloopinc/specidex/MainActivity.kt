package com.infiniteloopinc.specidex

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.infiniteloopinc.specidex.ui.SpecidexApp
import com.infiniteloopinc.specidex.ui.SpecidexTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SpecidexTheme {
                SpecidexApp()
            }
        }
    }
}
