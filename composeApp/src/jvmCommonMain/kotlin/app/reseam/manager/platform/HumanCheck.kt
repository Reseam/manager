package app.reseam.manager.platform

import androidx.compose.runtime.Composable

/**
 * The download site's check at [url] in a browser: [onVerified] once it's passed, [onNotChallenged] when the site lets the
 * browser in without one, which leaves nothing to pass. Platforms that can't tell the two apart never call [onNotChallenged].
 */
@Composable
expect fun HumanCheck(url: String, onVerified: () -> Unit, onNotChallenged: () -> Unit)
