/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.origin

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.download.ACTIVE_TRIAL_GETTER
import app.morphe.patches.instagram.download.INSTAGRAM_MEDIA
import app.morphe.patches.instagram.download.PANDO_TRIAL_DICT
import app.morphe.patches.instagram.download.TRIAL_ACTIVE
import app.morphe.patches.instagram.download.TRIAL_DICT
import app.morphe.patches.instagram.download.TRIAL_KEY
import app.morphe.patches.instagram.download.mediaIdGetter
import app.morphe.patches.instagram.misc.extension.HELD_GETTER_PREFIX
import app.morphe.patches.instagram.misc.extension.heldFieldIn
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.reels.origin.FindReelOriginHookTest.Companion.assertGridHook
import app.morphe.patches.instagram.reels.origin.FindReelOriginHookTest.Companion.assertOpenHook
import app.morphe.patches.instagram.reels.origin.FindReelOriginHookTest.Companion.assertResumeHook
import app.morphe.patches.instagram.reels.origin.FindReelOriginHookTest.Companion.assertTileHook
import app.morphe.patches.instagram.reels.origin.FindReelOriginHookTest.Companion.code
import app.morphe.patches.instagram.reels.origin.FindReelOriginHookTest.Companion.reference
import app.morphe.patches.instagram.reels.origin.FindReelOriginHookTest.Companion.snapshot
import app.morphe.patches.instagram.reels.profiletabbar.OPEN_PROFILE_PAGE
import app.morphe.patches.instagram.reels.profiletabbar.SHORT_DRAMA_PROFILE
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.namedRegisters
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The hooks on each declared build: the one profile opener, the one Reels tab onResume and
 * the posts grid's onResume they land in, nothing else changed, and the media type bridge a photo
 * reel is told by and the trial bridge a trial reel is (#225). And what the extension's search goes by: the grid's binder
 * names each tile by the string its reel's id getter returns, and the Reels tab puts up nine unnamed
 * placeholder tiles while its first page loads, which the search waits out (#30).
 */
class NativeFindReelOriginTest {
    @Test fun everyBuildHandsTheReelAndTheReelsTabToTheExtensionFirst() {
        val bundles = declared() + Fixtures.otherBuilds()
        val checked = mutableListOf<String>()
        for (bundle in bundles) {
            val MEDIA = FixtureDex.models(bundle).media
            val name = bundle.absolutePath
            val classes = load(bundle) { types -> FixtureDex.classes(bundle, types) }
            val context = PatchContexts.of(classes.values + ExtensionDex.classDef(REEL_ORIGIN) + ExtensionDex.classDef(INSTAGRAM_MEDIA))
            val methods = classes.values.flatMap { it.methods }
            val open = methods.single {
                !AccessFlags.STATIC.isSet(it.accessFlags) && context.loadsString(it, OPEN_PROFILE_PAGE) && context.loadsString(it, SHORT_DRAMA_PROFILE)
            }
            val tab = classes.getValue(methods.single { it.isTabCreate() && context.loadsString(it, USER_KEY) }.definingClass)
            val resume = tab.methods.single { it.name == "onResume" && it.parameterTypes.isEmpty() && !AccessFlags.STATIC.isSet(it.accessFlags) }
            val gridResume = classes.getValue(POSTS_GRID).methods.single { it.name == "onResume" && it.parameterTypes.isEmpty() }
            // 454's posts tiles bear no transition name: the one method loading the tile's picture name
            // binds a tile, and the media of the item it binds names it to the extension (#689).
            val binders = methods.filter { context.loadsString(it, POSTS_TILE) }
            assertEquals("$name: one method loads $POSTS_TILE, found $binders", 1, binders.size)
            val tileBind = binders.single()
            val itemMedia = tileBind.code().filter { it.opcode == Opcode.IGET_OBJECT }
                .map { (it as ReferenceInstruction).reference as FieldReference }
                .filter { it.type == MEDIA && it.definingClass in tileBind.parameterTypes.map(Any::toString) }
                .map { it.toString() }.distinct()
            assertEquals("$name: the binder reads the media of one item it binds", 1, itemMedia.size)
            val hooked = setOf(open.toString(), resume.toString(), gridResume.toString(), tileBind.toString())
            // Up to 457 the opener is handed the reel's media. 458 hands it the reel's item, the one
            // field whose class holds a Media, and the hook reads the media through it.
            val held = classes.getValue(open.parameterTypes.single().toString()).fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) }
            val item = if (held.any { it.type == MEDIA }) null else held.single { field -> classes[field.type]?.fields?.any { it.type == MEDIA } == true }
            val media = (item?.let { classes.getValue(it.type).fields } ?: held).single { it.type == MEDIA && !AccessFlags.STATIC.isSet(it.accessFlags) }
            context.hookReelOrigin()

            assertOpenHook(context.mutableClassDefBy(open.definingClass).methods.single { it.toString() == open.toString() },
                open.code(), "${media.definingClass}->${media.name}:$MEDIA", item?.let { "${it.definingClass}->${it.name}:${it.type}" })
            assertResumeHook(context.mutableClassDefBy(resume.definingClass).methods.single { it.toString() == resume.toString() },
                resume.code())
            // A photo reel is looked for in the profile's posts grid, which goes to the extension right
            // after its super.onResume(), leaving the first spot to Profile posts as a list (#225).
            assertGridHook(context.mutableClassDefBy(POSTS_GRID).methods.single { it.toString() == gridResume.toString() },
                gridResume.code())
            assertTileHook(context.mutableClassDefBy(tileBind.definingClass).methods.single { it.toString() == tileBind.toString() },
                tileBind.code(), itemMedia.single())
            val stubs = context.mutableClassDefBy(INSTAGRAM_MEDIA).methods
            assertBridge(name, context, MEDIA, stubs.single { it.name == "mediaType" }, "media_type", "Ljava/lang/Integer;")
            // A trial reel, kept off its poster's profile, is told by is_active_trial and not looked for.
            // 457 dropped the field, so there the stub keeps its null and every reel is looked for. 459
            // keeps a clips_trial dict in Media's holder, and the patch asks it for its status.
            val trial = stubs.single { it.name == "activeTrial" }
            if (readsTrialFlag(classes, MEDIA)) {
                assertBridge(name, context, MEDIA, trial, "is_active_trial", "Ljava/lang/Boolean;")
            } else if (knowsTrials(classes, MEDIA)) {
                assertTrialStatusBridge(name, context, classes, MEDIA, trial)
            } else {
                assertEquals("$name: the trial stub keeps its null", listOf(Opcode.CONST_4, Opcode.RETURN_OBJECT), trial.code().map { it.opcode })
            }
            // 458 keeps media_type in Media's holder, so the patch writes Media the getter its bridge calls,
            // and that getter is all Media gains.
            val bridged = listOf(stubs.single { it.name == "mediaType" }, trial).mapNotNull { stub ->
                stub.code().firstNotNullOfOrNull { instruction ->
                    ((instruction as? ReferenceInstruction)?.reference as? MethodReference)?.takeIf { it.definingClass == MEDIA }?.toString()
                }
            }
            val written = context.mutableClassDefBy(MEDIA).methods.map { it.toString() } - classes.getValue(MEDIA).methods.map { it.toString() }.toSet()
            assertEquals("$name: the getters written on Media", bridged.filter { "->$HELD_GETTER_PREFIX" in it }.toSet(), written.toSet())
            for (classDef in classes.values) {
                assertEquals("$name: ${classDef.type} changed", snapshot(classDef.methods.filter { it.toString() !in hooked }),
                    snapshot(context.mutableClassDefBy(classDef.type).methods.filter { it.toString() !in hooked && it.toString() !in written }))
            }

            // Instagram names each tile of a profile's Reels grid by its reel as it binds it, in the
            // one method that loads the tile's thumbnail prefix and sets a transition name.
            val bindings = methods.filter { method -> context.loadsString(method, GRID_THUMB) && method.code().any { it.reference() == SET_TRANSITION_NAME } }
            assertEquals("$name: one method loads $GRID_THUMB and names a tile, found $bindings", 1, bindings.size)
            assertTilesNamedByTheReelsId(name, bundle, classes, bindings.single(), context.mediaIdGetter()!!)
            assertNinePlaceholdersFirst(name, classes, tab)
            checked += name
        }
        for (code in BUILDS) assertTrue("no fixture of build $code among $checked", checked.any { it.contains("-$code") })
    }

    /**
     * A Media bridge casts to the build's Media, [media], and calls its one getter answering [returns]
     * that loads [field]'s key. On 458 that's a getter the patch wrote, so it's read off the patched class.
     */
    private fun assertBridge(name: String, context: BytecodePatchContext, media: String, bridge: Method, field: String, returns: String) {
        val code = bridge.code()
        assertEquals("$name: the bridge's code", listOf(Opcode.CHECK_CAST, Opcode.INVOKE_VIRTUAL, Opcode.MOVE_RESULT_OBJECT, Opcode.RETURN_OBJECT),
            code.take(4).map { it.opcode })
        assertEquals("$name: casts to Media", media, code[0].reference())
        val call = (code[1] as ReferenceInstruction).reference as MethodReference
        assertEquals("$name: calls Media", media, call.definingClass)
        assertEquals("$name: answers $returns", returns, call.returnType)
        val getter = context.mutableClassDefBy(media).methods.single { it.name == call.name && it.parameterTypes.isEmpty() && it.returnType == call.returnType }
        assertTrue("$name: ${call.name} loads $field's key",
            getter.code().any { (it as? NarrowLiteralInstruction)?.narrowLiteral == field.hashCode() })
    }

    /**
     * The name the binder gives a tile is a String of the tile's state, which the state's builder
     * reads the way Media's id getter does, through the same two fields. So the id the opener holds and
     * the tile's name are one string, and a tile matches the reel by it. The builder is the one static
     * method in the app answering the state that sets its name.
     */
    private fun assertTilesNamedByTheReelsId(name: String, bundle: File, classes: Map<String, ClassDef>, bind: Method, getter: Method) {
        val idReads = idPath(name, classes, FixtureDex.models(bundle).media, getter)

        val bindCode = bind.code()
        val naming = bindCode.indexOfFirst { it.reference() == SET_TRANSITION_NAME }
        val read = writer(bindCode, naming, bindCode[naming].namedRegisters()[1])
        assertNotNull("$name: the tile's name comes from a field", read)
        val nameField = (bindCode[read!!] as ReferenceInstruction).reference as FieldReference
        assertEquals("$name: the tile's name is read from a field", Opcode.IGET_OBJECT, bindCode[read].opcode)
        assertEquals("$name: a String", "Ljava/lang/String;", nameField.type)

        val state = nameField.definingClass
        val builders = FixtureDex.methodsWhere(bundle, { dex -> dex.typeSection.any { it == state } }) { method ->
            AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == state &&
                method.code().any { it.opcode == Opcode.IPUT_OBJECT && it.reference() == nameField.toString() }
        }
        assertEquals("$name: one static method builds $state and names it, found $builders", 1, builders.size)
        val buildCode = builders.single().code()
        val sets = buildCode.indices.filter { buildCode[it].opcode == Opcode.IPUT_OBJECT && buildCode[it].reference() == nameField.toString() }
        assertEquals("$name: the state's name is set once", 1, sets.size)
        val id = writer(buildCode, sets.single(), buildCode[sets.single()].namedRegisters()[0])
        assertEquals("$name: the state's name is Media's id", idReads[1], id?.let { buildCode[it].reference() })
        val holder = writer(buildCode, id!!, buildCode[id].namedRegisters()[1])
        assertEquals("$name: read from the holder Media reads it from", idReads[0], holder?.let { buildCode[it].reference() })
    }

    /**
     * The two fields Media's id is read through: its holder, then the holder's id. Up to 456 the id
     * getter reads them itself. 457's getter reads a copy Media's constructor takes from that holder's
     * id, and the constructor keeps the holder too, in Media's one field of its type.
     */
    private fun idPath(name: String, classes: Map<String, ClassDef>, media: String, getter: Method): List<String?> {
        val reads = getter.code().filter { it.opcode == Opcode.IGET_OBJECT }.map { it.reference() }
        if (reads.size == 2) return reads
        assertEquals("$name: ${getter.name} reads its holder then the id, or a copy of the id", 1, reads.size)
        val copies = classes.getValue(media).methods.filter { it.name == "<init>" }.mapNotNull { init ->
            val code = init.code()
            val stored = code.indices.singleOrNull { code[it].opcode == Opcode.IPUT_OBJECT && code[it].reference() == reads.single() }
            stored?.let { writer(code, it, code[it].namedRegisters()[0]) }?.takeIf { code[it].opcode == Opcode.IGET_OBJECT }
                ?.let { (code[it] as ReferenceInstruction).reference as FieldReference }
        }.distinctBy { it.toString() }
        assertEquals("$name: Media's constructors copy the id from one holder field", 1, copies.size)
        val id = copies.single()
        val holders = classes.getValue(media).fields.filter { it.type == id.definingClass && !AccessFlags.STATIC.isSet(it.accessFlags) }
        assertEquals("$name: Media keeps one ${id.definingClass}", 1, holders.size)
        return listOf("$media->${holders.single().name}:${id.definingClass}", id.toString())
    }

    /** Whether the build's Media, [media], still reads `is_active_trial`, which 457 dropped. */
    private fun readsTrialFlag(classes: Map<String, ClassDef>, media: String) = classes.getValue(media).methods.any { method ->
        method.code().any { (it as? NarrowLiteralInstruction)?.narrowLiteral == "is_active_trial".hashCode() }
    }

    /** Whether a reel's trial can be told on the build: by [readsTrialFlag], or by the [TRIAL_KEY] dict 459's Media keeps in its holder. */
    private fun knowsTrials(classes: Map<String, ClassDef>, media: String) =
        readsTrialFlag(classes, media) || heldFieldIn(classes.getValue(media), TRIAL_KEY, classes::get)?.value?.type == TRIAL_DICT

    /**
     * The trial bridge calls the getter the patch wrote on Media, which reads the dict out of the
     * holder Media's refresh fills it into, asks it the status getter the tree-backed dict reads by
     * the hash of `status`, and holds it against the one constant the status enum builds with "active".
     */
    private fun assertTrialStatusBridge(name: String, context: BytecodePatchContext, classes: Map<String, ClassDef>, media: String, bridge: Method) {
        val call = bridge.code().getOrNull(1)?.reference()
        assertEquals("$name: the trial bridge calls the getter written on Media", "$media->$ACTIVE_TRIAL_GETTER()Ljava/lang/Boolean;", call)
        val held = heldFieldIn(classes.getValue(media), TRIAL_KEY, classes::get)!!
        val code = context.mutableClassDefBy(media).methods.single { it.name == ACTIVE_TRIAL_GETTER }.code()
        assertEquals("$name: reads the holder, then its dict", listOf(held.holder.toString(), held.value.toString()),
            code.filter { it.opcode == Opcode.IGET_OBJECT }.map { it.reference() })
        val asked = (code.single { it.opcode == Opcode.INVOKE_INTERFACE } as ReferenceInstruction).reference as MethodReference
        assertEquals("$name: asks the dict", TRIAL_DICT, asked.definingClass)
        val pando = classes.getValue(PANDO_TRIAL_DICT).methods.single { it.name == asked.name && it.parameterTypes.isEmpty() }
        assertTrue("$name: ${asked.name} is read by status's hash", pando.code().any { (it as? NarrowLiteralInstruction)?.narrowLiteral == "status".hashCode() })
        val active = (code.first { it.opcode == Opcode.SGET_OBJECT } as ReferenceInstruction).reference as FieldReference
        assertEquals("$name: held against a status", asked.returnType, active.type)
        val init = classes.getValue(asked.returnType).methods.single { it.name == "<clinit>" }.code()
        val stored = init.indexOfFirst { it.opcode == Opcode.SPUT_OBJECT && it.reference() == active.toString() }
        val built = init.subList(0, stored).indexOfLast { it.opcode == Opcode.INVOKE_DIRECT || it.opcode == Opcode.INVOKE_DIRECT_RANGE }
        val strings = init.subList(0, built).takeLastWhile { it.opcode != Opcode.SPUT_OBJECT }
            .filter { it.opcode == Opcode.CONST_STRING }.map { ((it as ReferenceInstruction).reference as StringReference).string }
        assertTrue("$name: ${active.name} is built with \"active\": $strings", TRIAL_ACTIVE in strings)
    }

    /**
     * While its first page loads, the Reels tab posts a runnable that asks the grid's adapter for
     * nine placeholder tiles: as many as fill a phone's screen, so the grid can't scroll on them. It's
     * the one method of the tab posting to a view.
     */
    private fun assertNinePlaceholdersFirst(name: String, classes: Map<String, ClassDef>, tabClass: ClassDef) {
        val tab = tabClass.type
        val posting = tabClass.methods.filter { method -> method.code().any { it.reference() == VIEW_POST } }
        assertEquals("$name: one method of the Reels tab posts to a view, found $posting", 1, posting.size)
        val shows = posting.single()
        val posted = shows.code().filter { it.opcode == Opcode.NEW_INSTANCE }.map { it.reference()!! }
            .filter { type -> classes[type]?.interfaces?.contains(RUNNABLE) == true }
        assertEquals("$name: the tab posts one runnable for them", 1, posted.size)
        val run = classes.getValue(posted.single()).methods.single { it.name == "run" && it.parameterTypes.isEmpty() }.code()
        val adapters = run.filter { it.opcode == Opcode.IGET_OBJECT }
            .map { (it as ReferenceInstruction).reference as FieldReference }.filter { it.definingClass == tab }.map { it.type }
        val asks = run.indices.filter { at ->
            val call = (run[at] as? ReferenceInstruction)?.reference as? MethodReference
            run[at].opcode == Opcode.INVOKE_VIRTUAL && call != null && call.definingClass in adapters &&
                call.parameterTypes.map(Any::toString) == listOf("I") && call.returnType == "V"
        }
        assertEquals("$name: the runnable asks the tab's adapter once for a number of tiles", 1, asks.size)
        val count = writer(run, asks.single(), run[asks.single()].namedRegisters()[1])
        assertEquals("$name: nine of them", 9, count?.let { (run[it] as? NarrowLiteralInstruction)?.narrowLiteral })
    }

    /**
     * The instruction that last wrote [register] before [at], going back through plain moves and
     * casts, or null. It reads the code in order, which these straight runs of Instagram's are.
     */
    private fun writer(code: List<Instruction>, at: Int, register: Int): Int? {
        for (index in at - 1 downTo 0) {
            val instruction = code[index]
            if (!instruction.opcode.setsRegister() || instruction.namedRegisters().firstOrNull() != register) continue
            return when (instruction.opcode) {
                Opcode.CHECK_CAST -> continue
                Opcode.MOVE_OBJECT, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_16 ->
                    writer(code, index, instruction.namedRegisters()[1])
                else -> index
            }
        }
        return null
    }

    @Test fun dexBackedInstructionReReadsResolveTheSameMethods() {
        val bundles = declared()
        assertTrue("no fixture of a declared build", bundles.isNotEmpty())
        for (bundle in bundles) {
            val MEDIA = FixtureDex.models(bundle).media
            val classes = load(bundle) { types -> FixtureDex.classesAsRead(bundle, types) }
            val context = PatchContexts.of(classes.values + ExtensionDex.classDef(REEL_ORIGIN) + ExtensionDex.classDef(INSTAGRAM_MEDIA))
            val found = context.findReelOriginTargets()
            assertNotNull("${bundle.name}: a photo reel's posts grid is found", found.photoReels)
            assertEquals("${bundle.name}: Media's trial getter is found where Media has one", knowsTrials(classes, MEDIA), found.writeTrial != null)
            val open = found.openProfile.code()
            val resume = found.tabResume.code()
            val tile = found.photoReels!!.tileBind
            val bound = tile.method.code()
            context.hookReelOrigin()
            assertTileHook(context.mutableClassDefBy(tile.method.definingClass).methods
                .single { it.toString() == tile.method.toString() }, bound, tile.media.toString())
            assertOpenHook(context.mutableClassDefBy(found.openProfile.definingClass).methods
                .single { it.toString() == found.openProfile.toString() }, open,
                "${found.media.definingClass}->${found.media.name}:$MEDIA",
                found.item?.let { "${it.definingClass}->${it.name}:${it.type}" })
            assertResumeHook(context.mutableClassDefBy(found.tabResume.definingClass).methods
                .single { it.toString() == found.tabResume.toString() }, resume)
        }
    }

    private companion object {
        val BUILDS = listOf(386614099)
        /** What the binder of a tile in a profile's Reels grid names the tile's thumbnail view by. */
        const val GRID_THUMB = "thumb_"
        const val SET_TRANSITION_NAME = "Landroid/view/View;->setTransitionName(Ljava/lang/String;)V"
        const val VIEW_POST = "Landroid/view/View;->post(Ljava/lang/Runnable;)Z"
        const val RUNNABLE = "Ljava/lang/Runnable;"

        fun Method.isTabCreate() = name == "onCreate" && returnType == "V" && parameterTypes.map(Any::toString) == listOf(BUNDLE) &&
            !AccessFlags.STATIC.isSet(accessFlags)

        /** The bundles of the builds the patches declare, as the other native tests read them. */
        fun declared(): List<File> {
            val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
            return versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } }
        }

        /**
         * Every class loading the opener's, the Reels tab's or the grid binder's string (with the
         * pools asked for them), what the opener is handed, Media, the Reels tab's superclasses up to
         * Fragment, and the app's classes the tab's posting method makes.
         */
        fun load(bundle: File, read: (Set<String>) -> Map<String, ClassDef>): Map<String, ClassDef> {
            val MEDIA = FixtureDex.models(bundle).media
            val supers = HashMap<String, String?>()
            FixtureDex.forEach(bundle) { dex ->
                for (classDef in dex.classes) supers.putIfAbsent(classDef.type, classDef.superclass)
            }
            val loading = listOf(SHORT_DRAMA_PROFILE, OPEN_PROFILE_PAGE, USER_KEY, GRID_THUMB)
                .flatMap { FixtureDex.classesLoading(bundle, it) }.associateBy { it.type }
            val loadingMethods = loading.values.flatMap { it.methods }
            val openers = loadingMethods.filter {
                val pool = AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "Ljava/lang/String;"
                !pool && FixtureDex.loads(it, SHORT_DRAMA_PROFILE, loading) && FixtureDex.loads(it, OPEN_PROFILE_PAGE, loading)
            }
            assertEquals("${bundle.name}: the profile openers", 1, openers.size)
            val destinations = openers.single().parameterTypes.map(Any::toString)
            val creates = loadingMethods.filter { it.isTabCreate() && FixtureDex.loads(it, USER_KEY, loading) }
            assertEquals("${bundle.name}: the Reels tab's onCreate", 1, creates.size)
            val tab = creates.single().definingClass
            val made = loading.getValue(tab).methods.filter { method -> method.code().any { it.reference() == VIEW_POST } }
                .flatMap { method -> method.code().filter { it.opcode == Opcode.NEW_INSTANCE }.mapNotNull { it.reference() } }
            val chain = mutableSetOf<String>()
            var next = supers[tab]
            while (next != null && next in supers && chain.add(next)) next = supers[next]
            assertTrue("${bundle.name}: the Reels tab is a Fragment", FRAGMENT in chain)
            assertTrue("${bundle.name}: no $POSTS_GRID", POSTS_GRID in supers)
            val gridChain = mutableSetOf(POSTS_GRID)
            next = supers[POSTS_GRID]
            while (next != null && next in supers && gridChain.add(next)) next = supers[next]
            assertTrue("${bundle.name}: the posts grid is a Fragment", FRAGMENT in gridChain)
            // The posts tile binder, any pool it asks its string of, and the app's classes its methods take (#689).
            val tiles = FixtureDex.classesLoading(bundle, POSTS_TILE)
            assertTrue("${bundle.name}: nothing loads $POSTS_TILE", tiles.isNotEmpty())
            val binders = tiles.map { it.type } +
                tiles.flatMap { it.methods }.flatMap { it.parameterTypes.map(Any::toString) }.filter { it in supers }
            // What the opener is handed holds the reel's media, or on 458 the reel's item that does,
            // so the app's classes its fields are of come too.
            val heldTypes = FixtureDex.classes(bundle, destinations.toSet()).values.flatMap { it.fields }.map { it.type }.filter { it in supers }
            // 459's trial dict, the tree-backed class reading it and the types its getters answer, its status enum among them.
            val trialTypes = listOf(TRIAL_DICT, PANDO_TRIAL_DICT).filter { it in supers }
            val trialAnswers = FixtureDex.classes(bundle, setOf(TRIAL_DICT)).values.flatMap { it.methods }.map { it.returnType }.filter { it in supers }
            val types = loading.keys + destinations + heldTypes + MEDIA + FixtureDex.models(bundle).holders + chain + gridChain + made.filter { it in supers } + binders +
                trialTypes + trialAnswers
            val classes = read(types)
            assertEquals(bundle.name, types.size, classes.size)
            return classes
        }
    }
}
