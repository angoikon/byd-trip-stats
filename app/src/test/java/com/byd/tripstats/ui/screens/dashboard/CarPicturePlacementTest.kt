package com.byd.tripstats.ui.screens.dashboard

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToInt

/** Where the Essentials layout draws the car picture in the trip card. Pure JVM; px at 1.5× (240 dpi). */
class CarPicturePlacementTest {

    private val picture = Size(1600f, 893f)
    private val figuresSide = 60f // 40 dp
    private val edgeSide = 18f    // 12 dp
    private val placement = CarPicturePlacement(figuresSide, edgeSide)

    /** The trip on the card's end side, for a right-hand-drive car (Settings → Appearance, EssentialsTripSide.END). */
    private val tripAtEnd = CarPicturePlacement(figuresSide, edgeSide, figuresAtStart = false)

    /** The car's nose and tail, and the picture's edges, in the space's px. */
    private data class Placed(val nose: Float, val tail: Float, val left: Float, val right: Float, val top: Int)

    private fun place(space: IntSize, direction: LayoutDirection, placement: CarPicturePlacement = this.placement): Placed {
        val scale = placement.computeScaleFactor(picture, space.toSize()).scaleX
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

    private fun IntSize.toSize() = Size(width.toFloat(), height.toFloat())

    // The picture's side of a 308 dp trip card on a 1280 dp screen (the car's), and on a 960 dp one.
    private val spaces = listOf(IntSize(791, 462), IntSize(505, 462))

    @Test fun `the car keeps its gap from the figures and the card's edge`() {
        spaces.forEach { space ->
            val p = place(space, LayoutDirection.Ltr)
            assertTrue("$space: nose ${p.nose} nearer the figures than $figuresSide", p.nose >= figuresSide - 1f)
            assertTrue("$space: tail ${p.tail} nearer the edge", p.tail <= space.width - edgeSide + 1f)
        }
    }

    @Test fun `the picture leaves no strip at the card's edge and rests on the bottom`() {
        spaces.forEach { space ->
            val p = place(space, LayoutDirection.Ltr)
            assertTrue("$space: picture ends at ${p.right}", p.right >= space.width - 1f)
            assertTrue("$space: picture top ${p.top} above the space", p.top >= 0)
        }
    }

    @Test fun `in a right-to-left language the figures' side is the right`() {
        spaces.forEach { space ->
            val p = place(space, LayoutDirection.Rtl)
            assertTrue("$space: tail ${p.tail} nearer the figures", p.tail <= space.width - figuresSide + 1f)
            assertTrue("$space: nose ${p.nose} nearer the edge", p.nose >= edgeSide - 1f)
            assertTrue("$space: picture starts at ${p.left}", p.left <= 1f)
        }
    }

    @Test fun `a wide space fills its height`() {
        assertTrue(place(IntSize(791, 462), LayoutDirection.Ltr).top <= 10)
    }

    /**
     * The car's own screen set the picture ~56 px in from the figures' side, and the fade, which ran
     * from the space's edge, was half spent where the picture began: a hard vertical edge.
     */
    @Test fun `the fade starts solid where the picture begins and ends at the car`() {
        spaces.forEach { space ->
            val p = place(space, LayoutDirection.Ltr)
            val (from, to) = placement.fadeSpan(picture, space.toSize(), LayoutDirection.Ltr)
            assertEquals("$space: fade starts at the picture's edge", maxOf(p.left, 0f), from, 0.5f)
            assertTrue("$space: fade runs from the figures' side", to > from)
            assertTrue("$space: fade ends at ${to}, past the nose ${p.nose}", to <= p.nose + 0.5f)
        }
    }

    @Test fun `right to left, the fade runs from the picture's right edge to the car's tail`() {
        spaces.forEach { space ->
            val p = place(space, LayoutDirection.Rtl)
            val (from, to) = placement.fadeSpan(picture, space.toSize(), LayoutDirection.Rtl)
            assertEquals("$space: fade starts at the picture's edge", minOf(p.right, space.width.toFloat()), from, 0.5f)
            assertTrue("$space: fade runs leftwards", to < from)
            assertTrue("$space: fade ends at ${to}, before the tail ${p.tail}", to >= p.tail - 0.5f)
        }
    }

    @Test fun `with the trip on the right, the car keeps its gaps and the picture starts at the left edge`() {
        spaces.forEach { space ->
            val p = place(space, LayoutDirection.Ltr, tripAtEnd)
            assertTrue("$space: tail ${p.tail} nearer the figures", p.tail <= space.width - figuresSide + 1f)
            assertTrue("$space: nose ${p.nose} nearer the edge", p.nose >= edgeSide - 1f)
            assertTrue("$space: picture starts at ${p.left}", p.left <= 1f)
            assertTrue("$space: picture top ${p.top} above the space", p.top >= 0)
        }
    }

    @Test fun `with the trip on the right, the fade runs from the picture's right edge to the car's tail`() {
        spaces.forEach { space ->
            val p = place(space, LayoutDirection.Ltr, tripAtEnd)
            val (from, to) = tripAtEnd.fadeSpan(picture, space.toSize(), LayoutDirection.Ltr)
            assertEquals("$space: fade starts at the picture's edge", minOf(p.right, space.width.toFloat()), from, 0.5f)
            assertTrue("$space: fade runs leftwards", to < from)
            assertTrue("$space: fade ends at ${to}, before the tail ${p.tail}", to >= p.tail - 0.5f)
        }
    }

    @Test fun `right to left with the trip on the end side, the car sits as it does left to right by default`() {
        spaces.forEach { space ->
            assertEquals(place(space, LayoutDirection.Ltr), place(space, LayoutDirection.Rtl, tripAtEnd))
            assertEquals(
                placement.fadeSpan(picture, space.toSize(), LayoutDirection.Ltr),
                tripAtEnd.fadeSpan(picture, space.toSize(), LayoutDirection.Rtl)
            )
        }
    }
}
