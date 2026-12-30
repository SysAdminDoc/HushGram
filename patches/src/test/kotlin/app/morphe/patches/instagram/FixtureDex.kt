/*
 * Copyright 2026 Hushfacebook contributors
 * https://github.com/SysAdminDoc/Hushfacebook
 *
 * Modified for HushGram (Instagram), 2026.
 */
package app.morphe.patches.instagram

import app.morphe.PatchContexts
import app.morphe.patches.instagram.misc.extension.LOAD_MORE_BUTTON
import app.morphe.patches.instagram.misc.extension.NAMED_MEDIA
import app.morphe.patches.instagram.misc.extension.SET_VIEW_TYPE
import app.morphe.patches.instagram.misc.extension.poolAsks
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.SwitchPayload
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import java.io.File
import java.nio.ByteBuffer
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

/**
 * Reads the classes a fixture test needs out of an Instagram bundle's base APK, or out of a plain
 * base APK (an `.apk` file, as [app.morphe.Fixtures.otherBuilds] hands out), one dex at a time, so
 * no APK lands on disk and no more than one dex is held at once. What it hands back are
 * [DetachedCopy] copies, which keep none of the dex they came from.
 */
internal object FixtureDex {
    private val DEX = Regex("""classes\d*\.dex""")

    private fun forEachDex(bundle: File, visit: (DexBackedDexFile) -> Unit) {
        // A new test class lets go of the last class's patch run before it reads a build.
        PatchContexts.enterTestClass()
        if (bundle.extension == "apk") {
            ZipFile(bundle).use { apk ->
                for (entry in apk.entries().asSequence().filter { DEX.matches(it.name) }.toList()) {
                    visit(DexBackedDexFile(Opcodes.getDefault(), ByteBuffer.wrap(apk.getInputStream(entry).use { it.readBytes() })))
                }
            }
            return
        }
        ZipFile(bundle).use { zip ->
            val base = checkNotNull(zip.getEntry("base.apk")) { "${bundle.name} holds no base.apk" }
            ZipInputStream(zip.getInputStream(base).buffered()).use { apk ->
                while (true) {
                    val entry = apk.nextEntry ?: break
                    if (DEX.matches(entry.name)) visit(DexBackedDexFile(Opcodes.getDefault(), ByteBuffer.wrap(apk.readBytes())))
                }
            }
        }
    }

    /**
     * Every dex of the bundle, one at a time, for a test that looks for several things in one
     * pass. Whatever [visit] keeps has to be copied out with [DetachedCopy], as the other readers
     * here do: a plain `ImmutableClassDef.of` copy keeps the whole dex.
     */
    fun forEach(bundle: File, visit: (DexBackedDexFile) -> Unit) = forEachDex(bundle, visit)

    /** Which bundle each class handed out here came from, by identity, so a slice can be completed. */
    private val origin: MutableMap<ClassDef, String> = com.google.common.collect.MapMaker().weakKeys().makeMap()

    private fun copy(bundle: File, classDef: ClassDef): ClassDef = DetachedCopy.of(classDef).also { origin[it] = bundle.canonicalPath }

    private val modelClassesCache = java.util.concurrent.ConcurrentHashMap<String, Map<String, ClassDef>>()

    /**
     * [classes] plus the post and account models, their holders, caches and the posts' helpers of the one
     * bundle they were cut from, where that build renamed them (Redex does) and the slice left
     * any out. The patches find those classes by their schema's type name and fall back to their old
     * kept names, so a slice without them would send a patch looking for classes that build
     * doesn't have, where the APK always carries them. Slices of named builds, of several bundles or
     * made by hand stay as they are.
     */
    fun completeSlice(classes: Collection<ClassDef>): Collection<ClassDef> {
        val bundles = classes.mapNotNullTo(HashSet()) { origin[it] }
        val path = bundles.singleOrNull() ?: return classes
        val bundle = File(path)
        val models = models(bundle)
        if (models.media == NAMED_MEDIA) return classes
        val have = classes.mapTo(HashSet()) { it.type }
        val wanted = setOf(models.media, models.user, models.userCache, models.mediaCache, models.mediaHelpers) + models.holders
        if (have.containsAll(wanted)) return classes
        val loaded = modelClassesCache.getOrPut(path) { classes(bundle, wanted) }
        return classes.toList() + loaded.filterKeys { it !in have }.values
    }

