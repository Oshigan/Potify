package com.music.spotui.data.offline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CachedSongsExtTest {
    @Test fun detectsCommonAudioContainers() {
        assertEquals("flac", CachedSongsStore.detectAudioExt("fLaC\u0000\u0000\u0000\"".toByteArray()))
        assertEquals("m4a", CachedSongsStore.detectAudioExt("\u0000\u0000\u0000\u0020ftypM4A ".toByteArray()))
        assertEquals("ogg", CachedSongsStore.detectAudioExt("OggS\u0000\u0002".toByteArray()))
        assertEquals("mp3", CachedSongsStore.detectAudioExt("ID3\u0004\u0000".toByteArray()))
        assertEquals("mp3", CachedSongsStore.detectAudioExt(byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte())))
        assertNull(CachedSongsStore.detectAudioExt("<!doctype html>".toByteArray()))
    }
}
