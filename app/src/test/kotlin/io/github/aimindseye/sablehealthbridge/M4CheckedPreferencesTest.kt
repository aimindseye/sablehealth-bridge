package io.github.aimindseye.sablehealthbridge

import android.content.Context
import android.content.SharedPreferences
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class M4CheckedPreferencesTest {
    private val context = RuntimeEnvironment.getApplication()
    private val prefs = context.getSharedPreferences("m4_commit_fixture", Context.MODE_PRIVATE)

    @Test
    fun synchronousCommitPersistsMutations() {
        prefs.m4Commit { putBoolean("fixture", true) }
        check(prefs.getBoolean("fixture", false))
    }

    @Test
    fun failedCommitDoesNotReportSuccess() {
        val failing =
            object : SharedPreferences by prefs {
                override fun edit(): SharedPreferences.Editor =
                    object : SharedPreferences.Editor by prefs.edit() {
                        override fun commit(): Boolean = false
                    }
            }
        val failure = runCatching { failing.m4Commit { putBoolean("fixture", true) } }.exceptionOrNull()
        check(failure is IllegalStateException)
        check(!prefs.getBoolean("fixture", false))
    }
}
