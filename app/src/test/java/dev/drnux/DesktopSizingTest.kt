package dev.drnux

import org.junit.Assert.*
import org.junit.Test

class DesktopSizingTest {
    private val portrait = Viewport(1080, 2400, 0, 0)
    private val landscape = Viewport(2400, 1080, 0, 0)

    @Test fun centersTheEntireFramebufferWhenAspectRatiosDiffer() {
        assertEquals(Viewport(486, 1080, 957, 0), landscape.fit(1080 to 2400))
        assertEquals(Viewport(1080, 486, 0, 957), portrait.fit(2400 to 1080))
    }

    @Test fun honorsAsymmetricSafeInsetsAndOmitsFullyObscuredViewport() {
        val safe = Viewport.inside(2400, 1080, 105, 85, 45, 60)!!
        assertEquals(Viewport(2250, 935, 105, 85), safe)
        assertEquals(Viewport(421, 935, 1019, 85), safe.fit(1080 to 2400))
        assertNull(Viewport.inside(2400, 1080, 105, 85, 45, 995))
    }

    @Test fun kdeOutputFollowsRotationInBothDirections() {
        val sizing = DesktopSizing(Session.KDE, 125)
        val first = sizing.layout(portrait, portrait, 125)
        assertEquals(864 to 1920, first.output)
        assertEquals(portrait, first.viewport)
        val rotated = sizing.layout(landscape, landscape, 125)
        assertEquals(1920 to 864, rotated.output)
        assertEquals(landscape, rotated.viewport)
        assertEquals(first, sizing.layout(portrait, portrait, 125))
    }

    @Test fun keyboardShrinksOnlyPresentationWhileZoomUsesStableArea() {
        val sizing = DesktopSizing(Session.KDE, 100)
        val stable = Viewport(2220, 960, 120, 80)
        val keyboard = Viewport(2220, 480, 120, 80)
        val normal = sizing.layout(stable, stable, 150)
        val withIme = sizing.layout(stable, keyboard, 150)
        assertEquals(1480 to 640, normal.output)
        assertEquals(normal.output, withIme.output)
        assertEquals(Viewport(1110, 480, 675, 80), withIme.viewport)
    }

    @Test fun fixedSessionsKeepTheirLaunchOutputAndShowAllEdgesAtEveryZoom() {
        for (session in listOf(Session.XFCE, Session.GNOME, Session.MOBILE)) {
            val sizing = DesktopSizing(session, 100)
            val first = sizing.layout(portrait, portrait, 100)
            assertFalse(sizing.liveZoom)
            for (zoom in Scale.steps) {
                val rotated = sizing.layout(landscape, landscape, zoom, committed = first.output)
                assertEquals(first.output, rotated.output)
                assertEquals(Viewport(486, 1080, 957, 0), rotated.viewport)
            }
            val reopened = DesktopSizing(session, 200).layout(landscape, landscape, 200)
            assertEquals(1200 to 540, reopened.output)
            assertEquals(landscape, reopened.viewport)
        }
    }

    @Test fun independentTouchTestUsesSameContainmentWithoutResizingItsBuffer() {
        val safe = Viewport(2160, 900, 150, 60)
        val layout = DesktopSizing(Session.WESTON, 200, test = true).layout(safe, safe, 200)
        assertEquals(600 to 500, layout.output)
        assertEquals(Viewport(1080, 900, 690, 60), layout.viewport)
    }
}
