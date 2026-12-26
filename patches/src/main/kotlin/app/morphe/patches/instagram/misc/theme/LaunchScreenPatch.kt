/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.theme

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.decode
import app.morphe.patcher.patch.document
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.resourceFile
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.methodsCalling
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.extension.stringLoadedAt
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

private const val PATCH = "HushGram launch screen"

/** The theme Instagram's launcher activities wear, whose Android 12 version names the launch screen's icon. */
internal const val INSTAGRAM_LAUNCH_THEME = "Base.Theme.Launcher"

/** The theme the patch adds, which the extension's LaunchScreen hands to Android by this name. */
internal const val LAUNCH_THEME = "HushGramLaunchScreen"

/** The drawable the patch adds for HushGram's mark. */
internal const val LAUNCH_MARK = "hushgram_launch_mark"

internal const val SPLASH_ICON = "android:windowSplashScreenAnimatedIcon"
internal const val SPLASH_BRANDING = "android:windowSplashScreenBrandingImage"
internal const val SPLASH_BACKGROUND = "android:windowSplashScreenBackground"

/** The version of [LAUNCH_THEME] filled with one AccentHue's color, as LaunchScreen names it. */
internal fun launchTheme(hue: String): String = "${LAUNCH_THEME}_$hue"

/**
 * The colors the launch screen can be filled with (#528), by the AccentHue each stands for: Instagram's
 * blue, every fixed color and Material You's wallpaper tone. Android draws that screen from the theme
 * alone, before HushGram can change any color, so a typed color has no theme of its own and the
 * extension picks the nearest of these.
 */
internal val LAUNCH_FILLS: Map<String, String> = linkedMapOf("BLUE" to "#ff0095f6") +
    ACCENT_PALETTES.filter { it.name != CUSTOM }.associate { it.name to "#ff%06x".format(it.shades.getValue(AccentRole.FILL)) } +
    (WALLPAPER to systemColor(AccentRole.FILL))

/**
 * The fills Android 14 and newer draw instead, from values-v34, by hue: Material You's wallpaper tone
 * from the role token Accent color's fill takes there (#1223), since a theme or contrast setting moves
 * the roles off the accent family's steps. Android picks the version by itself, so LaunchScreen names
 * the same theme on every Android.
 */
internal val LAUNCH_FILLS_V34: Map<String, String> = mapOf(WALLPAPER to roleColor(AccentRole.FILL))

/** Where [LAUNCH_FILLS_V34] go. */
internal const val STYLES_V34 = "res/values-v34/styles.xml"

private const val EMPTY_STYLES = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<resources>\n</resources>\n"

internal const val LAUNCH_SCREEN = "$EXTENSION_PACKAGE/misc/LaunchScreen;"
internal const val INSTAGRAM_LOGO = "$LAUNCH_SCREEN->instagramLogo(I)I"

/** The same hook for a check that answers with an object, null meaning no animation (452). */
internal const val INSTAGRAM_LOGO_MODE = "$LAUNCH_SCREEN->instagramLogo(Ljava/lang/Object;)Ljava/lang/Object;"

/** Instagram's main screen, which every launcher alias opens. */
internal const val MAIN_ACTIVITY = "Lcom/instagram/mainactivity/InstagramMainActivity;"

/**
 * The extra Instagram's start screen hands its main screen when Instagram's logo animation should
 * follow Android's launch screen, as a copy of that screen drawn over the app.
 */
internal const val POST_SPLASH_EXTRA = "extra_post_splash_screen_animation_enabled"

private const val INTENT = "Landroid/content/Intent;"
private const val CONTEXT = "Landroid/content/Context;"
private const val USER_SESSION = "Lcom/instagram/common/session/UserSession;"
private const val BOXED_INT = "Ljava/lang/Integer;"
private const val ENUM = "Ljava/lang/Enum;"

/**
 * HushGram's mark, drawn from vectors so it's sharp on every screen: the pink to plum tile of the
 * app's icon with its white H and the ribbon through it. Android 12's launch screen shows an icon in
 * a 160dp square, masked to the middle two thirds, and Instagram's own glyph is 61.333dp across, so
 * the mark is 64dp, centered.
 */
