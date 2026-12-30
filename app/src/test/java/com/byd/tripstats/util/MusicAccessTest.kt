package com.byd.tripstats.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** When the music controls hold notification access, and that holding it can't wake the app. */
class MusicAccessTest {

    @Test fun `held where supported, while the controls are shown`() {
        assertTrue(MusicAccess.shouldHoldAccess(supported = true, controlsShown = true))
        assertFalse(MusicAccess.shouldHoldAccess(supported = true, controlsShown = false))
        assertFalse(MusicAccess.shouldHoldAccess(supported = false, controlsShown = true))
    }

    // An enabled listener is started by Android after every switch-off and boot: Deep Sleep would never sleep.
    @Test fun `its listener is switched off in the manifest, and only the dilink3 build has it`() {
        assertEquals("false", listenerEnabled("src/dilink3/AndroidManifest.xml"))
        assertEquals(null, listenerEnabled("src/main/AndroidManifest.xml"))
        assertEquals(null, listenerEnabled("src/dilink5/AndroidManifest.xml"))
    }

    /** `android:enabled` of the listener ("" when not set), or null where the manifest doesn't have it. */
    private fun listenerEnabled(path: String): String? {
        val manifest = listOf(File(path), File("app/$path")).firstOrNull { it.exists() } ?: return null
        val services = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(manifest).getElementsByTagName("service")
        val name = MusicAccess.COMPONENT.substringAfter('/')
        return (0 until services.length).map { services.item(it).attributes }
            .firstOrNull { it.getNamedItem("android:name")?.nodeValue == name }
            ?.let { it.getNamedItem("android:enabled")?.nodeValue.orEmpty() }
    }
}
