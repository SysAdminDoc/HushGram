/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.theme

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.ResourcePatchContext
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesCalling
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.parameterRegisterNumber
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.requireParameterIntact
import app.morphe.patches.instagram.misc.settings.MERGED_LOGO_BAR
import app.morphe.patches.instagram.reels.tab.MAIN_FEED_ACTION_BAR
import app.morphe.util.ControlFlow
import app.morphe.util.addInstructionsAtControlFlowLabel
import app.morphe.util.readOnly
import app.morphe.util.returnEarly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

private const val PATCH = "Accent color"

internal const val ACCENT_THEME = "$EXTENSION_PACKAGE/misc/AccentTheme;"
internal const val APPLY_THEME = "$ACCENT_THEME->apply(Landroid/content/Context;)V"

/**
 * The extension's stub the patch writes the attribute list into, space separated. Not a string
 * resource: Instagram answers those from its string packs by number, so an added one reads back as
 * one of Instagram's own strings.
 */
internal const val ATTRIBUTES_STUB = "$ACCENT_THEME->attributes()Ljava/lang/String;"

/** The extension's stub the patch writes the names of the colors it added for a typed color into (#520). */
internal const val CUSTOM_COLORS_STUB = "$ACCENT_THEME->customColors()Ljava/lang/String;"

/** The extension's answer to the color Home's newer header tints its heart and Create buttons with (#8). */
internal const val HEADER_ICONS = "$ACCENT_THEME->headerIcons(Landroid/content/Context;I)I"

/** The extension's hook that lays the icon color over each icon Home's older header builds (#8). */
internal const val HEADER_ICON = "$ACCENT_THEME->headerIcon(Landroid/content/Context;Landroid/graphics/drawable/Drawable;)V"

/** The activity every screen of Instagram's own extends, whose theme setup ends with Prism's overrides. */
internal const val IG_FRAGMENT_ACTIVITY = "Lcom/instagram/base/activity/IgFragmentActivity;"

/** Every theme attribute [accentThemePatch] gave a style of its own, space separated, once it has run. */
internal var accentAttributes: String? = null

/** The colors [accentThemePatch] added for a typed color, space separated, once it has run. */
internal var accentCustomColors: String? = null

private const val CONTEXT = "Landroid/content/Context;"
private const val THEME = "Landroid/content/res/Resources\$Theme;"

private fun refuse(why: String): Nothing = throw PatchException("$PATCH: $why")

/** The part an accent blue plays, as AccentColor.Role has it. */
internal enum class AccentRole { FILL, PRESSED, DIM, LINK_ON_LIGHT, LINK_ON_DARK, PALE }

/** Instagram's accent blues by their red, green and blue, as AccentColor.role reads them. */
internal val ACCENT_BLUES: Map<Int, AccentRole> = mapOf(
    0x0095f6 to AccentRole.FILL, 0x4a5df9 to AccentRole.FILL, 0x5c77ff to AccentRole.FILL,
    0x5465fe to AccentRole.FILL, 0x4150f7 to AccentRole.FILL,
    0x3b52e7 to AccentRole.PRESSED, 0x4d64ff to AccentRole.PRESSED,
    0x232e67 to AccentRole.DIM, 0x18208b to AccentRole.DIM,
    0x3143e3 to AccentRole.LINK_ON_LIGHT, 0x3849da to AccentRole.LINK_ON_LIGHT, 0x00376b to AccentRole.LINK_ON_LIGHT,
    0x2536d0 to AccentRole.LINK_ON_LIGHT, 0x1f28ad to AccentRole.LINK_ON_LIGHT,
    0x85a1ff to AccentRole.LINK_ON_DARK, 0x8593ff to AccentRole.LINK_ON_DARK, 0x708dff to AccentRole.LINK_ON_DARK,
    0x7595ff to AccentRole.LINK_ON_DARK, 0xa3bcff to AccentRole.LINK_ON_DARK, 0xb8cdff to AccentRole.LINK_ON_DARK,
    0xe0f1ff to AccentRole.PALE, 0xeff1ff to AccentRole.PALE, 0xebf1ff to AccentRole.PALE,
    0xdbdfff to AccentRole.PALE, 0xccddff to AccentRole.PALE, 0xa1bbff to AccentRole.PALE,
)

/**
 * A whole color set from #528, in place of the shades a color would work out from its fill: [deep],
 * [middle] and [pale] are the stops a story ring's gradient runs through (the purple end, the red
 * middle and the yellow end of Instagram's), [likes] colors the badges and the liked heart, and
 * [light] and [dark] are the screen colors its backgrounds start from.
 */
internal class AccentSet(deep: Int, middle: Int, pale: Int, val likes: Int, val light: Int, val dark: Int) {
    /** The stop that stands in for each shade of the gradient in [RING_ATTRIBUTES]. */
    val stops: Map<AccentRole, Int> = mapOf(AccentRole.PRESSED to deep, AccentRole.FILL to middle, AccentRole.LINK_ON_DARK to pale)
}

/**
 * A color the theme can turn Instagram's blue into, as AccentHue has it: the three shades it's given
 * and the three worked out from its fill, the same way. Those with a [set] take its gradient, likes
 * color and backgrounds. Everything else about them works like any other color.
 */
internal class AccentPalette(val name: String, private val fill: Int, linkOnLight: Int, linkOnDark: Int, val set: AccentSet? = null) {
    val shades: Map<AccentRole, Int> = mapOf(
        AccentRole.FILL to fill,
        AccentRole.PRESSED to scale(fill, 0.85f),
        AccentRole.DIM to scale(fill, 0.45f),
        AccentRole.LINK_ON_LIGHT to linkOnLight,
        AccentRole.LINK_ON_DARK to linkOnDark,
        AccentRole.PALE to towardWhite(fill, 0.878f),
    )

    /** What the badges and the liked heart take: the set's likes color, or the fill. */
    val badge: Int get() = set?.likes ?: fill

    private companion object {
        fun towardWhite(rgb: Int, share: Float): Int = channels(rgb) { it + Math.round((0xff - it) * share) }

        fun scale(rgb: Int, factor: Float): Int = channels(rgb) { Math.round(it * factor) }

        fun channels(rgb: Int, change: (Int) -> Int): Int =
            (change((rgb shr 16) and 0xff) shl 16) or (change((rgb shr 8) and 0xff) shl 8) or change(rgb and 0xff)
    }
}

/**
 * The color typed in HushGram settings (#520), AccentHue.CUSTOM. The patch can't know it, so its colors
 * hold Dusk blue's shades as stand-ins, and the extension's CustomAccent gives them the typed color's.
 */
internal const val CUSTOM = "CUSTOM"

/**
 * Every color but Instagram's own blue and Material You, as AccentHue lists them. Dusk blue, Pine and
 * Slate are the calmer ones from #528, each a whole [AccentSet].
 */
internal val ACCENT_PALETTES = listOf(
    AccentPalette("PURPLE", 0x7638fa, 0x5806e0, 0xa07cfd),
    AccentPalette("PINK", 0xd6005a, 0xc1014f, 0xff6fa2),
    AccentPalette("RED", 0xe0010d, 0xc4000b, 0xff6b78),
    AccentPalette("ORANGE", 0xd95700, 0xb54800, 0xff9a40),
    AccentPalette("GREEN", 0x118841, 0x0d7a39, 0x3ee581),
    AccentPalette("TEAL", 0x00838f, 0x00727c, 0x4dd0d9),
    AccentPalette("DUSK", 0x4a6b82, 0x4a6b82, 0x6c879a, AccentSet(0x4a6b82, 0x769f95, 0xc8d5b9, 0xd48c70, 0xf4f6f4, 0x182022)),
    AccentPalette("PINE", 0x2a6f68, 0x2a6f68, 0x639691, AccentSet(0x2a6f68, 0xe07a5f, 0xf2cc8f, 0xe09f3e, 0xfaf6f0, 0x1f2421)),
    AccentPalette("SLATE", 0x3a506b, 0x3a506b, 0x7e8d9e, AccentSet(0x3a506b, 0x00a896, 0x6fffe9, 0x5bc0be, 0xeceff1, 0x0b132b)),
    AccentPalette(CUSTOM, 0x4a6b82, 0x4a6b82, 0x6c879a),
)

/** What every color the patch adds for [CUSTOM] is named after, as CustomAccent.PREFIX has it. */
internal const val CUSTOM_COLOR_PREFIX = "hushgram_accent_custom_"

/** The names of the colors added for [CUSTOM], space separated, for [CUSTOM_COLORS_STUB]. */
internal fun customColorNames(colors: Document): String =
    colors.children("color").map { it.getAttribute("name") }.filter { it.startsWith(CUSTOM_COLOR_PREFIX) }.joinToString(" ")

/**
 * Material You (#187, #264), AccentHue.WALLPAPER: the step of Android 12's first accent family each
 * part takes, as MaterialYou.java reads them (system_accent1_500 is tone 50).
 */
internal val WALLPAPER_STEPS: Map<AccentRole, Int> = mapOf(
    AccentRole.FILL to 500, AccentRole.PRESSED to 600, AccentRole.DIM to 800,
    AccentRole.LINK_ON_LIGHT to 600, AccentRole.LINK_ON_DARK to 200, AccentRole.PALE to 50,
)

/**
 * The same tones of Material's own purple, for the default configuration. The extension offers the
 * wallpaper only on Android 12 and newer, where values-v31 answers, so these never show.
 */
internal val WALLPAPER_FALLBACK: Map<AccentRole, Int> = mapOf(
    AccentRole.FILL to 0x7f67be, AccentRole.PRESSED to 0x6750a4, AccentRole.DIM to 0x381e72,
    AccentRole.LINK_ON_LIGHT to 0x6750a4, AccentRole.LINK_ON_DARK to 0xd0bcff, AccentRole.PALE to 0xf6edff,
)

internal const val WALLPAPER = "WALLPAPER"

internal fun wallpaperColor(shade: String): String = "hushgram_accent_wallpaper_$shade"

internal fun systemColor(role: AccentRole): String = "@android:color/system_accent1_${WALLPAPER_STEPS.getValue(role)}"

