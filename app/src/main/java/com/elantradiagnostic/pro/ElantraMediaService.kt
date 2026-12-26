package com.elantradiagnostic.pro

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.content.ContentUris
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.os.Bundle
import android.provider.MediaStore
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.MediaMetadata
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import java.util.LinkedHashSet
import java.util.Locale

/**
 * Exposes the phone's locally stored music to Android Auto.
 *
 * This service deliberately does not extract or stream YouTube content.
 * Android Auto renders its own driver-optimized media interface.
 */
class ElantraMediaService : MediaLibraryService() {

    private var librarySession: MediaLibrarySession? = null
    private var mediaLibraryTaskRunner: MediaLibraryTaskRunner? = null
    private var albumArtworkLoader: AlbumArtworkLoader? = null
    private val mediaLibraryHandler = Handler(Looper.getMainLooper())
    private val recentlyBrowsedArtistFolderIds = LinkedHashSet<String>()
    private val recentlyBrowsedAlbumFolderIds = LinkedHashSet<String>()
    private var mediaStoreObserver: ContentObserver? = null
    private var permissionReceiverRegistered = false

    private val refreshMediaLibraryRunnable = Runnable {
        // Keep the artwork cache worker-confined; clear it before notifying subscribed browsers.
        submitLibraryTask(fallback = { Unit }) {
            albumArtworkLoader?.clear()
        }.addListener(
            { mediaLibraryHandler.post { notifySubscribedBrowsersOfLibraryChanges() } },
            MoreExecutors.directExecutor()
        )
    }

