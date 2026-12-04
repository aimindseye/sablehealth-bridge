package io.github.aimindseye.sablehealthbridge

import android.annotation.SuppressLint
import android.content.SharedPreferences

/** KTX edit returns Unit, discarding the synchronous commit result needed by M4. */
@SuppressLint("UseKtx")
internal fun SharedPreferences.m4Commit(mutation: SharedPreferences.Editor.() -> Unit) {
    val editor = edit()
    editor.mutation()
    check(editor.commit()) { "M4 preference commit failed" }
}
