/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.stories.headerlines

import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patches.instagram.metaai.StoryCreditCheck
import app.morphe.patches.instagram.metaai.findStoryCreditCheck
import app.morphe.patches.instagram.metaai.holdStoryCredit
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE

internal const val STORY_HEADER_LINE = "$EXTENSION_PACKAGE/stories/StoryHeaderLines;->hide(Ljava/lang/Object;)Z"

/** The patch these switches ride on, whose name a refusal carries. */
internal const val STORY_HEADER_LINES_PATCH = "Hide Follow on stories"

/**
 * Leaves lines out of the row under a story's name (#866): the camera tool credit (Layout,
 * Boomerang, Superzoom, an effect's name), the app credit (Made with Edits, #570) and See
 * translation, each behind its own switch. Hide
 * Follow on stories carries it, since a story's header is what that patch already cleans up, and
 * Stories in Manager has no room for another patch.
 *
 * That row cycles through lines of several kinds, and every list of them asks one instance method
 * whether to show a kind's line for the story (03U8.A0H on 386314341), the check Hide Meta AI
 * restyle credits asks too. This puts the extension's own ask at its start the same way, handed the
 * line's kind, and a yes answers false, the answer a story with no such line gets. Patches run in
 * name order, so Hide Meta AI's ask goes in at the start afterwards and comes first. The camera tool
 * credit is the EFFECT_ATTRIBUTION kind (the Layout line is its "layout" capture type, not
 * CAMERA_FORMAT_ATTRIBUTION, which the check always turns down), the app credit is
 * APP_ATTRIBUTION (0NcG.A00 builds it from the media's app attribution and its icon) and See
 * translation is TRANSLATION_ATTRIBUTION.
 */
internal fun BytecodePatchContext.findStoryHeaderLines(): StoryCreditCheck = findStoryCreditCheck(STORY_HEADER_LINES_PATCH)

/** Puts the ask in at the start of [check], which [findStoryHeaderLines] found. */
internal fun BytecodePatchContext.hideStoryHeaderLines(check: StoryCreditCheck) =
    holdStoryCredit(check, STORY_HEADER_LINE, STORY_HEADER_LINES_PATCH)

/** Finds the one check first, so a build without exactly one changes nothing, then asks first in it. */
internal fun BytecodePatchContext.hideStoryHeaderLines() = hideStoryHeaderLines(findStoryHeaderLines())
