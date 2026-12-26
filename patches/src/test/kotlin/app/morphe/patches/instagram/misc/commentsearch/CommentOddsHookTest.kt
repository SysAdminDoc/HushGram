/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.commentsearch

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.feed.comments.COMMENT_LIST_VIEW_MODEL
import app.morphe.patches.instagram.misc.extension.modelMedia
import app.morphe.patches.instagram.misc.extension.modelMediaCache
import app.morphe.patches.instagram.misc.extension.modelUser
import app.morphe.patches.instagram.misc.extension.originalName
import app.morphe.patches.instagram.misc.theme.COMMENTS_SCREEN_PREFIX
import app.morphe.patches.instagram.misc.theme.findCommentsScreens
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Giveaway odds (#1053): on every build, the find names the comment's writer and post getters on
 * the comment's interface, the account's id getter, the getSession() every comments screen
 * inherits, the session's account id, the posts cache's accessor and its read of one post, and the
 * post's comment count, and the extension's four reads call exactly those. Nothing is added to
 * Instagram's own code but the count getter a build that holds the count in a holder needs.
 */
class CommentOddsHookTest {
    @Test
    fun theStubsAreInTheExtension() {
        val declared = ExtensionDex.classDef(COMMENT_ODDS_NATIVE).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }.toSet()
        val wanted = setOf(
            "author(Ljava/lang/Object;)Ljava/lang/String;",
            "post(Ljava/lang/Object;)Ljava/lang/String;",
            "viewer(Ljava/lang/Object;)Ljava/lang/String;",
            "comments(Ljava/lang/Object;Ljava/lang/String;)Ljava/lang/Integer;",
        )
        assertTrue("$COMMENT_ODDS_NATIVE lacks ${wanted - declared}", declared.containsAll(wanted))
    }

    @Test
    fun eachDeclaredBuildFindsTheOdds() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        var checked = 0
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                odds(bundle, bundle.name)
                checked++
            }
        }
        assertTrue("no fixture of a declared build", checked > 0)
    }

    @Test
    fun eachOtherBuildFindsTheOdds() {
        var checked = 0
        for (apk in Fixtures.otherBuilds()) {
            odds(apk, apk.parentFile.name)
            checked++
        }
        assertEquals("other builds of ${Fixtures.VERSION}", Fixtures.OTHER_BUILDS, checked)
    }

    private fun odds(bundle: File, label: String) {
        val context = PatchContexts.of(oddsClasses(bundle))
        val screens = findCommentsScreens()
        val sort = findCommentSort()
        val sites = findCommentOdds(sort, screens)

        assertEquals("$label: the writer, on the comment", sort.comment to modelUser, sites.author.definingClass to sites.author.returnType)
        assertEquals("$label: the post id, on the comment", sort.comment to STRING, sites.post.definingClass to sites.post.returnType)
        assertEquals("$label: the account's id", modelUser to STRING, sites.userId.definingClass to sites.userId.returnType)
        assertEquals("$label: the screens' session", "getSession" to USER_SESSION, sites.session.name to sites.session.returnType)
        assertEquals("$label: the signed-in account", "$USER_SESSION->getUserId()$STRING", sites.viewer.toString())
        assertEquals("$label: the posts cache for a session", "$modelMediaCache:$USER_SESSION:$modelMediaCache",
            "${sites.cache.definingClass}:${sites.cache.parameterTypes.joinToString("")}:${sites.cache.returnType}")
        assertEquals("$label: a post by id", "$modelMediaCache:$STRING:$modelMedia",
            "${sites.lookup.definingClass}:${sites.lookup.parameterTypes.joinToString("")}:${sites.lookup.returnType}")
        assertEquals("$label: the post's comment count", modelMedia to INTEGER, sites.count.definingClass to sites.count.returnType)
        for (screen in screens) {
            assertTrue("$label: $screen inherits ${sites.session.definingClass}", sites.session.definingClass in chain(context, screen))
        }
        assertTrue("$label: the count getter is on the post", context.mutableClassDefBy(modelMedia).methods.any {
            it.name == sites.count.name && it.parameterTypes.isEmpty() && it.returnType == INTEGER && AccessFlags.PUBLIC.isSet(it.accessFlags)
        })

        applyCommentOdds(sites)

        val native = context.mutableClassDefBy(COMMENT_ODDS_NATIVE)
        fun calls(stub: String) = native.methods.single { it.name == stub }.implementation!!.instructions
            .filter { it.opcode.name.startsWith("invoke") }
            .map { it.opcode to ((it as ReferenceInstruction).reference as MethodReference).toString() }
        assertEquals("$label: author", listOf(Opcode.INVOKE_INTERFACE to "${sites.author}", Opcode.INVOKE_VIRTUAL to "${sites.userId}"), calls("author"))
        assertEquals("$label: post", listOf(Opcode.INVOKE_INTERFACE to "${sites.post}"), calls("post"))
        assertEquals("$label: viewer", listOf(Opcode.INVOKE_VIRTUAL to "${sites.session}", Opcode.INVOKE_VIRTUAL to "${sites.viewer}"), calls("viewer"))
        assertEquals(
            "$label: comments",
            listOf(
                Opcode.INVOKE_VIRTUAL to "${sites.session}", Opcode.INVOKE_STATIC to "${sites.cache}",
                Opcode.INVOKE_VIRTUAL to "${sites.lookup}", Opcode.INVOKE_VIRTUAL to "${sites.count}",
            ),
            calls("comments"),
        )
        assertTrue("$label: the post getter reads $COMMENT_POST_FIELD", treeReads(context, sort.tree, sites.post.name, COMMENT_POST_FIELD.hashCode()))
    }

    /** Whether [tree]'s getter [name] loads [hash], the server name's hash it reads the field by. */
    private fun treeReads(context: BytecodePatchContext, tree: String, name: String, hash: Int) =
        context.mutableClassDefBy(tree).methods.filter { it.name == name && it.parameterTypes.isEmpty() }.any { method ->
            method.implementation?.instructions?.any {
                (it as? NarrowLiteralInstruction)?.narrowLiteral == hash
            } == true
        }

    /** [type] and its superclasses that the context holds. */
    private fun chain(context: BytecodePatchContext, type: String): List<String> {
        val chain = mutableListOf<String>()
        var at: String? = type
        while (at != null && at !in chain) {
            val classDef = context.classDefByOrNull(at) ?: break
            chain += at
            at = classDef.superclass
        }
        return chain
    }

    /**
     * What Sort comments by likes reads, the comments screens with their superclasses, the session
     * class, and the extension's classes the two finds check. The models come with the slice.
     */
    private fun oddsClasses(bundle: File): List<ClassDef> {
        val holders = FixtureDex.classesLoading(bundle, COMMENT_ROW_MARK)
        val builder = holders.flatMap { it.methods }.single { method ->
            AccessFlags.STATIC.isSet(method.accessFlags) && method.parameterTypes.firstOrNull()?.toString() == USER_SESSION &&
                method.parameterTypes.size >= 2 && method.holds(COMMENT_ROW_MARK)
        }
        val comment = builder.parameterTypes[1].toString()
        val implementers = mutableSetOf<String>()
        val screens = mutableSetOf<String>()
        FixtureDex.forEach(bundle) { dex ->
            for (classDef in dex.classes) {
                if (comment in classDef.interfaces) implementers += classDef.type
                if (classDef.originalName()?.startsWith(COMMENTS_SCREEN_PREFIX) == true) screens += classDef.type
            }
        }
        val named = FixtureDex.classes(bundle, setOf(comment, builder.returnType, COMMENT_ROW_MODELS, COMMENT_LIST_VIEW_MODEL, USER_SESSION))
        val classes = (holders + named.values).associateByTo(LinkedHashMap()) { it.type }
        var wanted = implementers + screens + setOfNotNull(named[builder.returnType]?.superclass)
        while (wanted.isNotEmpty()) {
            val found = FixtureDex.classes(bundle, wanted - classes.keys)
            found.values.forEach { classes[it.type] = it }
            wanted = found.values.mapNotNull { it.superclass }.filter { it !in classes && it.startsWith("L") && it != OBJECT }.toSet()
        }
        return FixtureDex.withStringPools(bundle, classes.values) +
            listOf(COMMENT_SORT, COMMENT_SORT_NATIVE, COMMENT_ODDS_NATIVE).map { ExtensionDex.classDef(it) }
    }

    private fun Method.holds(string: String) = implementation?.instructions?.any {
        ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == string
    } == true

    private companion object {
        const val USER_SESSION = "Lcom/instagram/common/session/UserSession;"
        const val STRING = "Ljava/lang/String;"
        const val INTEGER = "Ljava/lang/Integer;"
        const val OBJECT = "Ljava/lang/Object;"
    }
}
