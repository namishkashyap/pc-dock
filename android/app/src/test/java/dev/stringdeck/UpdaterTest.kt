package dev.stringdeck

import dev.stringdeck.data.Updater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdaterTest {
    @Test fun newerVersions() {
        assertTrue(Updater.newer("0.6.0", "0.5.0"))
        assertTrue(Updater.newer("0.6.0", "0.6.0-dev"))
        assertTrue(Updater.newer("0.10.0", "0.9.9"))
        assertTrue(Updater.newer("0.6.1", "0.6"))
    }

    @Test fun betas() {
        assertTrue(Updater.newer("0.7.1-beta.1", "0.7.0"))
        assertTrue(Updater.newer("0.7.1-beta.1", "0.7.1-dev"))
        assertTrue(Updater.newer("0.7.1-beta.10", "0.7.1-beta.9"))
        assertTrue(Updater.newer("0.7.1", "0.7.1-beta.2"))
        assertFalse(Updater.newer("0.7.1-beta.2", "0.7.1"))
        assertFalse(Updater.newer("0.7.1-beta.1", "0.7.1-beta.1"))
        assertFalse(Updater.newer("0.7.0", "0.7.1-beta.1"))
        assertEquals("0.7.1 beta 2", Updater.spoken("0.7.1-beta.2"))
        assertEquals("0.7.1", Updater.spoken("0.7.1"))
    }

    @Test fun sameOrOlderVersions() {
        assertFalse(Updater.newer("0.5.0", "0.5.0"))
        assertFalse(Updater.newer("0.5.0", "0.6.0-dev"))
        assertFalse(Updater.newer("0.6.0-dev", "0.6.0"))
        assertFalse(Updater.newer("0.6", "0.6.0"))
        assertFalse(Updater.newer("", "0.5.0"))
    }

    @Test fun notesAsPlainText() {
        assertEquals("What's new\n• Calls: mute from GitHub", Updater.plain("## What's new\r\n- **Calls:** mute from [GitHub](https://x.y)"))
    }
}
