package app.linguo.ui

import android.net.Uri
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.linguo.LinguoApp
import app.linguo.core.Lang
import app.linguo.ui.lookup.LookupScreen
import app.linguo.ui.review.ReviewScreen
import app.linguo.ui.search.SearchScreen
import app.linguo.ui.settings.ImportScreen
import app.linguo.ui.settings.SettingsScreen
import app.linguo.ui.stats.StatsScreen
import app.linguo.ui.words.WordDetailScreen
import app.linguo.ui.words.WordsScreen

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab("search", "Search", Icons.Outlined.Search),
    Tab("words", "Words", Icons.Outlined.Style),
    Tab("stats", "Stats", Icons.Outlined.BarChart),
)

fun NavHostController.openLookup(key: String, dir: Lang, query: String) =
    navigate("lookup/${dir.name}/${Uri.encode(key)}?q=${Uri.encode(query)}")

@Composable
fun LinguoNav(app: LinguoApp, incoming: String?, onIncomingConsumed: () -> Unit) {
    val ready by app.dictionary.ready.collectAsStateWithLifecycle()
    if (!ready) {
        ImportScreen(app, firstRun = true, onDone = {})
        return
    }
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (tabs.any { it.route == route?.substringBefore('?') }) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest) {
                    tabs.forEach { tab ->
                        NavigationBarItem(
                            selected = route?.substringBefore('?') == tab.route,
                            onClick = {
                                nav.navigate(tab.route) {
                                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = null) },
                            label = { Text(tab.label) },
                            colors = NavigationBarItemDefaults.colors(indicatorColor = MaterialTheme.colorScheme.primaryContainer),
                        )
                    }
                }
            }
        },
    ) { pad ->
        NavHost(nav, startDestination = "search", modifier = Modifier.padding(pad)) {
            composable("search") {
                SearchScreen(
                    app = app,
                    incoming = incoming,
                    onIncomingConsumed = onIncomingConsumed,
                    openLookup = { key, dir, q -> nav.openLookup(key, dir, q) },
                    startReview = { app.practiseCardIds = null; nav.navigate("review") },
                    openUnchosen = { nav.navigate("words?filter=meaning") { launchSingleTop = true } },
                    openSettings = { nav.navigate("settings") },
                )
            }
            composable(
                "words?filter={filter}",
                arguments = listOf(navArgument("filter") { type = NavType.StringType; nullable = true; defaultValue = null }),
            ) { e ->
                WordsScreen(
                    app = app,
                    initialFilter = e.arguments?.getString("filter"),
                    openWord = { nav.navigate("word/$it") },
                    openLookup = { key, dir -> nav.openLookup(key, dir, key) },
                )
            }
            composable("stats") {
                StatsScreen(app = app, practise = { ids -> app.practiseCardIds = ids; nav.navigate("review") })
            }
            composable(
                "lookup/{dir}/{key}?q={q}",
                arguments = listOf(
                    navArgument("dir") { type = NavType.StringType },
                    navArgument("key") { type = NavType.StringType },
                    navArgument("q") { type = NavType.StringType; defaultValue = "" },
                ),
            ) { e ->
                val dir = Lang.valueOf(e.arguments?.getString("dir") ?: "EN")
                val key = e.arguments?.getString("key").orEmpty()
                LookupScreen(app, key, dir, e.arguments?.getString("q").orEmpty(), onBack = { nav.popBackStack() })
            }
            composable("review") { ReviewScreen(app, onClose = { nav.popBackStack() }) }
            composable("word/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) { e ->
                WordDetailScreen(
                    app = app,
                    wordId = e.arguments?.getLong("id") ?: 0,
                    onBack = { nav.popBackStack() },
                    openLookup = { key, dir -> nav.openLookup(key, dir, key) },
                )
            }
            composable("settings") { SettingsScreen(app, onBack = { nav.popBackStack() }, reimport = { nav.navigate("import") }) }
            composable("import") { ImportScreen(app, firstRun = false, onDone = { nav.popBackStack() }) }
        }
    }
}
