package bot.dusk.nativeapp.ui

import bot.dusk.nativeapp.ui.computer.BrowserScreen
import bot.dusk.nativeapp.ui.common.LocalMenus
import bot.dusk.nativeapp.ui.common.MenuLayer
import bot.dusk.nativeapp.ui.common.Menus
import bot.dusk.nativeapp.ui.profile.AgentPage

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.navArgument
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import bot.dusk.nativeapp.AppModel
import bot.dusk.nativeapp.data.Appearance
import bot.dusk.nativeapp.ui.chat.ChatScreen
import bot.dusk.nativeapp.ui.home.HomeScreen
import bot.dusk.nativeapp.ui.pair.CodeScreen
import bot.dusk.nativeapp.ui.pair.PairLanding
import bot.dusk.nativeapp.ui.pair.ScannerScreen
import bot.dusk.nativeapp.ui.profile.CreateBotScreen
import bot.dusk.nativeapp.ui.profile.ProfileScreen
import bot.dusk.nativeapp.ui.search.SearchScreen
import bot.dusk.nativeapp.ui.settings.AboutScreen
import bot.dusk.nativeapp.ui.settings.AccountScreen
import bot.dusk.nativeapp.ui.settings.AppearanceScreen
import bot.dusk.nativeapp.ui.settings.ConnectionLogScreen
import bot.dusk.nativeapp.ui.settings.InstaBoxScreen
import bot.dusk.nativeapp.ui.settings.PhonesScreen
import bot.dusk.nativeapp.ui.settings.PlacesScreen
import bot.dusk.nativeapp.ui.settings.ProviderScreen
import bot.dusk.nativeapp.ui.settings.ProvidersScreen
import bot.dusk.nativeapp.ui.settings.RoutinesScreen
import bot.dusk.nativeapp.ui.settings.SettingsScreen
import bot.dusk.nativeapp.ui.theme.DuskTheme
import bot.dusk.nativeapp.ui.theme.LocalHaze
import dev.chrisbanes.haze.HazeState

object Routes {
    const val PAIR = "pair"
    const val SCAN = "pair/scan"
    const val CODE = "pair/code"
    const val HOME = "home"
    const val SEARCH = "search"
    const val CHAT = "chat/{botId}?thread={thread}&message={message}"
    const val ROOM = "room/{roomId}"
    const val PROFILE = "profile/{botId}"
    const val CREATE = "create"
    const val SETTINGS = "settings"
    const val APPEARANCE = "settings/appearance"
    const val PLACES = "settings/places"
    const val ROUTINES = "settings/routines?bot={bot}"
    const val PHONES = "settings/phones"
    const val ABOUT = "settings/about"
    const val ACCOUNT = "settings/account"
    const val INSTABOX = "settings/instabox/{placeId}"
    const val CONNECTION_LOG = "settings/connection-log"
    const val PROVIDERS = "settings/providers"
    const val PROVIDER = "settings/providers/{id}"
    const val BROWSER = "browser/{botId}?thread={thread}"
    const val AGENT = "agent/{botId}/{page}"

    fun chat(botId: String, thread: String? = null, message: String? = null) =
        "chat/$botId" + listOfNotNull(thread?.let { "thread=$it" }, message?.let { "message=$it" }).joinToString("&").let { if (it.isEmpty()) "" else "?$it" }
    fun room(roomId: String) = "room/$roomId"
    fun profile(botId: String) = "profile/$botId"
    fun browser(botId: String, thread: String?) = "browser/$botId" + (thread?.let { "?thread=$it" } ?: "")
    fun agent(botId: String, page: String) = "agent/$botId/$page"
    fun instabox(placeId: String) = "settings/instabox/$placeId"
    fun provider(id: String) = "settings/providers/$id"
    fun routines(botId: String? = null) = "settings/routines" + (botId?.let { "?bot=$it" } ?: "")
}

val LocalSnackbar = staticCompositionLocalOf { SnackbarHostState() }
val LocalModel = staticCompositionLocalOf<AppModel> { error("no model") }

