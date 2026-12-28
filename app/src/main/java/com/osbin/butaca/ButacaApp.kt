package com.osbin.butaca

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.osbin.butaca.data.AnimeFavoritesStore
import com.osbin.butaca.data.ButacaApi
import com.osbin.butaca.data.ContinueWatchingStore
import com.osbin.butaca.data.FavoritesStore
import com.osbin.butaca.data.Net
import com.osbin.butaca.data.ProviderManager
import com.osbin.butaca.data.SettingsStore
import com.osbin.butaca.data.TmdbMyListStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class ButacaApp : Application(), ImageLoaderFactory {
    lateinit var api: ButacaApi
        private set
    lateinit var favorites: FavoritesStore
        private set
    lateinit var myList: TmdbMyListStore
        private set
    lateinit var settings: SettingsStore
        private set
    lateinit var watch: com.osbin.butaca.data.WatchStore
        private set
    lateinit var providers: ProviderManager
        private set
    lateinit var continueWatching: ContinueWatchingStore
        private set
    lateinit var animeFavorites: AnimeFavoritesStore
        private set

    lateinit var tmdb: com.osbin.butaca.data.tmdb.TmdbRepository
        private set

    lateinit var linker: com.osbin.butaca.data.linking.TmdbWordPressLinker
        private set

    lateinit var availabilityIndex: com.osbin.butaca.data.availability.AvailabilityIndexStore
        private set

    lateinit var searchEngine: com.osbin.butaca.data.sources.SourceSearchEngine
        private set

    lateinit var syncEngine: com.osbin.butaca.data.availability.CatalogSyncEngine
        private set

    lateinit var providerDiagnostics: com.osbin.butaca.data.sources.ProviderDiagnosticsStore
        private set
    /** Para tareas que deben terminar aunque se cierre la pantalla (guardar progreso) */
    val appScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        runCatching { com.osbin.butaca.util.CrashHandler.initialize() }
        instance = this
        api = ButacaApi.create(this)
        favorites = FavoritesStore(this)
        myList = TmdbMyListStore(
            backingFile = java.io.File(filesDir, "tmdb_mylist.json")
        )
        settings = SettingsStore(this)
        watch = com.osbin.butaca.data.WatchStore(this)
        providers = ProviderManager(this)
        continueWatching = ContinueWatchingStore(this)
        animeFavorites = AnimeFavoritesStore(this)

        tmdb = com.osbin.butaca.data.tmdb.TmdbRepository(
            com.osbin.butaca.data.tmdb.TmdbApi.create()
        )
        linker = com.osbin.butaca.data.linking.TmdbWordPressLinker(
            api = api,
            cache = com.osbin.butaca.data.linking.WordPressLinkCache(
                backingFile = java.io.File(filesDir, "tmdb_wp_links.json")
            ),
        )
        availabilityIndex = com.osbin.butaca.data.availability.AvailabilityIndexStore(
            backingFile = java.io.File(filesDir, "availability_index.json")
        )
        searchEngine = com.osbin.butaca.data.sources.SourceSearchEngine.createDefault(
            api = api,
            providerManager = providers,
            linker = linker,
        )
        syncEngine = com.osbin.butaca.data.availability.CatalogSyncEngine(
            tmdb = tmdb,
            wpApi = api,
            indexStore = availabilityIndex,
            searchEngine = searchEngine,
            activeConfigsProvider = { providers.enabledContentConfigsSorted() },
            jarLoader = { cfg -> providers.ensureContentLoaded(cfg).getOrNull() },
        )
        providerDiagnostics = com.osbin.butaca.data.sources.ProviderDiagnosticsStore()

        appScope.launch {
            runCatching { providers.bootstrap() }
            runCatching {
                val legacy = favorites.favorites.first()
                if (legacy.isNotEmpty()) {
                    myList.migrateLegacyFavorites(legacy, tmdb)
                }
            }
            runCatching { syncEngine.syncOnce(force = false) }
        }
        runCatching {
            com.osbin.butaca.data.availability.CatalogSyncWorker.schedule(this)
        }
        runCatching {
            com.osbin.butaca.update.AppUpdateWorker.schedule(this)
        }
    }

    // Coil usa el mismo cliente: los pósters subidos a tu WordPress también pasan el reto
    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .okHttpClient { Net.client(this) }
            .crossfade(true)
            .build()

    companion object {
        lateinit var instance: ButacaApp
            private set

        fun isInitialized(): Boolean = ::instance.isInitialized

        /** Ajustes del usuario; en previews de Android Studio (sin app) da los valores por defecto */
        fun watchOrNull(): com.osbin.butaca.data.WatchStore? = if (::instance.isInitialized) instance.watch else null
        fun continueWatchingOrNull(): ContinueWatchingStore? = if (::instance.isInitialized) instance.continueWatching else null

        fun settingsFlow(): kotlinx.coroutines.flow.Flow<com.osbin.butaca.data.AppSettings> =
            if (::instance.isInitialized) instance.settings.settings
            else kotlinx.coroutines.flow.flowOf(com.osbin.butaca.data.AppSettings())
    }
}
