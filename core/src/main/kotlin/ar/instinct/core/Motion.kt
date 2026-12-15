package ar.instinct.core

/**
 * Durations and easing for every transition in the interface.
 *
 * The reference clips were sampled at 1-4 fps, so these are the inferred shapes from
 * docs/UI-SPEC.md section 11, not measured curves. They are kept here so the launcher, a panel, the
 * focus step and the media bar all move on the same clock instead of each picking its own number.
 *
 * Nothing here is decorative: the reference has no bounce, no spring and no particles, so every
 * curve below is a monotonic ease with no overshoot.
 */
object Motion {

    /** A panel fades and scales up from 0.94 where it opens. 180-250 ms in the reference. */
    const val MS_PANEL_OPEN = 220
    const val MS_PANEL_CLOSE = 200

    /** The launcher fades in with a small scale, icons together, not staggered. */
    const val MS_LAUNCHER = 260

    /** The addressed panel comes forward with a small scale step. */
    const val MS_FOCUS = 180

    /** The media bar crosses from white to blue, and back, on grab and release. */
    const val MS_BAR = 120

    /** A tile acknowledges a tap before its panel appears. */
    const val MS_TILE_PRESS = 90

    /** Panel scale at the start of the open transition. */
    const val OPEN_SCALE_FROM = 0.94f

    /** Cubic ease-out: fast start, settles without overshoot. */
    fun easeOutCubic(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        val inv = 1f - x
        return 1f - inv * inv * inv
    }

    /** Cubic ease-in-out: used where a value moves both ways, such as the bar colour. */
    fun easeInOutCubic(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return if (x < 0.5f) 4f * x * x * x else 1f - (-2f * x + 2f).let { it * it * it } / 2f
    }

    fun lerp(from: Float, to: Float, t: Float): Float = from + (to - from) * t.coerceIn(0f, 1f)

    /** Scale a panel or the launcher uses while opening: 0.94 at the start, 1 when settled. */
    fun openScale(progress: Float): Float =
        lerp(OPEN_SCALE_FROM, 1f, easeOutCubic(progress))

    /** How far through a transition we are, given milliseconds elapsed. */
    fun progress(elapsedMs: Long, durationMs: Int): Float =
        if (durationMs <= 0) 1f else (elapsedMs.toFloat() / durationMs).coerceIn(0f, 1f)
}