internal val LAUNCH_MARK_XML = """
<?xml version="1.0" encoding="utf-8"?>
<layer-list xmlns:android="http://schemas.android.com/apk/res/android">
    <item android:gravity="center" android:width="64dp" android:height="64dp">
        <shape android:shape="rectangle">
            <corners android:radius="15dp" />
            <gradient android:type="linear" android:angle="315" android:startColor="#FFF0186C" android:endColor="#FF3B0A3D" />
        </shape>
    </item>
    <item android:gravity="center" android:width="64dp" android:height="64dp">
        <vector android:width="64dp" android:height="64dp" android:viewportWidth="100" android:viewportHeight="100">
            <path android:fillColor="#FFFFFFFF" android:pathData="M22,15h15a3,3 0 0 1 3,3v64a3,3 0 0 1 -3,3h-15a3,3 0 0 1 -3,-3v-64a3,3 0 0 1 3,-3z" />
            <path android:fillColor="#FFFFFFFF" android:pathData="M63,15h15a3,3 0 0 1 3,3v64a3,3 0 0 1 -3,3h-15a3,3 0 0 1 -3,-3v-64a3,3 0 0 1 3,-3z" />
            <path android:fillColor="#FFFF7A9E" android:pathData="M11,38C22,36 30,46 42,45C54,44 66,36 80,40C84,41 87,44 88,48L88,58C85,53 82,52 78,52C66,50 54,57 42,57C30,57 22,49 11,50Z" />
        </vector>
    </item>
</layer-list>
""".trimStart()

private fun refuse(why: String): Nothing = throw PatchException("$PATCH: $why")

private fun Document.styles(): List<Element> {
    val list = getElementsByTagName("style")
    return (0 until list.length).map { list.item(it) as Element }
}

private fun Element.items(): List<Element> {
    val list = getElementsByTagName("item")
    return (0 until list.length).map { list.item(it) as Element }
}

/**
 * Adds [LAUNCH_THEME] to one decoded styles.xml: [INSTAGRAM_LAUNCH_THEME] with [LAUNCH_MARK] as the
 * launch screen's icon and no branding image, so "from Meta" goes too. Everything else, the
 * background color and its dark version among it, comes from Instagram's theme. Then one version of it
 * for each of [LAUNCH_FILLS], named by [launchTheme], with that color as the background in both
 * themes. [stylesV34], values-v34's styles.xml when given, gets the versions of those [LAUNCH_FILLS_V34]
 * fills differently. Refuses unless Instagram's theme is there and none of these are.
 */
internal fun addLaunchTheme(styles: Document, stylesV34: Document? = null) {
    val names = styles.styles().map { it.getAttribute("name") }
    if (INSTAGRAM_LAUNCH_THEME !in names) refuse("res/values/styles.xml has no $INSTAGRAM_LAUNCH_THEME")
    (listOf(LAUNCH_THEME) + LAUNCH_FILLS.keys.map(::launchTheme)).firstOrNull { it in names }?.let {
        refuse("res/values/styles.xml already has a $it")
    }
    val namesV34 = stylesV34?.styles()?.map { it.getAttribute("name") }.orEmpty()
    (listOf(LAUNCH_THEME) + LAUNCH_FILLS.keys.map(::launchTheme)).firstOrNull { it in namesV34 }?.let {
        refuse("$STYLES_V34 already has a $it")
    }
    fun Document.add(name: String, parent: String, items: List<Pair<String, String>>) {
        val style = createElement("style")
        style.setAttribute("name", name)
        style.setAttribute("parent", parent)
        for ((item, value) in items) {
            style.appendChild(createElement("item").apply {
                setAttribute("name", item)
                textContent = value
            })
        }
        documentElement.appendChild(style)
    }
    styles.add(LAUNCH_THEME, "@style/$INSTAGRAM_LAUNCH_THEME", listOf(SPLASH_ICON to "@drawable/$LAUNCH_MARK", SPLASH_BRANDING to "@null"))
    for ((hue, color) in LAUNCH_FILLS) styles.add(launchTheme(hue), "@style/$LAUNCH_THEME", listOf(SPLASH_BACKGROUND to color))
    if (stylesV34 != null) {
        for ((hue, color) in LAUNCH_FILLS_V34) stylesV34.add(launchTheme(hue), "@style/$LAUNCH_THEME", listOf(SPLASH_BACKGROUND to color))
    }
}

/**
 * Whether one decoded styles.xml gives [INSTAGRAM_LAUNCH_THEME] a launch screen icon, which is what
 * the theme the patch adds replaces.
 */
internal fun namesSplashIcon(styles: Document): Boolean =
    styles.styles().any { style ->
        style.getAttribute("name") == INSTAGRAM_LAUNCH_THEME && style.items().any { it.getAttribute("name") == SPLASH_ICON }
    }

/**
 * Adds [LAUNCH_THEME], its filled versions and [LAUNCH_MARK]. Refuses unless Instagram's launch theme names the launch
 * screen's icon in its Android 12 version, so a build that drew its launch screen some other way
 * isn't patched blind. Those versions are only read: document() writes its file back, and the
 * patcher re-encodes every file written.
 */
