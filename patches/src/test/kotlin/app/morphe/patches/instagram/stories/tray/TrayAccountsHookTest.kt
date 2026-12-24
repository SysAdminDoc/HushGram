/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.stories.tray

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.misc.extension.SETTINGS_STATUS
import app.morphe.patches.instagram.stories.seen.StoryTrayOrderHookTest
import app.morphe.patches.instagram.stories.seen.findStoryRings
import app.morphe.patches.instagram.stories.seen.findStoryTray
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction31i
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** What Hide stories you've muted (#977) and Hide stories from business and creator accounts (#940) read on each declared build. */
class TrayAccountsHookTest {
    /** The stubs are static in the extension the bundle ships, each taking one Object. */
    @Test
    fun theStubsAreInTheExtension() {
        val methods = ExtensionDex.classDef(TRAY_ACCOUNTS).methods
        for ((name, returns) in listOf("muted" to "I", "owner" to OBJECT, "professional" to "I", "accountType" to "I")) {
            val stub = methods.single { it.name == name }
            assertEquals("$name($OBJECT)$returns", "${stub.name}(${stub.parameterTypes.joinToString("")})${stub.returnType}")
            assertTrue("$name isn't static", AccessFlags.STATIC.isSet(stub.accessFlags))
        }
    }

    /**
     * On each declared build the reel's muted flag is one public boolean the reel takes from the
     * response's muted getter, the User answers is_professional_account and account_type through
     * public getters, and the filled stubs read exactly those.
     */
    @Test
    fun eachDeclaredBuildReadsTheMutedFlagAndTheOwnersType() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        var builds = 0
        for (version in versions) {
            val fixtures = Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } +
                Fixtures.otherBuilds().filter { it.parentFile.name.contains("-$version-") }
            for (bundle in fixtures) {
                checkBuild(bundle)
                builds++
            }
        }
        assertEquals("a retained build has no fixture", Fixtures.BUILDS, builds)
    }

    private fun checkBuild(bundle: File) {
        val USER = FixtureDex.models(bundle).user
        val label = bundle.parentFile.name.takeIf { bundle.name == "base.apk" } ?: bundle.name
        val context = PatchContexts.of(accountsClasses(bundle))
        val tray = context.findStoryTray(context.findStoryRings().reelClass, WATCHED_STORIES, WATCHED_HIDE)

        val muted = context.findReelMuted(tray)
        assertEquals("$label: the flag is the reel's", tray.reelClass, muted.field.definingClass)
        val field = context.classDefBy(tray.reelClass).fields.single { it.name == muted.field.name && it.type == "Z" }
        assertTrue("$label: a public instance boolean", AccessFlags.PUBLIC.isSet(field.accessFlags) && !AccessFlags.STATIC.isSet(field.accessFlags))
        val intf = context.classDefBy(TRAY_ITEM_INTF).methods.filter { it.parameterTypes.isEmpty() && it.returnType == "Ljava/lang/Boolean;" }.map { it.name }
        val takes = context.classDefBy(tray.reelClass).methods.filter { method ->
            method.code().any { it.opcode == Opcode.IPUT_BOOLEAN && it.field()?.name == muted.field.name } &&
                method.code().any { it.opcode == Opcode.INVOKE_INTERFACE && (it as ReferenceInstruction).reference.toString().let { call -> intf.any { name -> call == "$TRAY_ITEM_INTF->$name()Ljava/lang/Boolean;" } } }
        }
        assertTrue("$label: the reel takes the flag from the response", takes.isNotEmpty())

        val ownerType = context.findReelOwnerType(tray)
        assertEquals("$label: the owner getter Stories priority reads", tray.identity.owner, ownerType.owner)
        assertEquals("Ljava/lang/Boolean;", ownerType.professional.returnType)
        assertEquals("Ljava/lang/Integer;", ownerType.accountType.returnType)

        assertEquals("$label: as built the muted switch isn't offered", 0, context.status(TRAY_MUTED_STATUS))
        assertEquals("$label: as built the account type switch isn't offered", 0, context.status(TRAY_PAGES_STATUS))
        context.hookTrayAccounts(muted, ownerType)
        assertEquals("$label: the muted reader matched, so its switch is offered", 1, context.status(TRAY_MUTED_STATUS))
        assertEquals("$label: the account type reader matched, so its switch is offered", 1, context.status(TRAY_PAGES_STATUS))
        assertEquals("$label: the family's own status is the patch's to set", 0, context.status("storiesTray"))
        val stubs = context.mutableClassDefBy(TRAY_ACCOUNTS).methods
        fun reads(name: String) = stubs.single { it.name == name }.code().mapNotNull { (it as? ReferenceInstruction)?.reference?.toString() }
        assertTrue("$label: muted reads the flag", muted.field.toString() in reads("muted"))
        assertTrue("$label: owner asks the reel's owner", ownerType.owner.toString() in reads("owner"))
        assertTrue("$label: professional asks is_professional_account",
            "$USER->${ownerType.professional.name}()Ljava/lang/Boolean;" in reads("professional"))
        assertTrue("$label: accountType asks account_type",
            "$USER->${ownerType.accountType.name}()Ljava/lang/Integer;" in reads("accountType"))
    }

    /** A response without its muted getter leaves Hide stories you've muted out, and changes nothing. */
    @Test
    fun aResponseWithoutItsMutedGetterLeavesTheSwitchOut() {
        val classes = accountsClasses(Fixtures.files { it.extension == "apks" }.first())
        val trimmed = classes.map { classDef ->
            if (classDef.type != REEL_RESPONSE) classDef else ImmutableClassDef(
                classDef.type, classDef.accessFlags, classDef.superclass, classDef.interfaces, classDef.sourceFile,
                classDef.annotations, classDef.fields,
                classDef.methods.filterNot { it.parameterTypes.isEmpty() && it.returnType == "Ljava/lang/Boolean;" },
            )
        }
        val moved = PatchContexts.of(trimmed)
        val tray = moved.findStoryTray(moved.findStoryRings().reelClass, WATCHED_STORIES, WATCHED_HIDE)
        assertThrows(PatchException::class.java) { moved.findReelMuted(tray) }
        assertNull(moved.findReelMutedOrWarn(tray))
        moved.hookTrayAccounts(moved.findReelMutedOrWarn(tray), moved.findReelOwnerTypeOrWarn(tray))
        val stub = moved.mutableClassDefBy(TRAY_ACCOUNTS).methods.single { it.name == "muted" }.code()
        assertTrue("a refusal leaves the stub as built", stub.none { it.opcode == Opcode.IGET_BOOLEAN })
        assertEquals("without its reader Hide stories you've muted isn't offered", 0, moved.status(TRAY_MUTED_STATUS))
        assertEquals("the account type reader still matched", 1, moved.status(TRAY_PAGES_STATUS))
    }

    /**
     * A User without its account_type getter leaves Hide stories from business and creator accounts out, and changes nothing.
     * 458 has no getter and keeps the field in a holder its refresh fills, so there the refresh asks for another key instead.
     */
    @Test
    fun anOwnerWithoutItsAccountTypeLeavesThatSwitchOut() {
        val bundle = Fixtures.files { it.extension == "apks" }.first()
        val USER = FixtureDex.models(bundle).user
        val classes = accountsClasses(bundle)
        val accountType = "account_type".hashCode()
        fun Method.withoutAccountType(): Method {
            val code = implementation ?: return this
            if (code.instructions.none { it.opcode == Opcode.CONST && (it as NarrowLiteralInstruction).narrowLiteral == accountType }) return this
            val asked = code.instructions.map { instruction ->
                if (instruction.opcode == Opcode.CONST && (instruction as NarrowLiteralInstruction).narrowLiteral == accountType) {
                    ImmutableInstruction31i(Opcode.CONST, (instruction as OneRegisterInstruction).registerA, accountType + 1)
                } else instruction
            }
            return ImmutableMethod(definingClass, name, parameters, returnType, accessFlags, annotations, hiddenApiRestrictions,
                ImmutableMethodImplementation(code.registerCount, asked, code.tryBlocks, code.debugItems))
        }
        val trimmed = classes.map { classDef ->
            if (classDef.type != USER) classDef else ImmutableClassDef(
                classDef.type, classDef.accessFlags, classDef.superclass, classDef.interfaces, classDef.sourceFile,
                classDef.annotations, classDef.fields,
                classDef.methods.filterNot { it.parameterTypes.isEmpty() && it.returnType == "Ljava/lang/Integer;" }.map { it.withoutAccountType() },
            )
        }
        assertTrue("$USER still keeps account_type", trimmed.single { it.type == USER }.methods.none { method ->
            method.implementation?.instructions?.any { (it as? NarrowLiteralInstruction)?.narrowLiteral == accountType } == true
        })
        val moved = PatchContexts.of(trimmed)
        val tray = moved.findStoryTray(moved.findStoryRings().reelClass, WATCHED_STORIES, WATCHED_HIDE)
        assertThrows(PatchException::class.java) { moved.findReelOwnerType(tray) }
        assertNull(moved.findReelOwnerTypeOrWarn(tray))
        moved.hookTrayAccounts(moved.findReelMutedOrWarn(tray), moved.findReelOwnerTypeOrWarn(tray))
        val owner = moved.mutableClassDefBy(TRAY_ACCOUNTS).methods.single { it.name == "owner" }.code()
        assertTrue("a refusal leaves the owner stub as built", owner.none { it.opcode == Opcode.INVOKE_VIRTUAL })
        assertEquals("without its reader Hide stories from business and creator accounts isn't offered", 0, moved.status(TRAY_PAGES_STATUS))
        assertEquals("the muted reader still matched", 1, moved.status(TRAY_MUTED_STATUS))
    }

    /**
     * The classes the finders read on [bundle]: those the tray order finders read, the classes
     * loading the response's "muted" key and their string pools, the response, its interface, the
     * User, and the extension's own.
     */
    private fun accountsClasses(bundle: File): List<ClassDef> {
        val USER = FixtureDex.models(bundle).user
        val tray = StoryTrayOrderHookTest().trayClasses(bundle)
        val writers = FixtureDex.withStringPools(bundle, FixtureDex.classesLoading(bundle, REEL_MUTED_KEY))
        val models = FixtureDex.classes(bundle, setOf(REEL_RESPONSE, TRAY_ITEM_INTF, USER) + FixtureDex.models(bundle).holders).values
        val extension = listOf(WATCHED_STORIES, TRAY_ACCOUNTS, SETTINGS_STATUS).map { ExtensionDex.classDef(it) }
        return (tray + writers + models + extension).map { ImmutableClassDef.of(it) }.distinctBy { it.type }
    }

    /** What SettingsStatus' [name] answers: 1 once the patch switched it on, 0 as built. */
    private fun BytecodePatchContext.status(name: String): Int =
        (classDefBy(SETTINGS_STATUS).methods.first { it.name == name }.implementation!!.instructions.first() as NarrowLiteralInstruction).narrowLiteral

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Instruction.field(): FieldReference? = (this as? ReferenceInstruction)?.reference as? FieldReference

    private companion object {
        const val OBJECT = "Ljava/lang/Object;"
        const val USER = "Lcom/instagram/user/model/User;"
    }
}