/**
 * The role token each part takes from Android 14 (#1223), in values-v34, as MaterialYou.java's Roles
 * list them: a theme or contrast setting moves the roles off the accent family's steps.
 */
internal val WALLPAPER_ROLES: Map<AccentRole, String> = mapOf(
    AccentRole.FILL to "system_primary_light", AccentRole.PRESSED to "system_on_primary_fixed_variant",
    AccentRole.DIM to "system_primary_container_dark", AccentRole.LINK_ON_LIGHT to "system_primary_light",
    AccentRole.LINK_ON_DARK to "system_primary_dark", AccentRole.PALE to "system_primary_container_light",
)

internal fun roleColor(role: AccentRole): String = "@android:color/${WALLPAPER_ROLES.getValue(role)}"

internal const val WALLPAPER_PALETTE_STYLE = "HushGramAccentPalette_$WALLPAPER"

internal const val WALLPAPER_BADGE_COLOR = "hushgram_accent_wallpaper_badge"

internal const val WALLPAPER_BADGE_STYLE = "HushGramAccentBadge_$WALLPAPER"

/** One theme attribute set to an accent blue somewhere in Instagram's styles, with the blue's alpha. */
internal data class AccentUse(val attribute: String, val role: AccentRole, val alpha: Int) {
    val shade: String get() = shadeName(role, alpha)
    val style: String get() = "HushGramAccent_${attribute.replace(':', '_')}_$shade"
}

internal fun shadeName(role: AccentRole, alpha: Int): String =
    "${role.name.lowercase(Locale.ROOT)}_%02x".format(alpha)

internal fun shadeAttribute(shade: String): String = "hushgram_accent_$shade"

internal fun paletteColor(palette: AccentPalette, shade: String): String =
    "hushgram_accent_${palette.name.lowercase(Locale.ROOT)}_$shade"

internal fun paletteStyle(palette: AccentPalette): String = "HushGramAccentPalette_${palette.name}"

/**
 * The theme attribute Instagram's red badges read, the dots and counts on its icons (#315). The red
 * delete buttons read others and stay red. The feed's liked heart reads this one through the tint list
 * its binder builds for `ufi_heart_icon`, so it takes the picked color too (#519).
 */
internal const val BADGE_ATTRIBUTE = "igds_color_icon_badge"

internal fun badgeColor(palette: AccentPalette): String = "hushgram_accent_${palette.name.lowercase(Locale.ROOT)}_badge"

internal fun badgeStyle(palette: AccentPalette): String = "HushGramAccentBadge_${palette.name}"

/**
 * The theme attribute Instagram's icons read, through `igdsPrimaryIcon` among others (#8). Its themes
 * point it at the primary text color, so setting it colors the icons and leaves the text alone.
 */
internal const val ICON_ATTRIBUTE = "igds_color_primary_icon"

/**
 * The glyph attributes the icon styles set along with [ICON_ATTRIBUTE] (#8). Only Instagram's forced
 * dark feed overlay ties them to it: its light and dark themes give each a color of its own (grey 9,
 * or the primary text color and white), so the top bar's heart, a screen's back and overflow buttons,
 * the post buttons, the selected profile tab and the saved bookmark kept that color. Each holds icons
 * alone. The unselected tabs' `glyphColorSecondary` stays gray, and the liked heart's red is
 * `igds_color_icon_badge`, so neither is in the list.
 */
internal val GLYPH_ATTRIBUTES = listOf("glyphColorPrimary", "glyphColorSecondaryActive", "feedSaveActiveColor")

/** [ICON_ATTRIBUTE] and each of [GLYPH_ATTRIBUTES] that [attrs] declares, or none without [ICON_ATTRIBUTE]. */
private fun iconAttributes(attrs: Document): List<String> {
    val declared = attrs.children("attr").mapTo(HashSet()) { it.getAttribute("name") }
    return if (ICON_ATTRIBUTE in declared) listOf(ICON_ATTRIBUTE) + GLYPH_ATTRIBUTES.filter { it in declared } else emptyList()
}

/** A style named [name] setting each of [attributes] to the color resource [color]. */
private fun Document.colorStyle(name: String, attributes: List<String>, color: String): Element =
    createElement("style").apply {
        setAttribute("name", name)
        for (attribute in attributes) {
            appendChild(createElement("item").apply {
                setAttribute("name", attribute)
                textContent = "@color/$color"
            })
        }
    }

/** A style named [name] setting each attribute of [items] to its color resource. */
private fun Document.colorsStyle(name: String, items: Map<String, String>): Element =
    createElement("style").apply {
        setAttribute("name", name)
        for ((attribute, color) in items) {
            appendChild(createElement("item").apply {
                setAttribute("name", attribute)
                textContent = "@color/$color"
            })
        }
    }

/** The theme an icon color is for, and the shade it takes there: a link's, made to read on that background. */
internal enum class IconTheme(val role: AccentRole) { LIGHT(AccentRole.LINK_ON_LIGHT), DARK(AccentRole.LINK_ON_DARK) }

internal fun iconColor(palette: String, theme: IconTheme): String =
    "hushgram_accent_${palette.lowercase(Locale.ROOT)}_icon_${theme.name.lowercase(Locale.ROOT)}"

internal fun iconStyle(palette: String, theme: IconTheme): String =
    "HushGramAccentIcons_${palette}_${theme.name.lowercase(Locale.ROOT)}"

/**
 * The text color attributes the text styles set, for Text in the accent color (#187): Instagram's
 * primary text color, which its semantic colors point the icon colors at too, and the text and icon
 * color that newer screens read. Secondary text keeps its gray.
 */
internal val TEXT_ATTRIBUTES = listOf("igds_color_primary_text", "igds_color_text_and_icon_primary")

/**
 * Each of [TEXT_ATTRIBUTES] that [attrs] declares, or none without [ICON_ATTRIBUTE], since the text
 * styles take the icon colors and go on after the icon style.
 */
private fun textAttributes(attrs: Document): List<String> {
    val declared = attrs.children("attr").mapTo(HashSet()) { it.getAttribute("name") }
    return if (ICON_ATTRIBUTE in declared) TEXT_ATTRIBUTES.filter { it in declared } else emptyList()
}

internal fun textStyle(palette: String, theme: IconTheme): String =
    "HushGramAccentText_${palette}_${theme.name.lowercase(Locale.ROOT)}"

/**
 * The gray text attributes the gray text styles set, for Gray text in the accent color (#8): Instagram's
 * secondary text color, times, counts' labels and second lines, and the secondary text and icon color
 * newer screens read.
 */
internal val SUBTEXT_ATTRIBUTES = listOf("igds_color_secondary_text", "igds_color_text_and_icon_secondary")

/**
 * The alpha of a color's gray text shade: its link shade at about 70%, so gray text reads softer than
 * the main text on either theme, the way Instagram's gray sits under its black or white.
 */
internal const val SUBTEXT_ALPHA = 0xb3

/**
 * Material You's gray text steps, since a system color can't take an alpha: a step paler than the link
 * shade on a light theme and a step deeper on a dark one, with Material purple's tones as fallbacks.
 */
internal val WALLPAPER_SUBTEXT_STEPS: Map<IconTheme, Int> = mapOf(IconTheme.LIGHT to 400, IconTheme.DARK to 300)
internal val WALLPAPER_SUBTEXT_FALLBACK: Map<IconTheme, Int> = mapOf(IconTheme.LIGHT to 0x9a82db, IconTheme.DARK to 0xb69df8)

/** Each of [SUBTEXT_ATTRIBUTES] that [attrs] declares, or none without [ICON_ATTRIBUTE], as [textAttributes]. */
private fun subtextAttributes(attrs: Document): List<String> {
    val declared = attrs.children("attr").mapTo(HashSet()) { it.getAttribute("name") }
    return if (ICON_ATTRIBUTE in declared) SUBTEXT_ATTRIBUTES.filter { it in declared } else emptyList()
}

internal fun subtextColor(palette: String, theme: IconTheme): String =
    "hushgram_accent_${palette.lowercase(Locale.ROOT)}_subtext_${theme.name.lowercase(Locale.ROOT)}"

internal fun subtextStyle(palette: String, theme: IconTheme): String =
    "HushGramAccentSubtext_${palette}_${theme.name.lowercase(Locale.ROOT)}"

/**
 * The colors typed for parts of the theme (#1223): Text color, Link color and Divider color. They're
 * named after [CUSTOM_COLOR_PREFIX], so their names go into the custom colors' stub with the typed
 * color's, and the extension's CustomAccent gives them the typed colors (AccentParts.java reads the
 * names the same way). Each holds [PART_STAND_IN] until then, and its style goes on only once it has.
 */
internal const val PART_COLOR_PREFIX = "${CUSTOM_COLOR_PREFIX}part_"

/** What a part's color holds until the extension gives it the typed one. */
internal const val PART_STAND_IN = 0x808080

internal const val PART_TEXT_COLOR = "${PART_COLOR_PREFIX}text"
internal const val PART_SUBTEXT_COLOR = "${PART_COLOR_PREFIX}subtext"
internal const val PART_DIVIDER_COLOR = "${PART_COLOR_PREFIX}divider"
internal const val PART_TEXT_STYLE = "HushGramPartText"
internal const val PART_SUBTEXT_STYLE = "HushGramPartSubtext"
internal const val PART_LINK_STYLE = "HushGramPartLink"
internal const val PART_DIVIDER_STYLE = "HushGramPartDivider"

/** The color Link color gives a link [shade], such as `link_on_dark_ff`, with that shade's alpha (#1223). */
internal fun partLinkColor(shade: String): String = "$PART_COLOR_PREFIX$shade"

/**
 * The attributes Divider color sets (#1223): Instagram's separator lines, plain and on a raised panel,
 * and its divider. Its borders and strokes keep their gray.
 */
internal val DIVIDER_ATTRIBUTES = listOf("igds_color_separator", "igds_color_divider", "igds_color_elevated_separator")

/** Each of [DIVIDER_ATTRIBUTES] that [attrs] declares. */
private fun dividerAttributes(attrs: Document): List<String> {
    val declared = attrs.children("attr").mapTo(HashSet()) { it.getAttribute("name") }
    return DIVIDER_ATTRIBUTES.filter { it in declared }
}

