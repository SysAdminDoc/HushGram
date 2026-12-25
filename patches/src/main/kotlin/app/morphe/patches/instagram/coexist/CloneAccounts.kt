/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.coexist

import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.ResourcePatchContext
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.settings.EXTENSION_ROOT
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21c
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/*
 * Instagram's account authenticator declares the account type www.instagram.com, and Android lets
 * only one installed app own an account type. Beside Meta's Instagram the copy's addAccountExplicitly
 * is refused with a SecurityException and its getAccountsByType reads none of its own accounts, so
 * the copy takes a type of its own, made from its package the way an authority outside Instagram's
 * package moves. The authenticator's XML declares it, and every load of Instagram's type that the
 * code hands to AccountManager or to an Account moves with it.
 *
 * Instagram's code names its type three ways: a string loaded for an AccountManager call, a string
 * pool's answer moved into the register such a call reads, and the tables of Meta's apps by account
 * type, enums whose constructor takes Facebook's com.facebook.auth.login and Instagram's type at one
 * argument. In the running app a table's Instagram entries are its own, so they move too. A string
 * pool also answers www.instagram.com for links, so only the load after a call moves, never the pool.
 * Every other load of the host, in a link, a list of Meta's hosts or a host check, stays.
 */

/** The account type Instagram's authenticator declares, which only one installed app can own. */
internal const val INSTAGRAM_ACCOUNT_TYPE = "www.instagram.com"

/** Facebook's account type, which each table of Meta's apps lists beside Instagram's. */
private const val FACEBOOK_ACCOUNT_TYPE = "com.facebook.auth.login"

private const val ACCOUNT_MANAGER = "Landroid/accounts/AccountManager;"
private const val ACCOUNT = "Landroid/accounts/Account;"
private const val ENUM_CLASS = "Ljava/lang/Enum;"
private const val TEXT = "Ljava/lang/String;"
private const val AUTHENTICATOR = "android.accounts.AccountAuthenticator"
private const val ACCOUNT_TYPE_ATTRIBUTE = "android:accountType"

private val MOVES = setOf(Opcode.MOVE_OBJECT, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_16)

/** A reference to one of the app's own resources, as the decoded manifest writes it. */
private val APP_RESOURCE = Regex("^@([a-z]+)/([A-Za-z0-9_.$]+)$")

/** The copy's account type: Instagram's with the copy's package in front, as an authority outside Instagram's package moves. */
internal fun cloneAccountType(clone: String): String = cloneAuthority(INSTAGRAM_ACCOUNT_TYPE, clone)

/** A use of Instagram's account type, which the copy's own type takes over. */
internal enum class AccountUse(val what: String) {
    ACCOUNT_CALL("AccountManager or Account call given Instagram's account type"),
    APP_TABLE("table of Meta's apps giving Instagram's account type"),
}

/** One load of Instagram's account type. It moves when [use] is set; [why] says what reads it. */
internal class AccountSite(
    val type: String,
    val method: String,
    val index: Int,
    val register: Int,
    /** A pool's answer moved into [register], rather than a string loaded there. */
    val pooled: Boolean,
    val use: AccountUse?,
    val why: String,
) {
    override fun toString() = "$type->$method@$index${if (pooled) " pooled" else ""} ${if (use != null) "moves" else "kept"} ($why)"
}

internal class AccountPlan(
    /** The copy's account type. */
    val accountType: String,
    val sites: List<AccountSite>,
) {
    val moves get() = sites.filter { it.use != null }

    fun count(use: AccountUse) = sites.count { it.use == use }

    /** How many loads of each sort, to tell whether the code changed between two looks at it. */
    fun summary(): Map<String, Int> = sites.groupingBy { it.use?.name ?: "kept" }.eachCount().toSortedMap()

    /** Refuses unless the account calls and the tables of Meta's apps were both found. */
    fun requireComplete() {
        AccountUse.entries.firstOrNull { count(it) == 0 }?.let { refuse("found no ${it.what}") }
    }
}

private fun Method.shape() = "$name(${parameterTypes.joinToString("")})$returnType"

private fun Instruction.loadedText(): String? =
    if (opcode == Opcode.CONST_STRING || opcode == Opcode.CONST_STRING_JUMBO) ((this as ReferenceInstruction).reference as StringReference).string
    else null