internal fun addLaunchScreen() {
    // Patcher 2.0 decodes only the files a patch asks for. The mark is asked for so one already in
    // the APK shows up and is refused.
    decode("res/values*/styles.xml", "res/drawable*/$LAUNCH_MARK.xml")
    val res = resourceFile("res")
    val v31 = res.listFiles { file -> file.isDirectory && file.name.startsWith("values") && file.name.endsWith("-v31") }
        .orEmpty().map { File(it, "styles.xml") }.filter { it.isFile }
    val builder = DocumentBuilderFactory.newInstance().newDocumentBuilder()
    if (v31.none { namesSplashIcon(builder.parse(it)) }) {
        refuse("no values-v31 styles.xml gives $INSTAGRAM_LAUNCH_THEME a launch screen icon")
    }
    val mark = File(res, "drawable/$LAUNCH_MARK.xml")
    if (mark.exists()) refuse("res/drawable already has a $LAUNCH_MARK")
    // Instagram 460 has no values-v34 styles; Accent color makes its values-v34 colors the same way.
    resourceFile(STYLES_V34, false).takeIf { !it.exists() }?.let { file ->
        file.parentFile.mkdirs()
        file.writeText(EMPTY_STYLES)
    }
    document("res/values/styles.xml").use { styles ->
        document(STYLES_V34).use { stylesV34 -> addLaunchTheme(styles, stylesV34) }
    }
    mark.parentFile.mkdirs()
    mark.writeText(LAUNCH_MARK_XML)
}

/**
 * The theme and the mark. Only the styles files are decoded, and it touches no color.
 */
private val launchThemePatch = patch {
    execute {
        addLaunchScreen()
    }
}

/**
 * The one method reading [POST_SPLASH_EXTRA], and the two answers in it the extension filters, by
 * the index of the move-result that takes each one in. [gateType] is what the check answers with: a
 * boolean (451), an Integer object (452 to 459) or an enum constant (460).
 */
internal class LogoAnswers(val method: MutableMethod, val extra: Int, val gate: Int, val gateType: String) {
    /** Whether the check answers with an object, null for no animation. */
    val gateBoxed get() = gateType != "Z"
}

/**
 * Finds where Instagram decides whether its own logo animation follows Android's launch screen, and
 * checks the extension, before anything changes.
 *
 * The method is the one loading [POST_SPLASH_EXTRA] and reading it with its one
 * Intent.getBooleanExtra. 451 kept it in [MAIN_ACTIVITY]; 452 moved it into a helper class that
 * Redex names, so the method is found by that string and call rather than by its class. Some 454
 * builds ask a string pool for the key instead of loading it (`InstagramMainActivity;->A0w` asks
 * `LX/0027;->A00` on 386014757), so the string counts either way. An answer of
 * true draws Instagram's copy of its launch screen over the app. Otherwise its one (Context,
 * UserSession) check, the test that Android is 12 or newer, animations run and Instagram's flag is
 * on, decides whether Instagram pulses its logo inside Android's screen. The check is a static
 * boolean on 451, an Integer-returning call from 452 (null for no animation), and on 460 the same call
 * answering an enum constant (`LX/05jg;->A02` on 386614099, tested for null right after). Each answer
 * is taken in by a move-result right after its call.
 */
internal fun findLogoAnswers(): LogoAnswers {
    // Only methods calling Intent.getBooleanExtra are read, which the patcher's index names. Reading
    // every method in the app was a measured share of patching (#173).
    val holders = methodsCalling(INTENT, "getBooleanExtra").filter { method -> loadsString(method, POST_SPLASH_EXTRA) }
    val holder = holders.singleOrNull()
        ?: refuse("expected one method loading \"$POST_SPLASH_EXTRA\" and reading an Intent boolean, found ${holders.size}")
    val code = holder.code()

    val reads = code.indices.filter { code[it].opcode == Opcode.INVOKE_VIRTUAL && code[it].calls(INTENT, "getBooleanExtra") }
    val read = reads.singleOrNull() ?: refuse("expected one Intent.getBooleanExtra in ${holder.where()}, found ${reads.size}")
    // The key is the string written last into the register the read passes, at most three instructions
    // before it: a const-string, or the answer of a string pool asked right before the move-result.
    val key = (code[read] as FiveRegisterInstruction).registerD
    val lastLoad = (maxOf(0, read - 3) until read).lastOrNull { at ->
        val instruction = code[at]
        (instruction.opcode == Opcode.CONST_STRING || instruction.opcode == Opcode.CONST_STRING_JUMBO ||
            instruction.opcode == Opcode.MOVE_RESULT_OBJECT) && (instruction as OneRegisterInstruction).registerA == key
    }
    val loaded = lastLoad?.let { at ->
        if (code[at].opcode == Opcode.MOVE_RESULT_OBJECT) stringLoadedAt(code, at - 1) else stringLoadedAt(code, at)
    }
    if (loaded != POST_SPLASH_EXTRA) {
        refuse("${holder.where()} reads another extra than \"$POST_SPLASH_EXTRA\"")
    }

    val gates = code.indices.filter { at ->
        val called = (code[at] as? ReferenceInstruction)?.reference as? MethodReference
        called != null && called.parameterTypes.map(Any::toString) == listOf(CONTEXT, USER_SESSION) &&
            ((code[at].opcode == Opcode.INVOKE_STATIC && called.returnType == "Z") ||
                (code[at].opcode == Opcode.INVOKE_VIRTUAL &&
                    (called.returnType == BOXED_INT || classDefByOrNull(called.returnType)?.superclass == ENUM)))
    }
    val gate = gates.singleOrNull()
        ?: refuse("expected one (Context, UserSession) check in ${holder.where()}, found ${gates.size}")
    val type = ((code[gate] as ReferenceInstruction).reference as MethodReference).returnType
    val boxed = type != "Z"

    if (code.getOrNull(read + 1)?.opcode != Opcode.MOVE_RESULT) refuse("${holder.where()} takes no answer in after instruction $read")
    if (code.getOrNull(gate + 1)?.opcode != if (boxed) Opcode.MOVE_RESULT_OBJECT else Opcode.MOVE_RESULT) {
        refuse("${holder.where()} takes no answer in after instruction $gate")
    }
    val hook = if (boxed) INSTAGRAM_LOGO_MODE else INSTAGRAM_LOGO
    if (classDefByOrNull(LAUNCH_SCREEN)?.methods?.any {
            "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == hook &&
                AccessFlags.STATIC.isSet(it.accessFlags) && AccessFlags.PUBLIC.isSet(it.accessFlags)
        } != true
    ) {
        refuse("the extension has no public static $hook")
    }
    val method = mutableClassDefBy(holder.definingClass).methods.single {
        it.name == holder.name && it.parameterTypes.map(Any::toString) == holder.parameterTypes.map(Any::toString) &&
            it.returnType == holder.returnType
    }
    return LogoAnswers(method, read + 1, gate + 1, type)
}