/**
 * The gradient attributes Instagram's story rings read through `GradientPatternStyle`, with the shade
 * each takes (#187). Light to deep, as the gradient runs. On 454 a story's default ring runs yellow,
 * orange, pink and then lavender, so lavender takes the deep end with purple; without it the ring
 * ended in Instagram's own lavender (#519). The close friends ring has its own pair and stays green.
 * A few other things read these colors, `igds_color_brand_ig_pink` among them.
 */
internal val RING_ATTRIBUTES: Map<String, AccentRole> = linkedMapOf(
    "igds_color_gradient_yellow" to AccentRole.LINK_ON_DARK,
    "igds_color_gradient_orange" to AccentRole.LINK_ON_DARK,
    "igds_color_gradient_red" to AccentRole.FILL,
    "igds_color_gradient_pink" to AccentRole.FILL,
    "igds_color_gradient_purple" to AccentRole.PRESSED,
    "igds_color_gradient_lavender" to AccentRole.PRESSED,
)

internal fun ringColor(palette: String, role: AccentRole): String =
    "hushgram_accent_${palette.lowercase(Locale.ROOT)}_ring_${role.name.lowercase(Locale.ROOT)}"

/** The color of one stop of a set's gradient (#528), apart from [ringColor] so Solid story rings stay the fill. */
internal fun ringStopColor(palette: String, role: AccentRole): String =
    "hushgram_accent_${palette.lowercase(Locale.ROOT)}_ring_stop_${role.name.lowercase(Locale.ROOT)}"

internal fun ringStyle(palette: String): String = "HushGramAccentRings_$palette"

/** The shade every ring attribute takes in [solidRingStyle], for Solid story rings (#519). */
internal val SOLID_RING_ROLE = AccentRole.FILL

/** The style pointing every ring attribute at one shade, so a story's ring is a single color (#519). */
internal fun solidRingStyle(palette: String): String = "HushGramAccentRingsSolid_$palette"

/** The ring shades [rings] needs, the solid ring's included. */
private fun ringRoles(rings: Map<String, AccentRole>): List<AccentRole> = (rings.values + SOLID_RING_ROLE).distinct()

/**
 * How far a surface stands out from the screen under it, for the background styles (#187): how much of
 * a color's fill goes into black on a dark theme and into white on a light one, and the step of the
 * wallpaper's neutral family each theme takes instead.
 */
internal enum class BackgroundStep(val darkShare: Float, val lightShare: Float, val darkSystem: Int, val lightSystem: Int) {
    BASE(0.08f, 0.04f, 900, 10),
    RAISED(0.14f, 0.08f, 800, 50),
    TOP(0.20f, 0.12f, 700, 100),
}

/**
 * The theme attribute every Instagram screen paints itself with. A viewer's theme points it at the
 * media background or at a see-through color, which is how the extension tells it to leave one alone.
 */
internal const val BACKGROUND_ATTRIBUTE = "igds_color_primary_background"

/**
 * The fills of Instagram's secondary buttons, read by its button component and its Compose screens: the
 * plain one, and the one a button raised on a card takes. They held Prism's grays over the backgrounds
 * in the accent color (#187). The default secondary button, Edit profile's and Share profile's, reads a
 * color of its own instead, which [fillSecondaryButtons] swaps for the first of these. Declared before
 * [BACKGROUND_ATTRIBUTES], which is built from it.
 */
internal val SECONDARY_BUTTONS = listOf(
    "igds_color_secondary_button_panavision",
    "igds_color_secondary_button_elevated_panavision",
)

/**
 * The attributes the background styles set, each with its step (#187). Instagram's other backgrounds
 * mostly point at these. The media, Reels and story loading backgrounds aren't here, so a story or a
 * reel still plays over black. Neither are the see-through ones (toasts, blurs), which already show
 * what's behind them. [ROW_ATTRIBUTE] is HushGram's, the one Pure black leaves a Likes row filling with.
 * [REELS_TAB_BAR] is the tab bar's own color on the Reels tab. [SECONDARY_BUTTONS] fill gray buttons
 * like a profile's Edit profile and Share profile.
 */
internal val BACKGROUND_ATTRIBUTES: Map<String, BackgroundStep> = linkedMapOf(
    BACKGROUND_ATTRIBUTE to BackgroundStep.BASE,
    "status_bar_background" to BackgroundStep.BASE,
    "igds_color_cta_banner_background" to BackgroundStep.BASE,
    REELS_TAB_BAR to BackgroundStep.BASE,
    "igds_color_elevated_background" to BackgroundStep.RAISED,
    ROW_BACKGROUND to BackgroundStep.RAISED,
    ROW_ATTRIBUTE to BackgroundStep.RAISED,
    "igds_color_prism_card_background" to BackgroundStep.RAISED,
    "igds_color_generic_xma_background_color" to BackgroundStep.RAISED,
    "igds_color_secondary_background" to BackgroundStep.TOP,
    "igds_color_tertiary_background" to BackgroundStep.TOP,
    "igds_color_highlight_background" to BackgroundStep.TOP,
    "igds_color_elevated_highlight_background" to BackgroundStep.TOP,
    "igds_color_pill_background" to BackgroundStep.TOP,
) + SECONDARY_BUTTONS.associateWith { BackgroundStep.TOP }

/**
 * The attribute the main screen paints its tab bar and the navigation bar with each time the Reels tab
 * opens, in place of the page's. Its Prism black stayed under the Reels tab with the backgrounds in
 * the accent color, so the bar changed color there (#187). Instagram keeps the Reels tab dark on a
 * light theme too, its icons white, so only a dark style sets it.
 */
internal const val REELS_TAB_BAR = "igds_color_clips_tab_bar_background"

/**
 * The ones of [backgrounds] the background styles for [theme] set. Instagram holds a dark gray in the
 * ones named for a dark surface on a light theme too, for pills and buttons with light text on them,
 * so a light style leaves those alone (#639), and [REELS_TAB_BAR] with them.
 */
internal fun backgroundsFor(theme: IconTheme, backgrounds: Map<String, BackgroundStep>): Map<String, BackgroundStep> =
    if (theme == IconTheme.LIGHT) backgrounds.filterKeys { !it.endsWith("_dark") && it != REELS_TAB_BAR } else backgrounds

internal fun backgroundColor(palette: String, theme: IconTheme, step: BackgroundStep): String =
    "hushgram_accent_${palette.lowercase(Locale.ROOT)}_background_${theme.name.lowercase(Locale.ROOT)}_${step.name.lowercase(Locale.ROOT)}"

internal fun backgroundStyle(palette: String, theme: IconTheme): String =
    "HushGramAccentBackgrounds_${palette}_${theme.name.lowercase(Locale.ROOT)}"

/** The background [fill] gives [theme] at [step]: a little of it in black on a dark theme, in white on a light one. */
internal fun backgroundShade(fill: Int, theme: IconTheme, step: BackgroundStep): Int {
    fun channels(change: (Int) -> Int): Int =
        (change((fill shr 16) and 0xff) shl 16) or (change((fill shr 8) and 0xff) shl 8) or change(fill and 0xff)
    return when (theme) {
        IconTheme.DARK -> channels { Math.round(it * step.darkShare) }
        IconTheme.LIGHT -> channels { 0xff - Math.round((0xff - it) * step.lightShare) }
    }
}

/**
 * Instagram's older look at each step, for Classic colors (#639): a navy screen with charcoal and gray
 * panels in dark mode, an off-white screen with white and light gray panels in light mode.
 */
internal fun classicBackground(theme: IconTheme, step: BackgroundStep): Int = when (theme) {
    IconTheme.DARK -> when (step) {
        BackgroundStep.BASE -> 0x101b2d
        BackgroundStep.RAISED -> 0x262626
        BackgroundStep.TOP -> 0x363636
    }
    IconTheme.LIGHT -> when (step) {
        BackgroundStep.BASE -> 0xfafafa
        BackgroundStep.RAISED -> 0xffffff
        BackgroundStep.TOP -> 0xefefef
    }
}

internal fun classicColor(theme: IconTheme, step: BackgroundStep): String =
    "hushgram_classic_background_${theme.name.lowercase(Locale.ROOT)}_${step.name.lowercase(Locale.ROOT)}"

/** The style setting each of [BACKGROUND_ATTRIBUTES] declared to its [classicColor], for Classic colors (#639). */
internal fun classicStyle(theme: IconTheme): String = "HushGramClassicBackgrounds_${theme.name.lowercase(Locale.ROOT)}"

/** The background this color gives [theme] at [step]: its set's screen color with a little of the fill on each step up, or else [backgroundShade]. */
internal fun AccentPalette.background(theme: IconTheme, step: BackgroundStep): Int {
    val fill = shades.getValue(AccentRole.FILL)
    val own = set ?: return backgroundShade(fill, theme, step)
    val base = if (theme == IconTheme.DARK) own.dark else own.light
    val share = step.ordinal * if (theme == IconTheme.DARK) 0.12f else 0.06f
    fun channel(shift: Int): Int {
        val from = (base shr shift) and 0xff
        return Math.round(from + (((fill shr shift) and 0xff) - from) * share) shl shift
    }
    return channel(16) or channel(8) or channel(0)
}

internal fun wallpaperBackground(theme: IconTheme, step: BackgroundStep): String =
    "@android:color/system_neutral2_${if (theme == IconTheme.DARK) step.darkSystem else step.lightSystem}"

/** The attributes of [table] that [attrs] declares. */
private fun <T> declaredOf(table: Map<String, T>, attrs: Document): Map<String, T> {
    val declared = attrs.children("attr").mapTo(HashSet()) { it.getAttribute("name") }
    return table.filterKeys { it in declared }
}

/** The ring attributes [attrs] declares. */
private fun ringAttributes(attrs: Document): Map<String, AccentRole> = declaredOf(RING_ATTRIBUTES, attrs)

/**
 * The background attributes [attrs] declares, or none without [BACKGROUND_ATTRIBUTE]. [ROW_ATTRIBUTE]
 * counts wherever [ROW_BACKGROUND] is declared, since [declareRowAttribute] adds it then (#639).
 */
