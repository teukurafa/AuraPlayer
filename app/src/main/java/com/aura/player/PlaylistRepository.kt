package com.aura.player

import android.content.Context
import kotlinx.coroutines.flow.Flow

class PlaylistRepository(context: Context) {
    private val dao = PlaylistDatabase.getDatabase(context).playlistDao()

    // === PLAYLIST ===
    fun getAllPlaylists(): Flow<List<PlaylistEntity>> = dao.getAllPlaylists()

    suspend fun createPlaylist(name: String): Long {
        return dao.insertPlaylist(PlaylistEntity(name = name))
    }

    suspend fun deletePlaylist(id: Long) = dao.deletePlaylist(id)

    fun getItems(playlistId: Long): Flow<List<PlaylistItemEntity>> = dao.getItemsForPlaylist(playlistId)

    suspend fun addMediaToPlaylist(playlistId: Long, media: ScannedMedia) {
        val maxPos = dao.getMaxPosition(playlistId) ?: 0
        dao.insertItem(
            PlaylistItemEntity(
                playlistId = playlistId,
                mediaUri = media.uri,
                title = media.title,
                artist = media.artist,
                album = media.album,
                durationMs = media.durationMs,
                albumArtUri = media.albumArtUri,
                position = maxPos + 1,
                isVideo = media.isVideo
            )
        )
    }

    suspend fun removeItem(itemId: Long) = dao.deleteItem(itemId)

    suspend fun reorderItems(items: List<PlaylistItemEntity>) {
        val updated = items.mapIndexed { index, item -> item.copy(position = index) }
        dao.updateItems(updated)
    }

    // === FAVORIT ===
    fun getAllFavorites(): Flow<List<FavoriteEntity>> = dao.getAllFavorites()

    suspend fun isFavorite(uri: String): Boolean = dao.isFavorite(uri)

    suspend fun toggleFavorite(media: ScannedMedia) {
        if (dao.isFavorite(media.uri)) {
            dao.removeFavorite(media.uri)
        } else {
            dao.addFavorite(
                FavoriteEntity(
                    mediaUri = media.uri,
                    title = media.title,
                    artist = media.artist,
                    album = media.album,
                    durationMs = media.durationMs,
                    albumArtUri = media.albumArtUri,
                    isVideo = media.isVideo
                )
            )
        }
    }

    // === RIWAYAT ===
    fun getHistory(): Flow<List<HistoryEntity>> = dao.getHistory()

    suspend fun addToHistory(media: ScannedMedia) {
        dao.addHistory(
            HistoryEntity(
                mediaUri = media.uri,
                title = media.title,
                artist = media.artist,
                album = media.album,
                durationMs = media.durationMs,
                albumArtUri = media.albumArtUri,
                isVideo = media.isVideo
            )
        )
    }

    suspend fun clearHistory() = dao.clearHistory()

    suspend fun deleteHistoryItem(id: Long) = dao.deleteHistoryItem(id)
}