    private val holderClasses = java.util.concurrent.ConcurrentHashMap<String, Map<String, ClassDef>>()

    /** What `heldFieldIn` asks for a holder's class with: the classes the bundle's models hold their fields in. */
    fun holders(bundle: File): (String) -> ClassDef? {
        val held = holderClasses.getOrPut(bundle.canonicalPath) { classes(bundle, models(bundle).holders) }
        return { held[it] }
    }

    /** The classes of [types] the bundle carries, by type. */
    fun classes(bundle: File, types: Set<String>): Map<String, ClassDef> {
        val found = mutableMapOf<String, ClassDef>()
        forEachDex(bundle) { dex ->
            for (classDef in dex.classes) {
                if (classDef.type in types && classDef.type !in found) found[classDef.type] = copy(bundle, classDef)
            }
        }
        return found
    }

    /** LoadMoreButton and the class picking its look from the row's state, which name the state's questions. */
    fun loadMoreState(bundle: File): List<ClassDef> {
        val button = classes(bundle, setOf(LOAD_MORE_BUTTON)).values.toList()
        val statics = button.flatMap { it.methods }.filter { it.name == SET_VIEW_TYPE }.flatMap { it.implementation?.instructions?.toList().orEmpty() }
            .filter { it.opcode == Opcode.INVOKE_STATIC }.map { ((it as ReferenceInstruction).reference as MethodReference).definingClass }
        return button + classes(bundle, statics.toSet()).values
    }

    /** The classes whose direct superclass is one of [supers] in the bundle. */
    fun subclasses(bundle: File, supers: Set<String>): List<ClassDef> {
        val found = mutableListOf<ClassDef>()
        forEachDex(bundle) { dex ->
            for (classDef in dex.classes) if (classDef.superclass in supers) found += copy(bundle, classDef)
        }
        return found
    }

    /**
     * [classes] plus the string pools they call. Redex moves many strings into static
     * (int)String switch methods, and a patch reading a pooled string needs the pool's class to
     * resolve it, so a test that slices the fixture has to carry those classes too.
     */
    fun withStringPools(bundle: File, classes: Collection<ClassDef>): List<ClassDef> {
        val have = classes.mapTo(HashSet()) { it.type }
        val pools = classes.asSequence().flatMap { it.methods.asSequence() }
            .flatMap { it.implementation?.instructions?.asSequence().orEmpty() }
            .mapNotNull { ((it as? ReferenceInstruction)?.reference as? MethodReference) }
            .filter { it.returnType == "Ljava/lang/String;" && it.parameterTypes.map(Any::toString) == listOf("I") }
            .map { it.definingClass }.filter { it !in have }.toSet()
        return classes.toList() + if (pools.isEmpty()) emptyList() else classes(bundle, pools).values
    }

    /**
     * The classes of [types] as the bundle's dex files hand them out, not copied. Like the patcher
     * reading an APK, each read of a method's code makes new instruction objects, so a patch that
     * looks an instruction up again by the object rather than by its position fails here as it would
     * on a phone's APK, where the copies [classes] makes keep one object per instruction.
     */
    fun classesAsRead(bundle: File, types: Set<String>): Map<String, ClassDef> {
        val found = mutableMapOf<String, ClassDef>()
        forEachDex(bundle) { dex ->
            for (classDef in dex.classes) {
                if (classDef.type in types && classDef.type !in found) found[classDef.type] = classDef.also { origin[it] = bundle.canonicalPath }
            }
        }
        return found
    }

