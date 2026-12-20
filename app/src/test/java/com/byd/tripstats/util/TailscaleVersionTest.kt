package com.byd.tripstats.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Unit tests for [shortTailscaleVersion] — the number shown under Settings → Tailscale and written
 * to diag.log, which users set beside the admin console's "Update available". It must read the same
 * release number the console does, whatever build suffix the daemon carries.
 */
class TailscaleVersionTest {

    @Test
    fun `our own build keeps only the release number`() {
        // What the bundled v1.106.7 daemon reports in `status --json` (seen on the API 29 emulator).
        assertEquals("1.106.7", shortTailscaleVersion("1.106.7-dev20261216-td2641f8fb-dirty"))
        assertEquals("1.102.4", shortTailscaleVersion("1.102.4-dev20260910"))
    }

    @Test
    fun `an official build keeps only the release number`() {
        assertEquals("1.106.7", shortTailscaleVersion("1.106.7-t1a2b3c4d5-g6e7f8a9b0"))
        assertEquals("1.106.7", shortTailscaleVersion(" 1.106.7 "))
    }

    @Test
    fun `no version gives null, not an empty line`() {
        assertNull(shortTailscaleVersion(null))
        assertNull(shortTailscaleVersion(""))
        assertNull(shortTailscaleVersion("  "))
    }
}
