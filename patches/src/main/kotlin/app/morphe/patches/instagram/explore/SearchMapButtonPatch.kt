/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.explore

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patches.instagram.misc.comment.replace
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesCreating
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.methodsCalling
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.extension.stringLoadedAt
import app.morphe.patches.instagram.misc.profilesaved.EXPLORE_ACTION_BAR
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Field
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val PATCH = "Map button on Search"

internal const val SEARCH_MAP_BUTTON = "$EXTENSION_PACKAGE/explore/SearchMapButton;"
internal const val SEARCH_MAP_BIND =
    "$SEARCH_MAP_BUTTON->bind(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)V"
internal const val SEARCH_MAP_STUB = "openMap"

/** A trace name only the bar's bind to the Search tab loads. */
internal const val BAR_BIND_TAG = "ExploreActionBar.bind"

/** Instagram's map screen and what it's opened with. Its manifest and parcels name them, so they keep their names. */
internal const val MAP_FRAGMENT = "Lcom/instagram/discovery/mediamap/fragment/MediaMapFragment;"
internal const val MAP_QUERY = "Lcom/instagram/discovery/mediamap/intf/MediaMapQuery;"
internal const val MAP_ENTRY_POINT = "Lcom/instagram/discovery/mediamap/intf/MapEntryPoint;"

/** The entry point the button opens the map from, a value of [MAP_ENTRY_POINT]. */
internal const val MAP_ENTRY = "EXPLORE_BUTTON"

/** Keys only the map launcher loads together: the map's session argument, and the screen it opens. */
internal const val MAP_SESSION_KEY = "arg_session_id"
internal const val MAP_SCREEN = "discovery_map"

/** The name of Instagram's default map query, the one the map opens on with nothing picked. */
internal const val MAP_DEFAULT_QUERY = "popular"

private const val FRAGMENT = "Landroidx/fragment/app/Fragment;"
private const val FRAGMENT_ACTIVITY = "Landroidx/fragment/app/FragmentActivity;"
private const val USER_SESSION = "Lcom/instagram/common/session/UserSession;"
private const val BUNDLE = "Landroid/os/Bundle;"
private const val STRING = "Ljava/lang/String;"
private const val OBJECT = "Ljava/lang/Object;"
private const val ARRAY_LIST = "Ljava/util/ArrayList;"

/**
 * Adds a map button to the Search tab's top bar that opens Instagram's own map, with its place
 * search (Discussion #953). In the default selection with its switch off.
 *
 * <p>The bar's bind to the Search tab hands the bar and its session to [SEARCH_MAP_BIND] first
 * thing. The extension puts the button in one of the bar's spare slots after the bind. A tap goes
 * through the [SEARCH_MAP_STUB] stub this patch writes: it asks Instagram's int-keyed registry for
 * the map launcher with the key Instagram's own callers of the launcher use, and calls the launcher
 * the way they do, with Instagram's default map query. The launcher builds the map's arguments and
 * opens the map screen, which Instagram makes through the factory that asks the registry for the
 * same key. Everything is found before anything is written.
 */
@Suppress("unused")
val searchMapButtonPatch = bytecodePatch(
    name = "Map button on Search",
    description = "Adds a map button to the Search tab's top bar. It opens Instagram's own map, where you can " +
        "search for a place and see posts from around it. Starts off. Turn it on in HushGram settings > Explore.",
) {
    category("Interface")
    dependsOn(settingsPatch, instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod("searchMap")
        val hooks = findSearchMap()
        addSearchMap(hooks)
        enableStatus("searchMap")
    }
}

/**
 * What the map button needs. [bindName] and [bindParameters] name the bar's bind, which keeps the
 * bar and its first three parameters in [bindFirst] onwards. [launcher] is the map launcher,
 * [registry] the static the launcher's callers get it from with [key], [factory] the method making
 * the map screen. [query] is Instagram's default map query, and [queryType], [queryId] and
 * [queryName] the fields the launcher's query arguments are read from.
 */
internal class SearchMapHooks(
    val bindName: String,
    val bindParameters: List<String>,
    val bindFirst: Int,
    val launcher: String,
    val registry: String,
    val key: Int,
    val factory: String,
    val query: String,
    val queryType: String,
    val queryId: String,
    val queryName: String,
)

