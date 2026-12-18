package app.reseam.manager.platform

const val KeyringPackage = "app.reseam.keyring"

/** Reseam Keyring's icon in the launcher. */
interface KeyringIcon {
    /** Null without a Reseam Keyring that can hide it. */
    suspend fun isShown(): Boolean?

    suspend fun show(shown: Boolean)
}
