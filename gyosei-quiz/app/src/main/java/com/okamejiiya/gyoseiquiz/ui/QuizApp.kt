package com.okamejiiya.gyoseiquiz.ui

import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.padding
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.okamejiiya.gyoseiquiz.AppViewModel

enum class Screen(val title: String) {
    Home("行政書士 一問一答ドリル"),
    WrongList("誤答の記録"),
    Settings("問題の追加・設定"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuizApp(vm: AppViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    var screen by rememberSaveable { mutableStateOf(Screen.Home) }
    val session = state.session

    BackHandler(enabled = session != null || screen != Screen.Home) {
        if (session != null) vm.closeSession() else screen = Screen.Home
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(session?.mode?.title ?: screen.title) },
                navigationIcon = {
                    if (session != null || screen != Screen.Home) {
                        IconButton(onClick = { if (session != null) vm.closeSession() else screen = Screen.Home }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "戻る")
                        }
                    }
                },
            )
        },
    ) { padding ->
        val modifier = Modifier.padding(padding)
        when {
            session != null && session.finished -> ResultScreen(state, session, vm, modifier)
            session != null -> QuizScreen(state, session, vm, modifier)
            screen == Screen.WrongList -> WrongListScreen(state, vm, modifier)
            screen == Screen.Settings -> SettingsScreen(state, vm, modifier)
            else -> HomeScreen(state, vm, onOpen = { screen = it }, modifier = modifier)
        }
    }
}