/**
 * Finds the bar's bind, the map launcher, the registry and its key, the map screen's factory and the
 * default query, failing before anything changes when any of them isn't there exactly once or
 * isn't reachable from the extension.
 *
 *  - The bind: the one instance method of [EXPLORE_ACTION_BAR] taking a Fragment, a FragmentActivity
 *    and a UserSession first and returning nothing that loads [BAR_BIND_TAG].
 *  - The launcher: the one public instance method loading [MAP_SESSION_KEY] and [MAP_SCREEN] that
 *    takes an activity, a session, an entry point, a query type, three Strings, a pin list and a
 *    double array.
 *  - The registry and its key: every caller of the launcher gets it as `const key`, a call to a
 *    static `(I)Object` with it, and a cast of the answer to the launcher's class, all the same.
 *  - The factory: the one method making a [MAP_FRAGMENT] that takes a Bundle and a FragmentActivity
 *    and returns a Fragment. It asks the same registry for the same key before it makes the screen,
 *    which ties the launcher to the screen it opens. 460 holds a second copy of the registry's static
 *    (`LX/01rj;->A01` beside `LX/000H;->A0U` on 386614099), and the factory may ask that one
 *    ([sameRegistry]).
 *  - The query: [MAP_QUERY]'s constructor writes the type, the id and the name to three fields, and
 *    its static block keeps the one named [MAP_DEFAULT_QUERY] in a static field.
 */
internal fun BytecodePatchContext.findSearchMap(): SearchMapHooks {
    val bar = classDefByOrNull(EXPLORE_ACTION_BAR) ?: refuse("this build has no $EXPLORE_ACTION_BAR")
    val binds = bar.methods.filter { method ->
        !method.isStatic() && method.returnType == "V" && method.parameters().take(3) == listOf(FRAGMENT, FRAGMENT_ACTIVITY, USER_SESSION) &&
            method.implementation != null && loadsString(method, BAR_BIND_TAG)
    }
    val bind = binds.singleOrNull()
        ?: refuse("expected one method of $EXPLORE_ACTION_BAR binding it to a fragment, an activity and a session that loads $BAR_BIND_TAG, found ${binds.size}")

    val launchers = classesLoadingString(MAP_SESSION_KEY).flatMap { owner ->
        owner.methods.filter { it.isLauncherShape() && loadsString(it, MAP_SESSION_KEY) && loadsString(it, MAP_SCREEN) }.map { owner to it }
    }
    val (launcherClass, launcher) = launchers.singleOrNull()
        ?: refuse("expected one map launcher loading $MAP_SESSION_KEY and $MAP_SCREEN, found ${launchers.size}")
    val launcherRef = launcher.descriptor()
    if (!launcherClass.isPublic() || !launcher.isPublic()) refuse("the map launcher $launcherRef isn't public")
    val queryTypeClass = launcher.parameters()[3]

    val (registry, key) = findRegistry(launcherClass.type, launcher)
    val factory = findMapFactory(registry, key)

    val entry = classDefByOrNull(MAP_ENTRY_POINT) ?: refuse("this build has no $MAP_ENTRY_POINT")
    if (!entry.isPublic()) refuse("$MAP_ENTRY_POINT isn't public")
    val valueOf = entry.methods.singleOrNull { it.name == "valueOf" && it.parameters() == listOf(STRING) && it.returnType == MAP_ENTRY_POINT }
    if (valueOf == null || !valueOf.isStatic() || !valueOf.isPublic()) refuse("$MAP_ENTRY_POINT has no public static valueOf")
    val clinit = entry.methods.singleOrNull { it.name == "<clinit>" } ?: refuse("$MAP_ENTRY_POINT has no static block")
    if (!loadsString(clinit, MAP_ENTRY)) refuse("$MAP_ENTRY_POINT has no $MAP_ENTRY")

    val query = classDefByOrNull(MAP_QUERY) ?: refuse("this build has no $MAP_QUERY")
    if (!query.isPublic()) refuse("$MAP_QUERY isn't public")
    val typeClass = classDefByOrNull(queryTypeClass) ?: refuse("the map's query type $queryTypeClass isn't in the app")
    if (!typeClass.isPublic()) refuse("the map's query type $queryTypeClass isn't public")
    val constructor = query.methods.singleOrNull { it.name == "<init>" && it.parameters() == listOf(queryTypeClass, STRING, STRING) }
        ?: refuse("$MAP_QUERY has no constructor taking a $queryTypeClass and two Strings")
    val (queryType, queryId, queryName) = (1..3).map { parameter -> constructorWrite(query, constructor, parameter) }
    val default = defaultQuery(query, constructor)

    return SearchMapHooks(
        bind.name, bind.parameters(), bind.localRegisterCount(),
        launcherRef, registry, key, factory.descriptor(), default, queryType, queryId, queryName,
    )
}

