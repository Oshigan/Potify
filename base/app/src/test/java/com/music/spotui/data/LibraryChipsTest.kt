package com.music.spotui.data

import com.music.spotui.data.entity.ArtistsModel
import com.music.spotui.data.entity.LibraryEntry
import com.music.spotui.data.local.LibraryChip
import com.music.spotui.data.local.LibraryChips
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryChipsTest {
    private fun playlist(id: String) = LibraryEntry(spotifyId = id, name = id, subtitle = "", coverUri = "", isPlaylist = true)
    private fun album(id: String) = LibraryEntry(spotifyId = id, name = id, subtitle = "", coverUri = "", isPlaylist = false)
    private fun folder(id: String) = LibraryEntry(spotifyId = id, name = id, subtitle = "", coverUri = "", isPlaylist = false, folderUri = id)

    private val liked = playlist("liked")
    private val local = playlist("local")
    private val songIds = setOf("liked", "local")
    private val entries = listOf(liked, local, playlist("p1"), album("a1"), folder("f1"), playlist("p2"), album("a2"))
    private val artists = listOf(ArtistsModel("Adele", "", "1"), ArtistsModel("Zaz", "", "2"))

    private fun ids(chip: LibraryChip) = LibraryChips.apply(chip, entries, artists, songIds).first.map { it.spotifyId }

    @Test fun allKeepsEverything() {
        val (e, a) = LibraryChips.apply(LibraryChip.ALL, entries, artists, songIds)
        assertEquals(entries, e)
        assertEquals(artists, a)
    }

    @Test fun playlistsKeepPlaylistsAndFoldersButNotTheSongRows() =
        assertEquals(listOf("p1", "f1", "p2"), ids(LibraryChip.PLAYLISTS))

    @Test fun albumsKeepOnlyAlbums() = assertEquals(listOf("a1", "a2"), ids(LibraryChip.ALBUMS))

    @Test fun songsKeepLikedAndPhoneRows() = assertEquals(listOf("liked", "local"), ids(LibraryChip.SONGS))

    @Test fun artistsKeepOnlyTheArtists() {
        val (e, a) = LibraryChips.apply(LibraryChip.ARTISTS, entries, artists, songIds)
        assertEquals(emptyList<LibraryEntry>(), e)
        assertEquals(artists, a)
        assertEquals(emptyList<ArtistsModel>(), LibraryChips.apply(LibraryChip.ALBUMS, entries, artists, songIds).second)
    }

    @Test fun tappingTheChosenChipAgainShowsEverything() {
        assertEquals(LibraryChip.ALBUMS, LibraryChips.toggle(LibraryChip.ALL, LibraryChip.ALBUMS))
        assertEquals(LibraryChip.ARTISTS, LibraryChips.toggle(LibraryChip.ALBUMS, LibraryChip.ARTISTS))
        assertEquals(LibraryChip.ALL, LibraryChips.toggle(LibraryChip.ARTISTS, LibraryChip.ARTISTS))
    }

    @Test fun podcastsChipIncludesYourEpisodesByIdOrNameAndDeduplicates() {
        val byId = LibraryEntry(spotifyId = "your-episodes", name = "Saved Episodes", subtitle = "", coverUri = "", isPlaylist = true)
        val byName = LibraryEntry(spotifyId = "server-ep", name = "Your Episodes", subtitle = "", coverUri = "", isPlaylist = true)
        val show = LibraryEntry(spotifyId = "show:123", name = "Podcast", subtitle = "", coverUri = "", isPlaylist = false)
        val (out, _) = LibraryChips.apply(
            chip = LibraryChip.PODCASTS,
            entries = listOf(liked, byId, byName),
            artists = artists,
            songIds = songIds,
            shows = listOf(show),
            podcastIds = setOf("your-episodes"),
            podcastsShown = true,
        )
        assertEquals(listOf("your-episodes", "server-ep", "show:123"), out.map { it.spotifyId })
    }

    @Test fun hidesYourEpisodesWhenNoEpisodeSaved() {
        val byId = LibraryEntry(spotifyId = "your-episodes", name = "Your Episodes", subtitle = "", coverUri = "", isPlaylist = true)
        val byName = LibraryEntry(spotifyId = "server-ep", name = "Your Episodes", subtitle = "", coverUri = "", isPlaylist = true)
        val (allOut, _) = LibraryChips.apply(
            chip = LibraryChip.ALL,
            entries = listOf(liked, byId, byName),
            artists = artists,
            songIds = songIds,
            podcastIds = setOf("your-episodes"),
            podcastsShown = true,
            showEpisodes = false,
        )
        assertEquals(listOf("liked"), allOut.map { it.spotifyId })
        val (podOut, _) = LibraryChips.apply(
            chip = LibraryChip.PODCASTS,
            entries = listOf(liked, byId, byName),
            artists = artists,
            songIds = songIds,
            podcastIds = setOf("your-episodes"),
            podcastsShown = true,
            showEpisodes = false,
        )
        assertEquals(emptyList<String>(), podOut.map { it.spotifyId })
    }
}