private fun backgroundAttributes(attrs: Document): Map<String, BackgroundStep> {
    val declared = attrs.children("attr").mapTo(HashSet()) { it.getAttribute("name") }
    if (ROW_BACKGROUND in declared) declared += ROW_ATTRIBUTE
    return BACKGROUND_ATTRIBUTES.filterKeys { it in declared }.takeIf { BACKGROUND_ATTRIBUTE in it }.orEmpty()
}

private fun Document.children(tag: String): List<Element> {
    val list = documentElement.getElementsByTagName(tag)
    return (0 until list.length).map { list.item(it) as Element }
}

private fun Element.children(tag: String): List<Element> {
    val list = getElementsByTagName(tag)
    return (0 until list.length).map { list.item(it) as Element }
}

/** [text] as a color, for #rgb, #argb, #rrggbb and #aarrggbb, or null for anything else. */
internal fun parseColor(text: String): Int? {
    val hex = text.trim().removePrefix("#").takeIf { text.trim().startsWith("#") } ?: return null
    if (hex.any { Character.digit(it, 16) < 0 }) return null
    val full = when (hex.length) {
        3 -> "ff" + hex.map { "$it$it" }.joinToString("")
        4 -> hex.map { "$it$it" }.joinToString("")
        6 -> "ff$hex"
        8 -> hex
        else -> return null
    }
    return full.toLong(16).toInt()
}

/**
 * Every value each color resource takes in [colors] (one decoded colors.xml per configuration), by
 * name. A color naming another color takes that one's values, a few steps deep.
 */
internal fun colorValues(colors: List<Document>): Map<String, Set<Int>> {
    val raw = HashMap<String, MutableList<String>>()
    for (document in colors) {
        for (color in document.children("color")) raw.getOrPut(color.getAttribute("name")) { ArrayList() } += color.textContent.trim()
    }
    fun resolve(name: String, depth: Int): Set<Int> = raw[name].orEmpty().flatMapTo(HashSet()) { value ->
        when {
            value.startsWith("@color/") && depth < 4 -> resolve(value.removePrefix("@color/"), depth + 1)
            else -> setOfNotNull(parseColor(value))
        }
    }
    return raw.keys.associateWith { resolve(it, 0) }
}

/**
 * Every theme attribute some style in [styles] (one decoded styles.xml per configuration) sets to one
 * of Instagram's accent blues, either named as a color resource or written out, with the part that
 * blue plays and its alpha. A style naming a color through another attribute isn't counted: that
 * attribute is, where it's set.
 */
internal fun accentUses(styles: List<Document>, colors: Map<String, Set<Int>>): Set<AccentUse> {
    val uses = LinkedHashSet<AccentUse>()
    for (document in styles) {
        for (style in document.children("style")) {
            for (item in style.children("item")) {
                val value = item.textContent.trim()
                val argbs = when {
                    value.startsWith("@color/") -> colors[value.removePrefix("@color/")].orEmpty()
                    else -> setOfNotNull(parseColor(value))
                }
                for (argb in argbs) {
                    val role = ACCENT_BLUES[argb and 0xffffff] ?: continue
                    uses += AccentUse(item.getAttribute("name"), role, argb ushr 24)
                }
            }
        }
    }
    return uses
}

/**
 * What the patch adds for [uses], into the decoded attrs.xml, colors.xml and styles.xml of the default
 * configuration, answering every attribute a use has, space separated, for [ATTRIBUTES_STUB]:
 *
 * - an attribute for each shade the uses need (a part and an alpha), `hushgram_accent_fill_ff`;
 * - each color's value of each of those shades, `hushgram_accent_purple_fill_ff`;
 * - for each color, a style setting each shade attribute to that color's resource;
 * - for each use, a style setting its attribute to its shade attribute, `?attr/hushgram_accent_fill_ff`;
 * - when attrs.xml declares [BADGE_ATTRIBUTE], each color's fill as a badge color and a style setting
 *   the attribute to it, `HushGramAccentBadge_PURPLE`, for Badges in the accent color (#315);
 * - when attrs.xml declares [ICON_ATTRIBUTE], each color's light and dark link shades as icon colors
 *   and a style setting the attribute, and each of [GLYPH_ATTRIBUTES] declared, to each,
 *   `HushGramAccentIcons_PURPLE_dark`, for Icons in the accent color (#8), and a style setting each
 *   declared one of [TEXT_ATTRIBUTES] to each, `HushGramAccentText_PURPLE_dark`, for Text in the
 *   accent color (#187), and each link shade at [SUBTEXT_ALPHA] as a gray text color and a style
 *   setting each declared one of [SUBTEXT_ATTRIBUTES] to it, `HushGramAccentSubtext_PURPLE_dark`, for
 *   Gray text in the accent color (#8);
 * - when attrs.xml declares any of [RING_ATTRIBUTES], each color's ring shades and a style setting
 *   those attributes to them, `HushGramAccentRings_PURPLE`, for Story rings in the accent color (#187),
 *   and a style setting all of them to [SOLID_RING_ROLE]'s, `HushGramAccentRingsSolid_PURPLE`, for
 *   Solid story rings (#519). A color with an [AccentSet] points the gradient at the set's stops (#528);
 * - when attrs.xml declares [BACKGROUND_ATTRIBUTE], each color's background shades for a light and a
 *   dark theme and a style setting each declared one of [BACKGROUND_ATTRIBUTES] to them,
 *   `HushGramAccentBackgrounds_PURPLE_dark`, for Backgrounds in the accent color (#187), and the same
 *   for Instagram's older look, [classicBackground] in [classicColor] and `HushGramClassicBackgrounds_dark`,
 *   for Classic colors (#639);
 * - for Text color, Link color and Divider color (#1223), a stand-in color each and a style pointing
 *   their attributes at it: [PART_TEXT_STYLE] for the text attributes the text styles set,
 *   [PART_SUBTEXT_STYLE] for the gray text ones, at [SUBTEXT_ALPHA], [PART_LINK_STYLE] for the shade
 *   attribute of each link shade the uses need, at that shade's alpha, and [PART_DIVIDER_STYLE] for
 *   each of [DIVIDER_ATTRIBUTES] declared.
 *
 * The extension lays a color's style and the styles for whatever its theme's attributes hold onto the
 * theme. The shade attributes stand between them because a part and alpha is the same whatever color
 * is picked, so one style per use serves every color. The colors are resources rather than written
 * out, since some of Instagram's reads take the resource an attribute resolves to and ask for its color.
 * Refuses if any name it adds is already there.
 */