    /**
     * Every method that [wanted] picks, in the dex files [dexFilter] lets through. The filter is how
     * a whole-APK search stays quick: a call needs its target in the dex's method section, and a
     * name needs to be in its string section, so a dex without them can be skipped unread.
     */
    fun methodsWhere(bundle: File, dexFilter: (DexBackedDexFile) -> Boolean, wanted: (Method) -> Boolean): List<Method> {
        val found = mutableListOf<Method>()
        forEachDex(bundle) { dex ->
            if (!dexFilter(dex)) return@forEachDex
            for (classDef in dex.classes) {
                for (method in classDef.methods) {
                    if (wanted(method)) found += ImmutableMethod.of(method)
                }
            }
        }
        return found
    }

    /** Every class with a method that loads exactly [string]. Only the dex files holding it are walked. */
    fun classesHolding(bundle: File, string: String): List<ClassDef> {
        val found = mutableListOf<ClassDef>()
        forEachDex(bundle) { dex ->
            if (dex.stringSection.none { it == string }) return@forEachDex
            for (classDef in dex.classes) {
                if (classDef.methods.any { holdsString(it, string) }) found += copy(bundle, classDef)
            }
        }
        return found
    }

    /**
     * Every class with a method that makes a new instance of one of [types]. Redex can inline a
     * constructor into the method that builds it, as it did the Feed action-row state's, so a test of
     * the state's flags carries that class too.
     */
    fun classesCreating(bundle: File, types: Set<String>): List<ClassDef> {
        val found = mutableListOf<ClassDef>()
        forEachDex(bundle) { dex ->
            if (dex.typeSection.none { it in types }) return@forEachDex
            for (classDef in dex.classes) {
                if (classDef.type in types) continue
                val creates = classDef.methods.any { method ->
                    method.implementation?.instructions?.any {
                        it.opcode == com.android.tools.smali.dexlib2.Opcode.NEW_INSTANCE &&
                            ((it as com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction).reference as com.android.tools.smali.dexlib2.iface.reference.TypeReference).type in types
                    } == true
                }
                if (creates) found += copy(bundle, classDef)
            }
        }
        return found
    }

    /**
     * [classesHolding] plus every class asking a static `(int)String` pool for [string] by a number
     * loaded right before the call, and the pools. Which strings Redex pools differs from build to
     * build (#77): 386614098 and 386614048 ask a pool for live_with_eligibility, which the other 460
     * builds load themselves.
     */
    fun classesLoading(bundle: File, string: String): List<ClassDef> {
        val found = classesHolding(bundle, string).associateByTo(LinkedHashMap()) { it.type }
        val pools = HashMap<String, Set<Int>>()
        for (holder in found.values) {
            for (method in holder.methods) poolNumbers(method, string).takeIf { it.isNotEmpty() }?.let { pools["${holder.type}->${method.name}"] = it }
        }
        if (pools.isEmpty()) return found.values.toList()
        forEachDex(bundle) { dex ->
            for (classDef in dex.classes) {
                if (classDef.type !in found && classDef.methods.any { asksPool(it, pools) }) found[classDef.type] = copy(bundle, classDef)
            }
        }
        return found.values.toList()
    }

    /**
     * [classesLoading] for many [strings] at once, in two walks of the bundle: every class [wanted]
     * picks or holding one of the strings, every class asking a static `(int)String` pool for one,
     * and the pools. [wanted] sees every class of the bundle.
     */
    fun classesLoadingAny(bundle: File, strings: Set<String>, wanted: (ClassDef) -> Boolean = { false }): List<ClassDef> {
        val found = LinkedHashMap<String, ClassDef>()
        val pools = HashMap<String, Set<Int>>()
        forEachDex(bundle) { dex ->
            val holds = dex.stringSection.any { it in strings }
            for (classDef in dex.classes) {
                if (classDef.type in found) continue
                val holder = holds && classDef.methods.any { method ->
                    method.implementation?.instructions?.any { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string in strings } == true
                }
                if (holder || wanted(classDef)) found[classDef.type] = copy(bundle, classDef)
                if (!holder) continue
                for (method in classDef.methods) {
                    val numbers = strings.flatMapTo(HashSet()) { poolNumbers(method, it) }
                    if (numbers.isNotEmpty()) pools["${classDef.type}->${method.name}"] = numbers
                }
            }
        }
        if (pools.isEmpty()) return found.values.toList()
        forEachDex(bundle) { dex ->
            for (classDef in dex.classes) {
                if (classDef.type !in found && classDef.methods.any { asksPool(it, pools) }) found[classDef.type] = copy(bundle, classDef)
            }
        }
        return found.values.toList()
    }

