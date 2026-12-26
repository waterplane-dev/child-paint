package com.childpaint

import android.util.Log
import java.io.File

/**
 * Keeps an op list this version cannot read from being written over.
 *
 * An unreadable file — one from a newer version, or one a decode bug cannot
 * parse — is refused and the flat picture stands in for it (see [OpCodec]). The
 * stand-in is right; the danger is the save that follows it, which would replace
 * the only copy of every pickable thing in the picture with whatever is on the
 * stand-in paper. So before anything can write over it, the file is moved to
 * `<name>.unreadable`, where a newer build (or a fixed one) can still find it.
 *
 * Saves are not held back instead: the child keeps drawing on the stand-in, and a
 * held op list would be stale against the flat picture, so a later upgrade would
 * bring the old picture back without the new strokes.
 *
 * One copy is kept: a later set-aside replaces the earlier one, so storage stays
 * bounded. File IO, so call these on [MainActivity.IO] only.
 */

private const val TAG = "SessionFiles"

/** Suffix for a set-aside op list; distinct from AtomicWrite's `.tmp`. */
const val UNREADABLE_SUFFIX = ".unreadable"

/**
 * Reads and decodes [file]. Null when it is missing or unreadable; an unreadable
 * file is moved to `<name>.unreadable` first, so no later save can overwrite it.
 * One too big for memory counts as unreadable: the stand-in's save would destroy it too.
 */
fun readSessionOrSetAside(file: File): OpCodec.Session? {
    if (!file.exists()) return null
    val session = try { OpCodec.decode(file.readText()) } catch (e: Exception) { null } catch (e: OutOfMemoryError) { null }
    if (session == null) setAside(file)
    return session
}

/** Moves [file] aside if it exists and cannot be decoded; leaves a readable one alone. */
fun setAsideIfUnreadable(file: File) {
    readSessionOrSetAside(file)
}

private fun setAside(file: File) {
    val aside = File(file.parentFile, file.name + UNREADABLE_SUFFIX)
    if (file.renameTo(aside)) {
        Log.w(TAG, "could not read $file; kept it as ${aside.name}")
    } else {
        Log.w(TAG, "could not read $file and could not move it aside")
    }
}