internal fun addAccentResources(uses: Set<AccentUse>, attrs: Document, colors: Document, styles: Document): String {
    val shades = uses.map { it.shade }.distinct().sorted()
    val taken = (attrs.children("attr") + colors.children("color") + styles.children("style"))
        .mapTo(HashSet()) { it.getAttribute("name") }
    val badges = attrs.children("attr").any { it.getAttribute("name") == BADGE_ATTRIBUTE }
    val iconAttributes = iconAttributes(attrs)
    val icons = iconAttributes.isNotEmpty()
    val textAttributes = textAttributes(attrs)
    val subtextAttributes = subtextAttributes(attrs)
    val rings = ringAttributes(attrs)
    val ringRoles = ringRoles(rings)
    val backgrounds = backgroundAttributes(attrs)
    val backgroundSteps = backgrounds.values.distinct()
    val dividers = dividerAttributes(attrs)
    val linkRoles = IconTheme.entries.map { it.role }
    val linkShades = shades.filter { shade -> uses.first { it.shade == shade }.role in linkRoles }
    val adding = shades.map(::shadeAttribute) +
        ACCENT_PALETTES.flatMap { palette -> shades.map { paletteColor(palette, it) } + paletteStyle(palette) } +
        uses.map { it.style } +
        (if (badges) ACCENT_PALETTES.flatMap { listOf(badgeColor(it), badgeStyle(it)) } else emptyList()) +
        (if (icons) ACCENT_PALETTES.flatMap { palette ->
            IconTheme.entries.flatMap { listOf(iconColor(palette.name, it), iconStyle(palette.name, it)) }
        } else emptyList()) +
        (if (textAttributes.isNotEmpty()) ACCENT_PALETTES.flatMap { palette ->
            IconTheme.entries.map { textStyle(palette.name, it) }
        } else emptyList()) +
        (if (subtextAttributes.isNotEmpty()) ACCENT_PALETTES.flatMap { palette ->
            IconTheme.entries.flatMap { listOf(subtextColor(palette.name, it), subtextStyle(palette.name, it)) }
        } else emptyList()) +
        (if (textAttributes.isNotEmpty()) listOf(PART_TEXT_COLOR, PART_TEXT_STYLE) else emptyList()) +
        (if (subtextAttributes.isNotEmpty()) listOf(PART_SUBTEXT_COLOR, PART_SUBTEXT_STYLE) else emptyList()) +
        (if (linkShades.isNotEmpty()) linkShades.map(::partLinkColor) + PART_LINK_STYLE else emptyList()) +
        (if (dividers.isNotEmpty()) listOf(PART_DIVIDER_COLOR, PART_DIVIDER_STYLE) else emptyList()) +
        (if (rings.isNotEmpty()) ACCENT_PALETTES.flatMap { palette ->
            ringRoles.map { ringColor(palette.name, it) } + ringStyle(palette.name) + solidRingStyle(palette.name) +
                (if (palette.set != null) rings.values.distinct().map { ringStopColor(palette.name, it) } else emptyList())
        } else emptyList()) +
        (if (backgrounds.isNotEmpty()) ACCENT_PALETTES.flatMap { palette ->
            IconTheme.entries.flatMap { theme ->
                backgroundSteps.map { backgroundColor(palette.name, theme, it) } + backgroundStyle(palette.name, theme)
            }
        } else emptyList()) +
        (if (backgrounds.isNotEmpty()) IconTheme.entries.flatMap { theme ->
            backgroundSteps.map { classicColor(theme, it) } + classicStyle(theme)
        } else emptyList())
    adding.firstOrNull { it in taken }?.let { refuse("the resources already have a $it") }
    if (ROW_ATTRIBUTE in backgrounds) declareRowAttribute(attrs)

    for (shade in shades) {
        attrs.documentElement.appendChild(attrs.createElement("attr").apply {
            setAttribute("name", shadeAttribute(shade))
            setAttribute("format", "color")
        })
    }
    for (palette in ACCENT_PALETTES) {
        val style = styles.createElement("style").apply { setAttribute("name", paletteStyle(palette)) }
        for (shade in shades) {
            val use = uses.first { it.shade == shade }
            val rgb = palette.shades.getValue(use.role)
            colors.documentElement.appendChild(colors.createElement("color").apply {
                setAttribute("name", paletteColor(palette, shade))
                textContent = "#%02x%06x".format(use.alpha, rgb)
            })
            style.appendChild(styles.createElement("item").apply {
                setAttribute("name", shadeAttribute(shade))
                textContent = "@color/${paletteColor(palette, shade)}"
            })
        }
        styles.documentElement.appendChild(style)
    }
    for (use in uses) {
        styles.documentElement.appendChild(styles.createElement("style").apply {
            setAttribute("name", use.style)
            appendChild(styles.createElement("item").apply {
                setAttribute("name", use.attribute)
                textContent = "?attr/${shadeAttribute(use.shade)}"
            })
        })
    }
    if (badges) {
        for (palette in ACCENT_PALETTES) {
            colors.documentElement.appendChild(colors.createElement("color").apply {
                setAttribute("name", badgeColor(palette))
                textContent = "#ff%06x".format(palette.badge)
            })
            styles.documentElement.appendChild(styles.createElement("style").apply {
                setAttribute("name", badgeStyle(palette))
                appendChild(styles.createElement("item").apply {
                    setAttribute("name", BADGE_ATTRIBUTE)
                    textContent = "@color/${badgeColor(palette)}"
                })
            })
        }
    }
    if (icons) {
        for (palette in ACCENT_PALETTES) {
            for (theme in IconTheme.entries) {
                colors.documentElement.appendChild(colors.createElement("color").apply {
                    setAttribute("name", iconColor(palette.name, theme))
                    textContent = "#ff%06x".format(palette.shades.getValue(theme.role))
                })
                styles.documentElement.appendChild(styles.colorStyle(iconStyle(palette.name, theme), iconAttributes, iconColor(palette.name, theme)))
                if (textAttributes.isNotEmpty()) {
                    styles.documentElement.appendChild(styles.colorStyle(textStyle(palette.name, theme), textAttributes, iconColor(palette.name, theme)))
                }
                if (subtextAttributes.isNotEmpty()) {
                    colors.documentElement.appendChild(colors.createElement("color").apply {
                        setAttribute("name", subtextColor(palette.name, theme))
                        textContent = "#%02x%06x".format(SUBTEXT_ALPHA, palette.shades.getValue(theme.role))
                    })
                    styles.documentElement.appendChild(styles.colorStyle(subtextStyle(palette.name, theme), subtextAttributes, subtextColor(palette.name, theme)))
                }
            }
        }
    }
    // Text color, Link color and Divider color (#1223): stand-ins the extension fills in, and styles pointing at them.
    fun partColor(name: String, alpha: Int) {
        colors.documentElement.appendChild(colors.createElement("color").apply {
            setAttribute("name", name)
            textContent = "#%02x%06x".format(alpha, PART_STAND_IN)
        })
    }
    if (textAttributes.isNotEmpty()) {
        partColor(PART_TEXT_COLOR, 0xff)
        styles.documentElement.appendChild(styles.colorStyle(PART_TEXT_STYLE, textAttributes, PART_TEXT_COLOR))
    }
    if (subtextAttributes.isNotEmpty()) {
        partColor(PART_SUBTEXT_COLOR, SUBTEXT_ALPHA)
        styles.documentElement.appendChild(styles.colorStyle(PART_SUBTEXT_STYLE, subtextAttributes, PART_SUBTEXT_COLOR))
    }
    if (linkShades.isNotEmpty()) {
        for (shade in linkShades) partColor(partLinkColor(shade), uses.first { it.shade == shade }.alpha)
        styles.documentElement.appendChild(styles.colorsStyle(PART_LINK_STYLE, linkShades.associate { shadeAttribute(it) to partLinkColor(it) }))
    }
    if (dividers.isNotEmpty()) {
        partColor(PART_DIVIDER_COLOR, 0xff)
        styles.documentElement.appendChild(styles.colorStyle(PART_DIVIDER_STYLE, dividers, PART_DIVIDER_COLOR))
    }
    fun color(name: String, rgb: Int) {
        colors.documentElement.appendChild(colors.createElement("color").apply {
            setAttribute("name", name)
            textContent = "#ff%06x".format(rgb)
        })
    }
    if (rings.isNotEmpty()) {
        for (palette in ACCENT_PALETTES) {
            for (role in ringRoles) color(ringColor(palette.name, role), palette.shades.getValue(role))
            val set = palette.set
            if (set != null) for (role in rings.values.distinct()) color(ringStopColor(palette.name, role), set.stops.getValue(role))
            styles.documentElement.appendChild(
                styles.colorsStyle(ringStyle(palette.name), rings.mapValues {
                    if (set != null) ringStopColor(palette.name, it.value) else ringColor(palette.name, it.value)
                }),
            )
            styles.documentElement.appendChild(
                styles.colorsStyle(solidRingStyle(palette.name), rings.mapValues { ringColor(palette.name, SOLID_RING_ROLE) }),
            )
        }
    }
    if (backgrounds.isNotEmpty()) {
        for (palette in ACCENT_PALETTES) {
            for (theme in IconTheme.entries) {
                for (step in backgroundSteps) color(backgroundColor(palette.name, theme, step), palette.background(theme, step))
                styles.documentElement.appendChild(
                    styles.colorsStyle(backgroundStyle(palette.name, theme), backgroundsFor(theme, backgrounds).mapValues { backgroundColor(palette.name, theme, it.value) }),
                )
            }
        }
        for (theme in IconTheme.entries) {
            for (step in backgroundSteps) color(classicColor(theme, step), classicBackground(theme, step))
            styles.documentElement.appendChild(
                styles.colorsStyle(classicStyle(theme), backgroundsFor(theme, backgrounds).mapValues { classicColor(theme, it.value) }),
            )
        }
    }
    return uses.map { it.attribute }.distinct().joinToString(" ")
}

/**
 * What the patch adds for Material You, after [addAccentResources] has declared the shade attributes:
 *
 * - for each opaque shade the uses need, a color at [WALLPAPER_FALLBACK] in the default
 *   configuration and at the wallpaper's system color in [colorsV31], `hushgram_accent_wallpaper_fill_ff`;
 * - a style setting each of those shade attributes to its color, [WALLPAPER_PALETTE_STYLE];
 * - when attrs.xml declares [BADGE_ATTRIBUTE], a badge color at the fill and a style pointing the
 *   attribute at it, for Badges in the accent color (#315);
 * - when attrs.xml declares [ICON_ATTRIBUTE], a light and a dark icon color at the link shades and a
 *   style pointing the attribute, and each of [GLYPH_ATTRIBUTES] declared, at each, for Icons in the
 *   accent color (#8), and one pointing each declared one of [TEXT_ATTRIBUTES] at each, for Text in
 *   the accent color (#187), and a gray text color at [WALLPAPER_SUBTEXT_STEPS] with a style pointing
 *   each declared one of [SUBTEXT_ATTRIBUTES] at it, for Gray text in the accent color (#8);
 * - when attrs.xml declares any of [RING_ATTRIBUTES], ring colors at the matching accent steps and a
 *   style pointing those attributes at them, for Story rings in the accent color (#187), and one
 *   pointing all of them at [SOLID_RING_ROLE]'s, for Solid story rings (#519);
 * - when attrs.xml declares [BACKGROUND_ATTRIBUTE], background colors at the wallpaper's neutral family
 *   for a light and a dark theme and a style pointing each declared one of [BACKGROUND_ATTRIBUTES] at
 *   them, for Backgrounds in the accent color (#187).
 *
 * A see-through shade gets none: a plain color can't give a system color another alpha, and a color
 * state list reads back as a file name to Instagram's own reads, so the extension leaves those
 * attributes on Instagram's blue for its color hooks to swap. Refuses if any name it adds is there.
 * [colorsV34], when given, points each color a part holds at that part's role token for Android 14
 * and newer (#1223); the gray text and the backgrounds keep values-v31's steps there.
 */
