package com.example.chzzkvod

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.example.chzzkvod.ui.AppRoot
import com.example.chzzkvod.ui.ChzzkTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            ChzzkTheme {
                AppRoot()
            }
        }
    }
}