@Composable
fun AppRoot(model: AppModel) {
    val appearance by model.appearance.collectAsStateWithLifecycle()
    val places by model.places.collectAsStateWithLifecycle()
    val settled = appearance ?: return
    val vault = places ?: return
    DuskTheme(settled) {
        val snackbar = remember { SnackbarHostState() }
        val haze = remember { HazeState() }
        val menus = remember { Menus() }
        val nav = rememberNavController()
        CompositionLocalProvider(LocalSnackbar provides snackbar, LocalModel provides model, LocalHaze provides haze, LocalMenus provides menus) {
            Surface(Modifier.fillMaxSize().testTag("app"), color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
            Box(Modifier.fillMaxSize()) {
                Graph(nav, model, settled, start = if (vault.places.isEmpty()) Routes.PAIR else Routes.HOME)
                SnackbarHost(snackbar, Modifier.align(androidx.compose.ui.Alignment.BottomCenter))
                MenuLayer(menus)
            }
            }
            Errors(model, snackbar)
            OpenLinks(model, nav)
        }
    }
}

@Composable
private fun Errors(model: AppModel, snackbar: SnackbarHostState) {
    val workspace by model.workspace.collectAsStateWithLifecycle()
    LaunchedEffect(workspace) {
        workspace?.errors?.collect { snackbar.showSnackbar(it) }
    }
    LaunchedEffect(Unit) {
        model.problems.collect { snackbar.showSnackbar(it) }
    }
}

@Composable
private fun OpenLinks(model: AppModel, nav: NavHostController) {
    val pair by model.pair.collectAsStateWithLifecycle()
    val places by model.places.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) {
        model.open.collect { target ->
            if (places?.places.isNullOrEmpty()) return@collect
            when {
                target.botId != null -> nav.navigate(Routes.chat(target.botId, target.threadId)) { launchSingleTop = true }
                target.roomId != null -> nav.navigate(Routes.room(target.roomId)) { launchSingleTop = true }
            }
            model.opened()
        }
    }
    LaunchedEffect(pair, places?.places?.size) {
        val count = places?.places?.size ?: 0
        if (pair is bot.dusk.nativeapp.PairState.Working || pair is bot.dusk.nativeapp.PairState.Failed) {
            if (nav.currentDestination?.route?.startsWith("pair") != true) nav.navigate(Routes.PAIR)
        } else if (count > 0 && nav.currentDestination?.route?.startsWith("pair") == true) {
            nav.navigate(Routes.HOME) { popUpTo(0) }
        }
    }
}