internal fun addWallpaperResources(
    uses: Set<AccentUse>, attrs: Document, colors: Document, colorsV31: Document, styles: Document,
    colorsV34: Document? = null,
) {
    val opaque = uses.filter { it.alpha == 0xff }.distinctBy { it.shade }.sortedBy { it.shade }
    val taken = (colors.children("color") + colorsV31.children("color") + colorsV34?.children("color").orEmpty()
        + styles.children("style"))
        .mapTo(HashSet()) { it.getAttribute("name") }
    val badges = attrs.children("attr").any { it.getAttribute("name") == BADGE_ATTRIBUTE }
    val iconAttributes = iconAttributes(attrs)
    val icons = iconAttributes.isNotEmpty()
    val textAttributes = textAttributes(attrs)
    val subtextAttributes = subtextAttributes(attrs)
    val rings = ringAttributes(attrs)
    val ringRoles = ringRoles(rings)
    val backgrounds = backgroundAttributes(attrs)
    val backgroundSteps = backgrounds.values.distinct()
    val adding = opaque.map { wallpaperColor(it.shade) } + WALLPAPER_PALETTE_STYLE +
        (if (badges) listOf(WALLPAPER_BADGE_COLOR, WALLPAPER_BADGE_STYLE) else emptyList()) +
        (if (icons) IconTheme.entries.flatMap { listOf(iconColor(WALLPAPER, it), iconStyle(WALLPAPER, it)) } else emptyList()) +
        (if (textAttributes.isNotEmpty()) IconTheme.entries.map { textStyle(WALLPAPER, it) } else emptyList()) +
        (if (subtextAttributes.isNotEmpty()) IconTheme.entries.flatMap { listOf(subtextColor(WALLPAPER, it), subtextStyle(WALLPAPER, it)) } else emptyList()) +
        (if (rings.isNotEmpty()) ringRoles.map { ringColor(WALLPAPER, it) } + ringStyle(WALLPAPER) + solidRingStyle(WALLPAPER) else emptyList()) +
        (if (backgrounds.isNotEmpty()) IconTheme.entries.flatMap { theme ->
            backgroundSteps.map { backgroundColor(WALLPAPER, theme, it) } + backgroundStyle(WALLPAPER, theme)
        } else emptyList())
    adding.firstOrNull { it in taken }?.let { refuse("the resources already have a $it") }
    if (ROW_ATTRIBUTE in backgrounds) declareRowAttribute(attrs)

    fun color(name: String, fallback: Int, system: String) {
        colors.documentElement.appendChild(colors.createElement("color").apply {
            setAttribute("name", name)
            textContent = "#ff%06x".format(fallback)
        })
        colorsV31.documentElement.appendChild(colorsV31.createElement("color").apply {
            setAttribute("name", name)
            textContent = system
        })
    }

    fun color(name: String, role: AccentRole) {
        color(name, WALLPAPER_FALLBACK.getValue(role), systemColor(role))
        // A part with a role takes it from Android 14; the gray text and backgrounds keep values-v31's.
        if (colorsV34 != null) colorsV34.documentElement.appendChild(colorsV34.createElement("color").apply {
            setAttribute("name", name)
            textContent = roleColor(role)
        })
    }

    val style = styles.createElement("style").apply { setAttribute("name", WALLPAPER_PALETTE_STYLE) }
    for (use in opaque) {
        color(wallpaperColor(use.shade), use.role)
        style.appendChild(styles.createElement("item").apply {
            setAttribute("name", shadeAttribute(use.shade))
            textContent = "@color/${wallpaperColor(use.shade)}"
        })
    }
    styles.documentElement.appendChild(style)
    if (badges) {
        color(WALLPAPER_BADGE_COLOR, AccentRole.FILL)
        styles.documentElement.appendChild(styles.createElement("style").apply {
            setAttribute("name", WALLPAPER_BADGE_STYLE)
            appendChild(styles.createElement("item").apply {
                setAttribute("name", BADGE_ATTRIBUTE)
                textContent = "@color/$WALLPAPER_BADGE_COLOR"
            })
        })
    }
    if (icons) {
        for (theme in IconTheme.entries) {
            color(iconColor(WALLPAPER, theme), theme.role)
            styles.documentElement.appendChild(styles.colorStyle(iconStyle(WALLPAPER, theme), iconAttributes, iconColor(WALLPAPER, theme)))
            if (textAttributes.isNotEmpty()) {
                styles.documentElement.appendChild(styles.colorStyle(textStyle(WALLPAPER, theme), textAttributes, iconColor(WALLPAPER, theme)))
            }
            if (subtextAttributes.isNotEmpty()) {
                color(
                    subtextColor(WALLPAPER, theme),
                    WALLPAPER_SUBTEXT_FALLBACK.getValue(theme),
                    "@android:color/system_accent1_${WALLPAPER_SUBTEXT_STEPS.getValue(theme)}",
                )
                styles.documentElement.appendChild(styles.colorStyle(subtextStyle(WALLPAPER, theme), subtextAttributes, subtextColor(WALLPAPER, theme)))
            }
        }
    }
    if (rings.isNotEmpty()) {
        for (role in ringRoles) color(ringColor(WALLPAPER, role), role)
        styles.documentElement.appendChild(styles.colorsStyle(ringStyle(WALLPAPER), rings.mapValues { ringColor(WALLPAPER, it.value) }))
        styles.documentElement.appendChild(styles.colorsStyle(solidRingStyle(WALLPAPER), rings.mapValues { ringColor(WALLPAPER, SOLID_RING_ROLE) }))
    }
    if (backgrounds.isNotEmpty()) {
        val fill = WALLPAPER_FALLBACK.getValue(AccentRole.FILL)
        for (theme in IconTheme.entries) {
            for (step in backgroundSteps) {
                color(backgroundColor(WALLPAPER, theme, step), backgroundShade(fill, theme, step), wallpaperBackground(theme, step))
            }
            styles.documentElement.appendChild(
                styles.colorsStyle(backgroundStyle(WALLPAPER, theme), backgroundsFor(theme, backgrounds).mapValues { backgroundColor(WALLPAPER, theme, it.value) }),
            )
        }
    }
}

private const val COLORS_V31 = "res/values-v31/colors.xml"

private const val COLORS_V34 = "res/values-v34/colors.xml"

private const val EMPTY_RESOURCES = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<resources>\n</resources>\n"

/**
 * Reads every configuration's colors and styles, then adds the theme resources for each accent
 * attribute found. Refuses unless Instagram's link and primary button attributes are among them, the
 * ones 451's bio links and the Follow buttons on the Activity tab read through their styles (#8).
 * The other configurations are only read: document() writes its file back, and the patcher re-encodes
 * every file written. Answers the attributes, as [addAccentResources] does.
 */
internal fun ResourcePatchContext.addAccentTheme(): String {
    // Patcher 2.0 decodes only the files a patch asks for.
    decode("res/values*/styles.xml", "res/values*/colors.xml", "res/values/attrs.xml")
    val values = get("res").listFiles { file -> file.isDirectory && file.name.startsWith("values") }.orEmpty()
    val builder = DocumentBuilderFactory.newInstance().newDocumentBuilder()
    fun read(name: String) = values.map { File(it, name) }.filter { it.isFile }.map { builder.parse(it) }
    val uses = accentUses(read("styles.xml"), colorValues(read("colors.xml")))
    for (needed in listOf("igds_color_link", "igds_color_primary_button_indigo")) {
        if (uses.none { it.attribute == needed }) refuse("no style sets $needed to one of Instagram's blues")
    }
    for (folder in listOf(COLORS_V31, COLORS_V34)) {
        get(folder, false).takeIf { !it.exists() }?.let { file ->
            file.parentFile.mkdirs()
            file.writeText(EMPTY_RESOURCES)
        }
    }
    return document("res/values/attrs.xml").use { attrs ->
        document("res/values/colors.xml").use { colors ->
            document(COLORS_V31).use { colorsV31 ->
                document(COLORS_V34).use { colorsV34 ->
                    document("res/values/styles.xml").use { styles ->
                        addAccentResources(uses, attrs, colors, styles).also {
                            accentCustomColors = customColorNames(colors)
                            addWallpaperResources(uses, attrs, colors, colorsV31, styles, colorsV34)
                        }
                    }
                }
            }
        }
    }
}

internal val accentThemePatch = resourcePatch {
    execute {
        accentAttributes = null
        accentCustomColors = null
        accentAttributes = addAccentTheme()
    }
}

/** The attributes [accentThemePatch] listed, refusing before any change when it hasn't run or listed none it can write. */
internal fun requireAccentAttributes(attributes: String? = accentAttributes): String {
    if (attributes.isNullOrEmpty()) refuse("the theme resources weren't added")
    if (!attributes.all { it.isLetterOrDigit() || it in "_:. " }) refuse("an attribute's name can't be written into the code: $attributes")
    return attributes
}

/**
 * The method laying Instagram's Prism overrides over an activity's theme, the last step of
 * [IG_FRAGMENT_ACTIVITY]'s theme setup. That setup is its one ()V applying one style (the base colors,
 * dark or light), and the (Context)V it calls right after on another class applies the overrides,
 * several styles in a row. The Bloks screens call the same method when Android applies their theme.
 */
internal fun BytecodePatchContext.findThemeOverrides(): MutableMethod {
    val activity = classDefByOrNull(IG_FRAGMENT_ACTIVITY) ?: refuse("no $IG_FRAGMENT_ACTIVITY")
    val setups = activity.methods.filter { method ->
        method.parameterTypes.isEmpty() && method.returnType == "V" && method.code().count { it.calls(THEME, "applyStyle") } == 1
    }
    val setup = setups.singleOrNull()
        ?: refuse("expected one ()V of $IG_FRAGMENT_ACTIVITY applying one style, found ${setups.size}")
    val code = setup.code()
    val applied = code.indexOfFirst { it.calls(THEME, "applyStyle") }
    val called = code.drop(applied + 1).take(3).mapNotNull { instruction ->
        ((instruction as? ReferenceInstruction)?.reference as? MethodReference)?.takeIf {
            instruction.opcode == Opcode.INVOKE_VIRTUAL && it.returnType == "V" &&
                it.parameterTypes.map(Any::toString) == listOf(CONTEXT) && it.definingClass != THEME
        }
    }.singleOrNull() ?: refuse("${setup.where()} calls no (Context)V right after applying its style")
    val overrides = classDefByOrNull(called.definingClass)?.methods?.singleOrNull { method ->
        method.name == called.name && method.parameterTypes.map(Any::toString) == listOf(CONTEXT) && method.returnType == "V"
    } ?: refuse("no ${called.definingClass}->${called.name}(Context)")
    if (AccessFlags.STATIC.isSet(overrides.accessFlags)) refuse("${overrides.where()} is static")
    if (overrides.code().count { it.calls(THEME, "applyStyle") } < 2) refuse("${overrides.where()} applies fewer than two styles")
    val returns = overrides.code().indices.filter { overrides.code()[it].opcode == Opcode.RETURN_VOID }
    if (returns.isEmpty()) refuse("${overrides.where()} never returns")
    overrides.requireParameterIntact(PATCH, 0, returns)
    for (needed in listOf(APPLY_THEME, ATTRIBUTES_STUB, CUSTOM_COLORS_STUB)) {
        if (extensionMethod(needed) == null) refuse("the extension has no public static $needed")
    }
    for (stub in listOf(ATTRIBUTES_STUB, CUSTOM_COLORS_STUB)) {
        if ((extensionMethod(stub)?.implementation?.registerCount ?: 0) < 1) refuse("$stub has no register to write into")
    }
    return mutableClassDefBy(overrides.definingClass).methods.single {
        it.name == overrides.name && it.parameterTypes.map(Any::toString) == listOf(CONTEXT) && it.returnType == "V"
    }
}

/** What Instagram's theme util logs when its style list isn't loaded yet. Nothing else in the app says it. */
internal const val THEME_UTIL_FAILURE = "Failed to apply theme to Activity because theme provider not initialized"

