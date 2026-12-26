/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.direct.mediawalk

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.NeutralNativePath
import app.morphe.patches.instagram.misc.extension.NAMED_MEDIA as MEDIA
import app.morphe.patches.instagram.direct.reels.MESSAGE_ID
import app.morphe.patches.instagram.direct.reels.THREAD_KEY
import app.morphe.patches.instagram.download.mediaIdGetter
import app.morphe.patches.instagram.feed.carousel.REBOUND_VIEW_PAGER
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction10x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11n
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction12x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction22c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction35c
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableTypeReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import app.morphe.patches.instagram.misc.extension.NAMED_MEDIA_CACHE as MEDIA_CACHE

/**
 * Swipe through a chat's photos and posts (#350): the viewer's opener takes the chat's pages from the
 * extension first thing, its pager goes through the extension as it's readied, the drag delegate asks
 * the extension before a swipe starts a dismiss, and each stub reaches what Instagram's own code does.
 */
class ChatMediaWalkHookTest {
    @Test
    fun theHooksAreInTheExtension() {
        val declared = ExtensionDex.classDef(MEDIA_WALK).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "$MEDIA_WALK->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (hook in listOf(WALK_OPEN, WALK_START, WALK_PAGER, WALK_HOLD, WALK_TAP)) assertTrue("$hook is not in the extension: $declared", hook in declared)
    }

    @Test
    fun aBuildThePatchCantReadFailsBeforeAnythingChanges() {
        val refused = assertThrows(PatchException::class.java) { PatchContexts.of(listOf(ExtensionDex.classDef(MEDIA_WALK))).findMediaWalk() }
        assertTrue(refused.message, refused.message!!.contains(MEDIA_VIEWER))
    }