@Composable
private fun Graph(nav: NavHostController, model: AppModel, appearance: Appearance, start: String) {
    val motion = if (appearance.reducedMotion) 0 else 420
    val emphasized = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    val slide = tween<IntOffset>(motion, easing = emphasized)
    NavHost(
        nav, startDestination = start,
        enterTransition = { slideInHorizontally(slide) { it / 3 } + fadeIn(tween(motion / 2, delayMillis = motion / 8)) },
        exitTransition = { slideOutHorizontally(slide) { -it / 8 } + fadeOut(tween(motion / 3)) },
        popEnterTransition = { slideInHorizontally(slide) { -it / 8 } + fadeIn(tween(motion / 2, delayMillis = motion / 8)) },
        popExitTransition = { slideOutHorizontally(slide) { it / 3 } + fadeOut(tween(motion / 3)) },
    ) {
        composable(Routes.PAIR) { PairLanding(model, onScan = { nav.navigate(Routes.SCAN) }, onCode = { nav.navigate(Routes.CODE) }, onBack = if (nav.previousBackStackEntry != null) ({ nav.popBackStack() }) else null) }
        composable(Routes.SCAN) { ScannerScreen(model, onBack = { nav.popBackStack() }, onCode = { nav.navigate(Routes.CODE) { popUpTo(Routes.PAIR) } }) }
        composable(Routes.CODE) { CodeScreen(model, onBack = { nav.popBackStack() }) }
        composable(Routes.HOME) {
            HomeScreen(
                model,
                openBot = { nav.navigate(Routes.chat(it)) },
                openRoom = { nav.navigate(Routes.room(it)) },
                openSearch = { nav.navigate(Routes.SEARCH) },
                openSettings = { nav.navigate(Routes.SETTINGS) },
                createBot = { nav.navigate(Routes.CREATE) },
                addPlace = { nav.navigate(Routes.PAIR) },
            )
        }
        composable(Routes.SEARCH) {
            SearchScreen(model, onBack = { nav.popBackStack() }, open = { hit ->
                val bot = hit.botId
                val group = hit.groupId
                when {
                    bot != null -> nav.navigate(Routes.chat(bot, hit.threadId, hit.messageId))
                    group != null -> nav.navigate(Routes.room(group))
                }
            })
        }
        composable(Routes.CHAT, arguments = listOf(navArgument("thread") { type = NavType.StringType; nullable = true; defaultValue = null }, navArgument("message") { type = NavType.StringType; nullable = true; defaultValue = null })) { entry ->
            val botId = entry.arguments?.getString("botId") ?: return@composable
            ChatScreen(
                model, botId = botId, roomId = null,
                thread = entry.arguments?.getString("thread"), focusMessage = entry.arguments?.getString("message"),
                onBack = { nav.popBackStack() }, openProfile = { nav.navigate(Routes.profile(botId)) },
                openBrowser = { thread -> nav.navigate(Routes.browser(botId, thread)) },
            )
        }
        composable(Routes.ROOM) { entry ->
            val roomId = entry.arguments?.getString("roomId") ?: return@composable
            ChatScreen(model, botId = null, roomId = roomId, thread = null, focusMessage = null, onBack = { nav.popBackStack() }, openProfile = {})
        }
        composable(Routes.PROFILE) { entry ->
            val botId = entry.arguments?.getString("botId") ?: return@composable
            ProfileScreen(model, botId, onBack = { nav.popBackStack() }, openRoutines = { nav.navigate(Routes.routines(botId)) }, openChat = { thread -> nav.navigate(Routes.chat(botId, thread)) { popUpTo(Routes.HOME) } }, openAgent = { page -> nav.navigate(Routes.agent(botId, page)) })
        }
        composable(Routes.CREATE) { CreateBotScreen(model, onBack = { nav.popBackStack() }, created = { nav.navigate(Routes.chat(it)) { popUpTo(Routes.HOME) } }) }
        composable(Routes.SETTINGS) {
            SettingsScreen(
                model, onBack = { nav.popBackStack() },
                open = { route -> nav.navigate(route) },
            )
        }
        composable(Routes.APPEARANCE) { AppearanceScreen(model, onBack = { nav.popBackStack() }) }
        composable(Routes.PLACES) {
            PlacesScreen(model, onBack = { nav.popBackStack() }, addPlace = { nav.navigate(Routes.PAIR) }, openInstaBox = { nav.navigate(Routes.instabox(it)) }, openLog = { nav.navigate(Routes.CONNECTION_LOG) })
        }
        composable(Routes.INSTABOX) { entry ->
            val placeId = entry.arguments?.getString("placeId") ?: return@composable
            InstaBoxScreen(model, placeId, onBack = { nav.popBackStack() }, openLog = { nav.navigate(Routes.CONNECTION_LOG) })
        }
        composable(Routes.CONNECTION_LOG) { ConnectionLogScreen(model, onBack = { nav.popBackStack() }) }
        composable(Routes.PROVIDERS) { ProvidersScreen(model, onBack = { nav.popBackStack() }, open = { nav.navigate(Routes.provider(it)) }) }
        composable(Routes.PROVIDER) { entry ->
            val id = entry.arguments?.getString("id") ?: return@composable
            ProviderScreen(model, id, onBack = { nav.popBackStack() })
        }
        composable(Routes.ROUTINES, arguments = listOf(navArgument("bot") { type = NavType.StringType; nullable = true; defaultValue = null })) { entry -> RoutinesScreen(model, botId = entry.arguments?.getString("bot"), onBack = { nav.popBackStack() }) }
        composable(Routes.PHONES) { PhonesScreen(model, onBack = { nav.popBackStack() }) }
        composable(Routes.ABOUT) { AboutScreen(onBack = { nav.popBackStack() }) }
        composable(Routes.ACCOUNT) { AccountScreen(model, onBack = { nav.popBackStack() }) }
        composable(Routes.BROWSER, arguments = listOf(navArgument("thread") { type = NavType.StringType; nullable = true; defaultValue = null })) { entry ->
            val botId = entry.arguments?.getString("botId") ?: return@composable
            BrowserScreen(model, botId, entry.arguments?.getString("thread"), onBack = { nav.popBackStack() })
        }
        composable(Routes.AGENT) { entry ->
            val botId = entry.arguments?.getString("botId") ?: return@composable
            AgentPage(model, botId, entry.arguments?.getString("page").orEmpty(), onBack = { nav.popBackStack() })
        }
    }
}