/**
 * Instagram's theme util: the static (Context)V laying its theme provider's styles onto a context's
 * theme. It styles the activities, and also contexts of Instagram's own making, such as the
 * ContextThemeWrapper the tab bar is inflated in off the main thread, which the overrides never reach
 * (#315). Its class is found by the line it logs when the styles aren't loaded, held or asked of a
 * string pool, and it's that class's one static (Context)V applying a style.
 */
internal fun BytecodePatchContext.findThemeUtil(): MutableMethod {
    val found = classesLoadingString(THEME_UTIL_FAILURE).flatMap { type ->
        type.methods.filter { method ->
            AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" &&
                method.parameterTypes.map(Any::toString) == listOf(CONTEXT) && method.code().any { it.calls(THEME, "applyStyle") }
        }
    }
    val util = found.singleOrNull()
        ?: refuse("expected one static (Context)V applying a style beside \"$THEME_UTIL_FAILURE\", found ${found.size}")
    val returns = util.code().indices.filter { util.code()[it].opcode == Opcode.RETURN_VOID }
    if (returns.isEmpty()) refuse("${util.where()} never returns")
    util.requireParameterIntact(PATCH, 0, returns)
    return mutableClassDefBy(util.definingClass).methods.single {
        it.name == util.name && it.parameterTypes.map(Any::toString) == listOf(CONTEXT) && it.returnType == "V"
    }
}

/**
 * Writes [attributes] into the extension's stub, and [customColors] into its own when there are any,
 * then runs AccentTheme.apply with the context at each return of the overrides, once Instagram's styles
 * are all on an activity, and of the theme util, for the contexts Instagram styles itself.
 */
internal fun BytecodePatchContext.applyAccentTheme(
    attributes: String = requireAccentAttributes(),
    customColors: String? = accentCustomColors,
) {
    val overrides = findThemeOverrides()
    val util = findThemeUtil()
    val listed = requireAccentAttributes(attributes)
    if (!customColors.isNullOrEmpty() && !customColors.all { it.isLetterOrDigit() || it in "_ " }) {
        refuse("a custom color's name can't be written into the code: $customColors")
    }
    mutableClassDefBy(ACCENT_THEME).methods.single { it.signature() == ATTRIBUTES_STUB }.returnEarly(listed)
    if (!customColors.isNullOrEmpty()) {
        mutableClassDefBy(ACCENT_THEME).methods.single { it.signature() == CUSTOM_COLORS_STUB }.returnEarly(customColors)
    }
    for (method in listOf(overrides, util)) {
        val context = method.parameterRegisterNumber(0)
        val returns = method.code().indices.filter { method.code()[it].opcode == Opcode.RETURN_VOID }
        for (at in returns.asReversed()) {
            method.addInstructionsAtControlFlowLabel(at, "invoke-static/range { v$context .. v$context }, $APPLY_THEME")
        }
    }
}

private const val IMAGE_VIEW = "Landroid/widget/ImageView;"
private const val DRAWABLE = "Landroid/graphics/drawable/Drawable;"

/** A header constructor's store of its icon color: the store at [index], the Context the color was read through and the color's register. */
internal class HeaderIconColor(val method: MutableMethod, val index: Int, val context: Int, val color: Int)

/**
 * Where Home's newer header ([MERGED_LOGO_BAR]) keeps the color it tints its heart and Create buttons
 * with (#8). Its constructor reads that color through Context.getColor of the primary text color's
 * resource, so neither the icon style's attributes nor the extension's color reads reach it, and the
 * heart stayed white with Icons in the accent color on.
 *
 * The header tints each icon with the color over media when its state says so and with the icons'
 * color when it doesn't, so the icons' color is the int field of the header some method of it reads
 * where an if-eqz lands and hands straight to ImageView.setColorFilter(I), after at most a goto, that
 * the constructor stores from Context.getColor's answer. The color over media is read on the fall
 * through, and on 32-bit builds it comes from getColor too. Read from the header as it stands, since
 * the logo's long press adds to the same constructor. Answers null with a warning when there's no such
 * header or not exactly one such store: the other icons still take the color.
 */
internal fun BytecodePatchContext.findHeaderIconColor(): HeaderIconColor? {
    if (classDefByOrNull(MERGED_LOGO_BAR) == null) {
        patchLog.warning("$PATCH: no $MERGED_LOGO_BAR, so Home's newer header keeps its icon color")
        return null
    }
    if (extensionMethod(HEADER_ICONS) == null) refuse("the extension has no public static $HEADER_ICONS")
    val bar = mutableClassDefBy(MERGED_LOGO_BAR)
    val tints = bar.methods.flatMapTo(HashSet()) { it.tintFields() }
    val stores = bar.methods.filter { it.name == "<init>" }.flatMap { method ->
        val code = method.code()
        code.indices.mapNotNull { at -> colorStore(method, code, at, tints) }
    }
    if (stores.size != 1) {
        patchLog.warning("$PATCH: ${stores.size} places keep Home's newer header's icon color, not one, so its heart stays Instagram's color")
    }
    return stores.singleOrNull()
}

/**
 * The int fields of [MERGED_LOGO_BAR] this reads where an if-eqz lands and hands straight to
 * ImageView.setColorFilter(I), after at most a goto.
 */
private fun Method.tintFields(): List<String> {
    val code = code()
    if (code.none { it.tints() }) return emptyList()
    val flow = ControlFlow.of(this)
    val off = code.indices.filter { code[it].opcode == Opcode.IF_EQZ }.flatMapTo(HashSet()) { at -> flow.normal[at].filter { it != at + 1 } }
    return code.indices.mapNotNull { at ->
        val field = (code[at] as? ReferenceInstruction)?.reference as? FieldReference
        if (code[at].opcode != Opcode.IGET || field == null || field.definingClass != MERGED_LOGO_BAR || field.type != "I" || at !in off) {
            return@mapNotNull null
        }
        var next = at + 1
        val jump = code.getOrNull(next)?.opcode
        if (jump == Opcode.GOTO || jump == Opcode.GOTO_16 || jump == Opcode.GOTO_32) next = flow.normal[next].single()
        val call = code.getOrNull(next) as? FiveRegisterInstruction ?: return@mapNotNull null
        field.key().takeIf { call.tints() && call.registerD == (code[at] as TwoRegisterInstruction).registerA }
    }
}

/** A call to ImageView.setColorFilter(I). */
private fun Instruction.tints(): Boolean =
    opcode == Opcode.INVOKE_VIRTUAL && ((this as ReferenceInstruction).reference as MethodReference).let {
        it.definingClass == IMAGE_VIEW && it.name == "setColorFilter" && it.parameterTypes.map(Any::toString) == listOf("I")
    }

/**
 * The store at [at] of [method] when it puts one of [tints] on the header from Context.getColor's
 * answer, the two instructions before it, with nothing jumping onto it and registers a plain call can
 * name. On some 454 builds the getColor is outlined into a static `(Context)int` the constructor asks
 * instead (`LX/0BPb;->A03` on 386014704, see [readsColorOfItsContext]).
 */
private fun BytecodePatchContext.colorStore(method: MutableMethod, code: List<Instruction>, at: Int, tints: Set<String>): HeaderIconColor? {
    val store = code[at]
    if (store.opcode != Opcode.IPUT || ((store as ReferenceInstruction).reference as FieldReference).key() !in tints) return null
    val color = (store as TwoRegisterInstruction).registerA
    val result = code.getOrNull(at - 1)
    val read = code.getOrNull(at - 2) as? FiveRegisterInstruction ?: return null
    if (result?.opcode != Opcode.MOVE_RESULT || (result as OneRegisterInstruction).registerA != color) return null
    val direct = read.opcode == Opcode.INVOKE_VIRTUAL && read.calls(CONTEXT, "getColor") && read.registerCount == 2
    if (!direct && !readsColorOfItsContext(read)) return null
    val context = read.registerC
    if (context == color || context > 15 || color > 15 || at in method.jumpTargets()) return null
    return HeaderIconColor(method, at, context, color)
}

/**
 * Whether [call] passes one Context to a static `(Context)int` whose whole body asks a static
 * `(Context)int` on that same Context for a resource, calls Context.getColor of it on that Context and
 * returns the color.
 */
private fun BytecodePatchContext.readsColorOfItsContext(call: FiveRegisterInstruction): Boolean {
    if (call.opcode != Opcode.INVOKE_STATIC || call.registerCount != 1) return false
    val reference = (call as ReferenceInstruction).reference as? MethodReference ?: return false
    if (!reference.takesContextForInt()) return false
    val helper = classDefByOrNull(reference.definingClass)?.methods?.singleOrNull {
        AccessFlags.STATIC.isSet(it.accessFlags) && it.name == reference.name && it.takesContextForInt()
    } ?: return false
    val implementation = helper.implementation ?: return false
    val own = implementation.registerCount - 1
    val body = implementation.instructions.filter { it.opcode != Opcode.NOP }
    if (body.size != 5) return false
    val (resource, resourceTaken, read, colorTaken, returned) = body
    if (resource.opcode != Opcode.INVOKE_STATIC || (resource as FiveRegisterInstruction).registerCount != 1 || resource.registerC != own) return false
    if (((resource as ReferenceInstruction).reference as? MethodReference)?.takesContextForInt() != true) return false
    if (resourceTaken.opcode != Opcode.MOVE_RESULT) return false
    val id = (resourceTaken as OneRegisterInstruction).registerA
    if (read.opcode != Opcode.INVOKE_VIRTUAL || !read.calls(CONTEXT, "getColor")) return false
    if ((read as FiveRegisterInstruction).registerCount != 2 || read.registerC != own || read.registerD != id) return false
    if (colorTaken.opcode != Opcode.MOVE_RESULT || returned.opcode != Opcode.RETURN) return false
    return (colorTaken as OneRegisterInstruction).registerA == (returned as OneRegisterInstruction).registerA
}

private fun MethodReference.takesContextForInt(): Boolean = returnType == "I" && parameterTypes.map(Any::toString) == listOf(CONTEXT)

private fun FieldReference.key(): String = "$definingClass->$name:$type"

/** A drawable Home's older header builds for an icon: the constructor call at [index], the Context it took and the drawable it made. */
internal class HeaderIconDrawable(val method: MutableMethod, val index: Int, val context: Int, val drawable: Int)

