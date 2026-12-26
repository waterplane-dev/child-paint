package com.childpaint

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The session a child cannot end by killing the app. Every value is read back
 * through a fresh [KidModeState], because surviving the process is the point.
 */
@RunWith(RobolectricTestRunner::class)
class KidModeStateTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    private fun fresh() = KidModeState(context)

    private fun start(minutes: Int) =
        fresh().start(minutes, pin = "1234", requirePin = true, requireMath = true, alertVibrate = true, alertSound = false)

    // pins R-timer-001
    @Test
    fun aTimedSessionCountsDownFromItsLimit() {
        start(minutes = 10)
        val state = fresh()
        assertTrue(state.active)
        assertTrue(state.hasTimeLimit)
        assertEquals(600, state.totalSeconds)
        assertTrue(state.remainingSeconds in 598L..600L)
        assertFalse(state.expired)
    }

    @Test
    fun anUntimedSessionNeverExpires() {
        start(minutes = 0)
        val state = fresh()
        assertTrue(state.active)
        assertFalse(state.hasTimeLimit)
        assertEquals(Long.MAX_VALUE, state.remainingSeconds)
        assertFalse(state.expired)
    }

    /**
     * The timer is an absolute deadline, not a countdown, so the clock keeps running
     * while the app is dead.
     */
    // pins R-timer-001
    @Test
    fun aDeadlineInThePastHasExpired() {
        start(minutes = 10)
        context.getSharedPreferences("kid_mode", Context.MODE_PRIVATE).edit()
            .putLong(KidModeState.KEY_DEADLINE, System.currentTimeMillis() - 1_000L).commit()
        assertTrue(fresh().expired)
        assertEquals(0L, fresh().remainingSeconds)
    }

    /**
     * The lockout deadline is a persisted wall-clock instant, like the session
     * deadline: anything held only in memory is reset by killing the app, which is
     * precisely the move it is meant to survive.
     */
    // pins R-unlock-003
    @Test
    fun wrongAnswersLockOutOnlyAfterTheLimit() {
        start(minutes = 10)
        repeat(KidModeState.MAX_UNLOCK_ATTEMPTS - 1) { assertFalse(fresh().registerFailedUnlock()) }
        assertEquals(0L, fresh().unlockBlockedSeconds)
        assertTrue(fresh().registerFailedUnlock())
        assertTrue(fresh().unlockBlockedSeconds in 299L..300L)
        fresh().clearUnlockFailures()
        assertEquals(0L, fresh().unlockBlockedSeconds)
    }

    @Test
    fun stoppingEndsTheSessionButKeepsThePin() {
        start(minutes = 10)
        fresh().markExpiryAlerted()
        fresh().stop()
        val state = fresh()
        assertFalse(state.active)
        assertFalse(state.hasTimeLimit)
        assertFalse(state.expiryAlerted)
        assertEquals("1234", state.pin)
    }

    @Test
    fun startingAgainClearsALeftoverLockout() {
        start(minutes = 10)
        repeat(KidModeState.MAX_UNLOCK_ATTEMPTS) { fresh().registerFailedUnlock() }
        start(minutes = 10)
        assertEquals(0L, fresh().unlockBlockedSeconds)
    }

    /**
     * Both deadlines are wall-clock instants, so a clock set back (by hand, or by a
     * network time correction) moves them into the far future. Neither may then run
     * longer than it was set for: not the lockout, which would shut the parent out,
     * and not the session, which would hand the child unlimited time.
     */
    @Test
    fun aClockSetBackStretchesNeitherTheLockoutNorTheSession() {
        start(minutes = 10)
        val year = 365L * 24 * 60 * 60 * 1000
        context.getSharedPreferences("kid_mode", Context.MODE_PRIVATE).edit()
            .putLong(KidModeState.KEY_BLOCKED_UNTIL, System.currentTimeMillis() + year)
            .putLong(KidModeState.KEY_DEADLINE, System.currentTimeMillis() + year)
            .commit()
        assertEquals(KidModeState.LOCKOUT_MS / 1000L, fresh().unlockBlockedSeconds)
        assertEquals(600L, fresh().remainingSeconds)
    }
}
