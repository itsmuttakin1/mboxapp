package com.mbox.app.repositories

import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import com.mbox.app.models.AdsConfig
import com.mbox.app.models.AnimeSeries
import com.mbox.app.models.AppConfig
import com.mbox.app.models.AppNotificationItem
import com.mbox.app.models.Banner
import com.mbox.app.models.Category
import com.mbox.app.models.Channel
import com.mbox.app.models.Movie
import com.mbox.app.models.Notice
import com.mbox.app.models.PlayerConfig
import com.mbox.app.models.Playlist
import com.mbox.app.models.PlaylistItem
import com.mbox.app.api.LiveTvApi
import com.mbox.app.security.CryptoPrefs
import com.mbox.app.security.InputValidator
import com.mbox.app.utils.M3uParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class ContentRepository(
    private val database: FirebaseDatabase,
    private val cryptoPrefs: CryptoPrefs
) {

    private val _appConfig = MutableStateFlow(AppConfig())
    val appConfig: StateFlow<AppConfig> = _appConfig.asStateFlow()

    private val _adsConfig = MutableStateFlow(AdsConfig())
    val adsConfig: StateFlow<AdsConfig> = _adsConfig.asStateFlow()

    private val _playerConfig = MutableStateFlow(PlayerConfig())
    val playerConfig: StateFlow<PlayerConfig> = _playerConfig.asStateFlow()

    private val _categories = MutableStateFlow<List<Category>>(emptyList())
    val categories: StateFlow<List<Category>> = _categories.asStateFlow()

    // Live TV combines M BOX API channels with direct Firebase RTDB channels.
    private val _apiChannels = MutableStateFlow<List<Channel>>(emptyList())
    private val _dbChannels = MutableStateFlow<List<Channel>>(emptyList())
    private val _channels = MutableStateFlow<List<Channel>>(emptyList())
    val channels: StateFlow<List<Channel>> = _channels.asStateFlow()

    private val _liveCategories = MutableStateFlow<List<Category>>(emptyList())
    val liveCategories: StateFlow<List<Category>> = _liveCategories.asStateFlow()

    sealed class LiveTvState {
        data object Loading : LiveTvState()
        data object NoKey : LiveTvState()
        data object Ready : LiveTvState()
        data class Maintenance(val message: String) : LiveTvState()
        data class PausedOrExpired(val code: String) : LiveTvState()
        data class Error(val message: String) : LiveTvState()
    }

    private val _liveTvState = MutableStateFlow<LiveTvState>(LiveTvState.Loading)
    val liveTvState: StateFlow<LiveTvState> = _liveTvState.asStateFlow()

    @Volatile
    private var liveTvApiKey: String = ""
    @Volatile
    private var lastLiveTvFetchMs: Long = 0L
    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _primaryMovies = MutableStateFlow<List<Movie>>(emptyList())
    private val _legacyMovies = MutableStateFlow<List<Movie>>(emptyList())
    private val _movies = MutableStateFlow<List<Movie>>(emptyList())
    val movies: StateFlow<List<Movie>> = _movies.asStateFlow()

    private val _animeList = MutableStateFlow<List<AnimeSeries>>(emptyList())
    val animeList: StateFlow<List<AnimeSeries>> = _animeList.asStateFlow()

    private val _remotePlaylists = MutableStateFlow<List<Playlist>>(emptyList())
    private val _legacyPlaylists = MutableStateFlow<List<Playlist>>(emptyList())
    private val _localPlaylists = MutableStateFlow<List<Playlist>>(loadLocalPlaylists())

    private val _playlists = MutableStateFlow<List<Playlist>>(emptyList())
    val playlists: StateFlow<List<Playlist>> = _playlists.asStateFlow()

    private val _notices = MutableStateFlow<List<Notice>>(emptyList())
    val notices: StateFlow<List<Notice>> = _notices.asStateFlow()

    private val _banners = MutableStateFlow<List<Banner>>(emptyList())
    val banners: StateFlow<List<Banner>> = _banners.asStateFlow()

    private val _notifications = MutableStateFlow<List<AppNotificationItem>>(emptyList())
    val notifications: StateFlow<List<AppNotificationItem>> = _notifications.asStateFlow()

    private val _recentChannelIds = MutableStateFlow<List<String>>(loadIdList(cryptoPrefs.recentChannelsJson))
    val recentChannelIds: StateFlow<List<String>> = _recentChannelIds.asStateFlow()

    private val _recentMovieIds = MutableStateFlow<List<String>>(loadIdList(cryptoPrefs.recentMoviesJson))
    val recentMovieIds: StateFlow<List<String>> = _recentMovieIds.asStateFlow()

    private val _contentError = MutableStateFlow<String?>(null)
    val contentError: StateFlow<String?> = _contentError.asStateFlow()

    private var started = false
    private val listeners = mutableListOf<Pair<String, ValueEventListener>>()

    init {
        mergePlaylists()
    }

    suspend fun fetchStartupConfigs(): Pair<AppConfig, AdsConfig> {
        val baseApp = try {
            database.getReference("app").get().await().getValue(AppConfig::class.java) ?: AppConfig()
        } catch (_: Exception) {
            _appConfig.value
        }
        val app = try {
            val legacySnap = database.getReference("app_update").get().await()
            mergeLegacyAppUpdate(baseApp, legacySnap)
        } catch (_: Exception) {
            baseApp
        }
        val ads = try {
            database.getReference("ads").get().await().getValue(AdsConfig::class.java) ?: AdsConfig()
        } catch (_: Exception) {
            _adsConfig.value
        }
        _appConfig.value = app
        _adsConfig.value = ads
        return app to ads
    }

    fun startRealtimeSync() {
        if (started) return
        started = true

        attachSingle("app") { snap ->
            snap.getValue(AppConfig::class.java)?.let { _appConfig.value = it }
        }
        attachSingle("app_update") { snap ->
            _appConfig.value = mergeLegacyAppUpdate(_appConfig.value, snap)
        }
        attachSingle("ads") { snap ->
            snap.getValue(AdsConfig::class.java)?.let { _adsConfig.value = it }
        }
        attachSingle("player") { snap ->
            snap.getValue(PlayerConfig::class.java)?.let { _playerConfig.value = it }
        }
        attachSingle("categories") { snap ->
            _categories.value = snap.children.mapNotNull { c ->
                c.getValue(Category::class.java)?.copy(id = c.key.orEmpty())
            }.filter { it.enabled }.sortedBy { it.order }
        }
        // Direct Firebase Realtime Database channels (fallback & primary when API is unavailable).
        attachSingle("channels") { snap ->
            _dbChannels.value = snap.children.mapNotNull { c ->
                c.getValue(Channel::class.java)?.copy(id = c.key.orEmpty())
            }.filter { it.enabled && it.streamUrl.isNotBlank() }
                .sortedWith(compareByDescending<Channel> { it.featured || it.position.equals("top", true) }.thenBy { it.order })
            mergeChannels()
            if (_dbChannels.value.isNotEmpty() && _liveTvState.value is LiveTvState.NoKey) {
                _liveTvState.value = LiveTvState.Ready
            }
        }
        // API key for Live TV: settings/mboxApiKey (admin panel
        // "M BOX App API Key" card). Logged-in users can read settings.
        attachSingle("settings") { snap ->
            val key = snap.child("mboxApiKey").getValue(String::class.java)?.trim().orEmpty()
            if (key != liveTvApiKey) {
                liveTvApiKey = key
                refreshLiveTv(force = true)
            } else if (key.isBlank()) {
                _liveTvState.value = if (_dbChannels.value.isNotEmpty()) LiveTvState.Ready else LiveTvState.NoKey
            }
        }
        attachSingle("movies") { snap ->
            _primaryMovies.value = snap.children.mapNotNull { c ->
                c.getValue(Movie::class.java)?.copy(id = c.key.orEmpty())
            }.filter { it.enabled }
            mergeMovies()
        }
        attachSingle("movies_series_db") { snap ->
            _legacyMovies.value = snap.children.mapNotNull { c -> parseLegacyMovie(c) }
            mergeMovies()
        }
        attachSingle("anime") { snap ->
            _animeList.value = snap.children.mapNotNull { c ->
                c.getValue(AnimeSeries::class.java)?.copy(id = c.key.orEmpty())
            }.filter { it.enabled }.sortedByDescending { it.createdAt }
        }
        attachSingle("playlists") { snap ->
            _remotePlaylists.value = snap.children.mapNotNull { c ->
                c.getValue(Playlist::class.java)?.copy(id = c.key.orEmpty())
            }.filter { it.enabled }.sortedByDescending { it.createdAt }
            mergePlaylists()
        }
        attachSingle("saved_playlists") { snap ->
            _legacyPlaylists.value = snap.children.mapNotNull { c -> parseLegacyPlaylist(c) }
            mergePlaylists()
        }
        attachSingle("notices") { snap ->
            _notices.value = snap.children.mapNotNull { c ->
                c.getValue(Notice::class.java)?.copy(id = c.key.orEmpty())
            }.filter { it.enabled }.sortedByDescending { it.createdAt }
        }
        attachSingle("banners") { snap ->
            _banners.value = snap.children.mapNotNull { c ->
                c.getValue(Banner::class.java)?.copy(id = c.key.orEmpty())
            }.filter { it.enabled }.sortedBy { it.order }
        }
        attachSingle("notifications") { snap ->
            _notifications.value = snap.children.mapNotNull { c ->
                c.getValue(AppNotificationItem::class.java)?.copy(id = c.key.orEmpty())
            }.sortedByDescending { it.sentAt }
        }
    }

    fun stopRealtimeSync() {
        listeners.forEach { (path, listener) ->
            database.getReference(path).removeEventListener(listener)
        }
        listeners.clear()
        started = false
    }

    private fun attachSingle(path: String, onSnapshot: (DataSnapshot) -> Unit) {
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                _contentError.value = null
                onSnapshot(snapshot)
            }

            override fun onCancelled(error: DatabaseError) {
                _contentError.value = error.message
            }
        }
        database.getReference(path).addValueEventListener(listener)
        listeners += path to listener
    }

    fun recordRecentChannel(channelId: String) {
        if (channelId.isBlank()) return
        val updated = (listOf(channelId) + _recentChannelIds.value.filter { it != channelId }).take(20)
        _recentChannelIds.value = updated
        cryptoPrefs.recentChannelsJson = JSONArray(updated).toString()
    }

    fun recordRecentMovie(movieId: String) {
        if (movieId.isBlank()) return
        val updated = (listOf(movieId) + _recentMovieIds.value.filter { it != movieId }).take(20)
        _recentMovieIds.value = updated
        cryptoPrefs.recentMoviesJson = JSONArray(updated).toString()
    }

    fun saveLocalPlaylist(playlist: Playlist) {
        val updated = listOf(playlist.copy(isLocal = true)) +
            _localPlaylists.value.filter { it.id != playlist.id }
        _localPlaylists.value = updated
        persistLocalPlaylists(updated)
        mergePlaylists()
    }

    fun submitUserPlaylist(uid: String, playlist: Playlist) {
        if (uid.isBlank() || playlist.id.isBlank()) return
        val itemsMap = playlist.items.mapValues { (_, it) ->
            mapOf(
                "id" to it.id,
                "title" to it.title,
                "streamUrl" to it.streamUrl,
                "logoUrl" to it.logoUrl,
                "group" to it.group,
                "type" to it.type,
                "userAgent" to it.userAgent,
                "referer" to it.referer,
                "order" to it.order
            )
        }
        database.getReference("user_submitted_playlists/$uid/${playlist.id}").setValue(
            mapOf(
                "id" to playlist.id,
                "name" to playlist.name,
                "sourceUrl" to playlist.sourceUrl,
                "description" to playlist.description,
                "createdAt" to playlist.createdAt,
                "items" to itemsMap
            )
        )
    }

    fun deleteLocalPlaylist(playlistId: String) {
        val updated = _localPlaylists.value.filter { it.id != playlistId }
        _localPlaylists.value = updated
        persistLocalPlaylists(updated)
        mergePlaylists()
    }

    /** Headers the player must send on M BOX API stream requests. */
    fun liveTvStreamHeaders(): Map<String, String> {
        val key = liveTvApiKey.trim()
        return if (key.isBlank()) {
            mapOf("x-mbox-app" to LiveTvApi.APP_PACKAGE)
        } else {
            mapOf("x-api-key" to key, "x-mbox-app" to LiveTvApi.APP_PACKAGE)
        }
    }

    /** (Re)load Live TV channels + categories from the M BOX API, preserving Firebase DB channels. */
    fun refreshLiveTv(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastLiveTvFetchMs < 15 * 60 * 1000L &&
            _liveTvState.value is LiveTvState.Ready && _apiChannels.value.isNotEmpty()
        ) {
            return
        }
        lastLiveTvFetchMs = now
        val key = liveTvApiKey
        if (key.isBlank()) {
            _apiChannels.value = emptyList()
            mergeChannels()
            _liveTvState.value = if (_dbChannels.value.isNotEmpty()) LiveTvState.Ready else LiveTvState.NoKey
            return
        }
        if (_channels.value.isEmpty()) _liveTvState.value = LiveTvState.Loading
        repoScope.launch {
            when (val result = LiveTvApi.fetchLiveTv(key)) {
                is LiveTvApi.Result.Success -> {
                    _apiChannels.value = result.channels
                    _liveCategories.value = result.categories
                    mergeChannels()
                    _liveTvState.value = LiveTvState.Ready
                }
                LiveTvApi.Result.NoKey -> {
                    _apiChannels.value = emptyList()
                    mergeChannels()
                    _liveTvState.value = if (_dbChannels.value.isNotEmpty()) LiveTvState.Ready else LiveTvState.NoKey
                }
                is LiveTvApi.Result.Maintenance -> {
                    _liveTvState.value = if (_dbChannels.value.isNotEmpty()) LiveTvState.Ready else LiveTvState.Maintenance(result.message)
                }
                is LiveTvApi.Result.PausedOrExpired -> {
                    _apiChannels.value = emptyList()
                    mergeChannels()
                    _liveTvState.value = if (_dbChannels.value.isNotEmpty()) LiveTvState.Ready else LiveTvState.PausedOrExpired(result.code)
                }
                is LiveTvApi.Result.Error -> {
                    mergeChannels()
                    _liveTvState.value = if (_dbChannels.value.isNotEmpty()) LiveTvState.Ready else LiveTvState.Error(result.message)
                }
            }
        }
    }

    /** Looks up a direct Firebase RTDB channel matching the given API channel (by id or name). */
    fun findDbChannelFallback(channel: Channel): Channel? {
        val dbList = _dbChannels.value
        if (dbList.isEmpty()) return null
        val targetName = channel.name.trim().lowercase()
        return dbList.firstOrNull { it.id == channel.id && it.streamUrl != channel.streamUrl }
            ?: dbList.firstOrNull { it.name.trim().lowercase() == targetName && it.streamUrl != channel.streamUrl }
    }

    private fun mergeChannels() {
        val seenIds = linkedSetOf<String>()
        val seenNames = linkedSetOf<String>()
        val combined = buildList {
            _apiChannels.value.forEach { ch ->
                val norm = ch.name.trim().lowercase()
                if (seenIds.add(ch.id) && (norm.isBlank() || seenNames.add(norm))) {
                    add(ch)
                }
            }
            _dbChannels.value.forEach { ch ->
                val norm = ch.name.trim().lowercase()
                if (seenIds.add(ch.id) && (norm.isBlank() || seenNames.add(norm))) {
                    add(ch)
                }
            }
        }
        _channels.value = combined
    }

    private fun mergeMovies() {
        val seen = linkedSetOf<String>()
        val combined = buildList {
            _primaryMovies.value.forEach { if (seen.add(it.id)) add(it) }
            _legacyMovies.value.forEach { if (seen.add(it.id)) add(it) }
        }
        _movies.value = combined.sortedByDescending { it.createdAt }
    }

    // Only expose user-uploaded playlists to the app UI (admin playlists stay private).
    private fun mergePlaylists() {
        _playlists.value = _localPlaylists.value
    }

    private fun mergeLegacyAppUpdate(base: AppConfig, snap: DataSnapshot): AppConfig {
        if (!snap.exists()) return base
        if (base.updateUrl.isNotBlank()) return base
        val url = snap.child("updateUrl").getValue(String::class.java)
            ?: snap.child("url").getValue(String::class.java)
            ?: snap.child("apkUrl").getValue(String::class.java)
            ?: ""
        if (url.isBlank()) return base
        val ver = snap.child("latestVersion").getValue(String::class.java)
            ?: snap.child("version").getValue(String::class.java)
            ?: base.latestVersion
        val verCode = (snap.child("latestVersionCode").value as? Number)?.toInt()
            ?: (snap.child("versionCode").value as? Number)?.toInt()
            ?: base.latestVersionCode
        val msg = snap.child("updateMessage").getValue(String::class.java)
            ?: snap.child("message").getValue(String::class.java)
            ?: base.updateMessage
        val force = snap.child("forceUpdate").getValue(Boolean::class.java)
            ?: snap.child("force").getValue(Boolean::class.java)
            ?: base.forceUpdate
        return base.copy(
            latestVersion = ver,
            latestVersionCode = verCode,
            updateUrl = url,
            updateMessage = msg,
            forceUpdate = force
        )
    }

    private fun parseLegacyMovie(c: DataSnapshot): Movie? {
        val id = c.key ?: return null
        val title = c.child("title").getValue(String::class.java)?.trim().orEmpty()
        val url = (c.child("videoUrl").getValue(String::class.java)
            ?: c.child("url").getValue(String::class.java))?.trim().orEmpty()
        if (title.isBlank() || url.isBlank()) return null
        val poster = (c.child("posterUrl").getValue(String::class.java)
            ?: c.child("poster").getValue(String::class.java))?.trim().orEmpty()
        val banner = (c.child("bannerUrl").getValue(String::class.java)
            ?: c.child("banner").getValue(String::class.java))?.trim().orEmpty()
        val genre = (c.child("genre").getValue(String::class.java)
            ?: c.child("category").getValue(String::class.java))?.trim().orEmpty()
        val quality = c.child("quality").getValue(String::class.java)?.trim().orEmpty()
        val yearVal = c.child("releaseYear").value ?: c.child("year").value
        val year = when (yearVal) {
            is Number -> yearVal.toInt()
            is String -> yearVal.toIntOrNull() ?: 2026
            else -> 2026
        }
        val ts = (c.child("createdAt").value as? Number)?.toLong()
            ?: (c.child("timestamp").value as? Number)?.toLong()
            ?: 0L
        val language = (c.child("language").getValue(String::class.java)
            ?: c.child("audioLanguage").getValue(String::class.java))?.trim().orEmpty()
        val rating = when (val rv = c.child("rating").value) {
            is Number -> rv.toString()
            is String -> rv.trim()
            else -> ""
        }
        return Movie(
            id = id,
            title = title,
            genre = genre.ifBlank { "Movie" },
            language = language,
            audioLanguage = language,
            rating = rating,
            releaseYear = year,
            duration = quality,
            posterUrl = poster,
            bannerUrl = banner.ifBlank { poster },
            videoUrl = url,
            featured = true,
            popular = true,
            enabled = c.child("enabled").getValue(Boolean::class.java) ?: true,
            createdAt = ts
        )
    }

    private fun parseLegacyPlaylist(c: DataSnapshot): Playlist? {
        val id = c.key ?: return null
        val name = c.child("name").getValue(String::class.java)?.trim().orEmpty()
        val url = (c.child("sourceUrl").getValue(String::class.java)
            ?: c.child("url").getValue(String::class.java))?.trim().orEmpty()
        if (name.isBlank()) return null
        val ts = (c.child("createdAt").value as? Number)?.toLong()
            ?: (c.child("timestamp").value as? Number)?.toLong()
            ?: 0L
        return Playlist(
            id = id,
            name = name,
            description = if (url.isNotBlank()) "Remote M3U Playlist" else "",
            sourceUrl = url,
            enabled = c.child("enabled").getValue(Boolean::class.java) ?: true,
            isLocal = false,
            createdAt = ts
        )
    }

    suspend fun resolvePlaylistItems(playlist: Playlist): List<PlaylistItem> {
        val existing = playlist.orderedItems()
        if (existing.isNotEmpty() || playlist.sourceUrl.isBlank() || !InputValidator.isSafeWebUrl(playlist.sourceUrl)) {
            return existing
        }
        return withContext(Dispatchers.IO) {
            try {
                val conn = (URL(playlist.sourceUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15000
                    readTimeout = 20000
                    instanceFollowRedirects = true
                }
                conn.connect()
                if (conn.responseCode in 200..299) {
                    val raw = conn.inputStream.bufferedReader().use { it.readText() }
                    M3uParser.parse(raw).items
                } else {
                    emptyList()
                }
            } catch (_: Exception) {
                emptyList()
            }
        }
    }

    private fun loadIdList(json: String): List<String> {
        return try {
            val arr = JSONArray(json)
            List(arr.length()) { idx -> arr.optString(idx) }.filter { it.isNotBlank() }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun persistLocalPlaylists(list: List<Playlist>) {
        val arr = JSONArray()
        list.forEach { pl ->
            val obj = JSONObject().apply {
                put("id", pl.id)
                put("name", pl.name)
                put("description", pl.description)
                put("imageUrl", pl.imageUrl)
                put("createdAt", pl.createdAt)
                val itemsArr = JSONArray()
                pl.orderedItems().forEach { item ->
                    itemsArr.put(
                        JSONObject().apply {
                            put("id", item.id)
                            put("title", item.title)
                            put("streamUrl", item.streamUrl)
                            put("logoUrl", item.logoUrl)
                            put("group", item.group)
                            put("type", item.type)
                            put("userAgent", item.userAgent)
                            put("referer", item.referer)
                            put("order", item.order)
                        }
                    )
                }
                put("items", itemsArr)
            }
            arr.put(obj)
        }
        cryptoPrefs.localPlaylistsJson = arr.toString()
    }

    private fun loadLocalPlaylists(): List<Playlist> {
        return try {
            val arr = JSONArray(cryptoPrefs.localPlaylistsJson)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val itemsArr = obj.optJSONArray("items") ?: JSONArray()
                    val itemsMap = linkedMapOf<String, PlaylistItem>()
                    for (j in 0 until itemsArr.length()) {
                        val io = itemsArr.optJSONObject(j) ?: continue
                        val itemId = io.optString("id", "item_$j")
                        itemsMap[itemId] = PlaylistItem(
                            id = itemId,
                            title = io.optString("title"),
                            streamUrl = io.optString("streamUrl"),
                            logoUrl = io.optString("logoUrl"),
                            group = io.optString("group", "General"),
                            type = io.optString("type", "live"),
                            userAgent = io.optString("userAgent"),
                            referer = io.optString("referer"),
                            order = io.optInt("order", j)
                        )
                    }
                    add(
                        Playlist(
                            id = obj.optString("id"),
                            name = obj.optString("name"),
                            description = obj.optString("description"),
                            imageUrl = obj.optString("imageUrl"),
                            enabled = true,
                            isLocal = true,
                            createdAt = obj.optLong("createdAt"),
                            items = itemsMap
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