    /** Whether [method] calls one of [pools] (by "type->name") with a number it answers, handed to the call as the patches read it ([poolAsks]). */
    private fun asksPool(method: Method, pools: Map<String, Set<Int>>): Boolean {
        val code = method.implementation?.instructions?.toList() ?: return false
        return poolAsks(code).any { (at, number) ->
            val pool = (code[at] as ReferenceInstruction).reference as MethodReference
            pools["${pool.definingClass}->${pool.name}"]?.contains(number) == true
        }
    }

    /** The numbers a static `(int)String` pool answers [string] for; the first switch whose case for a number loads a string decides it. */
    private fun poolNumbers(method: Method, string: String): Set<Int> {
        if (!AccessFlags.STATIC.isSet(method.accessFlags) || method.returnType != "Ljava/lang/String;" ||
            method.parameterTypes.map(Any::toString) != listOf("I")
        ) {
            return emptySet()
        }
        val code = method.implementation?.instructions?.toList() ?: return emptySet()
        val address = IntArray(code.size + 1)
        code.forEachIndexed { index, instruction -> address[index + 1] = address[index] + instruction.codeUnits }
        val at = (0 until code.size).associateBy { address[it] }
        val answered = HashMap<Int, String>()
        for (switch in code.indices) {
            if (code[switch].opcode != Opcode.PACKED_SWITCH && code[switch].opcode != Opcode.SPARSE_SWITCH) continue
            val payload = at[address[switch] + (code[switch] as OffsetInstruction).codeOffset]?.let { code[it] } as? SwitchPayload ?: continue
            for (case in payload.switchElements) {
                if (case.key in answered) continue
                at[address[switch] + case.offset]?.let { code[it] }
                    ?.takeIf { it.opcode == Opcode.CONST_STRING || it.opcode == Opcode.CONST_STRING_JUMBO }
                    ?.let { answered[case.key] = ((it as ReferenceInstruction).reference as StringReference).string }
            }
        }
        return answered.filterValues { it == string }.keys
    }

    /**
     * Whether [method] loads [string], itself or by asking one of [classes]' static `(int)String` pools for it
     * with a number handed to the call as the patches read it ([poolAsks]).
     */
    fun loads(method: Method, string: String, classes: Map<String, ClassDef>): Boolean {
        if (holdsString(method, string)) return true
        val code = method.implementation?.instructions?.toList() ?: return false
        return poolAsks(code).any { (at, number) ->
            val pool = (code[at] as ReferenceInstruction).reference as MethodReference
            classes[pool.definingClass]?.methods?.any { it.name == pool.name && number in poolNumbers(it, string) } == true
        }
    }

    /** Whether [method] loads exactly [string]. */
    private fun holdsString(method: Method, string: String): Boolean =
        method.implementation?.instructions?.any {
            ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == string
        } == true

