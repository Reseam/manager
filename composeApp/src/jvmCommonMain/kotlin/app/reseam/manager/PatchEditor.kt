package app.reseam.manager

import app.reseam.manager.data.PatchDraft
import app.reseam.manager.data.PatchedApp
import app.reseam.manager.sdk.EverythingOn
import app.reseam.manager.sdk.declared
import app.reseam.manager.sdk.parse
import app.reseam.manager.sdk.reference
import app.reseam.manager.sdk.runs
import app.reseam.manager.sdk.sortedByName
import app.reseam.manager.sdk.text
import app.reseam.manager.sdk.universal
import app.reseam.manager.sdk.userLanguages
import app.reseam.sdk.AppIdentity
import app.reseam.sdk.InstallMethod
import app.reseam.sdk.OptionDeclaration
import app.reseam.sdk.OptionValue
import app.reseam.sdk.PatchMetadata
import app.reseam.sdk.PatchPreset
import app.reseam.sdk.PatchRef
import app.reseam.sdk.PatchSelection
import app.reseam.sdk.PatchText
import app.reseam.sdk.PlanRequest
import app.reseam.sdk.PlannedPatch
import app.reseam.sdk.PlannedRun
import app.reseam.sdk.ProfileSpec
import app.reseam.sdk.SdkError
import app.reseam.sdk.SelectionPlan
import app.reseam.sdk.plan

data class PatchRow(
    val meta: PatchMetadata,
    val planned: PlannedPatch,
    /** The values the patch runs with: the user's, then the patch's defaults. */
    val options: Map<String, OptionValue>,
    /** The names of the sources with patches it needs, itself or through the patches it needs, that the app's builds don't load. */
    val missingSources: Set<String>,
    private val texts: PatchTexts,
) {
    val reference: PatchRef get() = planned.patch

    val text: PatchText by lazy { texts.of(meta) }

    val compatible: Boolean get() = planned.incompatibility == null

    /** The run will execute the patch, chosen or needed by a chosen one. */
    val enabled: Boolean get() = planned.runs

    /** The options the patch needs a valid value for before it can run. */
    val neededOptions: List<OptionDeclaration>
        get() = planned.optionProblems.mapNotNull { issue -> meta.spec.options.firstOrNull { it.key == issue.key } }
}

/** Patch text read once per patch for the editors an edit derives, since each edit makes new rows. */
class PatchTexts {
    private var languages = emptyList<String>()
    private val texts = HashMap<PatchRef, PatchText>()

    @Synchronized
    fun of(meta: PatchMetadata): PatchText {
        val current = userLanguages()
        if (current != languages) {
            texts.clear()
            languages = current
        }
        return texts.getOrPut(meta.reference) { meta.text(current) }
    }
}

data class PatchCount(val universal: Boolean, val selected: Int, val total: Int)

/** The profiles of its own the source named [bundle] offers for its settings in the app, as the user reads them, and the key of the one they start from. */
data class ProfileChoice(val bundle: String, val profiles: List<ProfileSpec>, val chosen: String?)

/** A patch source with patches for the app, and whether the app's builds use it. */
data class PatchSource(val id: String, val name: String, val used: Boolean)

/**
 * The user's patch choice for one app: a preset with the patches turned on or off, and the option values the user set.
 * The SDK plans what that choice runs, so the rows show what a run would do. Saving the choice rather than the patches
 * it ran lets patching again take up patches new to the preset.
 */
