package com.ta3.downloader

import android.content.Context
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class PrehrajLoginStatus { LOGGED_OUT, LOGGING_IN, LOGGED_IN, FAILED }

/**
 * Keeps the app signed in to Prehraj.to with the saved details: [ensure] runs at the start and before every request, so
 * a sign-in that failed (no internet when the app opened) or a session that ended is made good by itself. After a
 * failure it waits ([RetryWait]) instead of asking again and again. Only a sign-in that worked is ever saved.
 */
object PrehrajLogin {
    private const val TAG = "PrehrajLogin"

    /** The session as it is now; [error] is why the last sign-in failed, for the listener; [email] is the saved one. */
    data class State(val status: PrehrajLoginStatus = PrehrajLoginStatus.LOGGED_OUT, val error: String? = null, val email: String = "")

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private var settings: AppSettings? = null
    private val lock = Mutex()
    private val wait = RetryWait()

    fun init(context: Context) {
        settings = AppSettings(context).also { _state.value = State(email = it.prehrajEmail) }
    }

    private fun hasSaved() = settings?.let { it.prehrajEmail.isNotEmpty() && it.prehrajPassword.isNotEmpty() } == true

    /**
     * Signs in with the saved details when there is no session; waits for a sign-in already running. Never throws: in
     * Slovakia and Czechia Prehraj.to works signed out too.
     */
    suspend fun ensure() {
        if (PrehrajScraper.isLoggedIn || !hasSaved()) return
        lock.withLock {
            val s = settings ?: return
            if (PrehrajScraper.isLoggedIn || !hasSaved() || !wait.mayTry(now())) return
            attempt(s.prehrajEmail, s.prehrajPassword, saved = true)
        }
    }

    /** The button in Nastavenia: signs in with what was typed, and saves it only if that worked. */
    suspend fun signIn(email: String, password: String) = lock.withLock { attempt(email, password, saved = false) }

    /** Forgets the saved details and the session. */
    suspend fun forget() = lock.withLock {
        settings?.let { it.prehrajEmail = ""; it.prehrajPassword = "" }
        PrehrajScraper.clearSession()
        wait.reset()
        _state.value = State()
    }

    /** Prehraj.to answered [cookie]'s request as to a stranger: the session is over. */
    fun ended(cookie: String) {
        if (!PrehrajScraper.clearSession(cookie)) return   // a newer one is in use already
        AppLogger.w(TAG, "The session ended")
        _state.value = State(email = settings?.prehrajEmail.orEmpty())
    }

    // finishes even when the page that wanted it is closed, so the state never stays at "Prihlasujem…"
    private suspend fun attempt(email: String, password: String, saved: Boolean) = withContext(NonCancellable) {
        _state.value = State(PrehrajLoginStatus.LOGGING_IN, email = settings?.prehrajEmail.orEmpty())
        try {
            PrehrajScraper.login(email, password)
            settings?.let { it.prehrajEmail = email; it.prehrajPassword = password }
            wait.reset()
            AppLogger.i(TAG, "Signed in")
            _state.value = State(PrehrajLoginStatus.LOGGED_IN, email = email)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Sign-in failed (${if (saved) "saved details, by itself" else "typed details"}): ${e.message ?: e.toString()}")
            // details typed wrong say nothing about the saved ones
            if (saved || e !is PrehrajScraper.WrongLogin) wait.failed(e, now())
            // details typed wrong don't end the session of the saved ones
            _state.value = State(
                if (PrehrajScraper.isLoggedIn) PrehrajLoginStatus.LOGGED_IN else PrehrajLoginStatus.FAILED,
                error = reasonOf(e), email = settings?.prehrajEmail.orEmpty()
            )
        }
    }

    private fun reasonOf(e: Exception): String = when {
        e is PrehrajScraper.WrongLogin -> "Nesprávny e-mail alebo heslo."
        e is PrehrajScraper.HttpError && e.code == 429 -> "Prehraj.to teraz prihlásenie odmieta, zrejme bolo požiadaviek priveľa. Skúste o chvíľu znova."
        e is java.io.IOException -> "Prihlásenie zlyhalo. Skontrolujte pripojenie na internet."
        else -> "Prihlásenie zlyhalo, Prehraj.to neodpovedalo ako obvykle. Skúste neskôr."
    }

    private fun now() = android.os.SystemClock.elapsedRealtime()
}

/**
 * When a failed sign-in may be tried again by itself: without internet soon, as nothing reached the site; when the site
 * failed or refused, after 1 minute, then 2, 4… up to 30; with wrong details not at all, until new ones are typed.
 */
class RetryWait {
    private var failures = 0
    private var notBefore = Long.MIN_VALUE

    @Synchronized fun mayTry(now: Long) = now >= notBefore

    @Synchronized fun reset() { failures = 0; notBefore = Long.MIN_VALUE }

    @Synchronized fun failed(e: Exception, now: Long) {
        notBefore = when (e) {
            is PrehrajScraper.WrongLogin -> Long.MAX_VALUE
            is java.io.IOException -> now + 5_000
            else -> now + (60_000L shl failures.coerceAtMost(5)).coerceAtMost(30 * 60_000L).also { failures++ }
        }
    }
}