/** The parameter type [called] takes in its argument register [position], or null for the receiver or the second half of a wide one. */
private fun parameterAt(called: MethodReference, static: Boolean, position: Int): Pair<Int, String>? {
    var register = if (static) 0 else 1
    if (position < register) return null
    called.parameterTypes.map(Any::toString).forEachIndexed { index, parameter ->
        if (register == position) return index to parameter
        register += if (parameter == "J" || parameter == "D") 2 else 1
    }
    return null
}

/** Every read of the value [code] puts in [register] at [at], following it through moves into other registers. */
private fun readsThroughMoves(code: List<Instruction>, at: Int, register: Int, depth: Int = 0): List<Pair<Int, Int>> =
    readers(code, at, register).flatMap { index ->
        val move = code[index]
        if (depth < 4 && move.opcode in MOVES && (move as TwoRegisterInstruction).registerB == register) {
            readsThroughMoves(code, index, move.registerA, depth + 1)
        } else {
            listOf(index to register)
        }
    }

/** The string [register] holds right before [at], loaded or answered by a pool a few instructions back, through moves. */
private fun stringBefore(code: List<Instruction>, at: Int, register: Int, pools: Pools): String? {
    var held = register
    for (back in at - 1 downTo maxOf(0, at - 24)) {
        val instruction = code[back]
        if (!instruction.writes(held)) continue
        if (instruction.opcode in MOVES) {
            held = (instruction as TwoRegisterInstruction).registerB
            continue
        }
        return pools.loadAt(code, back)?.text
    }
    return null
}

/**
 * Whether [code], an enum's static initializer, hands its own constructor Facebook's account type at
 * argument register [position], as each table of Meta's apps does beside Instagram's type.
 */
private fun listsFacebookAt(code: List<Instruction>, owner: String, position: Int, pools: Pools): Boolean = code.indices.any { at ->
    val called = (code[at] as? ReferenceInstruction)?.reference as? MethodReference
    called?.definingClass == owner && called.name == "<init>" &&
        arguments(code[at]).getOrNull(position)?.let { stringBefore(code, at, it, pools) } == FACEBOOK_ACCOUNT_TYPE
}

private fun sortAccountLoad(
    classDef: ClassDef, method: Method, code: List<Instruction>, at: Int, register: Int, pools: Pools,
): Pair<AccountUse?, String> {
    val reads = readsThroughMoves(code, at, register)
    if (reads.isEmpty()) return null to "nothing reads it"
    val table = method.name == "<clinit>" && classDef.superclass == ENUM_CLASS
    val described = reads.map<Pair<Int, Int>, Pair<AccountUse?, String>> { (index, held) ->
        val instruction = code[index]
        val called = (instruction as? ReferenceInstruction)?.reference as? MethodReference
            ?: return@map null to "read by ${instruction.opcode.name}"
        val position = arguments(instruction).indexOf(held)
        val static = instruction.opcode == Opcode.INVOKE_STATIC || instruction.opcode == Opcode.INVOKE_STATIC_RANGE
        val parameter = parameterAt(called, static, position)
        when {
            called.definingClass == ACCOUNT_MANAGER && parameter?.second == TEXT -> AccountUse.ACCOUNT_CALL to "AccountManager.${called.name}"
            called.definingClass == ACCOUNT && called.name == "<init>" && parameter?.first == 1 -> AccountUse.ACCOUNT_CALL to "the type of a new Account"
            table && called.definingClass == classDef.type && called.name == "<init>" && position > 0 &&
                listsFacebookAt(code, classDef.type, position, pools) -> AccountUse.APP_TABLE to "an entry of a table of Meta's apps"
            else -> null to "passed to ${called.definingClass}->${called.name}"
        }
    }
    return described.firstOrNull { it.first != null } ?: described.first()
}

/** Sorts every load of Instagram's account type in the app's code, without changing anything. */
internal fun BytecodePatchContext.planCloneAccounts(clone: String): AccountPlan {
    val pools = Pools(this)
    val sites = mutableListOf<AccountSite>()
    for (classDef in classesLoadingString(INSTAGRAM_ACCOUNT_TYPE)) {
        if (classDef.type.startsWith(EXTENSION_ROOT)) continue
        for (method in classDef.methods) {
            val code = method.implementation?.instructions?.toList() ?: continue
            val pool = isPool(method, code)
            for (at in code.indices) {
                val load = pools.loadAt(code, at) ?: continue
                if (load.text != INSTAGRAM_ACCOUNT_TYPE || pool && !load.pooled) continue
                val (use, why) = sortAccountLoad(classDef, method, code, at, load.register, pools)
                sites += AccountSite(classDef.type, method.shape(), at, load.register, load.pooled, use, why)
            }
        }
    }
    return AccountPlan(cloneAccountType(clone), sites)
}

