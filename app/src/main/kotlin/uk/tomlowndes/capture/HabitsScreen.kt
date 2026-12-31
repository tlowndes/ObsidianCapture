package uk.tomlowndes.capture

import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/** Habits: counters, today's ticks with streaks, this week's dots. All in one vault note. "Edit ›" opens Manage habits. */


/** One row of the week grid. A frozen day (streak freeze) shows as a blue ❄ square. A null day (not due, or still to come) shows as a small ring. */

/** Opens the Habits note in Obsidian through its URI scheme. */
internal fun openInObsidian(ctx: android.content.Context, vault: Uri?) {
    val vaultName = vault?.lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/') ?: return
    val uri = Uri.parse("obsidian://open?vault=${Uri.encode(vaultName)}&file=${Uri.encode(Habits.PATH.removeSuffix(".md"))}")
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
