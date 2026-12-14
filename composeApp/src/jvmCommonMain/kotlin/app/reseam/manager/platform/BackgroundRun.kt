package app.reseam.manager.platform

import kotlinx.coroutines.flow.Flow

interface BackgroundRun {
    /** Whether no Manager screen shows and no work is held, so Manager can end without cutting anything short. Read on the main thread. */
    val idle: Boolean

    suspend fun <T> hold(title: Flow<String>, block: suspend () -> T): T

    fun finished(title: String, text: String)
}
