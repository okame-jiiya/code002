package com.okamejiiya.localai

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.okamejiiya.localai.ui.App
import com.okamejiiya.localai.ui.MainViewModel

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { App(vm) }
    }

    override fun onResume() {
        super.onResume()
        // 別アプリでダウンロード完了した場合などに一覧を最新にする
        vm.refreshModels()
    }
}
