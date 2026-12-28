package com.osbin.butaca.ui.navigation

import android.net.Uri
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.osbin.butaca.ui.theme.Line
import com.osbin.butaca.ui.theme.Surface1
import com.osbin.butaca.ui.theme.TextMain
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SmartDisplay
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import com.osbin.butaca.ui.components.TmdbContentRef
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.osbin.butaca.cast.CastMiniHost
import androidx.compose.foundation.layout.WindowInsets
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.linarez.nexusfilm.provider.MediaItem
import com.osbin.butaca.data.ItemSummary
import com.osbin.butaca.data.NavTransferStore
import com.osbin.butaca.data.Playable
import com.osbin.butaca.ui.anime.AnimeDetailScreen
import com.osbin.butaca.ui.anime.AnimeFavoritesScreen
import com.osbin.butaca.ui.anime.AnimeScreen
import com.osbin.butaca.ui.anime.AnimeSearchScreen
import com.osbin.butaca.ui.catalog.CatalogScreen
import com.osbin.butaca.ui.detail.DetailScreen
import com.osbin.butaca.ui.detail.TmdbDetailScreen
import com.osbin.butaca.ui.downloads.DownloadsScreen
import com.osbin.butaca.ui.home.HomeScreen
import com.osbin.butaca.ui.mylist.MyListScreen
import com.osbin.butaca.ui.player.PlayerScreen
import com.osbin.butaca.ui.providerdetail.ProviderDetailScreen
import com.osbin.butaca.ui.providers.ProviderCategoryScreen
import com.osbin.butaca.ui.providers.ProviderSearchScreen
import com.osbin.butaca.ui.providers.ProvidersScreen
import com.osbin.butaca.ui.requests.RequestsScreen
import com.osbin.butaca.ui.search.SearchScreen
import com.osbin.butaca.ui.settings.SettingsScreen
import com.osbin.butaca.ui.sources.ServerGroupsScreen
import com.osbin.butaca.ui.sources.ServerLinksScreen
import com.osbin.butaca.ui.tv.TVScreen
import com.osbin.butaca.ui.tv.TvMode
import com.osbin.butaca.ui.theme.Accent
import com.osbin.butaca.ui.theme.Bg
import com.osbin.butaca.ui.theme.TextMuted

private data class Tab(val route: String, val label: String, val icon: ImageVector, val iconSel: ImageVector)

private val tabs = listOf(
    Tab("home", "Inicio", Icons.Outlined.Home, Icons.Filled.Home),
    Tab("explore", "Explorar", Icons.Outlined.Explore, Icons.Filled.Explore),
    Tab("requests", "Pedidos", Icons.Outlined.Campaign, Icons.Filled.Campaign),
    Tab("anime", "Anime", Icons.Outlined.SmartDisplay, Icons.Filled.SmartDisplay),
    Tab("search", "Buscar", Icons.Outlined.Search, Icons.Filled.Search),
    Tab("mylist", "Mi lista", Icons.Outlined.BookmarkBorder, Icons.Filled.Bookmark),
)

private fun NavHostController.openDetail(item: ItemSummary) = navigate("detail/${item.id}")
private fun NavHostController.openTmdbDetail(ref: TmdbContentRef) {
    val token = NavTransferStore.putTmdbRef(ref)
    navigate("tmdb_detail/$token")
}
private fun NavHostController.openAnimeDetail(item: MediaItem) {
    val token = NavTransferStore.putMediaItem(item)
    navigate("anime_detail/$token")
}
private fun NavHostController.openProviderDetail(item: MediaItem, providerId: String = "") {
    val token = NavTransferStore.putMediaItem(item)
    navigate("provider_detail/$token?pid=${Uri.encode(providerId)}")
}
private fun NavHostController.openServerGroups(req: com.osbin.butaca.data.sources.ServerSelectionRequest) {
    val token = NavTransferStore.putServerSelection(req)
    navigate("server_groups/$token")
}
private fun NavHostController.openServerLinks(req: com.osbin.butaca.data.sources.ServerLinksRequest) {
    val token = NavTransferStore.putServerLinks(req)
    navigate("server_links/$token")
}
private fun NavHostController.openPlayer(p: Playable) {
    val go = {
        val token = NavTransferStore.putPlayable(p)
        navigate("player?url=${Uri.encode(p.url)}&type=${p.type}&title=${Uri.encode(p.title)}&key=${Uri.encode(p.key)}&token=${Uri.encode(token)}")
    }
    if (p.type == "local" || p.url.startsWith("file://") || p.url.startsWith("/")) {
        go()
    } else {
        com.osbin.butaca.util.AdManager.showInterstitial(go)
    }
}

