/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.tapvolume

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.media.taptoplay.REELS_PLAYER_PAUSE
import app.morphe.patches.instagram.reels.abovecomments.TAP_PAUSE_REASON
import app.morphe.patches.instagram.reels.abovecomments.TAP_RESUME_REASON
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** #943: the Reels long press sheet the floating buttons stand in for, found on every declared build. */
class LongPressButtonsHookTest {
    private val objectType = "Ljava/lang/Object;"
    private val list = "Ljava/util/List;"
    private val string = "Ljava/lang/String;"
    private val context = "Landroid/content/Context;"
    private val clickListener = "Landroid/view/View\$OnClickListener;"
    private val checkedListener = "Landroid/widget/CompoundButton\$OnCheckedChangeListener;"
    private val function1 = "Lkotlin/jvm/functions/Function1;"
    private val presenter = "Lfixture/Presenter;"

    /** The hook the patch writes and every stub it fills are in the LongPressButtons the bundle ships, public and static. */
    @Test
    fun theHookAndItsStubsAreInTheExtension() {
        val declared = ExtensionDex.classDef(LONG_PRESS_BUTTONS).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { it.name + it.parameterTypes.joinToString("", "(", ")") + it.returnType }
        assertTrue("$LONG_PRESS_SHOW is not in the extension: $declared", LONG_PRESS_SHOW.substringAfter("->") in declared)
        for ((name, signature) in LONG_PRESS_STUBS + LONG_PRESS_PAUSE_STUBS) {
            assertTrue("$name$signature is not in the extension: $declared", name + signature in declared)
        }
    }