    @Test
    fun eachDeclaredBuildHooksTheOpenerThePagerAndTheDrag() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                hooks(bundle, bundle.name)
                checked += version
            }
        }
        assertEquals("a declared build has no fixture", versions, checked)
    }

    @Test
    fun eachOtherBuildHooksThemToo() {
        for (base in Fixtures.otherBuilds()) hooks(base, base.parentFile.name)
    }

    private fun hooks(bundle: File, label: String) {
        val MEDIA = FixtureDex.models(bundle).media
        val context = PatchContexts.of(load(bundle) + ExtensionDex.classDef(MEDIA_WALK))
        val site = context.findMediaWalk()

        val open = { context.mutableClassDefBy(MEDIA_VIEWER).methods.single { it.name == site.open.name && it.parameterTypes.map(Any::toString) == site.open.parameterTypes.map(Any::toString) } }
        val hold = { context.mutableClassDefBy(site.hold.definingClass).methods.single { it.name == site.hold.name && it.parameterTypes.map(Any::toString) == site.hold.parameterTypes.map(Any::toString) } }
        val tap = { context.mutableClassDefBy(site.tap.definingClass).methods.single { it.name == site.tap.name && it.parameterTypes.map(Any::toString) == site.tap.parameterTypes.map(Any::toString) } }
        val openBefore = NeutralNativePath(open())
        val holdBefore = NeutralNativePath(hold())
        val tapBefore = NeutralNativePath(tap())
        val tapLocals = site.tap.localRegisterCount()
        val tapTypes = site.tap.parameterTypes.map(Any::toString)
        assertEquals("$label: where the tapped post sits", "Landroid/graphics/RectF;", tapTypes[site.tapRect.removePrefix("p").toInt() - 1])
        assertEquals("$label: the tapped post's view", "Landroid/view/View;", tapTypes[site.tapView.removePrefix("p").toInt() - 1])
        assertEquals("$label: the tapped post's message", MESSAGE_ID, tapTypes[site.tapIdentifier.removePrefix("p").toInt() - 1])
        val locals = site.open.localRegisterCount()
        val modeNumber = locals + site.mode.removePrefix("p").toInt()
        val listNumber = locals + site.list.removePrefix("p").toInt()
        val indexNumber = locals + site.index.removePrefix("p").toInt()
        val keyNumber = locals + site.key.removePrefix("p").toInt()
        val types = site.open.parameterTypes.map(Any::toString)
        assertEquals("$label: the key", THREAD_KEY, types[site.key.removePrefix("p").toInt() - 1])
        assertEquals("$label: the list", "Ljava/util/List;", types[site.list.removePrefix("p").toInt() - 1])
        assertEquals("$label: the index", "I", types[site.index.removePrefix("p").toInt() - 1])
        assertEquals("$label: the mode", "Ljava/lang/Integer;", types[site.mode.removePrefix("p").toInt() - 1])
        assertTrue("$label: the mode a walk hands the viewer", site.albumMode.endsWith(":Ljava/lang/Integer;"))
        assertTrue("$label: the pager's readied in the opener", site.open.code()[site.pagerWrite].fieldText()!!.startsWith("$REBOUND_VIEW_PAGER->"))
        assertTrue("$label: the opener reads that mode itself", site.open.code().any { it.opcode == Opcode.SGET_OBJECT && it.fieldText() == site.albumMode })

        context.applyMediaWalk(site)

        // The opener: the chat's pages go in the list, the tapped slot in the index, the album mode in the mode.
        val steps = open().code()
        assertEquals(
            "$label: the opener asks the extension first",
            listOf(
                Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_FROM16, Opcode.INVOKE_STATIC,
                Opcode.MOVE_RESULT_OBJECT, Opcode.IF_EQ, Opcode.MOVE_OBJECT_FROM16, Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT, Opcode.MOVE_FROM16,
                Opcode.SGET_OBJECT, Opcode.MOVE_OBJECT_FROM16,
            ),
            steps.take(ENTRY_HOOK).map { it.opcode },
        )
        assertEquals("$label: open", WALK_OPEN, steps[4].referenceText())
        assertEquals("$label: this goes first", locals, (steps[0] as TwoRegisterInstruction).registerB)
        assertEquals("$label: then the key", keyNumber, (steps[1] as TwoRegisterInstruction).registerB)
        assertEquals("$label: then the list", listNumber, (steps[2] as TwoRegisterInstruction).registerB)
        assertEquals("$label: then the index", indexNumber, (steps[3] as TwoRegisterInstruction).registerB)
        assertEquals("$label: nothing changes on the list it was given", listOf(0, 2), (steps[6] as TwoRegisterInstruction).let { listOf(it.registerA, it.registerB) })
        assertEquals("$label: the pages replace the list", listNumber, (steps[7] as OneRegisterInstruction).registerA)
        assertEquals("$label: startIndex", WALK_START, steps[8].referenceText())
        assertEquals("$label: the slot replaces the index", indexNumber, (steps[10] as OneRegisterInstruction).registerA)
        assertEquals("$label: album mode", site.albumMode, steps[11].referenceText())
        assertEquals("$label: album mode replaces the mode", modeNumber, (steps[12] as OneRegisterInstruction).registerA)
        assertEquals("$label: open once", 1, steps.count { it.referenceText() == WALK_OPEN })

        val pagerHook = steps.indices.single { steps[it].referenceText() == WALK_PAGER }
        assertEquals("$label: the pager goes to the extension right after the opener readies it", site.pagerWrite + ENTRY_HOOK + 1, pagerHook)
        assertEquals("$label: the pager register", site.pagerRegister, (steps[pagerHook] as RegisterRangeInstruction).startRegister)
        assertEquals("$label: the viewer's own pager write stays", REBOUND_VIEW_PAGER, (steps[pagerHook - 1].fieldText() ?: "").substringBefore("->"))
        openBefore.assertPreserved(label, open(), (0 until ENTRY_HOOK).toSet() + pagerHook)

        // A drag answers no while the extension says so, and otherwise runs Instagram's own check.
        val drag = hold().code()
        assertEquals(
            "$label: the drag asks the extension first",
            listOf(Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT, Opcode.IF_EQZ, Opcode.CONST_4, Opcode.RETURN),
            drag.take(HOLD_HOOK).map { it.opcode },
        )
        assertEquals("$label: holdDismiss", WALK_HOLD, drag[0].referenceText())
        holdBefore.assertPreserved(label, hold(), (0 until HOLD_HOOK).toSet())

        // A tap on a shared post asks the extension first and ends there once the walk opened.
        val tapped = tap().code()
        assertEquals(
            "$label: the shared post's tap asks the extension first",
            listOf(
                Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_FROM16,
                Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT, Opcode.IF_EQZ, Opcode.RETURN_VOID,
            ),
            tapped.take(TAP_HOOK).map { it.opcode },
        )
        assertEquals("$label: tap", WALK_TAP, tapped[4].referenceText())
        assertEquals("$label: the delegate goes first", tapLocals, (tapped[0] as TwoRegisterInstruction).registerB)
        for ((at, register) in listOf(1 to site.tapRect, 2 to site.tapView, 3 to site.tapIdentifier)) {
            assertEquals("$label: the tap's argument $at", tapLocals + register.removePrefix("p").toInt(), (tapped[at] as TwoRegisterInstruction).registerB)
        }
        assertEquals("$label: tap once", 1, tapped.count { it.referenceText() == WALK_TAP })
        tapBefore.assertPreserved(label, tap(), (0 until TAP_HOOK).toSet())

        // Each stub's body is what its name says, with no leftover of the extension's own stand-in.
        val walk = context.mutableClassDefBy(MEDIA_WALK)
        fun stub(name: String) = walk.methods.single { it.name == name }
        fun calls(name: String) = stub(name).code().mapNotNull { it.referenceText() }
        for (written in site.stubs) {
            val body = stub(written.name)
            assertEquals("$label: ${written.name}'s registers", written.registers, body.implementation!!.registerCount)
            assertTrue("$label: ${written.name} ends in a return", body.code().last().opcode.let { it == Opcode.RETURN_OBJECT || it == Opcode.RETURN || it == Opcode.RETURN_WIDE || it == Opcode.RETURN_VOID })
        }
        // A post's preview is read and made into media only where the build has a converter of an
        // attachment to media; 458 has none, and pages a current shared post from the attachment itself.
        val attachmentType = calls("attachment").last().substringAfterLast(")")
        val converts = FixtureDex.methodsWhere(bundle, { true }) { method ->
            AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == MEDIA &&
                method.parameterTypes.map(Any::toString) == listOf("Lcom/instagram/common/session/UserSession;", attachmentType)
        }.isNotEmpty()
        val previewing = site.stubs.any { it.name == "previewMedia" }
        assertEquals("$label: the preview stubs are written where the build makes media of an attachment", converts, previewing)
        assertEquals("$label: an attachment's own page is written where the build makes no media of one", !converts, site.stubs.any { it.name == "attachmentItem" })
        assertEquals("$label: every stub is written", if (previewing) STUBS - PAGED_STUBS else STUBS - PREVIEW_STUBS, site.stubs.map { it.name }.toSet())

        val message = calls("kind").first()
        assertTrue("$label: kind reads the message's own field, by name", calls("kind").last().endsWith("Ljava/lang/Enum;->name()Ljava/lang/String;"))
        assertTrue("$label: time is long", calls("time").last().endsWith("()J"))
        assertTrue("$label: expiring is the message's own", calls("expiring").last().endsWith("()Z"))
        assertEquals("$label: the three message stubs read the same class", 1, listOf(calls("time").first(), calls("expiring").first(), message).distinct().size)

        val plain = calls("plainItem").last()
        assertTrue("$label: plainItem takes a message and a Long", plain.contains("(${message}Ljava/lang/Long;)"))
        assertTrue("$label: legacyMedia reads media", calls("legacyMedia").last().endsWith("()$MEDIA"))
        assertTrue("$label: attachment is static on the message", calls("attachment").last().contains("(${message})"))
        if (previewing) {
            assertTrue("$label: previewId is a long", calls("previewId").last().endsWith(":J"))
            assertTrue("$label: preview is an image", calls("preview").last().endsWith(":Lcom/instagram/model/mediasize/ExtendedImageUrl;"))
            assertTrue("$label: previewMedia makes media of an attachment", calls("previewMedia").last().endsWith(")$MEDIA"))
        }
        assertTrue("$label: messages asks for the unsorted list", stub("messages").code().any { it.opcode == Opcode.CONST_4 && (it as NarrowLiteralInstruction).narrowLiteral == 0 })
        assertTrue("$label: messages reads the store", calls("messages").last().endsWith("($THREAD_KEY" + "Z)Ljava/util/List;"))
        assertEquals("$label: the viewer's session", 1, calls("session").count { it.endsWith(":Lcom/instagram/common/session/UserSession;") })
        assertTrue("$label: factory takes the viewer's activity", calls("factory").any { it.endsWith(":Landroidx/fragment/app/FragmentActivity;") })
        assertTrue("$label: itemId reads the page's media id", calls("itemId").last() == "${context.mediaIdGetter()}")
        assertTrue("$label: scroll names a direction", calls("scroll").any { it.contains("->valueOf(Ljava/lang/String;)") })
        assertTrue("$label: scroll sets it", calls("scroll").last().startsWith("$REBOUND_VIEW_PAGER->setScrollDirection("))
        assertEquals("$label: forward turns the pager's reverse layout off", "$REBOUND_VIEW_PAGER->setReverseLayout(Z)V", calls("forward").last())
        assertEquals("$label: forward asks for false", listOf(0), stub("forward").code().filter { it.opcode == Opcode.CONST_4 }.map { (it as NarrowLiteralInstruction).narrowLiteral })
        assertTrue("$label: itemMedia reads the page's media", calls("itemMedia").last().endsWith(":$MEDIA"))

        // The shared post's page: a builder of the class the plain page goes through, handed the media once and a tap's flags.
        val shared = stub("sharedItem").code()
        val call = shared.single { it.opcode == Opcode.INVOKE_STATIC_RANGE } as RegisterRangeInstruction
        val called = (call as ReferenceInstruction).reference as MethodReference
        val handed = called.parameterTypes.map { it.toString() }
        assertEquals("$label: every argument", handed.size, call.registerCount)
        assertEquals("$label: the range starts where the body builds it", SHARED_ITEM_BASE, call.startRegister)
        assertEquals("$label: the stub's frame holds the row and its own three arguments", SHARED_ITEM_BASE + handed.size + 3, stub("sharedItem").implementation!!.registerCount)
        assertEquals("$label: the builder goes first", plain.substringBefore("->"), handed[0])
        assertEquals("$label: the builder is its class's own", plain.substringBefore("->"), called.definingClass)
        assertEquals("$label: media goes in once", 1, handed.count { it == MEDIA })
        assertEquals("$label: the page", called.returnType, plain.substringAfterLast(")"))
        val builder = context.classDefBy(called.definingClass).methods.single {
            it.name == called.name && it.parameterTypes.map(Any::toString) == handed && it.returnType == called.returnType
        }
        assertTrue("$label: the builder can be called from the extension", AccessFlags.PUBLIC.isSet(builder.accessFlags) && AccessFlags.STATIC.isSet(builder.accessFlags))
        // Every register of the row is written once, and each flag with a constant.
        val written = shared.take(shared.indexOf(call)).filterIsInstance<OneRegisterInstruction>().filter { it.registerA >= SHARED_ITEM_BASE }
        assertEquals("$label: the row is filled in order, once each", handed.indices.map { SHARED_ITEM_BASE + it }, written.map { it.registerA })
        val flags = handed.indices.filter { handed[it] == "Z" }.associateWith { (written[it] as? NarrowLiteralInstruction)?.narrowLiteral }
        assertTrue("$label: every flag is a constant: $flags", flags.values.none { it == null })
        // A tap's five are no, yes, no, no, yes: the first would make the small round page with no header.
        val set = flags.filterValues { it == 1 }.keys.sorted()
        assertEquals("$label: the flags of a page a tap makes: $flags", 2, set.size)
        assertEquals("$label: the two set flags are three apart", set[0] + 3, set[1])
        assertEquals("$label: not the small round page", 0, flags[set[0] - 1])
        assertEquals("$label: the flags run to five", listOf("Z", "Z", "Z", "Z", "Z"), handed.subList(set[0] - 1, set[1] + 1))
        assertTrue("$label: the media goes in as the stub was handed it", shared.any { it.opcode == Opcode.MOVE_OBJECT_FROM16 && (it as TwoRegisterInstruction).registerA == SHARED_ITEM_BASE + handed.indexOf(MEDIA) && it.registerB == 4 })
        if (!previewing) {
            val parts = attachmentPage(bundle, label, stub("attachmentItem").code(), shared, called, attachmentType, MEDIA)
            // Which post such a page shows: the id its image is made with, read where the attachment shows a preview.
            val post = calls("postId")
            assertEquals("$label: postId reads the attachment's preview first", listOf(attachmentType, parts.url.toString()), post.take(2))
            assertTrue("$label: then a long of the attachment", post.last().startsWith("$attachmentType->") && post.last().endsWith(":J"))
            val make = FixtureDex.classes(bundle, setOf(parts.image.definingClass)).getValue(parts.image.definingClass).methods.single { method ->
                method.name == parts.image.name && method.parameterTypes.map(Any::toString) == parts.image.parameterTypes.map(Any::toString)
            }.code()
            assertTrue("$label: the page's image is made with that id as its own", make.indices.any { at ->
                make[at].referenceText() == "Ljava/lang/String;->valueOf(J)Ljava/lang/String;" && origin(make, at, registers(make[at]).first())?.referenceText() == post.last()
            })
            val product = calls("postType")
            assertTrue("$label: postType asks the attachment its product type", product[1].startsWith("$attachmentType->") && product[1].endsWith("()$PRODUCT_TYPE"))
            assertEquals("$label: by the type's name", "Ljava/lang/Enum;->name()Ljava/lang/String;", product.last())
            val image = calls("itemImage").last()
            assertEquals("$label: itemImage reads the page's own image", "${called.returnType}:${parts.image.returnType}", "${image.substringBefore("->")}:${image.substringAfterLast(":")}")
            // A shared album's photos: the list of entries its attachment holds, and the attachment each entry holds.
            val entries = calls("albumEntries").last()
            assertTrue("$label: albumEntries reads a list of the attachment: $entries", entries.startsWith("$attachmentType->") && entries.endsWith(":Ljava/util/List;"))
            val child = calls("childAttachment")
            assertTrue("$label: childAttachment reads the attachment an entry holds: $child", child.last().endsWith(":$attachmentType") && !child.last().startsWith("$attachmentType->"))
            assertEquals("$label: childAttachment checks the entry's class first", child.last().substringBefore("->"), child.first())
        }

        // A shared post's tap reads the delegate's own key, session and lookup, and opens through the delegate's photo opener.
        val delegate = site.tap.definingClass
        assertTrue("$label: mediaType reads the media's type", calls("mediaType")[1].startsWith("$MEDIA->") && calls("mediaType").last() == "Ljava/lang/Integer;->intValue()I")
        assertTrue("$label: tapSession reads the delegate's session", calls("tapSession").last().let { it.startsWith("$delegate->") && it.endsWith(":Lcom/instagram/common/session/UserSession;") })
        assertTrue("$label: tapKey reads the delegate's own field", calls("tapKey")[1].startsWith("$delegate->"))
        assertEquals("$label: tapKey answers a key", THREAD_KEY, calls("tapKey").last())
        assertTrue("$label: maker is the builder the viewer makes", calls("maker").last() in calls("factory"))
        assertTrue("$label: lookup makes its store of the session", calls("lookup")[1].contains("(Lcom/instagram/common/session/UserSession;)"))
        assertTrue("$label: lookup finds by key and id", calls("lookup").last().contains("(${THREAD_KEY}Ljava/lang/String;)"))
        assertTrue("$label: messageId reads the tapped message's id", calls("messageId").last().let { it.startsWith("$MESSAGE_ID->") && it.endsWith(":Ljava/lang/String;") })
        val shows = calls("showPage")
        assertTrue("$label: showPage opens through the delegate", shows.last().startsWith("$delegate->") && shows.last().contains("(Landroid/view/View;"))
        assertTrue("$label: showPage says where the post sits", shows.any { it.endsWith("-><init>(Landroid/graphics/RectF;F)V") })
        assertTrue("$label: showPage opens in album mode", site.albumMode in shows)
        assertTrue("$label: showPage hands the post alone", shows.any { it == "Ljava/util/Collections;->singletonList(Ljava/lang/Object;)Ljava/util/List;" })
        assertTrue("$label: stubs fit the frames they use", site.stubs.all { it.name in BUILDER_ROWS || (stub(it.name).implementation?.registerCount ?: 99) <= 12 })
    }

    /** What a current shared post's page is made of where the build makes no media of an attachment, read off the written stub. */
    private class PagedParts(val image: MethodReference, val info: MethodReference, val url: FieldReference, val sizes: FieldReference, val imageAt: Int, val infoAt: Int)

    /**
     * Where the build makes no media of an attachment (458), a current shared post's page is made the way
     * Instagram's own pager of a chat's media makes it (0AMh.A03 there, an 0Irp the viewer's builder hands
     * on in 0F7m.A07): the same builder as [shared]'s, nothing that the shared page reads off media, the
     * attachment's image and its preview's image info in the slots the viewer's own builder fills from
     * such a page, and every other argument as [shared] hands it.
     */
    private fun attachmentPage(bundle: File, label: String, paged: List<Instruction>, shared: List<Instruction>, called: MethodReference, attachment: String, media: String): PagedParts {
        val handed = called.parameterTypes.map(Any::toString)
        val call = paged.single { it.opcode == Opcode.INVOKE_STATIC_RANGE } as RegisterRangeInstruction
        assertEquals("$label: an attachment's page goes through the shared page's builder", called.toString(), (call as ReferenceInstruction).reference.toString())
        assertEquals("$label: its range starts where the body builds it", SHARED_ITEM_BASE, call.startRegister)
        assertEquals("$label: the attachment's page asks the message and holds the attachment", listOf(
            "move-object/from16 a0", "check-cast ${shared[1].referenceText()} a0", "move-object/from16 a4", "check-cast $attachment a4",
        ), paged.take(ROW_START).map { it.shape().substringBefore(" b") })
        val rows = rows(paged)
        val sharedRows = rows(shared)
        assertEquals("$label: every argument of the attachment's page is filled once, in order", handed.indices.toList(), rows.keys.toList())

        // The image: a static make of the attachment (v4) of a type the builder takes once.
        val imageAt = rows.keys.single { at -> rows.getValue(at).any { it.opcode == Opcode.INVOKE_STATIC && it.referenceText()!!.contains("($attachment)") } }
        val imageRow = rows.getValue(imageAt)
        assertEquals("$label: the image row", listOf(Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT_OBJECT, Opcode.MOVE_OBJECT_FROM16), imageRow.map { it.opcode })
        assertEquals("$label: the image is made of the attachment", listOf(4), registers(imageRow[0]))
        val image = (imageRow[0] as ReferenceInstruction).reference as MethodReference
        assertEquals("$label: the image is the slot's type", handed[imageAt], image.returnType)
        assertEquals("$label: the builder takes one image", 1, handed.count { it == image.returnType })

        // The image info: a static make of the attachment's preview image and another field of it.
        val infoAt = handed.indexOf(IMAGE_INFO)
        assertEquals("$label: the builder takes one image info", 1, handed.count { it == IMAGE_INFO })
        val infoRow = rows.getValue(infoAt)
        assertEquals("$label: the image info row", listOf(Opcode.IGET_OBJECT, Opcode.IGET_OBJECT, Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT_OBJECT, Opcode.MOVE_OBJECT_FROM16), infoRow.map { it.opcode })
        val url = (infoRow[0] as ReferenceInstruction).reference as FieldReference
        val sizes = (infoRow[1] as ReferenceInstruction).reference as FieldReference
        assertEquals("$label: the preview image is the attachment's", "$attachment:$PREVIEW_IMAGE", "${url.definingClass}:${url.type}")
        assertEquals("$label: so are the sizes", attachment, sizes.definingClass)
        assertEquals("$label: both are read off the attachment", listOf(4, 4), infoRow.take(2).map { (it as TwoRegisterInstruction).registerB })
        val info = (infoRow[2] as ReferenceInstruction).reference as MethodReference
        assertEquals("$label: the image info is made of the two", listOf(1, 2), registers(infoRow[2]))
        assertEquals("$label: of an image and an image info", IMAGE_INFO, info.parameterTypes.map(Any::toString).last())

        // No media: everything the shared page reads off its media (v4) is null here, the media and its type among them.
        val fromMedia = sharedRows.filterValues { row -> row.any { 4 in registers(it) } }.keys
        assertTrue("$label: the media and its type are the shared page's own: $fromMedia", handed.indexOf(media) in fromMedia && fromMedia.size >= 2)
        for (at in fromMedia) assertEquals("$label: argument $at is null on an attachment's page", listOf("const/16 a${SHARED_ITEM_BASE + at} #0"), rows.getValue(at).map { it.shape() })
        assertEquals("$label: the shared page leaves the image and image info empty", listOf("const/16 a${SHARED_ITEM_BASE + imageAt} #0", "const/16 a${SHARED_ITEM_BASE + infoAt} #0"), listOf(imageAt, infoAt).map { sharedRows.getValue(it).single().shape() })

        // The kind: the message's own on the shared page, one constant of that type on the attachment's.
        val kinds = (handed.indices - fromMedia - imageAt - infoAt).filter { at -> rows.getValue(at).map { it.shape() } != sharedRows.getValue(at).map { it.shape() } }
        val kindAt = kinds.singleOrNull() ?: error("$label: one argument besides the image, image info and media differs from the shared page's: $kinds")
        val messageKind = sharedRows.getValue(kindAt).first()
        assertTrue("$label: the shared page hands the message's own kind there", messageKind.opcode == Opcode.IGET_OBJECT && registers(messageKind) == listOf(0) &&
            (messageKind as ReferenceInstruction).reference.let { it is FieldReference && it.type == handed[kindAt] })
        val kindRow = rows.getValue(kindAt)
        assertEquals("$label: the attachment's page hands a constant there", listOf(Opcode.SGET_OBJECT), kindRow.map { it.opcode })
        val kind = (kindRow.single() as ReferenceInstruction).reference as FieldReference
        assertEquals("$label: a constant of the kind's own type", "${handed[kindAt]}:${handed[kindAt]}", "${kind.definingClass}:${kind.type}")
        for (at in handed.indices - fromMedia - imageAt - infoAt - kindAt) {
            assertEquals("$label: argument $at is the shared page's", sharedRows.getValue(at).map { it.shape() }, rows.getValue(at).map { it.shape() })
        }

        // Instagram's own: a pager making a page of the same two makes, and the viewer's builder handing that page's image and image info to those slots.
        val pagers = FixtureDex.methodsWhere(bundle, { dex -> dex.typeSection.any { it == image.definingClass } }) { method ->
            val code = method.code()
            code.any { it.calls(image) } && code.any { it.calls(info) } && code.any { it.opcode == Opcode.NEW_INSTANCE }
        }
        val made = pagers.flatMap { method -> method.code().filter { it.opcode == Opcode.NEW_INSTANCE }.map { (it as ReferenceInstruction).reference.toString() } }.toSet()
        val builder = FixtureDex.classes(bundle, setOf(called.definingClass)).getValue(called.definingClass)
        val filled = builder.methods.filter { method -> method.parameterTypes.any { it.toString() in made } }.flatMap { method ->
            val code = method.code()
            code.indices.filter { code[it].referenceText() == called.toString() }.map { at ->
                val start = (code[at] as RegisterRangeInstruction).startRegister
                val read = handed.indices.associateWith { slot -> origin(code, at, start + slot)?.takeIf { it.opcode == Opcode.IGET_OBJECT }?.let { (it as ReferenceInstruction).reference as FieldReference } }
                    .filterValues { it != null && it.definingClass in made }
                val slots = read.entries.filter { it.value!!.type == image.returnType }.map { it.key } to read.entries.filter { it.value!!.type == IMAGE_INFO }.map { it.key }
                slots to origin(code, at, start + kindAt)?.takeIf { it.opcode == Opcode.SGET_OBJECT }?.referenceText()
            }
        }.filter { (slots, _) -> slots.first.isNotEmpty() || slots.second.isNotEmpty() }
        assertEquals("$label: the viewer's builder fills the image and image info slots from the pager's page", listOf(listOf(imageAt) to listOf(infoAt)), filled.map { it.first }.distinct())
        assertEquals("$label: and pages it as that kind", setOf(kind.toString()), filled.map { it.second }.toSet())
        return PagedParts(image, info, url, sizes, imageAt, infoAt)
    }

    /**
     * A current shared post's page is found one way or the patch refuses: a second pager making the
     * viewer's page of another make of an attachment, or none at all, leaves it unsure, and it says so
     * rather than leave the posts out.
     */
    @Test
    fun anAttachmentsPageIsMadeOneWayOrRefused() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        var checked = 0
        for (bundle in Fixtures.files { file -> file.extension == "apks" && versions.any { file.name.contains("-$it-") } }) {
            val MEDIA = FixtureDex.models(bundle).media
            val classes = load(bundle)
            val context = PatchContexts.of(classes + ExtensionDex.classDef(MEDIA_WALK))
            val site = context.findMediaWalk()
            if (site.stubs.any { it.name == "previewMedia" }) continue
            context.applyMediaWalk(site)
            val walk = context.mutableClassDefBy(MEDIA_WALK)
            fun code(name: String) = walk.methods.single { it.name == name }.code()
            val shared = code("sharedItem")
            val called = (shared.single { it.opcode == Opcode.INVOKE_STATIC_RANGE } as ReferenceInstruction).reference as MethodReference
            val attachment = code("attachment").mapNotNull { it.referenceText() }.last().substringAfterLast(")")
            val parts = attachmentPage(bundle, bundle.name, code("attachmentItem"), shared, called, attachment, MEDIA)

            // The page type the real pager makes: a type it creates whose maker takes the image and an image info.
            val pagers = classes.filter { owner -> owner.methods.any { method -> method.code().any { it.referenceText() == parts.image.toString() } } }
            val pageMakers = classes.flatMap { it.methods }.filter { method ->
                method.name == "<init>" && method.parameterTypes.map(Any::toString).let { types -> types.count { it == parts.image.returnType } == 1 && types.count { it == IMAGE_INFO } == 1 } &&
                    pagers.any { owner -> owner.methods.any { pager -> pager.code().any { it.opcode == Opcode.NEW_INSTANCE && it.referenceText() == method.definingClass } } }
            }
            val pageMaker = pageMakers.firstOrNull { it.parameterTypes.size <= 4 && it.parameterTypes.none { type -> type.toString() == "J" || type.toString() == "D" } }
                ?: error("${bundle.name}: no maker of the pager's page to plant a second make with: ${pageMakers.map { it.definingClass }}")

            val second = PatchContexts.of(classes + ExtensionDex.classDef(MEDIA_WALK) + secondPager(attachment, parts, pageMaker))
            val twice = assertThrows(PatchException::class.java) { second.findMediaWalk() }
            assertTrue("${bundle.name}: ${twice.message}", twice.message!!.contains("no one page of a shared post's attachment"))
            assertTrue("${bundle.name}: both makes are named: ${twice.message}", twice.message!!.contains(SECOND_IMAGE) && twice.message!!.contains(parts.image.definingClass))

            // With no method making the image left, the pager's classes otherwise kept for whatever else the finders read.
            val unmade = classes.map { owner ->
                if (owner !in pagers) owner else ImmutableClassDef(
                    owner.type, owner.accessFlags, owner.superclass, owner.interfaces, owner.sourceFile, owner.annotations, owner.fields,
                    owner.methods.filter { method -> method.code().none { it.referenceText() == parts.image.toString() } },
                )
            }
            val none = PatchContexts.of(unmade + ExtensionDex.classDef(MEDIA_WALK))
            val missing = assertThrows(PatchException::class.java) { none.findMediaWalk() }
            assertTrue("${bundle.name}: ${missing.message}", missing.message!!.contains("no one page of a shared post's attachment"))
            checked++
        }
        assertTrue("no declared build pages a shared post from its attachment", checked > 0)
    }

    /**
     * A planted pager of one shared post: the page [maker] makes, of another static make of the
     * [attachment] (in [SECOND_IMAGE]) and the image info the real pager makes of its preview.
     */
    private fun secondPager(attachment: String, parts: PagedParts, maker: Method): ClassDef {
        val types = maker.parameterTypes.map(Any::toString)
        val handed = types.map { type -> if (type == parts.image.returnType) 1 else if (type == IMAGE_INFO) 2 else 0 }
        val registers = listOf(3) + handed + List(4 - handed.size) { 0 }
        val code = listOf(
            ImmutableInstruction12x(Opcode.MOVE_OBJECT, 0, 4),
            ImmutableInstruction21c(Opcode.CHECK_CAST, 0, ImmutableTypeReference(attachment)),
            ImmutableInstruction35c(Opcode.INVOKE_STATIC, 1, 0, 0, 0, 0, 0, ImmutableMethodReference(SECOND_IMAGE, "make", listOf(attachment), parts.image.returnType)),
            ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 1),
            ImmutableInstruction22c(Opcode.IGET_OBJECT, 2, 0, parts.url),
            ImmutableInstruction22c(Opcode.IGET_OBJECT, 3, 0, parts.sizes),
            ImmutableInstruction35c(Opcode.INVOKE_STATIC, 2, 2, 3, 0, 0, 0, parts.info),
            ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 2),
            ImmutableInstruction21c(Opcode.NEW_INSTANCE, 3, ImmutableTypeReference(maker.definingClass)),
            ImmutableInstruction11n(Opcode.CONST_4, 0, 0),
            ImmutableInstruction35c(Opcode.INVOKE_DIRECT, handed.size + 1, registers[0], registers[1], registers[2], registers[3], registers[4], maker),
            ImmutableInstruction10x(Opcode.RETURN_VOID),
        )
        val access = AccessFlags.PUBLIC.value or AccessFlags.STATIC.value
        return ImmutableClassDef(
            SECOND_PAGER, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, null, null,
            listOf(ImmutableMethod(SECOND_PAGER, "page", listOf(ImmutableMethodParameter(attachment, null, null)), "V", access, null, null, ImmutableMethodImplementation(5, code, null, null))),
        )
    }

    /** A stub's row of builder arguments: the lines filling each, by its place in the call, past the stub's first [ROW_START]. */
    private fun rows(code: List<Instruction>): Map<Int, List<Instruction>> {
        val call = code.indexOfFirst { it.opcode == Opcode.INVOKE_STATIC_RANGE }
        val rows = LinkedHashMap<Int, List<Instruction>>()
        var row = mutableListOf<Instruction>()
        for (step in code.subList(ROW_START, call)) {
            row += step
            val written = (step as? OneRegisterInstruction)?.registerA ?: continue
            if (step.opcode.setsRegister() && written >= SHARED_ITEM_BASE) {
                assertTrue("argument ${written - SHARED_ITEM_BASE} is filled twice", rows.put(written - SHARED_ITEM_BASE, row) == null)
                row = mutableListOf()
            }
        }
        return rows
    }

    /** The registers a call reads, or the one a field read reads its object from. */
    private fun registers(step: Instruction): List<Int> = when (step) {
        is FiveRegisterInstruction -> listOf(step.registerC, step.registerD, step.registerE, step.registerF, step.registerG).take(step.registerCount)
        is RegisterRangeInstruction -> (step.startRegister until step.startRegister + step.registerCount).toList()
        is TwoRegisterInstruction -> listOf(step.registerB)
        else -> emptyList()
    }

    /** Where [register] was written last before [before], past moves, or null when nothing wrote it. */
    private fun origin(code: List<Instruction>, before: Int, register: Int): Instruction? {
        var wanted = register
        for (at in before - 1 downTo 0) {
            val step = code[at]
            if (!step.opcode.setsRegister()) continue
            val written = (step as? OneRegisterInstruction)?.registerA ?: continue
            if (written != wanted && !(step.opcode.setsWideRegister() && written + 1 == wanted)) continue
            if (step.opcode in MOVES) wanted = (step as TwoRegisterInstruction).registerB else return step
        }
        return null
    }

    /** An instruction by its mnemonic, what it names, the register it writes, the one it reads after that, the ones it calls with and its literal. */
    private fun Instruction.shape(): String = buildString {
        append(opcode.name) // opcode-name-ok: the mnemonic, compared only with other shapes and mnemonics
        (this@shape as? ReferenceInstruction)?.let { append(' ').append(it.reference) }
        (this@shape as? OneRegisterInstruction)?.let { append(" a").append(it.registerA) }
        (this@shape as? TwoRegisterInstruction)?.let { append(" b").append(it.registerB) }
        (this@shape as? FiveRegisterInstruction)?.let { append(" r").append(registers(this@shape)) }
        (this@shape as? NarrowLiteralInstruction)?.let { append(" #").append(it.narrowLiteral) }
    }

    /** Everything the finders walk through, with every class a finder picks among so a second match refuses here too. */
    private fun load(bundle: File): List<ClassDef> {
        val MEDIA = FixtureDex.models(bundle).media
        val MEDIA_CACHE = FixtureDex.models(bundle).mediaCache
        val named = FixtureDex.classes(bundle, setOf(MEDIA_VIEWER, REBOUND_VIEW_PAGER, MEDIA))
        val viewer = named.getValue(MEDIA_VIEWER)
        val held = FixtureDex.classes(bundle, viewer.fields.map { it.type }.filter { it.startsWith("L") }.toSet())
        val pager = named.getValue(REBOUND_VIEW_PAGER)
        val direction = pager.methods.single { it.name == "setScrollDirection" }.parameterTypes.single().toString()
        val anchored = listOf(DRAG_NAN, ATTACHMENT_CAST, THREAD_ENTRY).flatMap { FixtureDex.classesLoading(bundle, it) }.distinctBy { it.type }
        val builderTouches = held.values.flatMap { classDef -> classDef.methods.flatMap { it.typesTouched() } }.toSet()
        val viewerTouches = viewer.methods.flatMap { it.typesTouched() }.toSet()
        val reached = FixtureDex.classes(bundle, builderTouches + viewerTouches + direction)
        val converters = FixtureDex.methodsWhere(bundle, { true }) { method ->
            AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == MEDIA && method.parameterTypes.size == 2 &&
                method.parameterTypes[0].toString() == "Lcom/instagram/common/session/UserSession;" &&
                method.code().any { it.referenceText()?.startsWith("$MEDIA_CACHE->") == true }
        }
        val convertersOwners = FixtureDex.classes(bundle, converters.map { it.definingClass }.toSet())
        val fromAnchors = FixtureDex.classes(bundle, anchored.flatMap { classDef -> classDef.methods.flatMap { it.typesTouched() } }.toSet())
        val fieldsOwners = FixtureDex.classes(bundle, convertersOwners.values.flatMap { classDef -> classDef.methods.flatMap { it.typesTouched() } }.toSet())
        // A shared post's tap: every photo opener of the chat's tap delegate, every lookup of a message by its id, and what they hand on.
        val tapping = FixtureDex.methodsWhere(bundle, { true }) { method ->
            val types = method.parameterTypes.map(Any::toString)
            val called = method.code().mapNotNull { (it as? ReferenceInstruction)?.reference as? MethodReference }
            (types.size == 7 && types[0] == "Landroid/view/View;" && types[3] == "Ljava/util/List;" && called.any { it.definingClass == MEDIA_VIEWER }) ||
                (called.any { it.parameterTypes.map(Any::toString) == listOf(THREAD_KEY, "Ljava/lang/String;") } &&
                    method.code().any { ((it as? ReferenceInstruction)?.reference as? FieldReference)?.definingClass == MESSAGE_ID })
        }
        val tapOwners = FixtureDex.classes(bundle, tapping.map { it.definingClass }.toSet() + MESSAGE_ID)
        val handedOn = tapOwners.values.flatMap { classDef ->
            classDef.methods.flatMap { method -> method.typesTouched() + method.typesReturned() + method.parameterTypes.map(Any::toString) }
        }.filter { it.startsWith("L") }.toSet()
        val tapReached = FixtureDex.classes(bundle, handedOn)
        val writesShared = FixtureDex.classesLoading(bundle, SHARED_OPEN)
        val writers = writesShared.map { it.type }.toSet()
        // 460's x86 build has the viewer's own maker write it, so its caller is the opener.
        val opensShared = writesShared + FixtureDex.classes(bundle, FixtureDex.methodsWhere(bundle, { dex -> dex.typeSection.any { it in writers } }) { method ->
            method.parameterTypes.take(2).map(Any::toString) == listOf("Landroid/graphics/RectF;", "Landroid/view/View;") &&
                method.code().any { step -> ((step as? ReferenceInstruction)?.reference as? MethodReference)?.let { it.definingClass in writers && it.returnType == it.definingClass } == true }
        }.map { it.definingClass }.toSet()).values
        // A current shared post's page where the build makes no media of an attachment: every class making a
        // type the page builder takes whose maker takes an image info (458's pager of a chat's media), and what it reaches.
        val builderTakes = held.values.flatMap { classDef -> classDef.methods.flatMap { method -> method.parameterTypes.map(Any::toString) } }
            .filter { it.startsWith("L") }.toSet()
        val pageTypes = FixtureDex.classes(bundle, builderTakes).values.filter { classDef ->
            classDef.methods.any { it.name == "<init>" && IMAGE_INFO in it.parameterTypes.map(Any::toString) }
        }.map { it.type }.toSet()
        val pagers = FixtureDex.classesCreating(bundle, pageTypes)
        val pagersReach = FixtureDex.classes(bundle, pagers.flatMap { classDef -> classDef.methods.flatMap { it.typesTouched() } }.toSet())
        // What tells a media's type from its wrapper, for a build whose reader has those steps written into it (460's arm64).
        val typing = FixtureDex.classes(bundle, FixtureDex.methodsWhere(bundle, { dex -> dex.typeSection.any { it == MEDIA_TYPE } }) { method ->
            AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == MEDIA_TYPE && method.parameterTypes.size == 1
        }.map { it.definingClass }.toSet())
        // A shared album's photos: every class loading "children", the singletons they read, and what those touch.
        val childrenReaders = FixtureDex.classesLoading(bundle, CHILDREN)
        val singletons = FixtureDex.classes(bundle, childrenReaders.flatMap { classDef ->
            classDef.methods.flatMap { method ->
                method.code().filter { it.opcode == Opcode.SGET_OBJECT }.mapNotNull { ((it as ReferenceInstruction).reference as FieldReference).takeIf { field -> field.type == field.definingClass }?.type }
            }
        }.toSet())
        val entries = FixtureDex.classes(bundle, singletons.values.flatMap { classDef -> classDef.methods.flatMap { it.typesTouched() } }.toSet())
        val loaded = (named.values + held.values + typing.values + anchored + reached.values + convertersOwners.values + fromAnchors.values + fieldsOwners.values +
            tapOwners.values + tapReached.values + opensShared + pagers + pagersReach.values + childrenReaders + singletons.values + entries.values).distinctBy { it.type }
        return FixtureDex.withStringPools(bundle, (loaded + supers(bundle, loaded)).distinctBy { it.type }).distinctBy { it.type }
    }

    /** The classes [loaded] extend that it doesn't hold, a few steps up, so a lookup's answer reaches the message class. */
    private fun supers(bundle: File, loaded: List<ClassDef>): List<ClassDef> {
        val have = loaded.mapTo(HashSet()) { it.type }
        val found = mutableListOf<ClassDef>()
        var wanted = loaded.mapNotNull { it.superclass }.filterTo(HashSet()) { it !in have }
        repeat(3) {
            if (wanted.isEmpty()) return found
            val next = FixtureDex.classes(bundle, wanted).values
            found += next
            next.mapTo(have) { it.type }
            wanted = next.mapNotNull { it.superclass }.filterTo(HashSet()) { it !in have }
        }
        return found
    }

    private fun Method.typesReturned(): List<String> = code().mapNotNull { ((it as? ReferenceInstruction)?.reference as? MethodReference)?.returnType }

    private fun Method.typesTouched(): List<String> = code().mapNotNull { step ->
        when (val reference = (step as? ReferenceInstruction)?.reference) {
            is FieldReference -> reference.definingClass
            is MethodReference -> reference.definingClass
            is TypeReference -> reference.type
            else -> null
        }
    }.filter { it.startsWith("L") }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Instruction.referenceText(): String? = (this as? ReferenceInstruction)?.reference?.toString()

    private fun Instruction.calls(method: MethodReference): Boolean = ((this as? ReferenceInstruction)?.reference as? MethodReference)?.let {
        it.name == method.name && it.definingClass == method.definingClass && it.returnType == method.returnType &&
            it.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString)
    } == true

    private fun Instruction.fieldText(): String? = ((this as? ReferenceInstruction)?.reference as? FieldReference)?.toString()

    private companion object {
        const val ENTRY_HOOK = 13
        const val HOLD_HOOK = 5
        const val TAP_HOOK = 8
        val STUBS = setOf(
            "session", "factory", "messages", "kind", "time", "expiring", "plainItem", "legacyMedia", "attachment",
            "previewId", "preview", "previewMedia", "attachmentItem", "sharedItem", "itemMedia", "itemId", "scroll", "forward",
            "mediaType", "tapSession", "tapKey", "maker", "lookup", "messageId", "showPage", "postId", "postType", "itemImage",
            "albumEntries", "childAttachment",
        )
        val PREVIEW_STUBS = setOf("previewId", "preview", "previewMedia")
        val PAGED_STUBS = setOf("attachmentItem", "postId", "postType", "itemImage", "albumEntries", "childAttachment")

        /** The stubs calling the page builder with a row of its arguments, which takes more than a small frame. */
        val BUILDER_ROWS = setOf("sharedItem", "attachmentItem")

        /** How many lines a builder row's stub starts with: the message in v0 and what it was handed in v4, each cast. */
        const val ROW_START = 4

        const val MEDIA_TYPE = "Lcom/instagram/model/mediatype/MediaType;"
        const val IMAGE_INFO = "Lcom/instagram/model/mediasize/ImageInfo;"
        const val PREVIEW_IMAGE = "Lcom/instagram/model/mediasize/ExtendedImageUrl;"
        const val PRODUCT_TYPE = "Lcom/instagram/model/mediatype/ProductType;"
        const val SECOND_PAGER = "Lfixture/SecondPager;"
        const val SECOND_IMAGE = "Lfixture/SecondImage;"
        val MOVES = setOf(Opcode.MOVE, Opcode.MOVE_FROM16, Opcode.MOVE_16, Opcode.MOVE_OBJECT, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_16)
    }
}
