package io.github.aimindseye.sablehealthbridge

import android.content.Context
import io.github.aimindseye.sablehealthbridge.core.M4Entry
import io.github.aimindseye.sablehealthbridge.core.M4Journal
import io.github.aimindseye.sablehealthbridge.core.m4JournalTransition

private const val JOURNAL_LIMIT = 100000

internal class M4JournalStore(
    context: Context,
    private val isCurrent: (M4Consent) -> Boolean,
) {
    private val journal = context.getSharedPreferences("sbr_m4_journal", Context.MODE_PRIVATE)

    fun journal(key: String): M4Entry? =
        synchronized(m4StateLock) {
            val value = journal.getString(key, null) ?: return@synchronized null
            val pieces = value.split(':')
            require(pieces.size == 2 && pieces[0].matches(Regex("[a-f0-9]{64}")))
            val state = M4Journal.valueOf(pieces[1])
            require(state != M4Journal.ABSENT)
            M4Entry(key, pieces[0], state)
        }

    fun record(
        consent: M4Consent,
        entries: List<M4Entry>,
    ) = synchronized(m4StateLock) {
        check(isCurrent(consent))
        check(entries.map { it.key }.distinct().size == entries.size)
        check(journal.all.size + entries.count { !journal.contains(it.key) } <= JOURNAL_LIMIT)
        journal.m4Commit {
            for (entry in entries) {
                require(entry.key.matches(Regex("m4-v1-[a-f0-9]{64}")))
                require(entry.fingerprint.matches(Regex("[a-f0-9]{64}")))
                check(m4JournalTransition(journal(entry.key), entry))
                putString(entry.key, "${entry.fingerprint}:${entry.state.name}")
            }
        }
    }
}
