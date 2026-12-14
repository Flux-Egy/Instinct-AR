package ar.instinct.ar

import android.app.ActivityManager
import android.content.Context
import android.os.Build

/**
 * Liquid Glass is drawn with gradients and strokes, not a backdrop blur, so it is cheap. It still
 * steps aside on low-RAM devices and on old releases, where the chrome falls back to a flat
 * translucent fill and stays readable.
 */
object DeviceProfile {
    fun glassEnabled(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        return manager?.isLowRamDevice != true
    }
}
