/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.comment

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.NeutralNativePath
import app.morphe.patches.instagram.download.INSTAGRAM_MEDIA
import app.morphe.patches.instagram.misc.extension.NAMED_USER as USER
import app.morphe.patches.instagram.misc.extension.PatchLogCapture
import app.morphe.patches.instagram.misc.extension.SETTINGS_STATUS
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class CopyCommentHookTest {
    private val public = AccessFlags.PUBLIC.value
    private val giphy = "Lcom/instagram/api/schemas/CommentGiphyMediaInfoIntf;"

    @Test fun renamedNativeModelsResolveOriginalTextAndOnlyTheGuardedRendererChanges() {
        for (salt in listOf("First", "Renamed")) {
            val native = CommentWorld.nativeClasses(salt)
            val patch = PatchContexts.of(native + extension())
            val menu = patch.findCommentMenu()
            val unchangedTypes = native.map { it.type }.filter { it != menu.surface.renderer.definingClass }
            val unchanged = CommentWorld.snapshot(patch, unchangedTypes)
            assertEquals("original$salt", menu.text.name)
            assertEquals(0x7f080123, menu.icon)
            assertEquals(0x7f130456, menu.label)
            assertEquals("#1114: the row's icon and its drawable id", listOf("icon", "id"),
                listOfNotNull(menu.surface.icon?.labelField?.name, menu.surface.icon?.idField?.name))
            patch.applyCommentMenu(menu)
            assertWiring(patch, menu)
            assertEquals("stock model, builder and dismissal methods stay intact", unchanged, CommentWorld.snapshot(patch, unchangedTypes))
        }
    }

    /** 459's v7a build merges the stock callback with others; it dismisses for every tag but the one it compares. */
    @Test fun aMergedCallbackThatDismissesForTheStockRowsTagIsAccepted() {
        val native = CommentWorld.nativeClasses("First", mergedTagKept = 2)
        val patch = PatchContexts.of(native + extension())
        val menu = patch.findCommentMenu()
        patch.applyCommentMenu(menu)
        assertWiring(patch, menu)
    }

    @Test fun missingAmbiguousPrivateOrChangedBoundariesRefuseBeforeAnyMutation() {
        val valid = CommentWorld.nativeClasses("First")
        val select = valid.single { it.type.endsWith("Controller;") }
        val cases = mapOf(
            "missing selector" to valid.filter { it != select },
            "ambiguous selector" to valid + CommentWorld.clazz("Ltest/Duplicate;", methods = listOf(CommentWorld.method("Ltest/Duplicate;",
                "other", listOf(STRING, STRING, "F", "Z"), "V", 5, public, "const-string v0, \"$COMMENT_SELECT\"\nreturn-void"))),
            "parser changed" to CommentWorld.nativeClasses("First", textKey = "text_translation"),
            "private text" to CommentWorld.nativeClasses("First", textFlags = AccessFlags.PRIVATE.value),
            "private row constructor" to CommentWorld.nativeClasses("First", rowFlags = AccessFlags.PRIVATE.value),
            "final native row" to CommentWorld.nativeClasses("First", rowTypeFlags = public or AccessFlags.FINAL.value),
            "private resource wrapper" to CommentWorld.nativeClasses("First", labelFlags = AccessFlags.PRIVATE.value),
            "private style base" to CommentWorld.nativeClasses("First", styleTypeFlags = AccessFlags.ABSTRACT.value),
            "non-dismissing callback" to CommentWorld.nativeClasses("First", dismiss = 0),
            // The stock rows are made with tag 0, which this merged callback keeps open.
            "merged callback keeping the stock tag open" to CommentWorld.nativeClasses("First", mergedTagKept = 0),
            "missing popup guards" to CommentWorld.nativeClasses("First", guards = false),
            // The selected comment's register is counted back from the list, so a wide value between them moves it.
            "wide renderer parameter" to CommentWorld.nativeClasses("First", wideState = true),
            "missing bridge" to valid + extension().filter { it.type != COMMENT_NATIVE },
            // One keeping no raw comment, whose copy the patch can't wrap.
            "instance copy" to CommentWorld.nativeClasses("First", keepsRaw = false, copyFlags = public),
        )
        for ((case, native) in cases) {
            val classes = if (native.any { it.type == COPY_ROW }) native else native + extension()
            // Missing-bridge case deliberately omits it, rather than restoring the valid extension.
            val actual = if (case == "missing bridge") native else classes
            val patch = PatchContexts.of(actual)
            val before = CommentWorld.snapshot(patch, actual.map { it.type })
            val failure = runCatching { patch.applyCommentMenu(patch.findCommentMenu()) }.exceptionOrNull()
            assertTrue("$case: $failure", failure?.message?.startsWith("Copy comment: ") == true)
            assertEquals(case, before, CommentWorld.snapshot(patch, actual.map { it.type }))
        }
    }

    /** 455's selected comment keeps no raw comment; Copy reads only its text, so it goes in as before. */
    @Test fun aSelectedCommentKeepingNoRawCommentStillCopiesItsText() {
        val native = CommentWorld.nativeClasses("Flat", keepsRaw = false)
        val patch = PatchContexts.of(native + extension())
        val menu = patch.findCommentMenu()
        assertNotNull("the patch keeps the raw comment", menu.surface.keeping)
        assertEquals("originalFlat", menu.text.name)
        patch.applyCommentMenu(menu)
        assertWiring(patch, menu)
    }

    @Test fun wideWriteToTheOriginalParametersHighHalfRefusesBeforeMutation() {
        refusesFlow(CommentWorld.nativeClasses("Wide", constructorFlow = "wide"))
    }

    @Test fun branchCannotBypassTheConstructorOriginalAlias() {
        refusesFlow(CommentWorld.nativeClasses("Branch", constructorFlow = "branch"))
    }

    @Test fun branchCannotEnterTheConverterAfterTheOriginalRead() {
        refusesFlow(CommentWorld.nativeClasses("Entry", converterFlow = "branch"))
    }

    @Test fun exceptionHandlerCannotBypassTheConverterOriginalRead() {
        refusesFlow(CommentWorld.nativeClasses("Handler", converterFlow = "handler"))
    }

    @Test fun validObjectAliasesAndConvergingBranchesKeepTheOriginalText() {
        val patch = PatchContexts.of(CommentWorld.nativeClasses("Alias", constructorFlow = "joined", converterFlow = "alias") + extension())
        val menu = patch.findCommentMenu()
        assertEquals("originalAlias", menu.text.name)
        patch.applyCommentMenu(menu)
        assertWiring(patch, menu)
    }

    @Test fun parsedGetterCannotReplaceItsReturnAfterLoadingThePlainField() {
        refusesFlow(CommentWorld.nativeClasses("GetterReturn", getterFlow = "overwrite"))
    }

    @Test fun parsedGetterCannotSubstituteItsReturnOnABranch() {
        refusesFlow(CommentWorld.nativeClasses("GetterBranch", getterFlow = "branch"))
    }

    @Test fun parsedGetterMustReadTheOriginalReceiver() {
        refusesFlow(CommentWorld.nativeClasses("GetterReceiver", getterFlow = "receiver"))
    }

    @Test fun aNearbyOriginalKeyCannotAuthorizeAReadOfTranslation() {
        refusesFlow(CommentWorld.nativeClasses("NearbyKey", parserFlow = "nearby-translation"))
    }

    @Test fun nativeEqualsDiscriminatorAndReturnedObjectAliasesStaySupported() {
        for (flow in listOf("return-alias", "return-joined", "early-null")) {
            val patch = PatchContexts.of(CommentWorld.nativeClasses("NativeParser", parserFlow = "equals", converterFlow = flow) + extension())
            val menu = patch.findCommentMenu()
            assertEquals("originalNativeParser", menu.text.name)
            patch.applyCommentMenu(menu)
            assertWiring(patch, menu)
        }
    }

    @Test fun aDiscriminatorCannotCompareTheTranslationKeyInstead() {
        refusesFlow(CommentWorld.nativeClasses("WrongKey", parserFlow = "equals-translation"))
    }

    @Test fun comparingAnotherValueToTextCannotEstablishTheCurrentFieldName() {
        refusesFlow(CommentWorld.nativeClasses("ValueCompared", parserFlow = "equals-value"))
    }

    @Test fun nativeReaderBoundariesMustReturnTheirReadFromTheSameReceiverAndAdvanceExactlyOnce() {
        for (flow in listOf("helper-wrong-receiver", "helper-overwrite", "helper-no-advance",
                "helper-extra-advance", "helper-advance-before-name", "helper-bypass", "advance-after-key")) {
            refusesFlow(CommentWorld.nativeClasses("ReaderBoundary", parserFlow = flow))
        }
    }

    @Test fun aBranchCannotBypassTheOriginalKeyDiscriminator() {
        refusesFlow(CommentWorld.nativeClasses("KeyBypass", parserFlow = "equals-bypass"))
    }

    @Test fun anOverwrittenEqualityResultCannotAuthorizeOriginalText() {
        refusesFlow(CommentWorld.nativeClasses("KeyResult", parserFlow = "equals-result"))
    }

    @Test fun anOriginalObjectCannotBeDiscardedForATranslatedObject() {
        refusesFlow(CommentWorld.nativeClasses("Discarded", converterFlow = "discard"))
    }

    @Test fun everyReturnedObjectMustCarryTheVerifiedOriginalText() {
        refusesFlow(CommentWorld.nativeClasses("OtherReturn", converterFlow = "other-return"))
    }

    @Test fun aReturnedObjectCannotBypassInitialization() {
        refusesFlow(CommentWorld.nativeClasses("Uninitialized", converterFlow = "uninitialized"))
    }

    @Test fun anOverwriteCannotReplaceTheVerifiedReturnedObject() {
        refusesFlow(CommentWorld.nativeClasses("ObjectOverwrite", converterFlow = "return-overwrite"))
    }

    @Test fun aConstructorExceptionCannotReturnAnUninitializedObject() {
        refusesFlow(CommentWorld.nativeClasses("InitHandler", converterFlow = "return-handler"))
    }

    private fun refusesFlow(native: List<ClassDef>) {
        val classes = native + extension()
        val patch = PatchContexts.of(classes)
        val before = CommentWorld.snapshot(patch, classes.map { it.type })
        val failure = runCatching { patch.applyCommentMenu(patch.findCommentMenu()) }.exceptionOrNull()
        assertTrue("unsafe original-text flow: $failure", failure?.message?.startsWith("Copy comment: ") == true)
        assertEquals("unsafe flow refuses before mutation", before, CommentWorld.snapshot(patch, classes.map { it.type }))
    }

    @Test fun everyDeclaredFixtureSuppliesTheParserModelRendererAndStockDismissal() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        for (version in versions) for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
            builds(bundle, bundle.name)
            checked += version
        }
        assertEquals("declared build has no fixture", versions, checked)
    }

    /**
     * What scripts/injected-mutation-contracts.txt picks the share sheet's builder by, on every declared
     * build: the one instance ()DirectShareSheetFragment method holding fragmentBuilder and
     * direct_forwarding_sheet, a string pool's answer counted (098 and 100 ask one for the sheet's name),
     * is the builder the patch hooks, the one making the sheet.
     */
    @Test
    fun theBuilderRulePicksTheHookedBuilderAlone() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } }
        assertTrue("no declared build has a fixture", bundles.isNotEmpty())
        for (bundle in bundles) {
            val holders = FixtureDex.classesHolding(bundle, "fragmentBuilder")
            val context = PatchContexts.of(FixtureDex.withStringPools(bundle, holders))
            val shaped = holders.flatMap { type ->
                type.methods.filter { method ->
                    !AccessFlags.STATIC.isSet(method.accessFlags) && method.parameterTypes.isEmpty() &&
                        method.returnType == SHARE_SHEET_FRAGMENT
                }
            }
            val picked = shaped.filter { context.loadsString(it, "fragmentBuilder") && context.loadsString(it, "direct_forwarding_sheet") }
            val makers = shaped.filter { method ->
                method.code().any { it.call()?.let { call -> call.name == "<init>" && call.definingClass == SHARE_SHEET_FRAGMENT } == true }
            }
            assertEquals("${bundle.name}: the builder's rule", makers.map { "${it.definingClass}->${it.name}" },
                picked.map { "${it.definingClass}->${it.name}" })
            assertEquals("${bundle.name}: one builder", 1, picked.size)
        }
    }

    @Test
    fun eachOtherBuildCopiesTheCommentToo() {
        for (base in Fixtures.otherBuilds()) builds(base, base.parentFile.name)
    }

    private fun builds(bundle: File, label: String) {
        val USER = FixtureDex.models(bundle).user
        val anchors = (FixtureDex.classesHolding(bundle, COMMENT_SELECT) +
            FixtureDex.classesHolding(bundle, JSON_ROOT_FIELD) +
            FixtureDex.classesHolding(bundle, "CopyText") + FixtureDex.classesHolding(bundle, COMMENT_LEGACY))
            .distinctBy { it.type }
        val selects = anchors.flatMap { it.methods }.filter { COMMENT_SELECT in it.strings() &&
            it.parameters() == listOf(STRING, STRING, "F", "Z") && it.returnType == "V" }
        assertEquals("fixture selector count", 1, selects.size)
        val select = selects.single()
        val selected = selectionType(select)
        val model = FixtureDex.classes(bundle, setOf(selected)).getValue(selected)
        val interfaces = FixtureDex.classes(bundle, model.fields.map { it.type }.toSet()).values
        // The raw comment is a field of the selected comment, or on 455 only what its conversion is handed.
        val makers = FixtureDex.classesCreating(bundle, setOf(selected))
        val handed = makers.flatMap { it.methods }.filter { it.returnType == selected }.flatMap { it.parameters() }.toSet()
        val raws = (interfaces + FixtureDex.classes(bundle, handed - interfaces.map { it.type }.toSet()).values).filter { type ->
            type.methods.any { it.parameterTypes.isEmpty() && it.returnType == giphy } && AccessFlags.INTERFACE.isSet(type.accessFlags)
        }
        assertEquals("fixture raw interfaces: ${raws.map { it.type }}", 1, raws.size)
        val raw = raws.single().type
        val parts = mutableListOf<ClassDef>()
        val parents = mutableMapOf<String, String>()
        FixtureDex.forEach(bundle) { dex ->
            dex.classes.forEach { type ->
                type.superclass?.let { parents[type.type] = it }
                if (raw in type.interfaces || type.methods.any { method ->
                        method.returnType == selected || method.parameters().let {
                            it.size == 5 && it[1] == selected && it[3] == LIST && it[4] == "F"
                        }
                    }) parts += ImmutableClassDef.of(type)
            }
        }
        // The tree class's superclasses up to Pando's tree: four of them on 458 (LX/01QW; on 386421780).
        fun chain(type: ClassDef) = generateSequence(type.superclass) { parents[it] }.take(16).toList()
        val values = parts.filter { raw in it.interfaces && "Lcom/facebook/pando/TreeJNI;" !in chain(it) }.map { it.type }.toSet()
        FixtureDex.forEach(bundle) { dex ->
            dex.classes.forEach { type ->
                if (type.methods.any { method -> method.name == "unsafeParseFromJson" && "text" in method.strings() &&
                    method.code().any { it.call()?.let { call -> call.name == "<init>" && call.definingClass in values } == true } }) {
                    parts += ImmutableClassDef.of(type)
                }
            }
        }
        // #1244: the share sheet, which reads its pre-fill, and every class that makes one, its builder among them.
        val sheet = FixtureDex.classesHolding(bundle, PREFILL_NAME) + FixtureDex.classesCreating(bundle, setOf(SHARE_SHEET_FRAGMENT))
        val core = (anchors + model + interfaces + raws + makers + parts + sheet).distinctBy { it.type }
        val dependencies = core.mapNotNull { it.superclass }.toMutableSet()
        parts.filter { raw in it.interfaces }.forEach { dependencies += chain(it) }
        for (type in core) for (method in type.methods) for (instruction in method.code()) {
            when (val reference = instruction.reference()) {
                is MethodReference -> {
                    dependencies += reference.definingClass
                    dependencies += reference.returnType
                    dependencies += reference.parameters()
                }
                is FieldReference -> { dependencies += reference.definingClass; dependencies += reference.type }
                is TypeReference -> dependencies += reference.type
            }
        }
        // The JSON input's subclasses: 459's base parser tells the current-token accessors apart (LX/08Yi; on 386513489).
        val inputs = core.flatMap { it.methods }.filter { it.name == "unsafeParseFromJson" }.mapNotNull { it.parameters().singleOrNull() }.toSet()
        val bases = mutableListOf<ClassDef>()
        FixtureDex.forEach(bundle) { dex -> dex.classes.forEach { if (it.superclass in inputs) bases += ImmutableClassDef.of(it) } }
        val loaded = (core + bases + FixtureDex.classes(bundle, dependencies).values).distinctBy { it.type }
        val classes = (loaded + FixtureDex.classes(bundle, CommentWorld.rowConversionTypes(loaded) - loaded.map { it.type }.toSet()).values)
            .distinctBy { it.type }
        val patch = PatchContexts.of(classes + extension())
        val legacy = classes.filter { type -> type.methods.any { COMMENT_LEGACY in it.strings() } }.map { it.type }
        assertTrue("fixture lost the separate legacy surface", legacy.isNotEmpty())
        val unchanged = CommentWorld.snapshot(patch, legacy)
        val menu = patch.findCommentMenu()
        val renderer = patch.mutableClassDefBy(menu.surface.renderer.definingClass).methods.single { it.matches(menu.surface.renderer) }
        val original = NeutralNativePath(renderer)
        // #35: who wrote the comment, read through the raw comment like Save comment photo's
        // name is, and the renderer's one getString on a row's label.
        val author = menu.author ?: error("${label}: Copy username's boundaries weren't found")
        assertNotNull("$label: Items in the comment menu reads a row's icon (#1114)", menu.surface.icon)
        assertEquals(menu.surface.raw, author.user.definingClass)
        assertEquals(USER, author.user.returnType)
        // 457 reads the label in the renderer's row helper (LX/0hPd;->A01 on 386314341).
        val holder = patch.mutableClassDefBy(author.labelIn.definingClass).methods.single { it.matches(author.labelIn) }
        val inRenderer = holder.matches(menu.surface.renderer)
        val stockLabel = labelSite(holder, author.label)
        assertEquals(GET_STRING, holder.code()[stockLabel.at + 2].call().toString())
        assertEquals("$label: the patch keeps the raw comment", model.fields.none { it.type == raw }, menu.surface.keeping != null)
        copyCommentPatch.execute(patch)
        assertWiring(patch, menu)
        CommentWorld.assertKeptRaw(patch, menu.surface, classes, label)
        // #1243: Save comment reads the comment's id, post and time through the raw comment it keeps.
        val facts = menu.facts ?: error("$label: Save comment's reads weren't found")
        assertEquals(setOf("id", "mediaId", "posted"), facts.getters.keys)
        for ((stub, getter) in facts.getters) {
            assertEquals("$label: $stub is the raw comment's", menu.surface.raw, getter.definingClass)
            val body = patch.mutableClassDefBy(SAVED_COMMENT_NATIVE).methods.single { it.name == stub }.code()
            assertTrue("$label: $stub reads the raw comment", body.any { it.field()?.toString() == menu.surface.rawField.toString() })
            assertTrue("$label: $stub calls $getter", body.any { it.call()?.toString() == getter.toString() })
        }
        assertEquals("${label}: Copy's status", 1, status(patch, "commentCopy"))
        assertEquals("${label}: Copy username's status", 1, status(patch, COMMENT_AUTHOR_STATUS))
        assertNotNull("${label}: Send in a chat's boundaries weren't found", menu.send)
        assertEquals("${label}: Send in a chat's status", 1, status(patch, COMMENT_SEND_STATUS))
        assertSendWiring(patch, menu, label)
        val hook = renderer.code().indexOfFirst { it.call()?.toString() == COMMENT_HOOK }
        val labelAt = holder.code().indexOfFirst { it.call()?.toString() == AUTHOR_LABEL }
        assertEquals("one label read goes through Copy username", 1, holder.code().count { it.call()?.toString() == AUTHOR_LABEL })
        assertEquals("the label read keeps its place", Opcode.IGET, holder.code()[labelAt - 1].opcode)
        assertEquals(author.label.idField.toString(), holder.code()[labelAt - 1].field().toString())
        assertEquals(Opcode.MOVE_RESULT_OBJECT, holder.code()[labelAt + 1].opcode)
        assertEquals("the call keeps the row's context and id, and adds the row",
            holder.code()[labelAt].arguments(), listOf(stockLabel.context, stockLabel.id, stockLabel.row))
        assertTrue("no row label is read past Copy username", holder.code().none { it.call()?.toString() == GET_STRING &&
            holder.code().getOrNull(holder.code().indexOf(it) - 1)?.field()?.toString() == author.label.idField.toString() })
        val reader = patch.mutableClassDefBy(AUTHOR_NATIVE).methods.single { it.name == "author" }.code()
        assertTrue(reader.any { it.field()?.toString() == menu.surface.rawField.toString() })
        assertTrue(reader.any { it.call()?.toString() == author.user.toString() })
        assertEquals(menu.surface.rowConstructor.definingClass, patch.mutableClassDefBy(AUTHOR_ROW).superclass)
        val username = patch.mutableClassDefBy(INSTAGRAM_MEDIA).methods.single { it.name == "username" }.code()
        assertTrue("User's username bridge is written", username.any { it.call()?.definingClass == USER })
        // Send in a chat's renderer hand-over is its first instruction (#1244).
        original.assertPreserved(label, renderer, (hook - 3..hook + 1).toSet() + 0, if (inRenderer) setOf(labelAt) else emptySet())
        assertEquals("legacy surface must not be reported as patched", unchanged, CommentWorld.snapshot(patch, legacy))
    }

    private fun assertWiring(patch: BytecodePatchContext, menu: CommentMenu) {
        val renderer = patch.mutableClassDefBy(menu.surface.renderer.definingClass).methods.single { it.matches(menu.surface.renderer) }
        assertEquals(1, renderer.code().count { it.call()?.toString() == COMMENT_HOOK })
        val callAt = renderer.code().indexOfFirst { it.call()?.toString() == COMMENT_HOOK }
        assertTrue("hook must follow the popup guards", renderer.code().take(callAt).count { it.opcode == Opcode.IF_NEZ } >= 2)
        assertEquals(Opcode.MOVE_RESULT_OBJECT, renderer.code()[callAt + 1].opcode)
        assertEquals(menu.surface.rowConstructor.definingClass, patch.mutableClassDefBy(COPY_ROW).superclass)
        val bridge = patch.mutableClassDefBy(COMMENT_NATIVE).methods.single { it.name == "originalText" }
        assertTrue(bridge.code().any { it.field()?.toString() == menu.text.toString() })
        assertEquals("separate unsupported/text returns avoid an ART object merge", 2,
            bridge.code().count { it.opcode == Opcode.RETURN_OBJECT })
        val factory = patch.mutableClassDefBy(COMMENT_NATIVE).methods.single { it.name == "newRow" }
        assertTrue(factory.code().any { it.field()?.toString() == menu.surface.style.toString() })
        // #1114: the row's icon, read through the shared hook's class whenever the build has it.
        val icon = patch.mutableClassDefBy(COMMENT_ACTIONS).methods.single { it.name == "icon" }.code()
        menu.surface.icon?.let { read ->
            assertEquals(listOf(read.labelField.toString(), read.idField.toString()), icon.mapNotNull { it.field()?.toString() })
            assertTrue(icon.any { (it.reference() as? TypeReference)?.type == menu.surface.rowConstructor.definingClass })
        }
        assertTrue(factory.code().any { it.call()?.toString() == menu.surface.labelConstructor.toString() })
        assertTrue(factory.code().any { (it.reference() as? TypeReference)?.type == COPY_ROW })
    }

    /**
     * #1244: the renderer hands itself over first thing, the sheet's builder hands the arguments over
     * right after the sheet gets them, and the sheet's pre-fill passes through on its way to the box.
     */
    private fun assertSendWiring(patch: BytecodePatchContext, menu: CommentMenu, label: String) {
        val send = menu.send ?: return
        val renderer = patch.mutableClassDefBy(menu.surface.renderer.definingClass).methods.single { it.matches(menu.surface.renderer) }
        assertEquals("$label: the renderer hands itself over first", SEND_MENU, renderer.code()[0].call().toString())
        assertEquals(1, renderer.code().count { it.call()?.toString() == SEND_MENU })
        val builder = patch.mutableClassDefBy(send.builder.definingClass).methods.single { it.matches(send.builder) }.code()
        assertEquals(1, builder.count { it.call()?.toString() == SEND_SHEET })
        val sheetAt = builder.indexOfFirst { it.call()?.toString() == SEND_SHEET }
        assertEquals("$label: right after setArguments", "Landroidx/fragment/app/Fragment;->setArguments(Landroid/os/Bundle;)V",
            builder[sheetAt - 1].call().toString())
        assertEquals("$label: with the arguments the sheet got", listOf(builder[sheetAt - 1].arguments()[1]), builder[sheetAt].arguments())
        val fragment = patch.mutableClassDefBy(send.prefillIn.definingClass).methods.single { it.matches(send.prefillIn) }.code()
        assertEquals(1, fragment.count { it.call()?.toString() == SEND_PREFILL })
        val fillAt = fragment.indexOfFirst { it.call()?.toString() == SEND_PREFILL }
        assertEquals(Opcode.IGET_OBJECT, fragment[fillAt - 1].opcode)
        assertEquals(SHARE_SHEET_FRAGMENT, fragment[fillAt - 1].field()?.definingClass)
        assertEquals(Opcode.MOVE_RESULT_OBJECT, fragment[fillAt + 1].opcode)
        assertEquals("the text goes back where it was read", fragment[fillAt].arguments(),
            listOf((fragment[fillAt + 1] as com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction).registerA))
        assertEquals(PREFILL_NAME, (fragment[fillAt + 2].reference() as StringReference).string)
        val share = patch.mutableClassDefBy(SEND_NATIVE).methods.single { it.name == "share" }.code()
        assertTrue("$label: the menu's own Share", share.any { it.call()?.toString() == send.dispatch.toString() })
        assertTrue(share.any { it.field()?.toString() == send.share.toString() })
        assertTrue(share.any { it.field()?.toString() == send.rendererModel.toString() })
        val id = patch.mutableClassDefBy(SEND_NATIVE).methods.single { it.name == "id" }.code()
        assertTrue("$label: the raw comment's id", id.any { it.call()?.toString() == send.id.toString() })
    }

    /**
     * #35: Copy username gets its own status, so a build whose username boundaries can't be told
     * keeps Copy and its switch, says why, and doesn't offer a username switch that does nothing.
     */
    @Test fun aBuildWithoutCopyUsernameStampsOnlyCopysStatus() {
        val patch = PatchContexts.of(CommentWorld.nativeClasses("First") + extension().filter { it.type != AUTHOR_ROW })
        val renderer = patch.findCommentMenu().surface.renderer
        val warnings = PatchLogCapture.notes { copyCommentPatch.execute(patch) }

        // The stand-ins' own author boundaries can't be told either, so the warning has to name the
        // row this build leaves out, or the case would pass without it.
        assertTrue(warnings.toString(), warnings.any {
            it.contains("missing extension boundary $AUTHOR_ROW") && it.endsWith("Copy comment goes in without Copy username.")
        })
        assertEquals(1, status(patch, "commentCopy"))
        assertEquals(0, status(patch, COMMENT_AUTHOR_STATUS))
        assertEquals("no label read goes through Copy username", 0, patch.mutableClassDefBy(renderer.definingClass).methods
            .single { it.matches(renderer) }.code().count { it.call()?.toString() == AUTHOR_LABEL })
    }

    /** What a SettingsStatus method answers: 1 once the patch switches it on, 0 as shipped. */
    private fun status(patch: BytecodePatchContext, name: String): Int =
        (patch.classDefByOrNull(SETTINGS_STATUS)!!.methods.single { it.name == name }
            .implementation!!.instructions.first() as NarrowLiteralInstruction).narrowLiteral

    private fun extension() = listOf(COMMENT_NATIVE, COPY_ROW, COMMENT_COPY, COMMENT_ACTIONS,
        AUTHOR_NATIVE, AUTHOR_ROW, COMMENT_AUTHOR, INSTAGRAM_MEDIA, SAVED_COMMENT_NATIVE, SETTINGS_STATUS, COMMENT_SEND, SEND_NATIVE).map(ExtensionDex::classDef)
}
