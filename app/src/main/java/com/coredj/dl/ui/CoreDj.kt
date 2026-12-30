package com.coredj.dl.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.core.view.WindowCompat
import com.coredj.dl.Link
import com.coredj.dl.R
import com.coredj.dl.Session

sealed interface Screen {
    data object Home : Screen
    data object Results : Screen
    data object Downloads : Screen
    data object More : Screen
    data object Settings : Screen
    data object Wishlist : Screen
    data object Chats : Screen
    data class Chat(val name: String) : Screen
    data object Sharing : Screen
    data object Diagnostics : Screen
}

class Nav {
    val stack = mutableStateListOf<Screen>(Screen.Home)
    fun go(s: Screen) { if (stack.last() != s) stack.add(s) }
    fun back() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    fun tab(s: Screen) { stack.clear(); if (s != Screen.Home) stack.add(Screen.Home); stack.add(s) }
}

@Composable fun CoreDj(s: Session) = Look(s.prefs.theme) {
    val view = LocalView.current
    val light = MaterialTheme.colorScheme.background.luminance() > 0.5f
    SideEffect {
        WindowCompat.getInsetsController((view.context as Activity).window, view).apply { isAppearanceLightStatusBars = light; isAppearanceLightNavigationBars = light }
    }
    val nav = remember { Nav() }
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(s.notice) { if (s.notice.isNotEmpty()) { val n = s.notice; snack.showSnackbar(n); if (s.notice == n) s.notice = "" } }
    BackHandler(nav.stack.size > 1) { nav.back() }

    if (s.link == Link.SignedOut) { SignIn(s); return@Look }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snack) },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                val top = nav.stack.last()
                val busy = s.items.count { it.unfinished }
                NavigationBarItem(top == Screen.Home || top == Screen.Results, { nav.tab(Screen.Home) }, { Icon(Icons.Filled.Search, null) }, label = { Text("Search") })
                NavigationBarItem(top == Screen.Downloads, { nav.tab(Screen.Downloads) }, {
                    BadgedBox({ if (busy > 0) Badge { Text("$busy") } }) { Icon(painterResource(R.drawable.ic_download), null) }
                }, label = { Text("Downloads") })
                NavigationBarItem(top !in listOf(Screen.Home, Screen.Results, Screen.Downloads), { nav.tab(Screen.More) }, { Icon(Icons.Filled.Menu, null) }, label = { Text("More") })
            }
        },
    ) { pad ->
        // Only the bottom inset: each screen's bar handles the top.
        Box(Modifier.fillMaxSize().padding(bottom = pad.calculateBottomPadding())) {
            when (val at = nav.stack.last()) {
                Screen.Home -> Home(s, nav)
                Screen.Results -> Results(s, nav)
                Screen.Downloads -> Downloads(s, nav)
                Screen.More -> More(s, nav)
                Screen.Settings -> SettingsScreen(s, nav)
                Screen.Wishlist -> Wishlist(s, nav)
                Screen.Chats -> Chats(s, nav)
                is Screen.Chat -> ChatRoom(s, nav, at.name)
                Screen.Sharing -> Sharing(s, nav)
                Screen.Diagnostics -> Diagnostics(s, nav)
            }
        }
    }

    s.clash?.let { c ->
        val same = c.existing.size == c.track.size
        AlertDialog(
            onDismissRequest = { s.clash = null },
            title = { Text("You already have this file") },
            text = { Text("${c.existing.name}\n\n" + if (same) "Both are ${size(c.track.size)}, so this is probably the same file." else "Yours is ${size(c.existing.size)}. This one is ${size(c.track.size)}.") },
            confirmButton = { TextButton({ s.add(c.track, false); s.clash = null }) { Text("Keep both") } },
            dismissButton = {
                TextButton({ s.clash = null }) { Text("Skip") }
                TextButton({ s.add(c.track, true); s.clash = null }) { Text("Replace", color = MaterialTheme.colorScheme.error) }
            },
        )
    }
}
