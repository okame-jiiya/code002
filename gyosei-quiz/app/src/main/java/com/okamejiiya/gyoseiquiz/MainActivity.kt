package com.okamejiiya.gyoseiquiz

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.okamejiiya.gyoseiquiz.ui.AppTheme
import com.okamejiiya.gyoseiquiz.ui.QuizApp

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AppTheme {
                QuizApp(vm)
            }
        }
    }
}