/**
 * Every icon Home's older header ([MAIN_FEED_ACTION_BAR], the one most accounts get) builds as one of
 * Instagram's own drawables from a Context and a resource: the heart, and Create and the other plain
 * buttons (#8). That drawable reads the primary text color as it's made and bakes it into its bitmap,
 * so no theme attribute reaches it. Reels' header over media builds the same drawable, so the hook
 * goes at this header's own calls rather than in the drawable. Answers none, with a warning, when
 * there's no such header or call.
 */
internal fun BytecodePatchContext.findHeaderIconDrawables(): List<HeaderIconDrawable> {
    if (classDefByOrNull(MAIN_FEED_ACTION_BAR) == null) {
        patchLog.warning("$PATCH: no $MAIN_FEED_ACTION_BAR, so Home's older header keeps its icon color")
        return emptyList()
    }
    if (extensionMethod(HEADER_ICON) == null) refuse("the extension has no public static $HEADER_ICON")
    val sites = mutableClassDefBy(MAIN_FEED_ACTION_BAR).methods.flatMap { method ->
        val code = method.code()
        code.indices.mapNotNull { at -> iconDrawable(method, code[at], at) }
    }
    if (sites.isEmpty()) patchLog.warning("$PATCH: Home's older header builds no icon of its own, so its heart stays Instagram's color")
    return sites
}

/**
 * The call at [at] when it constructs a drawable from a Context and a resource, with registers a
 * plain call can name.
 */
private fun BytecodePatchContext.iconDrawable(method: MutableMethod, call: Instruction, at: Int): HeaderIconDrawable? {
    if (call.opcode != Opcode.INVOKE_DIRECT) return null
    val target = (call as ReferenceInstruction).reference as MethodReference
    if (target.name != "<init>" || target.parameterTypes.map(Any::toString) != listOf(CONTEXT, "I")) return null
    if (classDefByOrNull(target.definingClass)?.superclass != DRAWABLE) return null
    val made = call as FiveRegisterInstruction
    if (made.registerC > 15 || made.registerD > 15) return null
    return HeaderIconDrawable(method, at, made.registerD, made.registerC)
}

/**
 * Hands Home's newer header's icon color to the extension as its constructor keeps it, and each icon
 * Home's older header builds to the extension right after it's made, so the heart and Create buttons
 * take the picked icon color with Icons in the accent color on (#8). Leaves a header as it is when
 * [findHeaderIconColor] finds no one store or [findHeaderIconDrawables] no icon.
 */
internal fun BytecodePatchContext.tintHeaderIcons() {
    findHeaderIconColor()?.let { site ->
        site.method.addInstructions(
            site.index,
            """
                invoke-static { v${site.context}, v${site.color} }, $HEADER_ICONS
                move-result v${site.color}
            """,
        )
    }
    for (site in findHeaderIconDrawables().sortedByDescending { it.index }) {
        site.method.addInstructions(site.index + 1, "invoke-static { v${site.context}, v${site.drawable} }, $HEADER_ICON")
    }
}

/** The image view Instagram's tab buttons draw their icon in, tinted one color selected and one not. */
internal const val TAB_ICON_VIEW = "Lcom/instagram/common/ui/colorfilter/ColorFilterAlphaImageView;"

/** The extension's answer to the color a tab button is told to tint its icon with (#663). */
internal const val TAB_ICONS = "$ACCENT_THEME->tabIcons(I)I"

/** The same for the color it's told for its icon while not selected, which comes boxed (#663). */
internal const val TAB_ICONS_BOXED = "$ACCENT_THEME->tabIcons(Ljava/lang/Integer;)Ljava/lang/Integer;"

private val TAB_ICON_PARAMETERS = listOf("I", "Ljava/lang/Integer;")

/**
 * The method a tab button recolors its icon with (#663): the instance (int, Integer)V that hands the
 * int to [TAB_ICON_VIEW]'s setActiveColor and the Integer's value to its setNormalColor (`LX/02a0;->A0A`
 * on 386014758). Opening Reels calls it on every tab with a color resource made for the black bar, and
 * leaving Reels with the theme's text color, so neither the icon style nor the color reads reach the
 * icons, and they went white on Reels with Icons in the accent color on. Answers null with a warning
 * when there's no one such method or something jumps onto its start.
 */
internal fun BytecodePatchContext.findTabIconColors(): MutableMethod? {
    val found = classesCalling(TAB_ICON_VIEW, "setNormalColor").flatMap { type ->
        type.methods.filter { it.recolorsTabIcon() }.map { type.type to it }
    }
    if (found.size != 1) {
        patchLog.warning("$PATCH: ${found.size} methods recolor a tab's icon, not one, so the tab bar keeps Instagram's colors on Reels")
        return null
    }
    for (needed in listOf(TAB_ICONS, TAB_ICONS_BOXED)) {
        if (extensionMethod(needed) == null) refuse("the extension has no public static $needed")
    }
    val (type, method) = found.single()
    if (0 in method.jumpTargets()) {
        patchLog.warning("$PATCH: ${method.where()} jumps onto its own start, so the tab bar keeps Instagram's colors on Reels")
        return null
    }
    return mutableClassDefBy(type).methods.single { it.name == method.name && it.recolorsTabIcon() }
}

private fun Method.recolorsTabIcon(): Boolean =
    !AccessFlags.STATIC.isSet(accessFlags) && returnType == "V" && parameterTypes.map(Any::toString) == TAB_ICON_PARAMETERS &&
        code().any { it.calls(TAB_ICON_VIEW, "setActiveColor") } && code().any { it.calls(TAB_ICON_VIEW, "setNormalColor") }

/**
 * Hands both colors a tab button is told to tint its icon with to the extension at the start of
 * [findTabIconColors]'s method and takes its answers instead, so the tab bar keeps the picked icon
 * color on Reels and after it (#663). Leaves the tabs as they are when there's no such method.
 */
internal fun BytecodePatchContext.tintTabIcons() {
    val method = findTabIconColors() ?: return
    val color = method.parameterRegisterNumber(0)
    val normal = method.parameterRegisterNumber(1)
    method.addInstructions(
        0,
        """
            invoke-static/range { v$color .. v$color }, $TAB_ICONS
            move-result v$color
            invoke-static/range { v$normal .. v$normal }, $TAB_ICONS_BOXED
            move-result-object v$normal
        """,
    )
}

/** The extension's hook that lays the icon style onto a theme as Litho's resource resolver keeps it (#724). */
internal const val LITHO_ICONS = "$ACCENT_THEME->lithoIcons(Landroid/content/Context;)V"

private const val RESOURCES = "Landroid/content/res/Resources;"

/**
 * The constructor of Litho's resource resolver (`LX/00b9` on 386214574): the one constructor taking a
 * Context first that keeps that Context's getTheme() in a Theme field of its own class, which holds the
 * Context's Resources as well. Every color a Litho tree reads from a theme attribute comes from that
 * Theme, the feed's post buttons' glyphColorPrimary among them (`LX/01LA;->A05`), and the Context a tree
 * is built on isn't always one the overrides or the theme util reached, so with Icons in the accent
 * color on those buttons stayed black (#724). Answers null with a warning when there's not exactly one.
 */
internal fun BytecodePatchContext.findLithoThemeHolder(): MutableMethod? {
    val found = classesCalling(CONTEXT, "getTheme").flatMap { type ->
        if (type.fields.none { it.type == RESOURCES } || type.fields.none { it.type == CONTEXT }) return@flatMap emptyList()
        type.methods.filter { it.keepsItsTheme(type.type) }.map { type.type to it }
    }
    if (found.size != 1) {
        patchLog.warning("$PATCH: ${found.size} constructors keep a Context's theme for Litho, not one, so the feed's post buttons keep Instagram's icon color")
        return null
    }
    if (extensionMethod(LITHO_ICONS) == null) refuse("the extension has no public static $LITHO_ICONS")
    val (type, method) = found.single()
    val returns = method.code().indices.filter { method.code()[it].opcode == Opcode.RETURN_VOID }
    if (returns.isEmpty()) refuse("${method.where()} never returns")
    method.requireParameterIntact(PATCH, 0, returns)
    return mutableClassDefBy(type).methods.single { it.name == "<init>" && it.keepsItsTheme(type) }
}

/** A constructor taking a Context first that stores Context.getTheme()'s answer in a Theme field of [type]. */
private fun Method.keepsItsTheme(type: String): Boolean {
    if (name != "<init>" || parameterTypes.firstOrNull()?.toString() != CONTEXT) return false
    val code = code()
    return code.any { it.calls(CONTEXT, "getTheme") } && code.any { instruction ->
        val field = (instruction as? ReferenceInstruction)?.reference as? FieldReference
        instruction.opcode == Opcode.IPUT_OBJECT && field != null && field.definingClass == type && field.type == THEME
    }
}

/**
 * Hands the Context Litho's resource resolver was built from to the extension at each of its
 * constructor's returns, once it keeps that Context's theme, so the icon style can go onto a theme the
 * accent never reached before the tree reads its icon colors (#724). Leaves Litho as it is when
 * [findLithoThemeHolder] finds no one constructor.
 */
internal fun BytecodePatchContext.tintLithoIcons() {
    val method = findLithoThemeHolder() ?: return
    val context = method.parameterRegisterNumber(0)
    val returns = method.code().indices.filter { method.code()[it].opcode == Opcode.RETURN_VOID }
    for (at in returns.asReversed()) {
        method.addInstructionsAtControlFlowLabel(at, "invoke-static/range { v$context .. v$context }, $LITHO_ICONS")
    }
}

private fun BytecodePatchContext.extensionMethod(signature: String): Method? =
    classDefByOrNull(ACCENT_THEME)?.methods?.singleOrNull {
        it.signature() == signature && AccessFlags.STATIC.isSet(it.accessFlags) && AccessFlags.PUBLIC.isSet(it.accessFlags)
    }

private fun Method.signature(): String = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

private fun Instruction.calls(definingClass: String, name: String): Boolean =
    ((this as? ReferenceInstruction)?.reference as? MethodReference)?.let {
        it.definingClass == definingClass && it.name == name
    } == true

private fun Method.code(): List<Instruction> = readOnly().implementation?.instructions?.toList().orEmpty()

private fun Method.where(): String = "$definingClass->$name"