    private val audioPermissionChangedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            scheduleMediaLibraryRefresh()
        }
    }

    private val libraryCallback = object : MediaLibrarySession.Callback {
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>
        ): ListenableFuture<List<MediaItem>> {
            // Resolve legacy media IDs against MediaStore without blocking the player thread.
            return submitLibraryTask(fallback = { emptyList() }) {
                val availableItems = queryLocalAudio()
                val searchQuery = mediaItems.firstNotNullOfOrNull {
                    it.requestMetadata.searchQuery?.toString()?.trim()?.takeIf(String::isNotEmpty)
                }
                if (searchQuery != null) {
                    LocalMediaSearch.bestMatch(availableItems, searchQuery)
                        ?.let { listOf(withAlbumArtwork(it)) }
                        ?: emptyList()
                } else {
                    val byId = availableItems.associateBy { it.mediaId }
                    val resolvedIds = MediaLibraryItemResolver.resolveIds(
                        mediaItems.map { it.mediaId },
                        byId.keys
                    )
                    resolvedIds.mapNotNull(byId::get).map(::withAlbumArtwork)
                }
            }
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<MediaItem>> {
            return Futures.immediateFuture(LibraryResult.ofItem(rootItem(), params))
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            rememberArtistFolder(parentId)
            rememberAlbumFolder(parentId)
            return submitLibraryTask(
                fallback = {
                    LibraryResult.ofItemList(ImmutableList.copyOf(emptyList<MediaItem>()), params)
                }
            ) {
                val children: List<MediaItem> = when (parentId) {
                    MediaLibraryBrowseIds.ROOT -> listOf(
                        categoryItem(
                            MediaLibraryBrowseIds.ALL_TRACKS,
                            "Все композиции",
                            "Вся музыка, сохранённая на телефоне"
                        ),
                        categoryItem(
                            MediaLibraryBrowseIds.ARTISTS,
                            "Исполнители",
                            "Музыка по исполнителям"
                        ),
                        categoryItem(
                            MediaLibraryBrowseIds.ALBUMS,
                            "Альбомы",
                            "Музыка по альбомам"
                        )
                    )

                    MediaLibraryBrowseIds.ALL_TRACKS -> queryLocalAudio()

                    MediaLibraryBrowseIds.ARTISTS -> artistFolders(queryLocalAudio())
                    MediaLibraryBrowseIds.ALBUMS -> albumFolders(queryLocalAudio())

                    else -> {
                        val tracks = queryLocalAudio()
                        val albumStoreId = MediaLibraryBrowseIds.albumStoreId(parentId)
                        val artist = MediaLibraryBrowseIds.artistName(parentId)
                        when {
                            albumStoreId != null -> tracks.filter { trackAlbumStoreId(it) == albumStoreId }
                            artist != null -> tracks.filter {
                                trackArtist(it).equals(artist, ignoreCase = true)
                            }
                            else -> emptyList()
                        }
                    }
                }

                // Android Auto and AAOS media browsers do not support pagination.
                // Return the complete child list for every request; page/pageSize are ignored.
                val visibleItems = children.map { child ->
                    if (parentId == MediaLibraryBrowseIds.ALBUMS ||
                        MediaLibraryBrowseIds.albumStoreId(parentId) != null
                    ) {
                        withAlbumArtwork(child)
                    } else {
                        child
                    }
                }
                LibraryResult.ofItemList(ImmutableList.copyOf(visibleItems), params)
            }
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String
        ): ListenableFuture<LibraryResult<MediaItem>> {
            return submitLibraryTask(
                fallback = {
                    LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE)
                }
            ) {
                val item = when (mediaId) {
                    MediaLibraryBrowseIds.ROOT -> rootItem()
                    MediaLibraryBrowseIds.ALL_TRACKS -> categoryItem(
                        MediaLibraryBrowseIds.ALL_TRACKS,
                        "Все композиции",
                        "Вся музыка, сохранённая на телефоне"
                    )
                    MediaLibraryBrowseIds.ARTISTS -> categoryItem(
                        MediaLibraryBrowseIds.ARTISTS,
                        "Исполнители",
                        "Музыка по исполнителям"
                    )
                    MediaLibraryBrowseIds.ALBUMS -> categoryItem(
                        MediaLibraryBrowseIds.ALBUMS,
                        "Альбомы",
                        "Музыка по альбомам"
                    )
                    else -> {
                        val tracks = queryLocalAudio()
                        val albumStoreId = MediaLibraryBrowseIds.albumStoreId(mediaId)
                        val artist = MediaLibraryBrowseIds.artistName(mediaId)
                        when {
                            albumStoreId != null -> {
                                tracks.firstOrNull { trackAlbumStoreId(it) == albumStoreId }?.let {
                                    albumFolderItem(albumStoreId, trackAlbum(it), trackArtist(it))
                                }
                            }
                            artist != null -> {
                                if (tracks.any { trackArtist(it).equals(artist, ignoreCase = true) }) {
                                    artistFolderItem(artist)
                                } else {
                                    null
                                }
                            }
                            else -> tracks.firstOrNull { it.mediaId == mediaId }
                        }
                    }
                }

                if (item != null) {
                    LibraryResult.ofItem(withAlbumArtwork(item), null)
                } else {
                    LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE)
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        mediaLibraryTaskRunner = MediaLibraryTaskRunner()
        albumArtworkLoader = AlbumArtworkLoader(contentResolver)
        val player = ExoPlayer.Builder(this).build()
        librarySession = MediaLibrarySession.Builder(this, player, libraryCallback).build()
        registerMediaStoreObserver()
        registerAudioPermissionChangedReceiver()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? {
        return librarySession
    }

    override fun onDestroy() {
        mediaLibraryHandler.removeCallbacks(refreshMediaLibraryRunnable)
        mediaStoreObserver?.let { observer ->
            try {
                contentResolver.unregisterContentObserver(observer)
            } catch (error: RuntimeException) {
                Log.w(TAG, "Unable to unregister MediaStore observer", error)
            }
        }
        mediaStoreObserver = null
        if (permissionReceiverRegistered) {
            try {
                unregisterReceiver(audioPermissionChangedReceiver)
            } catch (error: IllegalArgumentException) {
                Log.w(TAG, "Audio permission receiver was already unregistered", error)
            }
            permissionReceiverRegistered = false
        }

        mediaLibraryTaskRunner?.close()
        mediaLibraryTaskRunner = null
        librarySession?.run {
            player.release()
            release()
        }
        librarySession = null
        super.onDestroy()
    }

    private fun registerMediaStoreObserver() {
        if (mediaStoreObserver != null) return

        val observer = object : ContentObserver(mediaLibraryHandler) {
            override fun onChange(selfChange: Boolean, uri: Uri?) {
                scheduleMediaLibraryRefresh()
            }
        }

        try {
            contentResolver.registerContentObserver(audioCollectionUri(), true, observer)
            mediaStoreObserver = observer
        } catch (error: RuntimeException) {
            Log.w(TAG, "Unable to observe MediaStore audio changes", error)
        }
    }

    @Suppress("DEPRECATION")
    private fun registerAudioPermissionChangedReceiver() {
        val filter = IntentFilter(ACTION_AUDIO_LIBRARY_PERMISSION_CHANGED)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(
                    audioPermissionChangedReceiver,
                    filter,
                    Context.RECEIVER_NOT_EXPORTED
                )
            } else {
                registerReceiver(audioPermissionChangedReceiver, filter)
            }
            permissionReceiverRegistered = true
        } catch (error: RuntimeException) {
            Log.w(TAG, "Unable to register audio permission receiver", error)
        }
    }

    private fun scheduleMediaLibraryRefresh() {
        mediaLibraryHandler.removeCallbacks(refreshMediaLibraryRunnable)
        mediaLibraryHandler.postDelayed(
            refreshMediaLibraryRunnable,
            MEDIA_LIBRARY_REFRESH_DEBOUNCE_MS
        )
    }

    private fun rememberArtistFolder(parentId: String) {
        if (MediaLibraryBrowseIds.artistName(parentId) == null) return

        synchronized(recentlyBrowsedArtistFolderIds) {
            recentlyBrowsedArtistFolderIds.remove(parentId)
            recentlyBrowsedArtistFolderIds.add(parentId)
            while (recentlyBrowsedArtistFolderIds.size > MAX_REMEMBERED_ARTIST_FOLDERS) {
                val oldest = recentlyBrowsedArtistFolderIds.firstOrNull() ?: break
                recentlyBrowsedArtistFolderIds.remove(oldest)
            }
        }
    }

    private fun rememberAlbumFolder(parentId: String) {
        if (MediaLibraryBrowseIds.albumStoreId(parentId) == null) return

        synchronized(recentlyBrowsedAlbumFolderIds) {
            recentlyBrowsedAlbumFolderIds.remove(parentId)
            recentlyBrowsedAlbumFolderIds.add(parentId)
            while (recentlyBrowsedAlbumFolderIds.size > MAX_REMEMBERED_ALBUM_FOLDERS) {
                val oldest = recentlyBrowsedAlbumFolderIds.firstOrNull() ?: break
                recentlyBrowsedAlbumFolderIds.remove(oldest)
            }
        }
    }

    @OptIn(UnstableApi::class)
    private fun notifySubscribedBrowsersOfLibraryChanges() {
        val session = librarySession ?: return
        val recentlyBrowsedArtists = synchronized(recentlyBrowsedArtistFolderIds) {
            recentlyBrowsedArtistFolderIds.toList()
        }
        val recentlyBrowsedAlbums = synchronized(recentlyBrowsedAlbumFolderIds) {
            recentlyBrowsedAlbumFolderIds.toList()
        }

        MediaLibraryRefreshTargets.parentIds(recentlyBrowsedArtists, recentlyBrowsedAlbums).forEach { parentId ->
            session.getSubscribedControllers(parentId).forEach { browser ->
                // MAX_VALUE means the item count is unknown; the browser should fetch again.
                session.notifyChildrenChanged(browser, parentId, Int.MAX_VALUE, null)
            }
        }
    }

    private fun audioCollectionUri(): Uri =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }

    private fun <T> submitLibraryTask(
        fallback: () -> T,
        task: () -> T
    ): ListenableFuture<T> {
        val runner = mediaLibraryTaskRunner
        return if (runner != null) {
            runner.submit(fallback, task)
        } else {
            Futures.immediateFuture(fallback())
        }
    }

    @OptIn(UnstableApi::class)
    private fun withAlbumArtwork(item: MediaItem): MediaItem {
        val albumStoreId = MediaLibraryBrowseIds.albumStoreId(item.mediaId)
            ?: trackAlbumStoreId(item)
        val artworkData = albumArtworkLoader?.load(albumStoreId) ?: return item
        val metadata = MediaMetadata.Builder()
            .populate(item.mediaMetadata)
            .setArtworkData(artworkData, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
            .build()
        return item.buildUpon().setMediaMetadata(metadata).build()
    }

    private fun rootItem(): MediaItem =
        MediaItem.Builder()
            .setMediaId(MediaLibraryBrowseIds.ROOT)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle("Elantra Diagnostic Pro")
                    .setSubtitle("Музыка на телефоне")
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .build()
            )
            .build()

    private fun categoryItem(mediaId: String, title: String, subtitle: String): MediaItem =
        MediaItem.Builder()
            .setMediaId(mediaId)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setSubtitle(subtitle)
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .build()
            )
            .build()

    private fun artistFolderItem(artist: String): MediaItem =
        MediaItem.Builder()
            .setMediaId(MediaLibraryBrowseIds.artistId(artist))
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(artist)
                    .setArtist(artist)
                    .setSubtitle("Композиции исполнителя")
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .build()
            )
            .build()

    private fun albumFolderItem(albumStoreId: Long, album: String, artist: String): MediaItem =
        MediaItem.Builder()
            .setMediaId(MediaLibraryBrowseIds.albumId(albumStoreId))
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(album)
                    .setAlbumTitle(album)
                    .setArtist(artist)
                    .setSubtitle(artist)
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .build()
            )
            .build()

    private fun artistFolders(tracks: List<MediaItem>): List<MediaItem> {
        return tracks
            .map(::trackArtist)
            .distinctBy { it.lowercase(Locale.ROOT) }
            .sortedWith(String.CASE_INSENSITIVE_ORDER)
            .map(::artistFolderItem)
    }

    private fun trackArtist(item: MediaItem): String =
        item.mediaMetadata.artist
            ?.toString()
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: UNKNOWN_ARTIST

    private fun trackAlbum(item: MediaItem): String =
        item.mediaMetadata.albumTitle
            ?.toString()
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: UNKNOWN_ALBUM

    private fun trackAlbumStoreId(item: MediaItem): Long =
        item.mediaMetadata.extras?.getLong(EXTRA_ALBUM_STORE_ID) ?: 0L

    private fun albumFolders(tracks: List<MediaItem>): List<MediaItem> =
        tracks
            .distinctBy(::trackAlbumStoreId)
            .sortedWith(
                compareBy<MediaItem, String>(String.CASE_INSENSITIVE_ORDER) { trackAlbum(it) }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { trackArtist(it) }
            )
            .map {
                albumFolderItem(trackAlbumStoreId(it), trackAlbum(it), trackArtist(it))
            }

    private fun hasAudioPermission(): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= 33) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    }

    private fun queryLocalAudio(): List<MediaItem> {
        if (!hasAudioPermission()) return emptyList()

        return try {
            val collection = audioCollectionUri()
            val projection = arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.ALBUM_ID,
                MediaStore.Audio.Media.MIME_TYPE
            )
            val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0"
            val result = mutableListOf<MediaItem>()

            contentResolver.query(
                collection,
                projection,
                selection,
                null,
                "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"
            )?.use { cursor ->
                val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val albumIdColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                val mimeColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idColumn)
                    val title = cursor.getString(titleColumn) ?: "Без названия"
                    val artist = cursor.getString(artistColumn)?.takeIf { it.isNotBlank() } ?: UNKNOWN_ARTIST
                    val album = cursor.getString(albumColumn)?.takeIf { it.isNotBlank() } ?: UNKNOWN_ALBUM
                    val albumId = cursor.getLong(albumIdColumn).coerceAtLeast(0L)
                    val mimeType = cursor.getString(mimeColumn)
                    val uri: Uri = ContentUris.withAppendedId(collection, id)

                    val metadata = MediaMetadata.Builder()
                        .setTitle(title)
                        .setArtist(artist)
                        .setAlbumTitle(album)
                        .setExtras(Bundle().apply { putLong(EXTRA_ALBUM_STORE_ID, albumId) })
                        .setIsBrowsable(false)
                        .setIsPlayable(true)
                        .build()

                    val builder = MediaItem.Builder()
                        .setMediaId(uri.toString())
                        .setUri(uri)
                        .setMediaMetadata(metadata)

                    if (!mimeType.isNullOrBlank()) builder.setMimeType(mimeType)
                    result += builder.build()
                }
            }
            result
        } catch (error: SecurityException) {
            // Permission can be revoked after the initial check, while Android Auto is browsing.
            Log.w(TAG, "Audio permission is unavailable while reading MediaStore", error)
            emptyList()
        } catch (error: RuntimeException) {
            // A transient MediaStore/provider failure must not crash the car media service.
            Log.w(TAG, "Unable to read the local audio library", error)
            emptyList()
        }
    }

    companion object {
        internal const val ACTION_AUDIO_LIBRARY_PERMISSION_CHANGED =
            "com.elantradiagnostic.pro.ACTION_AUDIO_LIBRARY_PERMISSION_CHANGED"
        private const val MEDIA_LIBRARY_REFRESH_DEBOUNCE_MS = 600L
        private const val MAX_REMEMBERED_ARTIST_FOLDERS = 64
        private const val MAX_REMEMBERED_ALBUM_FOLDERS = 64
        private const val EXTRA_ALBUM_STORE_ID = "com.elantradiagnostic.pro.EXTRA_ALBUM_STORE_ID"
        private const val TAG = "ElantraMediaService"
        private const val UNKNOWN_ARTIST = "Неизвестный исполнитель"
        private const val UNKNOWN_ALBUM = "Без альбома"
    }
}