    /**
     * Instagram's post and account models in [bundle] and the classes once named after them,
     * read off the bundle on their own, apart from the patches' resolver: the model is the one class
     * whose constructor loads its schema's type name right before LiveTreeJNI.create, the accounts
     * cache the one class loading its empty-id message, the posts cache the class with a
     * (NodeViewScope, TreeJNI, String, Function0, Function1) method answering a post, and the posts'
     * helpers the class with a static (post, int) page lookup. Redex renames all of them.
     */
    fun models(bundle: File): FixtureModels = modelsCache.getOrPut(bundle.canonicalPath) {
        val media = mutableSetOf<String>()
        val user = mutableSetOf<String>()
        val userCache = mutableSetOf<String>()
        val holders = mutableSetOf<String>()
        forEachDex(bundle) { dex ->
            for (classDef in dex.classes) {
                for (method in classDef.methods) {
                    val code = method.implementation?.instructions?.toList() ?: continue
                    for (at in code.indices) {
                        val text = ((code[at] as? ReferenceInstruction)?.reference as? StringReference)?.string ?: continue
                        if (text == USER_CACHE_EMPTY_ID) userCache += classDef.type
                        if (method.name != "<init>" || (text != MEDIA_DICT && text != USER_DICT)) continue
                        val next = (code.getOrNull(at + 1) as? ReferenceInstruction)?.reference as? MethodReference ?: continue
                        if (next.definingClass != LIVE_TREE_JNI || next.name != "create") continue
                        if (text == MEDIA_DICT) media += classDef.type else user += classDef.type
                        holders += heldIn(classDef)
                    }
                }
            }
        }
        val post = media.singleOrNull() ?: error("${bundle.name}: expected one $MEDIA_DICT model, found $media")
        val mediaCache = mutableSetOf<String>()
        val mediaHelpers = mutableSetOf<String>()
        forEachDex(bundle) { dex ->
            for (classDef in dex.classes) {
                if (classDef.methods.any { it.returnType == post && it.parameterTypes.map(Any::toString) == CACHE_PUT }) mediaCache += classDef.type
                val lookups = classDef.methods.any {
                    AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == post && it.parameterTypes.map(Any::toString) == listOf(post, "I")
                }
                if (lookups) mediaHelpers += classDef.type
            }
        }
        FixtureModels(
            media = post,
            user = user.singleOrNull() ?: error("${bundle.name}: expected one $USER_DICT model, found $user"),
            userCache = userCache.singleOrNull() ?: error("${bundle.name}: expected one accounts cache, found $userCache"),
            mediaCache = mediaCache.singleOrNull() ?: error("${bundle.name}: expected one posts cache, found $mediaCache"),
            mediaHelpers = mediaHelpers.singleOrNull() ?: error("${bundle.name}: expected one posts' helpers class, found $mediaHelpers"),
            holders = holders,
        )
    }

    /** The types of [model]'s fields its static refresh, taking it and an int array, hands values to through their own setters. */
    private fun heldIn(model: ClassDef): Set<String> {
        val fields = model.instanceFields.mapTo(HashSet()) { it.type }
        return model.methods.filter {
            AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "V" && it.parameterTypes.map(Any::toString) == listOf(model.type, "[I")
        }.flatMap { it.implementation?.instructions?.toList().orEmpty() }.mapNotNullTo(HashSet()) { step ->
            ((step as? ReferenceInstruction)?.reference as? MethodReference)
                ?.takeIf { it.returnType == "V" && it.parameterTypes.size == 1 && it.definingClass in fields }?.definingClass
        }
    }

    private val modelsCache = java.util.concurrent.ConcurrentHashMap<String, FixtureModels>()
    private const val MEDIA_DICT = "XDTMediaDict"
    private const val USER_DICT = "XDTUserDict"
    private const val USER_CACHE_EMPTY_ID = "UserCache getOrPut called with empty String"
    private const val LIVE_TREE_JNI = "Lcom/instagram/pando/livetree/LiveTreeJNI;"
    private val CACHE_PUT = listOf(
        "Lcom/facebook/pando/NodeViewScope;",
        "Lcom/facebook/pando/TreeJNI;",
        "Ljava/lang/String;",
        "Lkotlin/jvm/functions/Function0;",
        "Lkotlin/jvm/functions/Function1;",
    )
}

/** What [FixtureDex.models] read off one bundle: class descriptors, `LX/06xt;` and the like on 386614099. */
internal data class FixtureModels(
    val media: String,
    val user: String,
    val userCache: String,
    val mediaCache: String,
    val mediaHelpers: String,
    /** Where the two models hold their fields, on a build whose refresh writes them through setters (460's armeabi-v7a). */
    val holders: Set<String>,
)
