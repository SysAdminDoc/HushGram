/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.direct.presence

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.misc.extension.NAMED_USER as USER
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction10x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11n
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21t
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction22c
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableTypeReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import app.morphe.patches.instagram.misc.extension.NAMED_USER_CACHE as USER_CACHE

/**
 * Keep online history (#590): the presence store's merge hands its session and the map of updates
 * to the extension before anything else, and the extension's two bridges read an update's own
 * description and an account from Instagram's cache, by the Instagram id the update carries
 * (#966). Anything the patch can't tell apart fails it before an instruction changes.
 */
class KeepOnlineHistoryHookTest {
    @Test
    fun theHookAndBridgesAreInTheExtension() {
        val methods = ExtensionDex.classDef(ONLINE_HISTORY).methods
        fun one(name: String, vararg parameters: String) = methods.single {
            it.name == name && it.parameterTypes.map(CharSequence::toString) == parameters.toList()
        }.also { assertTrue(name, AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags)) }
        assertEquals("V", one("received", "Ljava/lang/Object;", "Ljava/util/Map;").returnType)
        assertEquals("V", one("updated", "Ljava/lang/Object;", "Ljava/lang/Object;").returnType)
        assertEquals("Ljava/lang/String;", one("presence", "Ljava/lang/Object;").returnType)
        assertEquals("Ljava/lang/Object;", one("user", "Ljava/lang/Object;", "Ljava/lang/String;").returnType)
        assertEquals("$ONLINE_HISTORY->received(Ljava/lang/Object;Ljava/util/Map;)V", ONLINE_HISTORY_RECEIVED)
    }

    @Test
    fun theStandInMergeAsksFirst() {
        val context = PatchContexts.of(standIns())
        val site = context.findOnlineHistory()
        assertEquals(STORE, site.store)
        assertEquals("A05", site.merge.name)
        assertEquals("$STORE->A10:$ONLINE_SESSION", site.session)
        assertEquals(MODEL, site.model)
        assertEquals("A00", site.describe.name)
        assertEquals(CACHE, site.cache)
        assertEquals("A03", site.update.name)
        assertEquals("$CACHE->A0C:$ONLINE_SESSION", site.cacheSession)
        assertEquals("the lookup by Instagram id, not by Messenger id or username", "B08", assertHooked(context, "stand-in", site))
    }

    @Test
    fun anythingAmbiguousFailsThePatch() {
        refuses("presence model describing itself, found none", standIns(describes = false))
        refuses("presence merge casting to $MODEL, found none", standIns(merges = 0))
        refuses("presence merge casting to $MODEL, found $STORE->A0", standIns(merges = 2))
        refuses("session field on $STORE, found 0", standIns(sessions = 0))
        refuses("session field on $STORE, found 2", standIns(sessions = 2))
        refuses("jumps back to its start", standIns(loops = true))
        refuses("fewer than two locals", standIns(locals = 1))
        refuses("for a session", standIns(caches = 0))
        refuses("account by id", standIns(byIds = 2))
        refuses("account by id", standIns(byIds = 0))
        refuses("get-or-put by id", standIns(getOrPut = false))
        refuses("presence cache telling of new presence, found none", standIns(presenceCaches = 0))
        refuses("presence cache telling of new presence, found $CACHE, ", standIns(presenceCaches = 2))
        refuses("update of one person on $CACHE, found 0", standIns(updates = 0))
        refuses("update of one person on $CACHE, found 2", standIns(updates = 2))
        refuses("session field on the cache $CACHE, found 0", standIns(cacheSessions = 0))
        refuses("$CACHE->A03 jumps back to its start", standIns(cacheLoops = true))
    }

    /** In each declared build: the one merge, asking the extension first, and both bridges written. */
    @Test
    fun eachDeclaredBuildAsks() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        var checked = 0
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                builds(bundle, bundle.name)
                checked++
            }
        }
        assertTrue("no fixture of a declared build", checked > 0)
    }

    /** The same checks on every other build of the version, each compiled on its own. */
    @Test
    fun eachOtherBuildAsksToo() {
        for (base in Fixtures.otherBuilds()) builds(base, base.parentFile.name)
    }

    private fun builds(bundle: File, label: String) {
        val models = FixtureDex.models(bundle)
        val USER_CACHE = models.userCache
        val sliced = (FixtureDex.classesLoading(bundle, PRESENCE_MODEL_KEYS.last()) + FixtureDex.classesLoading(bundle, PRESENCE_POLL) +
            FixtureDex.classesLoading(bundle, PRESENCE_NOTIFY)).distinctBy { it.type }
        val classes = FixtureDex.withStringPools(bundle, sliced) + FixtureDex.classes(bundle, setOf(USER_CACHE, models.user)).values +
            ExtensionDex.classDef(ONLINE_HISTORY)
        val context = PatchContexts.of(classes.distinctBy { it.type })
        val site = context.findOnlineHistory()
        assertEquals("$label: the merge takes the store and a map", listOf(site.store, "Ljava/util/Map;"),
            site.merge.parameterTypes.map(Any::toString).take(2))
        // What scripts/injected-mutation-contracts.txt picks for the update hook: the instance (LX/*;)V
        // in the class logging that it tells of new presence.
        val picked = FixtureDex.classesLoading(bundle, PRESENCE_NOTIFY).flatMap { it.methods }.filter { method ->
            !AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" && method.parameterTypes.size == 1 &&
                method.parameterTypes.single().toString().startsWith("LX/")
        }.map { "${it.definingClass}->${it.name}" }
        assertEquals("$label: the contract rule picks the cache's update alone", listOf("${site.cache}->${site.update.name}"), picked)
        val lookup = assertHooked(context, label, site, USER_CACHE, models.user)
        val cache = classes.single { it.type == USER_CACHE }
        val read = cache.methods.single { it.name == lookup && it.parameterTypes.map(Any::toString) == listOf("Ljava/lang/String;") }
            .code().mapNotNull { mapRead(it, USER_CACHE) }
        assertEquals("$label: the lookup reads only the map the cache adds accounts to by id", listOf(mapFilledById(cache)), read)
    }

    /**
     * The map Instagram's cache hands to computeIfAbsent when it adds an account by its Instagram
     * id, told apart without the patch's own finder: the last map each such method reads before it.
     */
    private fun mapFilledById(cache: ClassDef): String {
        val fed = cache.methods.mapNotNull { method ->
            val code = method.code()
            val adds = code.indexOfFirst { instruction ->
                ((instruction as? ReferenceInstruction)?.reference as? MethodReference)?.let {
                    it.definingClass == MAPS && it.name == "computeIfAbsent"
                } == true
            }
            if (adds < 0) null else code.take(adds).mapNotNull { mapRead(it, cache.type) }.lastOrNull()
        }.toSet()
        assertEquals("one map fed to computeIfAbsent, found $fed", 1, fed.size)
        return fed.single()
    }

    private fun mapRead(instruction: Instruction, cache: String): String? = ((instruction as? ReferenceInstruction)?.reference as? FieldReference)
        ?.takeIf { instruction.opcode == Opcode.IGET_OBJECT && it.definingClass == cache && it.type == MAPS }?.name

    /**
     * The merge hands the store's session and its map to [ONLINE_HISTORY_RECEIVED] in two locals
     * before its own first instruction, which follows unchanged; the presence bridge describes the
     * model and the user bridge asks the session's cache for the account by its Instagram id, whose
     * name this answers.
     */
    private fun assertHooked(
        context: BytecodePatchContext, what: String, site: OnlineHistorySite, userCache: String = USER_CACHE, userType: String = USER,
    ): String {
        val stock = site.merge.code().kept()
        val registers = site.merge.implementation!!.registerCount
        val stockUpdate = site.update.code().kept()
        val self = site.update.implementation!!.registerCount - site.update.parameterTypes.size - 1
        context.keepOnlineHistory(site)
        val merge = context.mutableClassDefBy(site.store).methods.single {
            it.name == site.merge.name && it.parameterTypes.map(Any::toString) == site.merge.parameterTypes.map(Any::toString)
        }
        val code = merge.code()
        val firstParameter = registers - site.merge.parameterTypes.size
        assertEquals("$what: the store into v0", Opcode.MOVE_OBJECT_FROM16, code[0].opcode)
        assertEquals("$what: the store into v0", listOf(0, firstParameter), code[0].twoRegisters())
        assertEquals("$what: its session", Opcode.IGET_OBJECT, code[1].opcode)
        assertEquals("$what: its session", site.session, (code[1] as ReferenceInstruction).reference.toString())
        assertEquals("$what: its session", listOf(0, 0), code[1].twoRegisters())
        assertEquals("$what: the map into v1", Opcode.MOVE_OBJECT_FROM16, code[2].opcode)
        assertEquals("$what: the map into v1", listOf(1, firstParameter + 1), code[2].twoRegisters())
        assertEquals("$what: the call", Opcode.INVOKE_STATIC, code[3].opcode)
        assertEquals("$what: the call", ONLINE_HISTORY_RECEIVED, (code[3] as ReferenceInstruction).reference.toString())
        val call = code[3] as FiveRegisterInstruction
        assertEquals("$what: the call takes both", listOf(0, 1), listOf(call.registerC, call.registerD).take(call.registerCount))
        assertEquals("$what: the rest stays", stock, code.drop(4).kept())

        val update = context.mutableClassDefBy(site.cache).methods.single {
            it.name == site.update.name && it.parameterTypes.map(Any::toString) == listOf(site.model)
        }.code()
        assertEquals("$what: the cache into v0", Opcode.MOVE_OBJECT_FROM16, update[0].opcode)
        assertEquals("$what: the cache into v0", listOf(0, self), update[0].twoRegisters())
        assertEquals("$what: the cache's session", Opcode.IGET_OBJECT, update[1].opcode)
        assertEquals("$what: the cache's session", site.cacheSession, (update[1] as ReferenceInstruction).reference.toString())
        assertEquals("$what: the cache's session", listOf(0, 0), update[1].twoRegisters())
        assertEquals("$what: the one update into v1", Opcode.MOVE_OBJECT_FROM16, update[2].opcode)
        assertEquals("$what: the one update into v1", listOf(1, self + 1), update[2].twoRegisters())
        assertEquals("$what: the update call", Opcode.INVOKE_STATIC, update[3].opcode)
        assertEquals("$what: the update call", ONLINE_HISTORY_UPDATED, (update[3] as ReferenceInstruction).reference.toString())
        val updated = update[3] as FiveRegisterInstruction
        assertEquals("$what: the update call takes both", listOf(0, 1), listOf(updated.registerC, updated.registerD).take(updated.registerCount))
        assertEquals("$what: the rest of the update stays", stockUpdate, update.drop(4).kept())

        val stubs = context.mutableClassDefBy(ONLINE_HISTORY).methods
        val presence = stubs.single { it.name == "presence" }.code()
        assertEquals("$what: presence casts to the model", Opcode.CHECK_CAST, presence[0].opcode)
        assertEquals("$what: presence casts to the model", site.model, (presence[0] as ReferenceInstruction).reference.toString())
        assertEquals("$what: and describes it", Opcode.INVOKE_VIRTUAL, presence[1].opcode)
        assertEquals("$what: and describes it", "${site.model}->${site.describe.name}()Ljava/lang/String;",
            (presence[1] as ReferenceInstruction).reference.toString())
        assertEquals(listOf(Opcode.MOVE_RESULT_OBJECT, Opcode.RETURN_OBJECT), presence.subList(2, 4).map { it.opcode })
        val user = stubs.single { it.name == "user" }.code()
        assertEquals("$what: user casts to the session", Opcode.CHECK_CAST, user[0].opcode)
        assertEquals("$what: user casts to the session", ONLINE_SESSION, (user[0] as ReferenceInstruction).reference.toString())
        val cache = (user[1] as ReferenceInstruction).reference.toString()
        assertEquals("$what: asks for the session's cache", Opcode.INVOKE_STATIC, user[1].opcode)
        assertTrue("$what: asks for the session's cache, not $cache",
            cache.startsWith("$userCache->") && cache.endsWith("($ONLINE_SESSION)$userCache"))
        val account = (user[3] as ReferenceInstruction).reference.toString()
        assertEquals("$what: then the account by id", Opcode.INVOKE_VIRTUAL, user[3].opcode)
        assertTrue("$what: then the account by its Instagram id, not $account",
            account.startsWith("$userCache->") && account.endsWith("(Ljava/lang/String;)$userType"))
        assertEquals("$what: the cache and the id, one register each", 2, (user[3] as FiveRegisterInstruction).registerCount)
        assertEquals(listOf(Opcode.MOVE_RESULT_OBJECT, Opcode.RETURN_OBJECT), user.subList(4, 6).map { it.opcode })
        return ((user[3] as ReferenceInstruction).reference as MethodReference).name
    }

    /** The patch refuses for the reason given, and nothing has changed. */
    private fun refuses(reason: String, classes: List<ClassDef>) {
        val context = PatchContexts.of(classes)
        val before = classes.associate { it.type to it.methods.map { method -> method.code().map(::text) } }
        val refusal = assertThrows(PatchException::class.java) { context.keepOnlineHistory(context.findOnlineHistory()) }
        assertTrue("refused for another reason: ${refusal.message}", refusal.message.orEmpty().contains(reason))
        for (classDef in classes) {
            val after = context.mutableClassDefBy(classDef.type).methods.map { method -> method.code().map(::text) }
            assertEquals("${classDef.type} changed", before.getValue(classDef.type), after)
        }
    }

    private fun Instruction.twoRegisters(): List<Int> = (this as TwoRegisterInstruction).let { listOf(it.registerA, it.registerB) }

    private fun text(instruction: Instruction): String = when (val reference = (instruction as? ReferenceInstruction)?.reference) {
        null -> instruction.opcode.name // opcode-name-ok
        is StringReference -> "\"${reference.string}\""
        else -> "${instruction.opcode.name} $reference" // opcode-name-ok
    }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList() ?: emptyList()

    /** The body as text without NOPs, any goto read as goto, since an insert can widen one. */
    private fun List<Instruction>.kept(): List<String> = filter { it.opcode != Opcode.NOP }.map {
        if (it.opcode == Opcode.GOTO_16 || it.opcode == Opcode.GOTO_32) "goto" else text(it)
    }

    private companion object {
        const val STORE = "Lfixture/PresenceStore;"
        const val CACHE = "Lfixture/PresenceCache;"
        const val MODEL = "Lfixture/Presence;"
        const val MAPS = "Ljava/util/concurrent/ConcurrentMap;"
        const val GET_OR_PUT = "UserCache getOrPut called with empty String"

        /**
         * Shaped like 457's: the model describing itself with the keys, the store polling with the
         * request, holding [sessions] session fields and [merges] static merges of (store, Map, Z, Z)
         * each casting to the model, and Instagram's cache of accounts with [caches] ways to get it
         * for a session and [byIds] ways to get an account by Instagram id.
         */
        fun standIns(
            describes: Boolean = true,
            merges: Int = 1,
            sessions: Int = 1,
            loops: Boolean = false,
            locals: Int = 4,
            caches: Int = 1,
            byIds: Int = 1,
            getOrPut: Boolean = true,
            presenceCaches: Int = 1,
            updates: Int = 1,
            cacheSessions: Int = 1,
            cacheLoops: Boolean = false,
        ): List<ClassDef> = listOf(model(describes), store(merges, sessions, loops, locals), cache(caches, byIds, getOrPut),
            ExtensionDex.classDef(ONLINE_HISTORY)) + presenceCaches(presenceCaches, updates, cacheSessions, cacheLoops)

        /**
         * Shaped like 460's presence cache: a static method of (cache, Map) logging that it tells of
         * new presence, [updates] instance methods taking one model, and [sessions] session fields.
         */
        fun presenceCaches(caches: Int, updates: Int, sessions: Int, loops: Boolean): List<ClassDef> = List(caches) { n ->
            val type = if (n == 0) CACHE else "Lfixture/PresenceCache$n;"
            val notify = ImmutableMethod(type, "A02", listOf(type, "Ljava/util/Map;").map { ImmutableMethodParameter(it, null, null) }, "V",
                AccessFlags.PUBLIC.value or AccessFlags.STATIC.value, null, null,
                ImmutableMethodImplementation(3, listOf(
                    ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference(PRESENCE_NOTIFY)),
                    ImmutableInstruction10x(Opcode.RETURN_VOID),
                ), null, null))
            val code = mutableListOf<ImmutableInstruction>(ImmutableInstruction11n(Opcode.CONST_4, 0, 0))
            if (loops) code += ImmutableInstruction21t(Opcode.IF_EQZ, 0, -1)
            code += ImmutableInstruction10x(Opcode.RETURN_VOID)
            val update = List(updates) { m ->
                ImmutableMethod(type, "A0${3 + 2 * m}", listOf(ImmutableMethodParameter(MODEL, null, null)), "V", AccessFlags.PUBLIC.value,
                    null, null, ImmutableMethodImplementation(6, code, null, null))
            }
            val fields = List(sessions) { m ->
                ImmutableField(type, "A0C" + "x".repeat(m), ONLINE_SESSION, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, null, null, null)
            }
            ImmutableClassDef(type, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, null, fields, update + notify)
        }

        fun model(describes: Boolean): ClassDef {
            val keys = if (describes) PRESENCE_MODEL_KEYS else PRESENCE_MODEL_KEYS.drop(1)
            val code = keys.map { ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference(it)) } +
                ImmutableInstruction11x(Opcode.RETURN_OBJECT, 0)
            val describe = ImmutableMethod(MODEL, "A00", emptyList(), "Ljava/lang/String;", AccessFlags.PUBLIC.value, null, null,
                ImmutableMethodImplementation(2, code, null, null))
            return ImmutableClassDef(MODEL, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, null, null, listOf(describe))
        }

        fun store(merges: Int, sessions: Int, loops: Boolean, locals: Int): ClassDef {
            val poll = ImmutableMethod(STORE, "A06", emptyList(), "V", AccessFlags.PUBLIC.value, null, null,
                ImmutableMethodImplementation(2, listOf(
                    ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference(PRESENCE_POLL)),
                    ImmutableInstruction10x(Opcode.RETURN_VOID),
                ), null, null))
            val parameters = listOf(STORE, "Ljava/util/Map;", "Z", "Z").map { ImmutableMethodParameter(it, null, null) }
            val code = mutableListOf<ImmutableInstruction>(
                ImmutableInstruction11n(Opcode.CONST_4, 0, 0),
                ImmutableInstruction21c(Opcode.CHECK_CAST, 0, ImmutableTypeReference(MODEL)),
            )
            if (loops) code += ImmutableInstruction21t(Opcode.IF_EQZ, locals + 2, -3)
            code += ImmutableInstruction10x(Opcode.RETURN_VOID)
            val merge = List(merges) { n ->
                ImmutableMethod(STORE, "A0${5 + 2 * n}", parameters, "V", AccessFlags.PUBLIC.value or AccessFlags.STATIC.value, null, null,
                    ImmutableMethodImplementation(locals + 4, code, null, null))
            }
            val fields = List(sessions) { n ->
                ImmutableField(STORE, "A1$n", ONLINE_SESSION, AccessFlags.PRIVATE.value or AccessFlags.FINAL.value, null, null, null)
            }
            return ImmutableClassDef(STORE, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, null, fields, merge + poll)
        }

        /**
         * The cache's three maps as 457 has them: A01 by the Messenger id of an account reached
         * through Messenger, A02 by Instagram id and A03 by username. Its only (long) lookup reads
         * A01, the get-or-put by id (when [getOrPut]) reads A02 and then A01, one lookup reads A03,
         * and [byIds] lookups read A02.
         */
        fun cache(caches: Int, byIds: Int, getOrPut: Boolean): ClassDef {
            fun method(name: String, parameters: List<String>, returns: String, maps: List<String>, loads: String? = null): ImmutableMethod {
                val static = returns == USER_CACHE
                val self = 4 - 1 - parameters.size - parameters.count { it == "J" }
                val code = listOfNotNull<ImmutableInstruction>(loads?.let { ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference(it)) }) +
                    maps.map { ImmutableInstruction22c(Opcode.IGET_OBJECT, 0, self, ImmutableFieldReference(USER_CACHE, it, MAPS)) } +
                    ImmutableInstruction11n(Opcode.CONST_4, 0, 0) + ImmutableInstruction11x(Opcode.RETURN_OBJECT, 0)
                return ImmutableMethod(USER_CACHE, name, parameters.map { ImmutableMethodParameter(it, null, null) }, returns,
                    AccessFlags.PUBLIC.value or (if (static) AccessFlags.STATIC.value else 0), null, null,
                    ImmutableMethodImplementation(4, code, null, null))
            }
            val maps = listOf("A01", "A02", "A03").map {
                ImmutableField(USER_CACHE, it, MAPS, AccessFlags.PRIVATE.value or AccessFlags.FINAL.value, null, null, null)
            }
            val methods = List(caches) { method("A0$it", listOf(ONLINE_SESSION), USER_CACHE, emptyList()) } +
                method("B02", listOf("J"), USER, listOf("A01")) +
                listOfNotNull(if (getOrPut) method("B06", listOf("Ljava/lang/String;", "Ljava/lang/Object;"), USER, listOf("A02", "A01"), GET_OR_PUT) else null) +
                method("B07", listOf("Ljava/lang/String;"), USER, listOf("A03")) +
                List(byIds) { method("B0${8 + it}", listOf("Ljava/lang/String;"), USER, listOf("A02")) }
            return ImmutableClassDef(USER_CACHE, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, null, maps, methods)
        }
    }
}
