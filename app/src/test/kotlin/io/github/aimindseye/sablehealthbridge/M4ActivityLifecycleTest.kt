package io.github.aimindseye.sablehealthbridge

import android.os.Looper
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w574dp-h576dp")
class M4ActivityLifecycleTest {
    @Test
    fun actualActivityLaunchAndCloseDoNotEnableCloudSync() {
        val controller = Robolectric.buildActivity(M4CloudActivity::class.java).setup()
        try {
            shadowOf(Looper.getMainLooper()).idle()
            val activity = controller.get()
            val state = M4State(activity)
            check(state.current() == null)
            check(!activity.isFinishing && !activity.isDestroyed)
        } finally {
            controller.pause().stop().destroy()
        }
    }
}