/** Hooks the bar's bind and writes the map stub. Only called once [findSearchMap] found everything. */
internal fun BytecodePatchContext.addSearchMap(hooks: SearchMapHooks) {
    val extension = classDefByOrNull(SEARCH_MAP_BUTTON) ?: refuse("the extension has no $SEARCH_MAP_BUTTON")
    val bindHook = SEARCH_MAP_BIND.substringAfter("->")
    if (extension.methods.none { it.isStatic() && it.isPublic() && "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == bindHook }) {
        refuse("$SEARCH_MAP_BUTTON has no public static $bindHook")
    }
    val stub = mutableClassDefBy(SEARCH_MAP_BUTTON).methods.singleOrNull {
        it.name == SEARCH_MAP_STUB && it.parameters() == listOf(OBJECT, OBJECT) && it.returnType == "I" && it.isStatic() && it.isPublic()
    } ?: refuse("$SEARCH_MAP_BUTTON has no public static I $SEARCH_MAP_STUB($OBJECT$OBJECT)")

    val bind = mutableClassDefBy(EXPLORE_ACTION_BAR).methods.single { it.name == hooks.bindName && it.parameters() == hooks.bindParameters }
    // First thing, while the bar, the fragment, the activity and the session are all still in their own registers.
    bind.addInstructions(0, "invoke-static/range { v${hooks.bindFirst} .. v${hooks.bindFirst + 3} }, $SEARCH_MAP_BIND")

    val launcherClass = hooks.launcher.substringBefore("->")
    // Twelve registers: v0 to v9 are the launcher and its nine arguments, in order for the range
    // call, and p0, the activity, and p1, the session, are v10 and v11. Only casts write to them.
    replace(stub, 12, """
        instance-of v0, p0, $FRAGMENT_ACTIVITY
        if-eqz v0, :none
        instance-of v0, p1, $USER_SESSION
        if-eqz v0, :none
        sget-object v6, ${hooks.query}
        if-eqz v6, :none
        const v0, ${hooks.key}
        invoke-static { v0 }, ${hooks.registry}
        move-result-object v0
        instance-of v1, v0, $launcherClass
        if-eqz v1, :none
        check-cast v0, $launcherClass
        check-cast p0, $FRAGMENT_ACTIVITY
        move-object v1, p0
        check-cast p1, $USER_SESSION
        move-object v2, p1
        const-string v3, "$MAP_ENTRY"
        invoke-static { v3 }, $MAP_ENTRY_POINT->valueOf($STRING)$MAP_ENTRY_POINT
        move-result-object v3
        iget-object v4, v6, ${hooks.queryType}
        iget-object v7, v6, ${hooks.queryName}
        iget-object v6, v6, ${hooks.queryId}
        invoke-static {}, Ljava/util/UUID;->randomUUID()Ljava/util/UUID;
        move-result-object v5
        invoke-virtual { v5 }, Ljava/util/UUID;->toString()$STRING
        move-result-object v5
        const/4 v8, 0x0
        const/4 v9, 0x0
        invoke-virtual/range { v0 .. v9 }, ${hooks.launcher}
        const/4 v0, 0x1
        return v0
        :none
        const/4 v0, 0x0
        return v0
    """)
}

/**
 * The registry static and key the launcher's callers get the launcher from: right before each cast
 * of a value to [launcherClass], the value comes back from a static `(I)Object` call handed a
 * constant loaded right before it. Every caller has to do it, and all with the same static, or a
 * copy of it ([sameRegistry]), and key.
 */
private fun BytecodePatchContext.findRegistry(launcherClass: String, launcher: Method): Pair<String, Int> {
    val callers = methodsCalling(launcherClass, launcher.name).filter { caller ->
        caller.code().any { it.methodReference()?.let { call -> call.definingClass == launcherClass && launcher.sameAs(call) } == true }
    }
    if (callers.isEmpty()) refuse("nothing calls the map launcher ${launcher.descriptor()}")
    val lookups = callers.map { caller ->
        val code = caller.code()
        val casts = code.indices.filter { at ->
            code[at].opcode == Opcode.CHECK_CAST && ((code[at] as ReferenceInstruction).reference as TypeReference).type == launcherClass
        }
        val found = casts.mapNotNull { at -> registryLookupBefore(code, at) }.distinct()
        found.singleOrNull()
            ?: refuse("${caller.definingClass}->${caller.name} gets the map launcher ${found.size} ways from a registry, expected one")
    }.distinct()
    val lookup = lookups.first()
    if (lookups.any { (registry, key) -> key != lookup.second || !sameRegistry(registry, lookup.first) }) {
        refuse("the map launcher's callers get it ${lookups.size} different ways: $lookups")
    }
    val (registry, _) = lookup
    val owner = classDefByOrNull(registry.substringBefore("->")) ?: refuse("the registry ${registry.substringBefore("->")} isn't in the app")
    val method = owner.methods.singleOrNull { "${owner.type}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == registry }
        ?: refuse("the registry has no $registry")
    if (!owner.isPublic() || !method.isPublic() || !method.isStatic()) refuse("the registry $registry isn't public and static")
    return lookup
}

/**
 * The registry call and key in front of the cast at [cast]: `const vK, key`, `invoke-static {vK}, (I)Object`,
 * `move-result-object`, or that static's own two calls written out ([inlinedRegistryCallAt]).
 */
private fun BytecodePatchContext.registryLookupBefore(code: List<Instruction>, cast: Int): Pair<String, Int>? {
    val value = (code[cast] as OneRegisterInstruction).registerA
    val result = code.getOrNull(cast - 1) as? OneRegisterInstruction ?: return null
    if (code[cast - 1].opcode != Opcode.MOVE_RESULT_OBJECT || result.registerA != value) return null
    return registryCallAt(code, cast - 2) ?: inlinedRegistryCallAt(code, cast - 2)
}

/**
 * The registry call at [at] where R8 wrote the `(I)Object` static into its caller, and its key.
 * 460's 32-bit build does in one of the launcher's callers (0WLC.A04 on 386614098):
 * `const vK, key`, `invoke-static {}, S()R`, `move-result-object vR`, `invoke-static {vR, vK}, G(R, I)Object`.
 * (G takes a type R extends there.) That's the whole body of the static on G's own class, so the
 * answer is that one, or null without it.
 */
private fun BytecodePatchContext.inlinedRegistryCallAt(code: List<Instruction>, at: Int): Pair<String, Int>? {
    if (at < 3 || code[at].opcode != Opcode.INVOKE_STATIC || code[at - 2].opcode != Opcode.INVOKE_STATIC) return null
    val ask = code[at].methodReference() ?: return null
    val keeper = code[at - 2].methodReference() ?: return null
    if (ask.returnType != OBJECT || ask.parameterTypes.size != 2 || ask.parameterTypes[1].toString() != "I" || keeper.parameterTypes.isNotEmpty()) return null
    val asked = code[at] as FiveRegisterInstruction
    if (code[at - 1].opcode != Opcode.MOVE_RESULT_OBJECT || (code[at - 1] as OneRegisterInstruction).registerA != asked.registerC) return null
    val key = code[at - 3] as? NarrowLiteralInstruction ?: return null
    if ((key as OneRegisterInstruction).registerA != asked.registerD) return null
    val whole = classDefByOrNull(ask.definingClass)?.methods?.singleOrNull { method ->
        val body = method.code()
        method.isStatic() && method.isPublic() && method.returnType == OBJECT && method.parameters() == listOf("I") &&
            body.map { it.opcode } == REGISTRY_BODY && body[0].methodReference() == keeper && body[2].methodReference() == ask &&
            (body[2] as FiveRegisterInstruction).registerD == method.localRegisterCount()
    } ?: return null
    return whole.descriptor() to key.narrowLiteral
}

/** The registry's static: it asks for the registry, hands it the key and returns the answer. */
private val REGISTRY_BODY = listOf(Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT_OBJECT, Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT_OBJECT, Opcode.RETURN_OBJECT)

/** The `(I)Object` static at [at] and the constant loaded into its one register right before it, or null. */
private fun registryCallAt(code: List<Instruction>, at: Int): Pair<String, Int>? {
    val call = code.getOrNull(at) ?: return null
    val reference = call.methodReference() ?: return null
    if (call.opcode != Opcode.INVOKE_STATIC || reference.returnType != OBJECT || reference.parameterTypes.map(CharSequence::toString) != listOf("I")) return null
    val key = code.getOrNull(at - 1) as? NarrowLiteralInstruction ?: return null
    if ((key as OneRegisterInstruction).registerA != (call as FiveRegisterInstruction).registerC) return null
    return reference.descriptor() to key.narrowLiteral
}

/**
 * The method making the map screen: the one that makes a [MAP_FRAGMENT], takes a Bundle and a
 * FragmentActivity first and returns a Fragment. It has to ask [registry] for [key] first.
 */
private fun BytecodePatchContext.findMapFactory(registry: String, key: Int): Method {
    val factories = classesCreating(MAP_FRAGMENT).flatMap { it.methods }.filter { method ->
        method.returnType == FRAGMENT && method.parameters().take(2) == listOf(BUNDLE, FRAGMENT_ACTIVITY) &&
            method.code().any { it.opcode == Opcode.NEW_INSTANCE && ((it as ReferenceInstruction).reference as TypeReference).type == MAP_FRAGMENT }
    }
    val factory = factories.singleOrNull() ?: refuse("expected one factory making $MAP_FRAGMENT, found ${factories.size}")
    val code = factory.code()
    val made = code.indexOfFirst { it.opcode == Opcode.NEW_INSTANCE && ((it as ReferenceInstruction).reference as TypeReference).type == MAP_FRAGMENT }
    val asks = (0 until made).mapNotNull { registryCallAt(code, it) }
    if (asks.none { (asked, askedFor) -> askedFor == key && sameRegistry(asked, registry) }) refuse("the map's factory ${factory.descriptor()} doesn't ask $registry for $key, the launcher's key")
    return factory
}

/** Whether [asked] is [registry] or a public static copy of it, with the same instructions on the same registers. */
private fun BytecodePatchContext.sameRegistry(asked: String, registry: String): Boolean {
    if (asked == registry) return true
    fun copy(reference: String): Pair<Int, List<String>>? {
        val owner = classDefByOrNull(reference.substringBefore("->")) ?: return null
        val method = owner.methods.singleOrNull { it.descriptor() == reference }?.takeIf { it.isPublic() && it.isStatic() } ?: return null
        val code = method.code()
        val lines = code.map { instruction ->
            val registers = when (instruction) {
                is FiveRegisterInstruction -> listOf(instruction.registerC, instruction.registerD).take(instruction.registerCount)
                is OneRegisterInstruction -> listOf(instruction.registerA)
                else -> emptyList()
            }
            "${instruction.opcode} $registers ${(instruction as? ReferenceInstruction)?.reference}"
        }
        // The static asks for the registry, hands it the key and returns the answer, so nothing here takes a third register or a constant.
        val odd = code.any { it is NarrowLiteralInstruction || (it is FiveRegisterInstruction && it.registerCount > 2) }
        return if (lines.isEmpty() || odd) null else (method.implementation!!.registerCount to lines)
    }
    return copy(registry)?.let { it == copy(asked) } == true
}

/** The field [MAP_QUERY]'s [constructor] writes its parameter [parameter] (1 to 3) to. Each has to be public. */
private fun constructorWrite(query: ClassDef, constructor: Method, parameter: Int): String {
    val self = constructor.localRegisterCount()
    val code = constructor.code()
    val writes = code.filter { write ->
        write.opcode == Opcode.IPUT_OBJECT && (write as TwoRegisterInstruction).registerB == self && write.registerA == self + parameter
    }.map { (it as ReferenceInstruction).reference as FieldReference }
    val field = writes.singleOrNull() ?: refuse("$MAP_QUERY's constructor writes its parameter $parameter ${writes.size} times, expected once")
    val declared = query.fields.singleOrNull { it.name == field.name && it.type == field.type }
    if (field.definingClass != MAP_QUERY || declared == null || !declared.isPublic()) refuse("$MAP_QUERY->${field.name} isn't a public field of its own")
    return "${field.definingClass}->${field.name}:${field.type}"
}

/** The static field [MAP_QUERY]'s static block keeps the query named [MAP_DEFAULT_QUERY] in. It has to be public. */
private fun BytecodePatchContext.defaultQuery(query: ClassDef, constructor: Method): String {
    val clinit = query.methods.singleOrNull { it.name == "<clinit>" } ?: refuse("$MAP_QUERY has no static block")
    val code = clinit.code()
    // A const-string holds the name itself; a Redex pool's call hands it to the move-result after it.
    val named = code.indices.filter { stringLoadedAt(code, it) == MAP_DEFAULT_QUERY }.map { at ->
        val pooled = code[at].opcode == Opcode.INVOKE_STATIC
        val holder = if (pooled) code.getOrNull(at + 1)?.takeIf { it.opcode == Opcode.MOVE_RESULT_OBJECT } else code[at]
        at to ((holder as? OneRegisterInstruction)?.registerA ?: -1)
    }
    val (loaded, register) = named.singleOrNull() ?: refuse("$MAP_QUERY's static block loads $MAP_DEFAULT_QUERY ${named.size} times, expected once")
    val made = (loaded + 1 until code.size).firstOrNull { at ->
        val call = code[at].methodReference()
        code[at].opcode == Opcode.INVOKE_DIRECT && call?.definingClass == MAP_QUERY && call.name == "<init>" && constructor.sameAs(call)
    } ?: refuse("$MAP_QUERY's static block makes no query after it loads $MAP_DEFAULT_QUERY")
    val init = code[made] as FiveRegisterInstruction
    if (init.registerF != register) refuse("$MAP_QUERY's static block doesn't name its query $MAP_DEFAULT_QUERY")
    val kept = code.drop(made + 1).firstOrNull { it.opcode == Opcode.SPUT_OBJECT && (it as OneRegisterInstruction).registerA == init.registerC }
        ?: refuse("$MAP_QUERY's static block doesn't keep its $MAP_DEFAULT_QUERY query")
    val field = (kept as ReferenceInstruction).reference as FieldReference
    val declared = query.fields.singleOrNull { it.name == field.name && it.type == field.type }
    if (field.definingClass != MAP_QUERY || field.type != MAP_QUERY || declared == null || !declared.isPublic() || !declared.isStatic()) {
        refuse("$MAP_QUERY keeps its $MAP_DEFAULT_QUERY query somewhere the extension can't read")
    }
    return "${field.definingClass}->${field.name}:${field.type}"
}

/** An instance method taking an activity, a session, an entry point, a query type, three Strings, a pin list and a double array. */
private fun Method.isLauncherShape(): Boolean {
    val parameters = parameters()
    return !isStatic() && returnType == "V" && parameters.size == 9 &&
        parameters.take(3) == listOf(FRAGMENT_ACTIVITY, USER_SESSION, MAP_ENTRY_POINT) &&
        parameters[3].startsWith("L") && parameters.subList(4, 7).all { it == STRING } &&
        parameters[7] == ARRAY_LIST && parameters[8] == "[D"
}

private fun refuse(detail: String): Nothing = throw PatchException("$PATCH: $detail")

private fun Method.parameters() = parameterTypes.map(CharSequence::toString)
private fun Method.isStatic() = AccessFlags.STATIC.isSet(accessFlags)
private fun Method.isPublic() = AccessFlags.PUBLIC.isSet(accessFlags)
private fun ClassDef.isPublic() = AccessFlags.PUBLIC.isSet(accessFlags)
private fun Field.isPublic() = AccessFlags.PUBLIC.isSet(accessFlags)
private fun Field.isStatic() = AccessFlags.STATIC.isSet(accessFlags)
private fun Method.descriptor() = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"
private fun MethodReference.descriptor() = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

private fun Method.sameAs(other: MethodReference): Boolean =
    name == other.name && returnType == other.returnType && parameters() == other.parameterTypes.map(CharSequence::toString)

private fun Method.code(): List<Instruction> = readOnly().implementation?.instructions?.toList().orEmpty()

private fun Instruction.methodReference(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference
