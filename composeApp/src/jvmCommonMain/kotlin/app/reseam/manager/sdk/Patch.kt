package app.reseam.manager.sdk

import app.reseam.sdk.PatchArtifact
import app.reseam.sdk.PatchResult
import app.reseam.sdk.PlannedPatch
import app.reseam.sdk.PlannedRun

val PatchResult.chosen: Boolean get() = !hidden && requiredBy.isEmpty()
val PlannedPatch.runs: Boolean get() = run == PlannedRun.Runs || run is PlannedRun.Unmountable
val PatchArtifact.path: String get() = when (this) {
    is PatchArtifact.SingleFile -> path
    is PatchArtifact.SplitDir -> path
    is PatchArtifact.SplitArchive -> path
}