    /** Every build the version declares, the 457 bundles and the other builds. */
    private fun bundles(): List<File> {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val bundles = versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } +
            Fixtures.otherBuilds()
        assertEquals("every 457 build", Fixtures.BUILDS, bundles.size)
        return bundles
    }

    /**
     * In each of the version's builds the sheet is found from its builder, every member the buttons
     * read has the type the buttons read it as, the show asks first and goes on to the sheet on a no,
     * and every stub is filled from what the build has.
     */
    @Test
    fun eachDeclaredBuildHoldsItsLongPressSheet() {
        for (bundle in bundles()) {
            val name = if (bundle.extension == "apk") bundle.parentFile.name else bundle.name
            val holders = FixtureDex.classesLoading(bundle, LONG_PRESS_REDESIGN)
            assertTrue("$name: a class loads \"$LONG_PRESS_REDESIGN\"", holders.isNotEmpty())
            val configs = holders.flatMap { it.methods }.map { it.returnType }.filter { it.startsWith("LX/") }.toSet()
            val presenters = FixtureDex.methodsWhere(bundle, { dex -> dex.typeSection.any { it in configs } }) { method ->
                method.name == "<init>" && method.parameterTypes.map(Any::toString).let { it.size == 1 && it.single() in configs }
            }.map { it.definingClass }.toSet()
            val first = FixtureDex.classes(bundle, holders.map { it.type }.toSet() + configs + presenters)
            val wanted = first.keys + first.values.flatMap { it.namedTypes() }
            for ((read, classesOf) in listOf("copied" to FixtureDex::classes, "as read" to FixtureDex::classesAsRead)) {
                val what = "$name ($read)"
                val classes = FixtureDex.withStringPools(bundle, classesOf(bundle, wanted).values)
                val patch = PatchContexts.of(classes + ExtensionDex.classDef(LONG_PRESS_BUTTONS))
                val site = patch.findLongPressButtons()
                assertNotNull("$what: the long press sheet", site)
                site!!

                // The show: the presenter's one (Context)V, of the class made from the sheet's settings.
                assertEquals("$what: the show takes a Context", listOf(context), site.presenter.parameterTypes.map(Any::toString))
                assertTrue("$what: the presenter is made from the settings", patch.classDefByOrNull(site.presenterType)!!.methods.any {
                    it.name == "<init>" && it.parameterTypes.map(Any::toString) == listOf(site.config)
                })
                assertEquals("$what: the presenter holds the settings", site.config, site.configField.type)
                assertTrue("$what: the show isn't a merged method", site.presenter.code().none {
                    it.opcode == Opcode.PACKED_SWITCH || it.opcode == Opcode.SPARSE_SWITCH
                })

                // What the settings hold.
                assertEquals("$what: rows", list, site.rows.type)
                assertEquals("$what: stamps", list, site.stamps.type)
                assertNotEquals("$what: rows and stamps", site.rows.name, site.stamps.name)
                assertEquals("$what: the wrapped row", objectType, site.wrapper.type)
                val closeType = patch.classDefByOrNull(site.close.type)!!
                assertTrue("$what: the close calls are an interface's", AccessFlags.INTERFACE.isSet(closeType.accessFlags))
                assertEquals("$what: the dismiss takes nothing", 0, site.closing.parameterTypes.size)
                assertEquals("$what: the closed call takes a Long last", "Ljava/lang/Long;", site.closed.parameterTypes.last().toString())

                // The rows, each read as the buttons read it.
                assertEquals("$what: a plain row's listener", clickListener, site.click.listener.type)
                assertEquals("$what: a plain row's label", string, site.click.label.type)
                assertEquals("$what: a plain row's icon", "I", site.click.icon.type)
                assertEquals("$what: the speed row's title", "Ljava/lang/CharSequence;", site.speed.title.type)
                assertEquals("$what: the speed row's choices", list, site.speed.labels.type)
                assertEquals("$what: the speed row's pick", function1, site.speed.pick.type)
                assertEquals("$what: the speed row's ints", listOf("I", "I"), listOf(site.speed.picked.type, site.speed.icon.type))
                assertNotEquals("$what: the speed row's icon and choice", site.speed.icon.name, site.speed.picked.name)
                assertEquals("$what: a switch row's listener", checkedListener, site.toggle.listener.type)
                assertEquals("$what: a switch row's state", "Z", site.toggle.on.type)
                assertEquals("$what: a switch row's ints", listOf("I", "I"), listOf(site.toggle.title.type, site.toggle.icon.type))
                assertNotEquals("$what: a switch row's icon and title", site.toggle.icon.name, site.toggle.title.name)
                assertEquals("$what: three kinds of row", 3, setOf(site.click.type, site.speed.type, site.toggle.type).size)

                val stock = site.presenter.code()
                patch.applyLongPressButtons(site)
                val show = patch.mutableClassDefBy(site.presenterType).methods.single { it.key() == site.presenter.key() }
                show.assertAsksFirst(what, stock)
                assertStubsFilled(what, patch.mutableClassDefBy(LONG_PRESS_BUTTONS).methods, site)
            }
        }
    }

    /**
     * In each of the version's builds the buttons hold the reel still through the Reels controller (#943):
     * its pause, its one (String, long, boolean, boolean, boolean) resume, its current player and the
     * playing check taking that player are found, and the stubs call them the way a tap on a reel does.
     */
    @Test
    fun eachDeclaredBuildHoldsTheReelStillUnderTheButtons() {
        for (bundle in bundles()) {
            val name = if (bundle.extension == "apk") bundle.parentFile.name else bundle.name
            val holders = FixtureDex.classesLoading(bundle, REELS_PLAYER_PAUSE).map { it.type }.toSet()
            assertTrue("$name: a class loads \"$REELS_PLAYER_PAUSE\"", holders.isNotEmpty())
            for ((read, classesOf) in listOf("copied" to FixtureDex::classes, "as read" to FixtureDex::classesAsRead)) {
                val what = "$name ($read)"
                val classes = FixtureDex.withStringPools(bundle, classesOf(bundle, holders).values)
                val patch = PatchContexts.of(classes + ExtensionDex.classDef(LONG_PRESS_BUTTONS))
                val site = patch.findLongPressPause()
                assertNotNull("$what: the Reels controller's pause and resume", site)
                site!!
                assertTrue("$what: the controller is public", AccessFlags.PUBLIC.isSet(patch.classDefByOrNull(site.controller)!!.accessFlags))
                for (call in listOf(site.pause, site.resume, site.current, site.isPlaying)) {
                    assertEquals("$what: ${call.name} is the controller's", site.controller, call.definingClass)
                    assertTrue("$what: ${call.name} is public", AccessFlags.PUBLIC.isSet(call.accessFlags))
                    assertTrue("$what: ${call.name} isn't static", !AccessFlags.STATIC.isSet(call.accessFlags))
                }
                assertEquals("$what: the pause", listOf(string, "Z", "Z", "V"), site.pause.parameterTypes.map(Any::toString) + site.pause.returnType)
                assertEquals("$what: the resume", listOf(string, "J", "Z", "Z", "Z", "V"), site.resume.parameterTypes.map(Any::toString) + site.resume.returnType)
                assertEquals("$what: the current player takes nothing", 0, site.current.parameterTypes.size)
                assertEquals("$what: the playing check takes the current player", listOf(site.current.returnType, "Z"), site.isPlaying.parameterTypes.map(Any::toString) + site.isPlaying.returnType)

                patch.applyLongPressPause(site)
                assertPauseFilled(what, patch.mutableClassDefBy(LONG_PRESS_BUTTONS).methods, site)
            }
        }
    }

    /** A controller shaped like 457's is found, and each way a build can differ leaves the reel playing with nothing filled. */
    @Test
    fun aControllerThePatchCantReadLeavesTheReelPlaying() {
        val patch = PatchContexts.of(controller())
        val found = patch.findLongPressPause()
        assertNotNull("the stand-in controller", found)
        assertEquals(controllerType, found!!.controller)
        assertEquals("the four calls", listOf("pause", "resume1", "current1", "isPlaying1"), listOf(found.pause, found.resume, found.current, found.isPlaying).map { it.name })

        val cases = mapOf(
            "no pause" to controller(loadsPause = false),
            "the controller isn't public" to controller(public = false),
            "no resume" to controller(resumes = 0),
            "two resumes" to controller(resumes = 2),
            "two calls answer the player" to controller(currents = 2),
            "two playing checks" to controller(checks = 2),
            "no stubs" to controller(stubs = false),
        )
        for ((what, classes) in cases) assertNull("$what: left out", PatchContexts.of(classes).findLongPressPause())

        patch.applyLongPressPause(found)
        assertPauseFilled("the stand-in", patch.mutableClassDefBy(LONG_PRESS_BUTTONS).methods, found)
    }

    /**
     * The pause stubs call the controller the way a tap on a reel does: the pause with the tap's reason
     * and true, true; the resume with the tap's reason, no delay, then true, false, false; the playing
     * check asks the current player first and answers -1 without one.
     */
    private fun assertPauseFilled(what: String, stubs: Collection<Method>, site: LongPressPause) {
        fun stub(name: String) = stubs.single { it.name == name && it.parameterTypes.size == 1 }
        fun refs(name: String) = stub(name).code().mapNotNull { it.reference()?.toString() }
        fun literals(name: String) = stub(name).code().filterIsInstance<WideLiteralInstruction>().map { it.wideLiteral }
        fun text(method: Method) = "${method.definingClass}->${method.name}(${method.parameterTypes.joinToString("")})${method.returnType}"
        assertEquals("$what: reelPlaying asks the current player and whether it plays", listOf(site.controller, text(site.current), text(site.isPlaying)), refs("reelPlaying"))
        assertEquals("$what: reelPlaying answers -1 without a player", listOf(-1L), literals("reelPlaying"))
        assertEquals("$what: pauseReel pauses as a tap does", listOf(site.controller, TAP_PAUSE_REASON, text(site.pause)), refs("pauseReel"))
        assertEquals("$what: pauseReel's flags", listOf(1L), literals("pauseReel"))
        assertEquals("$what: resumeReel resumes as a tap does", listOf(site.controller, TAP_RESUME_REASON, text(site.resume)), refs("resumeReel"))
        assertEquals("$what: resumeReel's delay and flags", listOf(0L, 1L, 0L, 0L), literals("resumeReel"))
    }

    /** A sheet shaped like 457's is found, and each way a build can differ leaves the sheet alone with nothing changed. */
    @Test
    fun aSheetThePatchCantReadIsLeftAloneUnchanged() {
        val found = PatchContexts.of(sheet()).findLongPressButtons()
        assertNotNull("the stand-in sheet", found)
        assertEquals(presenter, found!!.presenterType)
        assertEquals("the plain row's icon is the int handed getIconDrawable()", "icon", found.click.icon.name)
        assertEquals("the plain row's label", "label", found.click.label.name)
        assertEquals("the speed row's icon", "speedIcon", found.speed.icon.name)
        assertEquals("the speed row's choice", "picked", found.speed.picked.name)
        assertEquals("the switch row's icon", "toggleIcon", found.toggle.icon.name)
        assertEquals("the switch row's title", "title", found.toggle.title.name)
        assertEquals("the stamps", "stamps", found.stamps.name)
        assertEquals("the close calls", listOf("dismissed", "closed"), listOf(found.closing.name, found.closed.name))

        val cases = mapOf(
            "no builder" to sheet(loadsName = false),
            "two builders" to sheet(builders = 2),
            "no icon from getIconDrawable" to sheet(iconFromOption = false),
            "settings not public" to sheet(configPublic = false),
            "a jump to the show's start" to sheet(jumpToStart = true),
            "a switch in the show" to sheet(switchInShow = true),
            "no stubs" to sheet(stubs = false),
            "two close interfaces" to sheet(closeFields = 2),
        )
        for ((what, classes) in cases) {
            val patch = PatchContexts.of(classes)
            assertNull("$what: left out", patch.findLongPressButtons())
            val stock = classes.single { it.type == presenter }.methods.single { it.name == "show" }.code()
            val show = patch.classDefByOrNull(presenter)!!.methods.single { it.name == "show" }
            assertStockKept("$what: the show is unchanged", stock, show.code())
            assertEquals("$what: the show is as long", stock.size, show.code().size)
        }

        val patch = PatchContexts.of(sheet())
        val site = patch.findLongPressButtons()!!
        val stock = site.presenter.code()
        patch.applyLongPressButtons(site)
        patch.mutableClassDefBy(presenter).methods.single { it.name == "show" }.assertAsksFirst("the stand-in", stock)
        assertStubsFilled("the stand-in", patch.mutableClassDefBy(LONG_PRESS_BUTTONS).methods, site)
    }

    /** The show starts with the question, a no lands on the stock first instruction, and the rest is the stock code. */
    private fun MutableMethod.assertAsksFirst(what: String, stock: List<Instruction>) {
        val code = code()
        assertEquals(
            "$what: the hook's shape",
            listOf(Opcode.INVOKE_STATIC_RANGE, Opcode.MOVE_RESULT, Opcode.IF_EQZ, Opcode.RETURN_VOID),
            code.take(4).map { it.opcode },
        )
        assertEquals("$what: the question", LONG_PRESS_SHOW, code[0].reference().toString())
        val registers = implementation!!.registerCount
        val range = code[0] as RegisterRangeInstruction
        assertEquals("$what: this and the Context", listOf(registers - 2, registers - 1), (range.startRegister until range.startRegister + range.registerCount).toList())
        assertEquals("$what: the answer in the first local", 0, (code[1] as OneRegisterInstruction).registerA)
        assertEquals("$what: tested is the answer", 0, (code[2] as OneRegisterInstruction).registerA)
        val branch = implementation!!.instructions.elementAt(2) as BuilderOffsetInstruction
        assertEquals("$what: a no goes on to the sheet", 4, branch.target.location.index)
        assertStockKept(what, stock, code.drop(4))
    }

    /** Each stub now reads what the site found, where the extension's own answers nothing. */
    private fun assertStubsFilled(what: String, stubs: Collection<Method>, site: LongPressSite) {
        fun refs(stub: String) = stubs.single { it.name == stub }.code().mapNotNull { it.reference()?.toString() }
        assertTrue("$what: sheetConfig reads the settings", site.configField.toString() in refs("sheetConfig"))
        assertTrue("$what: sheetRows reads the rows", site.rows.toString() in refs("sheetRows"))
        assertTrue("$what: sheetStamps reads the stamps", site.stamps.toString() in refs("sheetStamps"))
        assertTrue("$what: rowIn unwraps", site.wrapper.toString() in refs("rowIn"))
        assertEquals("$what: rowKind tells the three apart", listOf(site.click.type, site.speed.type, site.toggle.type), refs("rowKind"))
        assertTrue("$what: clickIcon reads the icon", site.click.icon.toString() in refs("clickIcon"))
        assertTrue("$what: speedPicked reads the choice", site.speed.picked.toString() in refs("speedPicked"))
        assertTrue("$what: pickSpeed calls the pick", site.speed.pick.toString() in refs("pickSpeed"))
        assertTrue("$what: toggleOn reads the state", site.toggle.on.toString() in refs("toggleOn"))
        assertTrue("$what: toggleTitle reads the title", site.toggle.title.toString() in refs("toggleTitle"))
        assertTrue("$what: sheetClosing dismisses", refs("sheetClosing").any { it.endsWith("->${site.closing.name}()V") })
        assertTrue("$what: sheetClosed closes", refs("sheetClosed").any { it.startsWith("${site.close.type}->${site.closed.name}(") })
        for (stub in LONG_PRESS_STUBS.keys) {
            val kinds = stubs.single { it.name == stub }.code().map { it.opcode }
            val shipped = ExtensionDex.classDef(LONG_PRESS_BUTTONS).methods.single { it.name == stub }.code().map { it.opcode }
            assertNotEquals("$what: $stub is filled", shipped, kinds)
        }
    }

    private fun assertStockKept(what: String, stock: List<Instruction>, kept: List<Instruction>) {
        fun kinds(code: List<Instruction>) = code.map { it.opcode.kind() to it.reference()?.toString() }.filter { it.first != Opcode.NOP }
        assertEquals("$what: Instagram's own code is kept", kinds(stock), kinds(kept))
    }

    private fun Opcode.kind(): Opcode = if (this == Opcode.GOTO_16 || this == Opcode.GOTO_32) Opcode.GOTO else this

    // ---- a stand-in shaped like Instagram 457's ------------------------------------------------

    /**
     * The builder loads the experiment's name and makes the settings, a plain row with an icon from
     * getIconDrawable(), the speed row and a switch row, each added through the settings' one
     * (Object)V, which wraps it. The settings hold the rows, the stamps and the close calls, and the
     * presenter, made from the settings, has the show.
     */
    private fun sheet(
        loadsName: Boolean = true,
        builders: Int = 1,
        iconFromOption: Boolean = true,
        configPublic: Boolean = true,
        jumpToStart: Boolean = false,
        switchInShow: Boolean = false,
        stubs: Boolean = true,
        closeFields: Int = 1,
    ): List<ClassDef> {
        val config = "Lfixture/Config;"
        val wrapper = "Lfixture/Wrapped;"
        val close = "Lfixture/Close;"
        val click = "Lfixture/ClickRow;"
        val speed = "Lfixture/SpeedRow;"
        val toggle = "Lfixture/ToggleRow;"
        val option = "Lfixture/Option;"
        val icon = if (iconFromOption) {
            """
                sget-object v3, $option->CAPTIONS:$option
                invoke-virtual { v3 }, $option->getIconDrawable()I
                move-result v3
            """
        } else {
            "const v3, 0x7f080001"
        }
        val build = """
            new-instance v0, $config
            invoke-direct { v0 }, $config-><init>()V
            const-string v1, "${if (loadsName) LONG_PRESS_REDESIGN else "clips_other"}"
            const/4 v2, 0x0
            ${icon.trimIndent().replace("\n", "\n            ")}
            const/4 v4, 0x0
            new-instance v5, $click
            invoke-direct { v5, v2, v1, v4, v3 }, $click-><init>(${clickListener}${string}II)V
            invoke-virtual { v0, v5 }, $config->add($objectType)V
            new-instance v5, $speed
            invoke-direct { v5 }, $objectType-><init>()V
            iput-object v1, v5, $speed->title:Ljava/lang/CharSequence;
            iput-object v2, v5, $speed->labels:$list
            iput v4, v5, $speed->picked:I
            iput v3, v5, $speed->speedIcon:I
            iput-object v2, v5, $speed->pick:$function1
            invoke-virtual { v0, v5 }, $config->add($objectType)V
            new-instance v5, $toggle
            invoke-direct { v5 }, $objectType-><init>()V
            const v6, 0x7f130001
            iput v6, v5, $toggle->title:I
            iput-boolean v4, v5, $toggle->on:Z
            iput v3, v5, $toggle->toggleIcon:I
            iput-object v2, v5, $toggle->listener:$checkedListener
            invoke-virtual { v0, v5 }, $config->add($objectType)V
            return-object v0
        """
        val builderMethods = (1..builders).map { method("Lfixture/Builder;", "build$it", listOf(context), config, 7, build) }
        val show = when {
            jumpToStart -> """
                :top
                iget-object v0, p0, $presenter->config:$config
                if-eqz v0, :top
                return-void
            """
            switchInShow -> """
                const/4 v0, 0x0
                packed-switch v0, :cases
                return-void
                :one
                return-void
                :cases
                .packed-switch 0x0
                    :one
                .end packed-switch
            """
            else -> """
                iget-object v0, p0, $presenter->config:$config
                iget-object v0, v0, $config->rows:$list
                return-void
            """
        }
        val configFields = listOf("rows" to list, "stamps" to list) + (1..closeFields).map { "close$it" to close }
        return listOf(
            classDef("Lfixture/Builder;", builderMethods),
            classDef(
                config,
                listOf(
                    method(config, "<init>", emptyList(), "V", 0, "return-void"),
                    method(
                        config, "add", listOf(objectType), "V", 2,
                        """
                            iget-object v0, p0, $config->rows:$list
                            new-instance v1, $wrapper
                            invoke-direct { v1 }, $objectType-><init>()V
                            iput-object p1, v1, $wrapper->row:$objectType
                            invoke-interface { v0, v1 }, $list->add($objectType)Z
                            return-void
                        """,
                    ),
                ),
                configFields,
                public = configPublic,
            ),
            classDef(wrapper, emptyList(), listOf("row" to objectType)),
            classDef(
                close,
                listOf(abstract(close, "dismissed", emptyList()), abstract(close, "closed", listOf("Lfixture/Logger;", "Ljava/lang/Long;"))),
                isInterface = true,
            ),
            classDef(
                click,
                listOf(
                    method(
                        click, "<init>", listOf(clickListener, string, "I", "I"), "V", 0,
                        """
                            invoke-direct { p0 }, $objectType-><init>()V
                            iput-object p2, p0, $click->label:$string
                            iput-object p1, p0, $click->listener:$clickListener
                            iput p3, p0, $click->titleRes:I
                            iput p4, p0, $click->icon:I
                            return-void
                        """,
                    ),
                ),
                listOf("listener" to clickListener, "label" to string, "titleRes" to "I", "icon" to "I"),
            ),
            classDef(
                speed, emptyList(),
                listOf("title" to "Ljava/lang/CharSequence;", "labels" to list, "picked" to "I", "speedIcon" to "I", "pick" to function1),
            ),
            classDef(toggle, emptyList(), listOf("title" to "I", "on" to "Z", "toggleIcon" to "I", "listener" to checkedListener)),
            classDef(
                presenter,
                listOf(
                    method(
                        presenter, "<init>", listOf(config), "V", 0,
                        """
                            invoke-direct { p0 }, $objectType-><init>()V
                            iput-object p1, p0, $presenter->config:$config
                            iget-object p1, p1, $config->rows:$list
                            return-void
                        """,
                    ),
                    method(presenter, "show", listOf(context), "V", 2, show),
                ),
                listOf("config" to config),
            ),
        ) + if (stubs) listOf(bridges()) else emptyList()
    }

    private val controllerType = "Lfixture/ReelsController;"
    private val player = "Lfixture/Player;"

    /**
     * A Reels controller like 457's: the pause loading its trace, the resume, the current player and the
     * playing check taking it, numbered when there are more than one. Beside them, what isn't the
     * playing check: a boolean method taking a String, one taking a class no call answers, and a static
     * call answering the player.
     */
    private fun controller(
        loadsPause: Boolean = true,
        public: Boolean = true,
        resumes: Int = 1,
        currents: Int = 1,
        checks: Int = 1,
        stubs: Boolean = true,
    ): List<ClassDef> {
        val pause = method(
            controllerType, "pause", listOf(string, "Z", "Z"), "V", 1,
            """
                const-string v0, "${if (loadsPause) REELS_PLAYER_PAUSE else "ClipsVideoPlayerController.other"}"
                return-void
            """,
        )
        val methods = listOf(pause) +
            (1..resumes).map { method(controllerType, "resume$it", listOf(string, "J", "Z", "Z", "Z"), "V", 2, "return-void") } +
            (1..currents).map { method(controllerType, "current$it", emptyList(), player, 1, "const/4 v0, 0x0\nreturn-object v0") } +
            (1..checks).map { method(controllerType, "isPlaying$it", listOf(player), "Z", 1, "const/4 v0, 0x0\nreturn v0") } +
            listOf(
                method(controllerType, "isNamed", listOf(string), "Z", 1, "const/4 v0, 0x0\nreturn v0"),
                method(controllerType, "isOther", listOf("Lfixture/Other;"), "Z", 1, "const/4 v0, 0x0\nreturn v0"),
                method(controllerType, "shared", listOf(controllerType), player, 1, "const/4 v0, 0x0\nreturn-object v0", static = true),
            )
        return listOf(classDef(controllerType, methods, public = public), classDef(player, emptyList())) +
            listOf(bridges(pause = stubs))
    }

    /** The extension's LongPressButtons as the bundle merges it: the hook and every stub, each answering nothing. */
    private fun bridges(pause: Boolean = true): ClassDef = classDef(
        LONG_PRESS_BUTTONS,
        listOf(method(LONG_PRESS_BUTTONS, "show", listOf(objectType, context), "Z", 1, "const/4 v0, 0x0\nreturn v0", static = true)) +
            (LONG_PRESS_STUBS + if (pause) LONG_PRESS_PAUSE_STUBS else emptyMap()).map { (name, signature) ->
                val returns = signature.substringAfter(')')
                val body = when {
                    returns == "V" -> "return-void"
                    returns.length == 1 -> "const/4 v0, 0x0\nreturn v0"
                    else -> "const/4 v0, 0x0\nreturn-object v0"
                }
                method(LONG_PRESS_BUTTONS, name, typesIn(signature.substringAfter('(').substringBefore(')')), returns, 1, body, static = true)
            },
    )

    /** The types of a descriptor's parameter list, which here holds only classes and primitives. */
    private fun typesIn(descriptors: String): List<String> {
        val types = mutableListOf<String>()
        var at = 0
        while (at < descriptors.length) {
            val end = if (descriptors[at] == 'L') descriptors.indexOf(';', at) + 1 else at + 1
            types += descriptors.substring(at, end)
            at = end
        }
        return types
    }

    private fun method(
        owner: String,
        name: String,
        parameters: List<String>,
        returns: String,
        registers: Int,
        body: String,
        static: Boolean = false,
    ): Method {
        val total = registers + (if (static) 0 else 1) + parameters.size
        val flags = AccessFlags.PUBLIC.value or if (static) AccessFlags.STATIC.value else 0
        val mutable = MutableMethod(
            ImmutableMethod(
                owner, name, parameters.map { ImmutableMethodParameter(it, null, null) }, returns, flags, null, null,
                ImmutableMethodImplementation(total, emptyList(), null, null),
            ),
        )
        mutable.addInstructionsWithLabels(0, body.trimIndent())
        return ImmutableMethod.of(mutable)
    }

    private fun abstract(owner: String, name: String, parameters: List<String>): Method = ImmutableMethod(
        owner, name, parameters.map { ImmutableMethodParameter(it, null, null) }, "V",
        AccessFlags.PUBLIC.value or AccessFlags.ABSTRACT.value, null, null, null,
    )

    private fun classDef(
        type: String,
        methods: List<Method>,
        fields: List<Pair<String, String>> = emptyList(),
        public: Boolean = true,
        isInterface: Boolean = false,
    ): ClassDef =
        ImmutableClassDef(
            type,
            (if (public) AccessFlags.PUBLIC.value else 0) or
                if (isInterface) AccessFlags.INTERFACE.value or AccessFlags.ABSTRACT.value else AccessFlags.FINAL.value,
            "Ljava/lang/Object;", null, null, null,
            fields.map { (name, fieldType) -> ImmutableField(type, name, fieldType, AccessFlags.PUBLIC.value, null, null, null) },
            methods,
        )

    /** The classes a class names in its fields and code, so a sliced fixture still holds what the patch reads. */
    private fun ClassDef.namedTypes(): List<String> =
        (fields.map { it.type } + methods.flatMap { method ->
            method.code().flatMap { instruction ->
                when (val reference = instruction.reference()) {
                    is MethodReference -> listOf(reference.definingClass, reference.returnType) + reference.parameterTypes.map(Any::toString)
                    is FieldReference -> listOf(reference.definingClass, reference.type)
                    is TypeReference -> listOf(reference.type)
                    else -> emptyList()
                }
            }
        }).filter { it.startsWith("L") }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Method.key(): String = name + parameterTypes.joinToString(prefix = "(", postfix = ")")

    private fun Instruction.reference() = (this as? ReferenceInstruction)?.reference
}
