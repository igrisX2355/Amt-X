package dev.amtx.platform

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PenumbraNativeTest {
    @Test
    fun desktopBuildIncludesPenumbraWithExpectedNativeBackends() {
        val notices = NativeEngine.bindings.javaClass.getResourceAsStream("/THIRD_PARTY_RUST.txt")!!
            .bufferedReader().use { it.readText() }
        assertTrue(notices.contains("penumbra-mtk 2.0.0"))
        assertTrue(notices.contains("AGPL-3.0-or-later"))
        val backend = if (System.getProperty("os.name").startsWith("Windows"))
            "Backend enabled: nusb native WinUSB with native Windows COM fallback; libusb is disabled."
        else "Backend enabled: libusb only; nusb and serial are disabled."
        assertTrue(notices.contains(backend))
        if (System.getProperty("os.name").startsWith("Windows")) {
            assertTrue(Regex("(?m)^serialport [0-9]").containsMatchIn(notices))
            assertFalse(Regex("(?m)^(rusb|libusb1-sys) [0-9]").containsMatchIn(notices))
        }
        assertTrue(notices.contains("Compatibility: upstream localslakeyring and exploits enabled"))
        assertTrue(Regex("(?m)^md5 [0-9]").containsMatchIn(notices))
        assertTrue(Regex("(?m)^sha1 [0-9]").containsMatchIn(notices))
    }
}

