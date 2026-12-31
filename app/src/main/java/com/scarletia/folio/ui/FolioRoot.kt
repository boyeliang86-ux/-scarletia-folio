package com.scarletia.folio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.scarletia.folio.AppContainer
import com.scarletia.folio.ui.detail.WorkDetailScreen
import com.scarletia.folio.ui.discover.DiscoverScreen
import com.scarletia.folio.ui.downloads.DownloadsScreen
import com.scarletia.folio.ui.library.LibraryScreen
import com.scarletia.folio.ui.reader.ReaderScreen
import com.scarletia.folio.ui.settings.SettingsScreen
import com.scarletia.folio.ui.sources.OpdsBrowserScreen
import com.scarletia.folio.ui.sources.SourcesScreen
import com.scarletia.folio.ui.theme.LocalFolioColors

private data class Tab(val route: String, val label: String, val icon: ImageVector)

@Composable
fun FolioRoot(container: AppContainer) {
    val nav = rememberNavController()
    val colors = LocalFolioColors.current
    val tabs = listOf(
        Tab("discover", "发现", Icons.Outlined.Explore),
        Tab("library", "书架", Icons.Outlined.AutoStories),
        Tab("downloads", "下载", Icons.Outlined.Download),
        Tab("sources", "书源", Icons.Outlined.MenuBook),
    )
    val back by nav.currentBackStackEntryAsState()
    val route = back?.destination?.route.orEmpty()
    val showTabs = tabs.any { route == it.route }

    Box(Modifier.fillMaxSize().background(colors.background)) {
        NavHost(navController = nav, startDestination = "discover", modifier = Modifier.fillMaxSize()) {
            composable("discover") { DiscoverScreen(container, onOpen = { nav.navigate("detail/${android.net.Uri.encode(it)}") }) }
            composable("library") { LibraryScreen(container, onOpen = { nav.navigate("detail/${android.net.Uri.encode(it)}") }, onDiscover = { nav.navigate("discover") }) }
            composable("downloads") { DownloadsScreen(container) }
            composable("sources") {
                SourcesScreen(
                    container,
                    onSettings = { nav.navigate("settings") },
                    onOpds = { nav.navigate("opds/${android.net.Uri.encode(it)}") },
                )
            }
            composable("settings") { SettingsScreen(container, onBack = { nav.popBackStack() }) }
            composable("detail/{id}") { entry ->
                val id = android.net.Uri.decode(entry.arguments?.getString("id").orEmpty())
                WorkDetailScreen(
                    container = container,
                    workId = id,
                    onBack = { nav.popBackStack() },
                    onRead = { path, kind -> nav.navigate("reader/${android.net.Uri.encode(path)}/$kind") },
                )
            }
            composable("reader/{path}/{kind}") { entry ->
                val path = android.net.Uri.decode(entry.arguments?.getString("path").orEmpty())
                val kind = entry.arguments?.getString("kind").orEmpty()
                ReaderScreen(container, path, kind, onBack = { nav.popBackStack() })
            }
            composable("opds/{url}") { entry ->
                val url = android.net.Uri.decode(entry.arguments?.getString("url").orEmpty())
                OpdsBrowserScreen(container, url, onBack = { nav.popBackStack() })
            }
        }
        if (showTabs) {
            Row(
                Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .shadow(12.dp, RoundedCornerShape(28.dp))
                    .clip(RoundedCornerShape(28.dp))
                    .background(colors.tabBar)
                    .fillMaxWidth()
                    .height(64.dp)
                    .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                tabs.forEach { tab ->
                    val selected = route == tab.route
                    Column(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(18.dp))
                            .clickable {
                                nav.navigate(tab.route) {
                                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            }
                            .padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(tab.icon, contentDescription = tab.label, tint = if (selected) colors.accent else colors.secondary)
                        Text(
                            tab.label,
                            color = if (selected) colors.accent else colors.secondary,
                            fontSize = 11.sp,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Clip,
                        )
                    }
                }
            }
        }
    }
}
