package com.n2k02.pbar

import org.junit.Assert.*
import org.junit.Test

class OverlayPalettePolicyTest {
    @Test fun precedenceAndSystemDefaultRemainExact() {
        val system = 0xFF649EB3.toInt()
        val custom = 0xFF7B617F.toInt()
        val source = 0xFFB78C43.toInt()
        val override = 0xFFB13588.toInt()
        assertEquals(system, OverlayPalettePolicy.fill(null,true,0,null,system))
        assertEquals(custom, OverlayPalettePolicy.fill(null,true,0,custom,system))
        assertEquals(source, OverlayPalettePolicy.fill(null,true,source,custom,system))
        assertEquals(custom, OverlayPalettePolicy.fill(null,false,source,custom,system))
        assertEquals(override, OverlayPalettePolicy.fill(override,true,source,custom,system))
        val second = 0xFF416933.toInt()
        assertEquals(second,OverlayPalettePolicy.fill(null,true,0,null,second))
        assertEquals(override,OverlayPalettePolicy.fill(override,true,source,custom,second))
    }
    @Test fun markerAdaptsToSharedRoleAndUserColors() {
        val white = 0xFFFFFFFF.toInt();val black = 0xFF000000.toInt()
        val darkAccent = 0xFFAFBEFF.toInt();val lightAccent = 0xFF345396.toInt()
        assertEquals(black,OverlayPalettePolicy.marker(darkAccent,black))
        assertEquals(white,OverlayPalettePolicy.marker(lightAccent,white))
        assertEquals(black,OverlayPalettePolicy.marker(white,white))
        assertEquals(white,OverlayPalettePolicy.marker(black,black))
        for (r in 0..255 step 17) for (g in 0..255 step 17) for (b in 0..255 step 17) {
            val fill = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            assertTrue(OverlayPalettePolicy.contrast(fill,OverlayPalettePolicy.marker(fill,white)) >= 3)
        }
    }
    @Test fun alphaAndTrackUseExistingUserRange() {
        assertEquals(51, OverlayPalettePolicy.opacity(1))
        assertEquals(255, OverlayPalettePolicy.opacity(200))
        assertEquals(127, OverlayPalettePolicy.opacity(50))
        assertEquals(40,OverlayPalettePolicy.trackAlpha(255,true))
        assertEquals(80,OverlayPalettePolicy.trackAlpha(255,false))
        assertEquals(8,OverlayPalettePolicy.trackAlpha(51,true))
    }
}