/**
 * Writes the copy's account type into every load of [plan] that moves. Each is checked against the
 * code first, so a refusal changes nothing.
 */
internal fun BytecodePatchContext.applyCloneAccounts(plan: AccountPlan) {
    val targets = plan.moves.groupBy { it.type }.flatMap { (type, inClass) ->
        val classDef = mutableClassDefBy(type)
        inClass.map { site ->
            val method = classDef.methods.singleOrNull { it.shape() == site.method } ?: refuse("$type has no ${site.method} any more")
            val now = method.implementation?.instructions?.toList()?.getOrNull(site.index)
            val still = now != null && (now as? OneRegisterInstruction)?.registerA == site.register &&
                if (site.pooled) now.opcode == Opcode.MOVE_RESULT_OBJECT else now.loadedText() == INSTAGRAM_ACCOUNT_TYPE
            if (!still) refuse("the code changed under $site")
            method to site
        }
    }
    for ((method, site) in targets) {
        method.replaceInstruction(site.index, BuilderInstruction21c(Opcode.CONST_STRING, site.register, ImmutableStringReference(plan.accountType)))
    }
}

private fun Element.childElements(tag: String): List<Element> =
    (0 until childNodes.length).map { childNodes.item(it) }.filterIsInstance<Element>().filter { it.tagName == tag }

/**
 * The resources the manifest's account authenticators read their account type from, as type/name,
 * each once. Refuses a manifest with no authenticator, or one whose meta-data isn't an app resource.
 */
internal fun manifestAuthenticators(manifest: Document): List<String> {
    val services = manifest.documentElement.getElementsByTagName("service").let { nodes -> (0 until nodes.length).map { nodes.item(it) as Element } }
    val resources = services.flatMap { it.childElements("meta-data") }.filter { it.getAttribute("android:name") == AUTHENTICATOR }.map { data ->
        val reference = data.getAttribute("android:resource")
        val found = APP_RESOURCE.find(reference) ?: refuse("the account authenticator's meta-data names \"$reference\", not one of the app's resources")
        "${found.groupValues[1]}/${found.groupValues[2]}"
    }
    return resources.distinct().ifEmpty { refuse("AndroidManifest.xml declares no account authenticator") }
}

/** Decodes every version of each of [authenticators], which patcher 2.0 would otherwise leave encoded. */
internal fun ResourcePatchContext.decodeAuthenticators(authenticators: List<String>) {
    decode(*authenticators.map { it.split('/', limit = 2).let { (type, name) -> "res/$type*/$name.xml" } }.toTypedArray())
}

/**
 * Every version of each of [authenticators] in [res], the decoded app's res folder, by its path in the
 * decoded app. Refuses one that's missing or doesn't declare Instagram's account type.
 */
internal fun readAuthenticators(res: File, authenticators: List<String>): List<String> {
    val builder = DocumentBuilderFactory.newInstance().newDocumentBuilder()
    return authenticators.flatMap { authenticator ->
        val (type, name) = authenticator.split('/', limit = 2)
        val versions = res.listFiles { dir -> dir.isDirectory && (dir.name == type || dir.name.startsWith("$type-")) }
            .orEmpty().sortedBy { it.name }.map { File(it, "$name.xml") }.filter { it.isFile }
        if (versions.isEmpty()) refuse("the account authenticator @$authenticator wasn't decoded")
        versions.map { file ->
            val path = "res/${file.parentFile.name}/${file.name}"
            val root = runCatching { builder.parse(file).documentElement }.getOrElse { refuse("$path couldn't be read: ${it.message}") }
            val declared = root.getAttribute(ACCOUNT_TYPE_ATTRIBUTE)
            if (root.tagName != "account-authenticator" || declared != INSTAGRAM_ACCOUNT_TYPE) {
                refuse("$path declares the account type \"$declared\", not $INSTAGRAM_ACCOUNT_TYPE")
            }
            path
        }
    }
}

/** Gives [authenticator], which declares Instagram's account type, the copy's. */
internal fun moveAuthenticator(authenticator: Document, clone: String) {
    val root = authenticator.documentElement
    val declared = root.getAttribute(ACCOUNT_TYPE_ATTRIBUTE)
    if (declared != INSTAGRAM_ACCOUNT_TYPE) refuse("an account authenticator declares \"$declared\" now, not $INSTAGRAM_ACCOUNT_TYPE")
    root.setAttribute(ACCOUNT_TYPE_ATTRIBUTE, cloneAccountType(clone))
}