class PatchEditor private constructor(
    private val bundles: Map<String, List<PatchMetadata>>,
    /** The sources the user left out of the app's builds, by id. */
    val unused: Set<String>,
    private val app: AppIdentity,
    private val installMethod: InstallMethod,
    private val choice: PatchSelection,
    private val values: Map<PatchRef, Map<String, OptionValue>>,
    private val texts: PatchTexts,
) {
    /** The patches of the sources the app's builds use. */
    val patches: List<PatchMetadata> = bundles.inUse(unused)

    private val metadata: Map<PatchRef, PatchMetadata> = patches.associateBy { it.reference }

    /** The settings hosts of the sources in use that offer the app profiles. */
    private val hosts: List<PatchMetadata> = patches.filter { patch -> patch.spec.profiles.isNotEmpty() && patch.declared.any { it.`package` == app.packageName } }

    /** The profiles of the choice that the sources in use take, by source name: [EverythingOn], or one a host offers. The SDK refuses any other. */
    private val profiles: Map<String, String> = choice.profiles.orEmpty().filter { (bundle, key) ->
        if (key == EverythingOn) patches.any { it.spec.bundle == bundle } else hosts.any { host -> host.spec.bundle == bundle && host.spec.profiles.any { it.key == key } }
    }

    /** A patch of the sources in use is made for the app's version. */
    val versionTested: Boolean = patches.any { patch -> patch.declared.any { it.`package` == app.packageName && app.versionName in it.versions } }

    /** Patches run on a version they aren't made for only when no other patch is made for it either. */
    val allowIncompatible: Boolean = choice.ignoreVersions && !versionTested

    private val planned: SelectionPlan?

    /** Why the SDK cannot plan the choice, such as two sources declaring one patch. The editor then has no rows. */
    val failure: SdkError?

    init {
        // The SDK ignores the values of patches the choice leaves off, so they stay set while the user turns a patch off.
        val request = PlanRequest(patches, app, choice.copy(options = values.mapKeys { it.key.text }, ignoreVersions = allowIncompatible, profiles = profiles), installMethod)
        val (planned, failure) = try {
            plan(request) to null
        } catch (error: SdkError) {
            null to error
        }
        this.planned = planned
        this.failure = failure
    }

    val rows: List<PatchRow> = run {
        planned?.patches.orEmpty().mapNotNull { patch ->
            val meta = metadata.getValue(patch.patch)
            if (meta.spec.hidden) return@mapNotNull null
            val defaults = meta.spec.options.mapNotNull { option -> option.defaultValue?.let { option.key to it } }.toMap()
            PatchRow(meta, patch, defaults + values[patch.patch].orEmpty(), missingSources(patch.patch), texts)
        }.sortedBy { it.meta.universal }
    }

    /** The rows in the order the user reads them. */
    val listed: List<PatchRow> by lazy { rows.sortedByName { it.text }.sortedBy { it.meta.universal } }

    /** Reads every patch's text and orders the rows now, for callers that do it off the main thread. */
    fun prepared(): PatchEditor = apply { listed }

    val sources: List<PatchSource> = bundles.mapNotNull { (id, patches) ->
        patches.firstOrNull { !it.spec.hidden && (it.universal || it.declared.any { declared -> declared.`package` == app.packageName }) }
            ?.let { PatchSource(id, it.spec.bundle, id !in unused) }
    }

    val allSourcesOff: Boolean get() = sources.isNotEmpty() && sources.none { it.used }

    /** What the settings of each source in use start from, with the profiles of the hosts the run takes up. */
    val profileChoices: List<ProfileChoice> by lazy {
        val running = planned?.patches.orEmpty().filter { it.runs }.map { it.patch }.toSet()
        sources.filter { it.used }.map { source ->
            ProfileChoice(source.name, hosts.filter { it.spec.bundle == source.name && it.reference in running }.flatMap { texts.of(it).profiles }, profiles[source.name])
        }
    }

    /** The choice without entries that name no patch here, such as those of sources the app leaves out, which a run fails on. */
    private val known: PatchSelection = planned?.unknown.orEmpty().toSet().let { unknown -> choice.copy(enable = choice.enable - unknown, disable = choice.disable - unknown) }

    val enabled: List<PatchRow> get() = rows.filter { it.enabled }

    val incomplete: List<PatchRow> get() = rows.filter { it.planned.optionProblems.isNotEmpty() }

    /** Chosen patches that run once the sources they need are added or used. */
    val waiting: List<PatchRow> get() = rows.filter(::waits)

    /** The sources the [waiting] patches need, with the patches that need each. */
    val neededSources: Map<String, List<PatchRow>>
        get() = waiting.flatMap { row -> row.missingSources.map { it to row } }.groupBy({ it.first }, { it.second })

    val runnable: Boolean get() = (enabled.isNotEmpty() || waiting.isNotEmpty()) && incomplete.isEmpty()

    val counts: List<PatchCount>
        get() {
            val (universal, own) = rows.partition { it.meta.universal }
            return listOfNotNull(
                own.tally(universal = false, ::on).takeIf { own.isNotEmpty() },
                universal.tally(universal = true, ::on).takeIf { own.isEmpty() || it.selected > 0 },
            )
        }

    /** The preset the choice is, or none when the user changed it. */
    val preset: PatchPreset? get() = known.preset.takeIf { known.enable.isEmpty() && known.disable.isEmpty() }

    /** The preset the patches of the source named [bundle] are chosen as, or none when the user changed them. */
    fun preset(bundle: String): PatchPreset? {
        val own = rows.filter { it.reference.bundle == bundle }
        return PatchPreset.entries.firstOrNull { preset -> own.all { chosen(it) == preset in it.planned.presets } }
    }

    /**
     * A patch that needs a source the app's builds don't load can be turned off and on again when its preset takes it:
     * the SDK plans it as waiting for the source. Any other one is refused until the source is there.
     */
    fun selectable(row: PatchRow): Boolean =
        (row.compatible || allowIncompatible) && (row.missingSources.isEmpty() || choice.preset in row.planned.presets)

    /** The patch is chosen, and runs once the sources it needs are added or used. */
    fun waits(row: PatchRow): Boolean = row.planned.run is PlannedRun.Skipped && row.missingSources.isNotEmpty() && (row.compatible || allowIncompatible)

    /** The patch shows as on: it runs, or waits for a source. */
    fun on(row: PatchRow): Boolean = row.enabled || waits(row)

    private fun missingSources(reference: PatchRef): Set<String> {
        val missing = linkedSetOf<String>()
        val seen = mutableSetOf(reference)
        val pending = ArrayDeque(listOf(reference))
        while (pending.isNotEmpty()) {
            for (dependency in metadata[pending.removeFirst()]?.spec?.dependencies.orEmpty()) {
                if (dependency !in metadata) missing += dependency.bundle else if (seen.add(dependency)) pending += dependency
            }
        }
        return missing
    }

    /** The source named [name] that the app's builds leave out. */
    fun unusedSource(name: String): PatchSource? = sources.firstOrNull { it.name == name && !it.used }

    /** The running patches that need each patch, hidden ones included, so a chain through a hidden patch is followed. */
    private val dependentsOf: Map<PatchRef, List<PatchRef>> by lazy {
        planned?.patches.orEmpty().filter { it.runs }
            .flatMap { patch -> metadata.getValue(patch.patch).spec.dependencies.map { it to patch.patch } }
            .groupBy({ it.first }, { it.second })
    }

    private val rowOf: Map<PatchRef, PatchRow> by lazy { rows.associateBy { it.reference } }

    /** The rows of the running patches that need [row], directly or through other patches, nearest first: turning it off turns them off. */
    fun requiredBy(row: PatchRow): List<PatchRow> = (dependents(row.reference) - row.reference).mapNotNull(rowOf::get)

    /**
     * Turning a patch on also lifts the turn-off of the patches it needs, which the run would otherwise refuse it for;
     * turning it off also turns off the patches that need it.
     */
    fun toggle(reference: PatchRef, enabled: Boolean): PatchEditor {
        val byPreset = rows.filter { choice.preset in it.planned.presets }.map { it.reference.text }.toSet()
        if (enabled) {
            val enable = choice.enable + listOfNotNull(reference.text.takeIf { it !in byPreset })
            return choose(choice.copy(enable = enable.distinct(), disable = choice.disable - needs(reference).map { it.text }.toSet()))
        }
        val texts = dependents(reference).map { it.text }.toSet()
        return choose(choice.copy(enable = choice.enable - texts, disable = (choice.disable + texts.filter { it in byPreset }).distinct()))
    }

    fun setOption(reference: PatchRef, key: String, value: OptionValue?): PatchEditor {
        val patch = values[reference].orEmpty().let { if (value == null) it - key else it + (key to value) }
        return PatchEditor(bundles, unused, app, installMethod, choice, (values - reference) + listOfNotNull(patch.takeIf { it.isNotEmpty() }?.let { reference to it }), texts)
    }

    /** Starts the settings of the source named [bundle] from [profile], or from their own defaults without one. */
    fun start(bundle: String, profile: String?): PatchEditor =
        choose(choice.copy(profiles = choice.profiles.orEmpty() - bundle + listOfNotNull(profile?.let { bundle to it })))

    fun apply(preset: PatchPreset): PatchEditor = choose(choice.copy(preset = preset, enable = emptyList(), disable = emptyList()))

    /** [preset] for the patches of the source named [bundle]; the other sources keep their choice. */
    fun apply(preset: PatchPreset, bundle: String): PatchEditor {
        val own = rows.filter { it.reference.bundle == bundle }
        val texts = own.map { it.reference.text }.toSet()
        val wanted = own.filter { preset in it.planned.presets }.map { it.reference.text }.toSet()
        val byPreset = own.filter { choice.preset in it.planned.presets }.map { it.reference.text }.toSet()
        return choose(choice.copy(enable = choice.enable - texts + (wanted - byPreset), disable = choice.disable - texts + (byPreset - wanted)))
    }

    /** Whether the SDK can plan [preset], so switching to it gets the user past [failure]. */
    fun plans(preset: PatchPreset): Boolean = apply(preset).failure == null

    /** A source the app leaves out keeps its patches in the choice, so turning it back on restores them. */
    fun use(source: String, used: Boolean): PatchEditor =
        PatchEditor(bundles, if (used) unused - source else unused + source, app, installMethod, choice, values, texts)

    fun allow(allowed: Boolean): PatchEditor = if (allowed == choice.ignoreVersions) this else choose(choice.copy(ignoreVersions = allowed))

    fun mount(mount: Boolean): PatchEditor {
        val method = if (mount) InstallMethod.MOUNT else InstallMethod.INSTALL
        return if (method == installMethod) this else PatchEditor(bundles, unused, app, method, choice, values, texts)
    }

    /** What a run takes: the choice, with the options the user set on the patches it takes up. */
    fun selection(): PatchSelection {
        val taken = planned?.patches.orEmpty().filter { it.run != PlannedRun.Off }.map { it.patch }.toSet()
        return known.copy(ignoreVersions = allowIncompatible, options = values.filterKeys { it in taken }.mapKeys { it.key.text }, profiles = profiles)
    }

    private fun choose(choice: PatchSelection) = PatchEditor(bundles, unused, app, installMethod, choice, values, texts)

    private fun chosen(row: PatchRow): Boolean =
        row.reference.text in choice.enable || choice.preset in row.planned.presets && row.reference.text !in choice.disable

    private fun needs(reference: PatchRef): Set<PatchRef> {
        val dependencies = patches.associate { it.reference to it.spec.dependencies }
        val found = linkedSetOf(reference)
        val pending = ArrayDeque(listOf(reference))
        while (pending.isNotEmpty()) dependencies[pending.removeFirst()].orEmpty().filter(found::add).forEach(pending::add)
        return found
    }

    private fun dependents(reference: PatchRef): Set<PatchRef> {
        val found = linkedSetOf(reference)
        val pending = ArrayDeque(listOf(reference))
        while (pending.isNotEmpty()) dependentsOf[pending.removeFirst()].orEmpty().filter(found::add).forEach(pending::add)
        return found
    }

    companion object {
        /** Patching [app] again: the choice its build was made with on today's patches, or the defaults for builds without one. */
        fun of(app: PatchedApp, bundles: Map<String, List<PatchMetadata>>, versionName: String?, allowIncompatible: Boolean): PatchEditor =
            app.choice?.let { restore(bundles, app.unusedBundles, AppIdentity(app.packageName, versionName), app.installMethod, it, allowIncompatible) }
                ?: from(bundles, app.packageName, versionName, allowIncompatible, app.installMethod, app.unusedBundles)

        /** Coming back to [draft], a choice left on the patches page without patching, on today's patches. */
        fun of(draft: PatchDraft, bundles: Map<String, List<PatchMetadata>>, versionName: String?, allowIncompatible: Boolean): PatchEditor =
            restore(bundles, draft.unusedBundles, AppIdentity(draft.packageName, versionName), InstallMethod.INSTALL, draft.selection, allowIncompatible)

        fun from(
            bundles: Map<String, List<PatchMetadata>>,
            packageName: String,
            versionName: String?,
            allowIncompatible: Boolean,
            installMethod: InstallMethod = InstallMethod.INSTALL,
            unused: Set<String> = emptySet(),
        ): PatchEditor = PatchEditor(
            bundles = bundles,
            unused = unused,
            app = AppIdentity(packageName, versionName),
            installMethod = installMethod,
            choice = PatchSelection(preset = PatchPreset.RECOMMENDED, enable = emptyList(), disable = emptyList(), options = emptyMap(), ignoreVersions = allowIncompatible),
            values = emptyMap(),
            texts = PatchTexts(),
        )

        /**
         * [selection], an earlier choice, on these patches. Patches no longer available drop out of it, and so do values of
         * options their patches no longer declare, which have no field to change them. Patches it turns on that its preset
         * now takes drop out too, so the choice reads as that preset when nothing else changed.
         */
        private fun restore(
            bundles: Map<String, List<PatchMetadata>>,
            unused: Set<String>,
            app: AppIdentity,
            installMethod: InstallMethod,
            selection: PatchSelection,
            allowIncompatible: Boolean,
        ): PatchEditor {
            val declared = bundles.inUse(unused).associate { patch -> patch.reference to patch.spec.options.map { it.key }.toSet() }
            val values = selection.options.mapKeys { PatchRef.parse(it.key) }
                .mapValues { (reference, options) -> options.filterKeys { it in declared[reference].orEmpty() } }
                .filterValues { it.isNotEmpty() }
            val texts = PatchTexts()
            val restored = PatchEditor(bundles, unused, app, installMethod, selection.copy(ignoreVersions = allowIncompatible), values, texts)
            val unknown = restored.planned?.unknown.orEmpty().toSet()
            val byPreset = restored.planned?.patches.orEmpty().filter { selection.preset in it.presets }.map { it.patch.text }.toSet()
            if (unknown.isEmpty() && selection.enable.none { it in byPreset }) return restored
            return PatchEditor(
                bundles,
                unused,
                app,
                installMethod,
                restored.choice.copy(enable = restored.choice.enable - unknown - byPreset, disable = restored.choice.disable - unknown),
                values,
                texts,
            )
        }
    }
}

private fun Map<String, List<PatchMetadata>>.inUse(unused: Set<String>): List<PatchMetadata> = filterKeys { it !in unused }.values.flatten()

private fun List<PatchRow>.tally(universal: Boolean, on: (PatchRow) -> Boolean): PatchCount = PatchCount(universal, count(on), size)
