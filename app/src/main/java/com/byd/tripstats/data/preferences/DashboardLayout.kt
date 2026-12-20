package com.byd.tripstats.data.preferences

/**
 * Dashboard layout variants. Persisted by [name], so a constant must never be renamed.
 *
 * [CLASSIC] is the original chart-centric layout available to everyone.
 * [CARDS] is the Pro-only redesign: no central chart, larger separated tiles
 * with a user-customisable (show/hide + drag-to-reorder) middle section.
 * [ESSENTIALS] leaves out what the car's own cluster already shows (speed, power) and leads with
 * what it doesn't: the range over every window at once, the trip's figures, the car's condition.
 */
enum class DashboardLayout {
    CLASSIC, CARDS, ESSENTIALS;

    /**
     * Whether the layout needs Pro. Essentials is Pro, Trip 1 / Trip 2 and the car pictures with it
     * (decided 2026-11-30), as Cards is: the layouts are what Pro, a tip, gives back.
     */
    val requiresPro: Boolean
        get() = when (this) {
            CLASSIC -> false
            CARDS -> true
            ESSENTIALS -> true
        }

    /** The layout the dashboard shows for this choice: a Pro layout without Pro falls back to [CLASSIC]. */
    fun shownWith(isPro: Boolean): DashboardLayout = if (requiresPro && !isPro) CLASSIC else this
}

/**
 * Which side of a [DashboardLayout.CLASSIC] screen the range chart and trip bar take; the vehicle
 * cards fill the other. Stored by reading direction, as Compose lays a Row out: [START] is the left
 * in a left-to-right language and the right in Hebrew, so the default keeps every install where it
 * was. Settings names the sides Left and Right as they fall on the screen.
 */
enum class ClassicChartSide { START, END }

/**
 * Which side of the [DashboardLayout.ESSENTIALS] trip card the trip takes (its tabs, range, figures
 * and controls); the picture of the car takes the other. Stored by reading direction, as
 * [ClassicChartSide] is: [START] is the left in a left-to-right language, so the default keeps every
 * install where it was, and [END] brings the trip to the driver's side of a right-hand-drive car.
 * Full width only: a narrow window stacks the card without the picture.
 */
enum class EssentialsTripSide { START, END }

/**
 * How a full-width [DashboardLayout.CLASSIC] screen sets the vehicle cards beside the range chart:
 * [TWO] columns of larger cards (the default since 2.21), or [ONE] narrow column of compact cards,
 * as up to 2.20, which leaves the chart about 85 % of the width. Split screen and a phone always
 * use one column.
 */
enum class ClassicCardColumns { ONE, TWO }