/** Abre el reproductor ya dentro de un Watch Party */
private fun NavHostController.openPartyPlayer(m: com.osbin.butaca.data.party.PartyMeta) {
    val token = NavTransferStore.putPlayable(
        Playable(
            url = m.url,
            type = m.type,
            title = m.title,
            key = m.key,
            headers = m.headers,
            subtitles = m.subtitles,
            mimeType = m.mimeType.ifBlank { null },
            sourceUrl = m.sourceUrl,
        )
    )
    navigate("player?url=${Uri.encode(m.url)}&type=${m.type}&title=${Uri.encode(m.title)}&key=${Uri.encode(m.key)}&token=${Uri.encode(token)}&party=${Uri.encode(m.code)}")
}

@Composable
fun AppNav(
    notificationPostId: Int? = null,
    onNotificationConsumed: () -> Unit = {},
) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val showBar = tabs.any { it.route == route }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val onTmdbItem: (TmdbContentRef) -> Unit = { ref ->
        nav.openTmdbDetail(ref)
    }

    LaunchedEffect(notificationPostId) {
        if (notificationPostId != null && notificationPostId > 0) {
            nav.navigate("detail/$notificationPostId") {
                launchSingleTop = true
            }
            onNotificationConsumed()
        }
    }

    Scaffold(
        containerColor = Bg,
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            AnimatedVisibility(showBar, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
                FloatingNavBar(route) { tab ->
                    nav.navigate(tab.route) {
                        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            NavHost(
                navController = nav,
                startDestination = "home",
                enterTransition = { fadeIn(tween(220)) + slideInHorizontally(tween(260)) { it / 12 } },
                exitTransition = { fadeOut(tween(180)) },
                popEnterTransition = { fadeIn(tween(220)) },
                popExitTransition = { fadeOut(tween(180)) + slideOutHorizontally(tween(240)) { it / 12 } },
            ) {
                composable("home") {
                    HomeScreen(
                        onItem = nav::openDetail,
                        onProviderItem = { item, pid -> nav.openProviderDetail(item, pid) },
                        onAnimeItem = nav::openAnimeDetail,
                        onPlay = nav::openPlayer,
                        onTmdbItem = onTmdbItem,
                        onTmdbSection = { s ->
                            nav.navigate("list?title=${Uri.encode(s.title)}&type=${s.sectionType.mediaType}&genre=&orderby=${s.sectionType.orderby}")
                        },
                        onTmdbGenre = { g ->
                            nav.navigate("list?title=${Uri.encode(g.name)}&type=movie&genre=${g.id}&orderby=popularity.desc")
                        },
                        onSearch = { nav.navigate("search") { launchSingleTop = true } },
                        onDownloads = { nav.navigate("downloads") { launchSingleTop = true } },
                        onSettings = { nav.navigate("settings") { launchSingleTop = true } },
                        onJoinParty = { m -> nav.openPartyPlayer(m) },
                        onOpenTv = { mode -> nav.navigate("tv?mode=${mode.routeValue}") { launchSingleTop = true } },
                    )
                }
                composable("explore") { CatalogScreen(onItem = onTmdbItem) }
                composable("requests") { RequestsScreen(onTmdbItem = onTmdbItem) }
                composable("providers") {
                    ProvidersScreen(
                        onItem = { item, pid -> nav.openProviderDetail(item, pid) },
                        onMore = { title, kind ->
                            nav.navigate("provider_list?title=${Uri.encode(title)}&kind=${Uri.encode(kind)}")
                        },
                        onSearch = { nav.navigate("provider_search") { launchSingleTop = true } },
                        onSettings = { nav.navigate("settings") { launchSingleTop = true } },
                        onJoinParty = { m -> nav.openPartyPlayer(m) },
                    )
                }
                composable("provider_search") {
                    ProviderSearchScreen(
                        onBack = { nav.popBackStack() },
                        onItem = { item, pid -> nav.openProviderDetail(item, pid) },
                    )
                }
                composable(
                    "provider_list?title={title}&kind={kind}",
                    arguments = listOf(
                        navArgument("title") { defaultValue = "" },
                        navArgument("kind") { defaultValue = "all" },
                    ),
                ) { e ->
                    val a = e.arguments!!
                    ProviderCategoryScreen(
                        title = a.getString("title").orEmpty(),
                        kind = a.getString("kind") ?: "all",
                        onBack = { nav.popBackStack() },
                        onItem = { item, pid -> nav.openProviderDetail(item, pid) },
                    )
                }
                composable("anime") {
                    AnimeScreen(
                        onAnimeClick = nav::openAnimeDetail,
                        onSearch = { nav.navigate("anime_search") { launchSingleTop = true } },
                        onFavorites = { nav.navigate("anime_favorites") { launchSingleTop = true } },
                        onSettings = { nav.navigate("settings") { launchSingleTop = true } },
                        onJoinParty = { m -> nav.openPartyPlayer(m) },
                    )
                }
                composable("anime_search") {
                    AnimeSearchScreen(
                        onBack = { nav.popBackStack() },
                        onAnimeClick = nav::openAnimeDetail,
                    )
                }
                composable("anime_favorites") {
                    AnimeFavoritesScreen(
                        onBack = { nav.popBackStack() },
                        onAnimeClick = nav::openAnimeDetail,
                    )
                }
                composable(
                    "anime_detail/{token}",
                    arguments = listOf(navArgument("token") { type = NavType.StringType }),
                ) { e ->
                    val token = e.arguments?.getString("token")
                    val item = NavTransferStore.getMediaItem(token)
                    if (item == null) {
                        nav.popBackStack()
                    } else {
                        AnimeDetailScreen(
                            item = item,
                            onBack = { nav.popBackStack() },
                            onPlay = nav::openPlayer,
                        )
                    }
                }
                composable(
                    "provider_detail/{token}?pid={pid}",
                    arguments = listOf(
                        navArgument("token") { type = NavType.StringType },
                        navArgument("pid") { defaultValue = "" },
                    ),
                ) { e ->
                    val token = e.arguments?.getString("token")
                    val pid = e.arguments?.getString("pid").orEmpty()
                    val item = NavTransferStore.getMediaItem(token)
                    if (item == null) {
                        nav.popBackStack()
                    } else {
                        ProviderDetailScreen(
                            item = item,
                            providerId = pid,
                            onBack = { nav.popBackStack() },
                            onSelectSources = nav::openServerGroups,
                            onPlay = nav::openPlayer,
                        )
                    }
                }
                composable(
                    "server_groups/{token}",
                    arguments = listOf(navArgument("token") { type = NavType.StringType }),
                ) { e ->
                    val token = e.arguments?.getString("token").orEmpty()
                    ServerGroupsScreen(
                        token = token,
                        request = NavTransferStore.getServerSelection(token),
                        onBack = { nav.popBackStack() },
                        onSelectGroup = nav::openServerLinks,
                    )
                }
                composable(
                    "server_links/{token}",
                    arguments = listOf(navArgument("token") { type = NavType.StringType }),
                ) { e ->
                    val token = e.arguments?.getString("token").orEmpty()
                    ServerLinksScreen(
                        token = token,
                        request = NavTransferStore.getServerLinks(token),
                        onBack = { nav.popBackStack() },
                        onPlay = nav::openPlayer,
                    )
                }
                composable(
                    "tmdb_detail/{token}",
                    arguments = listOf(navArgument("token") { type = NavType.StringType }),
                ) { e ->
                    val token = e.arguments?.getString("token")
                    val ref = NavTransferStore.getTmdbRef(token)
                    if (ref == null) {
                        nav.popBackStack()
                    } else {
                        TmdbDetailScreen(
                            ref = ref,
                            onBack = { nav.popBackStack() },
                            onSelectSources = nav::openServerGroups,
                            onTmdbItem = onTmdbItem,
                        )
                    }
                }
                composable("search") {
                    SearchScreen(
                        onItem = onTmdbItem,
                        onBack = { nav.popBackStack() },
                    )
                }
                composable("mylist") {
                    MyListScreen(
                        onItem = nav::openDetail,
                        onTmdbItem = onTmdbItem,
                        onDownloads = { nav.navigate("downloads") { launchSingleTop = true } },
                        onSettings = { nav.navigate("settings") { launchSingleTop = true } },
                    )
                }
                composable("downloads") {
                    DownloadsScreen(
                        onBack = { nav.popBackStack() },
                        onPlay = nav::openPlayer,
                    )
                }
                composable("settings") { SettingsScreen(onBack = { nav.popBackStack() }) }
                composable(
                    "tv?mode={mode}",
                    arguments = listOf(navArgument("mode") { defaultValue = TvMode.LiveTv.routeValue }),
                ) { e ->
                    val mode = TvMode.fromRoute(e.arguments?.getString("mode"))
                    TVScreen(
                        initialMode = mode,
                        onBack = { nav.popBackStack() },
                        onPlayLiveTv = nav::openPlayer,
                    )
                }

                composable(
                    "list?title={title}&type={type}&genre={genre}&orderby={orderby}",
                    arguments = listOf(
                        navArgument("title") { defaultValue = "" },
                        navArgument("type") { defaultValue = "" },
                        navArgument("genre") { defaultValue = "" },
                        navArgument("orderby") { defaultValue = "year" },
                    ),
                ) { e ->
                    val a = e.arguments!!
                    CatalogScreen(
                        onItem = onTmdbItem,
                        title = a.getString("title").orEmpty(),
                        initialType = a.getString("type").orEmpty().ifBlank { "movie" },
                        initialGenre = a.getString("genre").orEmpty(),
                        initialOrder = a.getString("orderby").orEmpty().ifBlank { "popularity.desc" },
                        onBack = { nav.popBackStack() },
                    )
                }

                composable("detail/{id}", arguments = listOf(navArgument("id") { type = NavType.IntType })) { e ->
                    DetailScreen(
                        id = e.arguments!!.getInt("id"),
                        onBack = { nav.popBackStack() },
                        onItem = nav::openDetail,
                        onSelectSources = nav::openServerGroups,
                        onPlay = nav::openPlayer,
                    )
                }

                composable(
                    "player?url={url}&type={type}&title={title}&key={key}&token={token}&party={party}",
                    arguments = listOf(
                        navArgument("key") { defaultValue = "" },
                        navArgument("url") { defaultValue = "" },
                        navArgument("type") { defaultValue = "direct" },
                        navArgument("title") { defaultValue = "" },
                        navArgument("token") { defaultValue = "" },
                        navArgument("party") { defaultValue = "" },
                    ),
                    enterTransition = { fadeIn(tween(200)) },
                ) { e ->
                    val a = e.arguments!!
                    val token = a.getString("token").orEmpty()
                    val payload = NavTransferStore.getPlayable(token)
                    PlayerScreen(
                        url = payload?.url ?: a.getString("url").orEmpty(),
                        type = payload?.type ?: (a.getString("type") ?: "direct"),
                        title = payload?.title ?: a.getString("title").orEmpty(),
                        onBack = { nav.popBackStack() },
                        watchKey = payload?.key ?: a.getString("key").orEmpty(),
                        initialHeaders = payload?.headers ?: emptyMap(),
                        initialSubtitles = payload?.subtitles ?: emptyList(),
                        initialMimeType = payload?.mimeType,
                        sourceUrl = payload?.sourceUrl.orEmpty(),
                        continueMeta = payload?.continueMeta,
                        resumePositionMs = payload?.resumePositionMs ?: 0L,
                        partyCode = a.getString("party").orEmpty(),
                        alternativeSources = payload?.alternativeSources ?: emptyList(),
                        skipPreExtract = payload?.skipPreExtract ?: false,
                    )
                }
            }
            // Barrita "Transmitiendo en la tele" (se ve en toda la app menos en el reproductor)
            CastMiniHost(bottomPadding = if (showBar) 8.dp else 16.dp)
        }
    }
}

@Composable
private fun FloatingNavBar(route: String?, onTab: (Tab) -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Bg.copy(alpha = .92f), Bg)))
            .navigationBarsPadding()
            .padding(horizontal = 10.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .shadow(18.dp, RoundedCornerShape(28.dp), ambientColor = Color.Black, spotColor = Color.Black)
                .clip(RoundedCornerShape(28.dp))
                .background(Surface1.copy(alpha = .96f))
                .border(1.dp, Line, RoundedCornerShape(28.dp))
                .padding(5.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEach { tab ->
                val selected = route == tab.route
                val bg by animateColorAsState(if (selected) Accent.copy(alpha = .18f) else Color.Transparent, label = "tabbg")
                Row(
                    Modifier
                        .clip(RoundedCornerShape(22.dp))
                        .background(bg)
                        .clickable { onTab(tab) }
                        .padding(horizontal = if (selected) 10.dp else 8.dp, vertical = 9.dp)
                        .animateContentSize(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(if (selected) tab.iconSel else tab.icon, tab.label, tint = if (selected) Accent else TextMuted)
                    if (selected) {
                        Spacer(Modifier.width(5.dp))
                        Text(tab.label, color = TextMain, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
                    }
                }
            }
        }
    }
}
