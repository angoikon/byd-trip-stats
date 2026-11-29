package com.byd.tripstats.ui.screens.dashboard

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToInt

/** Where the Essentials layout draws the car picture. Pure JVM; sizes in px at 1.5× (240 dpi). */
class CarPicturePlacementTest {

    private val picture = Size(1600f, 893f)
    private val cardSide = 96f   // 24 dp under the trip card + a 40 dp gap
    private val edgeSide = 18f   // 12 dp
    private val placement = CarPicturePlacement(cardSide, edgeSide)

    /** The car's nose and tail, and the picture's edges, in the space's px. */
    private data class Placed(val nose: Float, val tail: Float, val left: Float, val right: Float, val top: Int)

    private fun place(space: IntSize, direction: LayoutDirection): Placed {
        val scale = placement.computeScaleFactor(picture, Size(space.width.toFloat(), space.height.toFloat())).scaleX
        val drawn = IntSize((picture.width * scale).roundToInt(), (picture.height * scale).roundToInt())
        val at = placement.align(drawn, space, direction)
        return Placed(
            nose = at.x + drawn.width * CAR_FROM,
            tail = at.x + drawn.width * CAR_TO,
            left = at.x.toFloat(),
            right = (at.x + drawn.width).toFloat(),
            top = at.y,
        )
    }

    // A 1280 dp screen's picture space, and a 960 dp one's.
    private val spaces = listOf(IntSize(827, 505), IntSize(542, 505))

    @Test fun `the car keeps its gap from the trip card and the screen's edge`() {
        spaces.forEach { space ->
            val p = place(space, LayoutDirection.Ltr)
            assertTrue("$space: nose ${p.nose} nearer the card than $cardSide", p.nose >= cardSide - 1f)
            assertTrue("$space: tail ${p.tail} nearer the edge", p.tail <= space.width - edgeSide + 1f)
        }
    }

    @Test fun `the picture leaves no strip at the screen's edge and rests on the bottom`() {
        spaces.forEach { space ->
            val p = place(space, LayoutDirection.Ltr)
            assertTrue("$space: picture ends at ${p.right}", p.right >= space.width - 1f)
            assertTrue("$space: picture top ${p.top} above the space", p.top >= 0)
        }
    }

    @Test fun `in a right-to-left language the card side is the right`() {
        spaces.forEach { space ->
            val p = place(space, LayoutDirection.Rtl)
            assertTrue("$space: tail ${p.tail} nearer the card", p.tail <= space.width - cardSide + 1f)
            assertTrue("$space: nose ${p.nose} nearer the edge", p.nose >= edgeSide - 1f)
            assertTrue("$space: picture starts at ${p.left}", p.left <= 1f)
        }
    }

    @Test fun `a wide space fills its height`() {
        assertTrue(place(IntSize(827, 505), LayoutDirection.Ltr).top <= 10)
    }
}
