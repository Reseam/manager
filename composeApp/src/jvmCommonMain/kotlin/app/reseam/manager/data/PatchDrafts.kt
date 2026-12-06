package app.reseam.manager.data

import app.reseam.manager.sdk.SelectionSerializer
import app.reseam.sdk.PatchSelection
import kotlinx.serialization.Serializable

/** The patches and sources the user chose on an app's patches page without patching with them yet. */
@Serializable
data class PatchDraft(
    val packageName: String,
    @Serializable(with = SelectionSerializer::class) val selection: PatchSelection,
    val unusedBundles: Set<String> = emptySet(),
)

@Serializable
data class PatchDraftLibrary(val drafts: List<PatchDraft> = emptyList())

/** Keeps a choice past the page it was made on, until patching with it puts it in the app's build. */
class PatchDraftRepository(private val store: JsonStore<PatchDraftLibrary>) {
    fun of(packageName: String): PatchDraft? = store.state.value.drafts.firstOrNull { it.packageName == packageName }

    suspend fun save(draft: PatchDraft) {
        store.update { library -> library.copy(drafts = library.drafts.filter { it.packageName != draft.packageName } + draft) }
    }

    suspend fun remove(packageName: String) {
        if (of(packageName) != null) store.update { library -> library.copy(drafts = library.drafts.filter { it.packageName != packageName }) }
    }
}