/**
 * Both answers go through LaunchScreen.instagramLogo right after the move-result that takes each in,
 * the later one first so the earlier index still holds. The range form takes any register, and
 * move-result writes the answer back where Instagram reads it. An object goes back as the type the
 * check answered with.
 */
internal fun skipInstagramLogo() {
    val found = findLogoAnswers()
    for (at in listOf(found.extra, found.gate).sortedDescending()) {
        val register = (found.method.code()[at] as OneRegisterInstruction).registerA
        val boxed = found.gateBoxed && at == found.gate
        found.method.addInstructions(
            at + 1,
            """
                invoke-static/range { v$register .. v$register }, ${if (boxed) INSTAGRAM_LOGO_MODE else INSTAGRAM_LOGO}
                ${if (boxed) "move-result-object" else "move-result"} v$register
                ${if (boxed) "check-cast v$register, ${found.gateType}" else ""}
            """,
        )
    }
}

private fun Instruction.calls(definingClass: String, name: String): Boolean =
    ((this as? ReferenceInstruction)?.reference as? MethodReference)?.let {
        it.definingClass == definingClass && it.name == name
    } == true

private fun Method.code(): List<Instruction> = readOnly().implementation?.instructions?.toList().orEmpty()

private fun Method.where(): String = "$definingClass->$name"

/**
 * HushGram's mark on the screen Android shows while Instagram starts. Included in the default
 * selection with its switch off.
 *
 * Android draws that screen itself, from the launch theme, before any of Instagram's code runs, and
 * takes it down at Instagram's first frame. Instagram's launcher activities wear
 * [INSTAGRAM_LAUNCH_THEME]. The patch adds a theme of its own next to that one, and the extension, on
 * Android 13 and newer, tells Android to use it for later starts while the switch is on
 * (Activity.getSplashScreen().setSplashScreenTheme). Android keeps the answer itself, so the switch
 * costs a start nothing. Android 12 and older only ever use the manifest's theme, so they keep
 * Instagram's screen. With its child switch on, the extension hands Android the version of the theme
 * filled with the accent color instead (#528).
 *
 * 451's main screen can follow Android's screen with Instagram's own logo animation, which put
 * Instagram's logo and "from Meta" on a gray screen right after HushGram's (#5). The patch passes
 * both of the main screen's answers on whether to run it through the extension, which skips it while
 * the switch is on, so HushGram's screen goes straight to Instagram's first frame.
 */
@Suppress("unused")
val launchScreenPatch = patch(
    name = "HushGram launch screen",
    description = "Shows HushGram's logo instead of Instagram's on the screen you see while Instagram starts, on " +
        "Android 13 and newer, and can fill that screen with your accent color. Starts off. Turn it on in " +
        "HushGram settings > Layout.",
    default = true,
) {
    category("Settings")
    dependsOn(settingsPatch, instagramExtensionPatch, launchThemePatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod("launchScreen")
        skipInstagramLogo()
        enableStatus("launchScreen")
    }
}
