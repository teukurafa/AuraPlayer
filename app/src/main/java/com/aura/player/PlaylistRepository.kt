package com.aura.player

import android.content.Context
import kotlinx.coroutines.flow.Flow

class PlaylistRepository(context: Context) {
    private val dao = PlaylistDatabase.getDatabase(context).playlistDao()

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
}
