/*
 * Copyright 2026 Hushfacebook contributors
 * https://github.com/SysAdminDoc/Hushfacebook
 *
 * Modified for HushGram (Instagram), 2026.
 */
package app.morphe.patches.instagram.misc.settings

import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.mutableClassDefByOrNull
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.INSTAGRAM_APPLICATION
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.addInstructionsAtControlFlowLabel
import app.morphe.util.superclassChain
import com.android.tools.smali.dexlib2.Opcode

internal const val ENTRY = "$EXTENSION_PACKAGE/settings/SettingsEntry;"

/**
 * The activity every launcher alias of Instagram targets, and the one the settings shortcut opens.
 * A manifest name is never obfuscated.
 */
internal const val MAIN_ACTIVITY = "Lcom/instagram/mainactivity/InstagramMainActivity;"

/**
 * The first class in [type]'s hierarchy, as far as the APK carries it, that declares this
 * method with a body.
 */
internal fun declaredInHierarchy(
    type: String,
    name: String,
    vararg parameters: String,
): MutableMethod = superclassChain(type)
    .mapNotNull { mutableClassDefByOrNull(it) }
    .firstNotNullOfOrNull { classDef ->
        classDef.methods.singleOrNull { method ->
            method.name == name && method.returnType == "V" && method.implementation != null &&
                method.parameterTypes.map { it.toString() } == parameters.toList()
        }
    } ?: throw PatchException("No class of $type's hierarchy declares $name(${parameters.joinToString("")})V")

/**
 * Makes the HushGram screen reachable from a long press on the Instagram logo at the top of Home,
 * from a long-press shortcut on Instagram's launcher icon and from a row at the top of Instagram's
 * Settings and activity screen. The shortcut opens Instagram's main activity with an extra, and the
 * screen opens over it once it resumes. A default-off choice also gives one native navigation tab's
 * long press to the same settings entry. The row is found by the strings its screen's factory puts
 * in the arguments, and the logo by the classes Home's header and its title view keep their names
 * in. Every other name used here is a manifest component or a framework or androidx override or
 * call. Nothing is added to the manifest.
 */
@Suppress("unused")
val settingsPatch = patch(
    name = "HushGram settings",
    description = "Adds a HushGram settings page to Instagram. Open it by long-pressing the Instagram logo at the top " +
        "of your feed (or the feed's name in its place) or Instagram's icon, or from the top of Settings and activity. " +
        "Turn features on or off there, pause HushGram and save diagnostics. Works as soon as you patch it in, with no switch.",
    default = true,
) {
    category("Settings")
    dependsOn(instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        // The two binding variants and the returned view must be proved before startup is edited.
        val navigation = navigationEntryTargets()
        // Before each return of the application's onCreate, after Instagram's own startup, which
        // is when the shortcut is published and the activity callbacks that open the screen are
        // registered. On the return's own label, so a branch onto a return runs it too.
        val applicationOnCreate = declaredInHierarchy(INSTAGRAM_APPLICATION, "onCreate")
        val returns = applicationOnCreate.implementation!!.instructions.withIndex()
            .filter { it.value.opcode == Opcode.RETURN_VOID }
            .map { it.index }
        if (returns.isEmpty()) throw PatchException("$INSTAGRAM_APPLICATION.onCreate never returns")
        returns.asReversed().forEach { index ->
            applicationOnCreate.addInstructionsAtControlFlowLabel(
                index,
                "invoke-static/range { p0 .. p0 }, $ENTRY->onApplicationCreate(Landroid/content/Context;)V",
            )
        }

        // The main activity is singleTop, so a shortcut tap while it's on top arrives here and not
        // as a new activity. A fresh activity is seen by the lifecycle callbacks instead.
        declaredInHierarchy(MAIN_ACTIVITY, "onNewIntent", "Landroid/content/Intent;").addInstruction(
            0,
            "invoke-static/range { p0 .. p1 }, $ENTRY->onNewIntent(Landroid/app/Activity;Landroid/content/Intent;)V",
        )

        // Instagram publishes shortcuts of its own, and the newest push goes first, so the
        // HushGram shortcut could end up last, where a launcher that shows only a few cuts it off.
        // Each of those calls now goes through the extension, which puts it back in front
        // afterwards. Framework names only, which the obfuscator keeps.
        rerouteShortcutCalls()

        // A launcher that shows no shortcuts on a long press still gets there from Instagram's
        // own settings.
        addSettingsRow()
        preserveSettingsState()
        addNavigationEntry(navigation)

        // And from inside Instagram, a long press on the logo at the top of Home. A build where
        // that isn't found in exactly one place keeps its logo as it was, with a note, and the
        // rest of this patch still goes in. Home's newer header gives its logo no long press, so
        // there the logo view gets one when the header keeps it. On accounts whose Home header is
        // the screen's top bar, its title (the logo, or the feed's name) gets the same long press.
        hookLogoLongPress()
        hookMergedLogoLongPress()
        hookDelegateLogoLongPress()
    }
}
