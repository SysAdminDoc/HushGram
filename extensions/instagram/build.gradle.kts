/**
 * Writes NOTICE into a Java constant, so the Licenses row shows exactly the file the repository
 * ships. Morphe's section 7b notice has to reach the person using the app, and a hand-kept copy
 * would drift from NOTICE the first time either changed.
 */
abstract class GenerateLicenseNotice : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val notice: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val text = notice.get().asFile.readText(Charsets.UTF_8).replace("\r\n", "\n")
        val literal = buildString {
            for (ch in text) {
                when (ch) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\n' -> append("\\n")
                    else -> if (ch.code < 0x20 || ch.code > 0x7e) append("\\u%04x".format(ch.code)) else append(ch)
                }
            }
        }
        val directory = outputDir.get().asFile.resolve("app/hushgram/extension/instagram/settings")
        directory.mkdirs()
        directory.resolve("LicenseNotice.java").writeText(
            "package app.hushgram.extension.instagram.settings;\n\n" +
                "/** Generated from NOTICE by :extensions:instagram:generateLicenseNotice. Do not edit. */\n" +
                "public final class LicenseNotice {\n" +
                "    public static final String TEXT = \"$literal\";\n\n" +
                "    private LicenseNotice() {\n    }\n}\n",
            Charsets.UTF_8,
        )
    }
}

val generateLicenseNotice = tasks.register<GenerateLicenseNotice>("generateLicenseNotice") {
    notice.set(rootProject.layout.projectDirectory.file("NOTICE"))
    outputDir.set(layout.buildDirectory.dir("generated/source/licenseNotice"))
}

extensions.getByType<com.android.build.api.variant.ApplicationAndroidComponentsExtension>().onVariants { variant ->
    variant.sources.java?.addGeneratedSourceDirectory(generateLicenseNotice, GenerateLicenseNotice::outputDir)
}

/**
 * Lists every switch family a feature registers from its own folder (RegisteredFamily), so adding a
 * feature edits no shared file. A family is a class named for its feature with Feature at the end
 * that extends RegisteredFamily, in any package of this extension, and its text is the class
 * scripts/gen-l10n.py writes beside it, NameFeatureText. The lists come from the sources alone, in
 * the order of their paths, so the same tree always writes the same class.
 */
abstract class GenerateFeatureIndex : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:Internal
    abstract val sourceRoot: DirectoryProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val root = sourceRoot.get().asFile
        val features = sources.files.filter { file ->
            file.name.endsWith("Feature.java") &&
                Regex("""\bclass\s+${Regex.escape(file.nameWithoutExtension)}\s+extends\s+RegisteredFamily\b""")
                    .containsMatchIn(file.readText(Charsets.UTF_8))
        }.map { it.relativeTo(root).invariantSeparatorsPath.removeSuffix(".java").replace('/', '.') }.sorted()
        val texts = sources.files.filter { it.name.endsWith("FeatureText.java") }
            .map { it.relativeTo(root).invariantSeparatorsPath.removeSuffix(".java").replace('/', '.') }.sorted()
        val directory = outputDir.get().asFile.resolve("app/hushgram/extension/instagram/settings")
        directory.mkdirs()
        directory.resolve("FeatureIndex.java").writeText(
            "package app.hushgram.extension.instagram.settings;\n\n" +
                "/** Generated from every *Feature.java that extends RegisteredFamily by :extensions:instagram:generateFeatureIndex. Do not edit. */\n" +
                "final class FeatureIndex {\n" +
                "    private FeatureIndex() {\n    }\n\n" +
                "    /** One of each registered family, in the order of their sources' paths. */\n" +
                "    static RegisteredFamily[] all() {\n" +
                "        return new RegisteredFamily[] {\n" +
                features.joinToString("") { "            new $it(),\n" } +
                "        };\n" +
                "    }\n\n" +
                "    /** Puts every feature's own rows for [language] into [table]. */\n" +
                "    static void text(String language, java.util.Map<String, String> table) {\n" +
                texts.joinToString("") { "        $it.fill(language, table);\n" } +
                "    }\n" +
                "}\n",
            Charsets.UTF_8,
        )
    }
}

val generateFeatureIndex = tasks.register<GenerateFeatureIndex>("generateFeatureIndex") {
    sources.from(fileTree("src/main/java") { include("**/*Feature.java", "**/*FeatureText.java") })
    sourceRoot.set(layout.projectDirectory.dir("src/main/java"))
    outputDir.set(layout.buildDirectory.dir("generated/source/featureIndex"))
}

extensions.getByType<com.android.build.api.variant.ApplicationAndroidComponentsExtension>().onVariants { variant ->
    variant.sources.java?.addGeneratedSourceDirectory(generateFeatureIndex, GenerateFeatureIndex::outputDir)
}

// Robolectric 4.18.1 asks for Bouncy Castle 1.86.2 twice: by name, through the bc-jdk18on-bom it
// imports, and with no version of its own for the bcprov module that BOM governs. Every request
// in this module is rewritten to the reviewed release so related test libraries cannot resolve
// at mixed versions. No production configuration contains this group, so none of it reaches
// the MPE payload.
//
// Checking the resolved graph afterwards would prove nothing: the rewrite above guarantees the
// answer, so a "wrong resolved version" branch could never run. What the rewrite hides, and what
// is worth failing on, is the request underneath it. When Robolectric moves to a version nobody
// has looked at, this build stops instead of quietly rewriting it away.
val safeBouncyCastleVersion = libs.versions.bouncycastle.get()
// 1.86.2 was checked on 2026-12-25 against the seven advisories settings.gradle.kts names:
// CVE-2025-8916 reaches 1.78 and CVE-2026-5588 1.83, CVE-2025-14813 and CVE-2026-0636 are fixed
// in 1.84, CVE-2026-8763 and CVE-2026-13506 in 1.85, and CVE-2026-97873 in 1.86. It is rewritten
// all the same, because one reviewed release in the graph is easier to hold than two.
// Resolving every graph also reaches AGP's device-test tooling, which requests 1.79.
// Its known affected range is reviewed in settings.gradle.kts; the common override
// selects 1.87 here too. This records the request without permitting the old result.
// Lint in the same run brings AGP 9.5.3's own tools, which ask for 1.80.2, reviewed in
// settings.gradle.kts as well and rewritten the same way.
val reviewedBouncyCastleRequests = setOf("1.79", "1.80.2", "1.86.2", safeBouncyCastleVersion)
// Modules Robolectric declares with no version of its own, because the BOM it imports carries
// the version for them. Reviewing that BOM is what covers these, so they are named here rather
// than by a version: the BOM's own request is reviewed above, and a module that turns up here
// without one is a request nothing in this file chose the version for.
//
// Reading the constraint behind such a request instead was tried on 2026-09-15 and is worthless:
// the rewrite has already moved the BOM to the reviewed release by then, so every constraint it
// contributes names that release and the check can never fail. Same trap as the resolved-version
// check described above.
val reviewedVersionlessBouncyCastleModules = setOf("bcprov-jdk18on")
// Guarded by hand rather than by a synchronized wrapper: in a Kotlin build script `java` is the
// Java extension, so the java.util package cannot be named here.
val requestedBouncyCastleVersions = sortedSetOf<String>()
// Module names, kept apart from the versions above so a name can never end up in the reviewed
// version set by someone pasting it in.
val unversionedBouncyCastleRequests = sortedSetOf<String>()
// GHSA-xxph-c9ww-hj94 covers every Guava before 33.7.2, and Robolectric's test graph asks for
// 33.6.0. Rewritten to the catalog's release, as :patches does for the patcher's graph.
val safeGuavaVersion = libs.versions.guava.get()

configurations.configureEach {
    resolutionStrategy.eachDependency {
        if (requested.group == "org.bouncycastle") {
            // Recorded whatever it is, including a request that carries no version of its own.
            // A ?.let dropped those: one arriving through a platform or a BOM was rewritten to
            // the reviewed release like any other and then counted nowhere, so the unreviewed
            // set stayed empty for it and the gate below had nothing to fail on. A request with
            // no version is the one most worth reading, because nothing in this file chose
            // what it would otherwise have resolved to.
            // Blank as well as null. A declaration with no version at all reports "" rather
            // than null, so a plain null check counted it as a version and the failure read
            // "asks for Bouncy Castle , which nobody has reviewed": it stopped the build, which
            // is the point, but said nothing a reader could act on.
            val asked = requested.version?.takeIf { it.isNotBlank() }
            if (asked != null) {
                synchronized(requestedBouncyCastleVersions) { requestedBouncyCastleVersions.add(asked) }
            } else {
                synchronized(unversionedBouncyCastleRequests) { unversionedBouncyCastleRequests.add(requested.name) }
            }
            useVersion(safeBouncyCastleVersion)
            because("The Robolectric test graph must use the reviewed security release.")
        }
        if (requested.group == "com.google.guava" && requested.name == "guava") {
            useVersion(safeGuavaVersion)
            because("GHSA-xxph-c9ww-hj94 covers every Guava before 33.7.2.")
        }
    }
}

val verifyBouncyCastleTestGraph = tasks.register("verifyBouncyCastleTestGraph") {
    group = "verification"
    description = "Checks the unit-test graphs for unreviewed Bouncy Castle requests."

    doLast {
        // Resolving is what runs the rewrite above, so the requests are collected here rather
        // than being read from a set that nothing has filled yet.
        val classpaths = configurations
            .filter { it.name.endsWith("UnitTestRuntimeClasspath") && it.isCanBeResolved }
            .sortedBy { it.name }
        if (classpaths.isEmpty()) {
            throw GradleException("This module has no unit-test runtime classpath to inspect.")
        }

        for (classpath in classpaths) {
            val modules = classpath.incoming.resolutionResult.allComponents
                .mapNotNull { component ->
                    component.moduleVersion?.takeIf { it.group == "org.bouncycastle" }
                }
                .distinctBy { "${it.group}:${it.name}:${it.version}" }
                .sortedBy { it.name }

            if (modules.isEmpty()) {
                throw GradleException("${classpath.name} contains no Bouncy Castle module.")
            }
            logger.lifecycle(
                "Bouncy Castle in ${classpath.name}: " +
                    modules.joinToString(", ") { "${it.name}:${it.version}" }
            )
        }

        val requested = synchronized(requestedBouncyCastleVersions) {
            requestedBouncyCastleVersions.toSet()
        }
        val unversioned = synchronized(unversionedBouncyCastleRequests) {
            unversionedBouncyCastleRequests.toSet()
        }
        val unreviewed = (requested - reviewedBouncyCastleRequests).sorted() +
            (unversioned - reviewedVersionlessBouncyCastleModules).sorted()
                .map { "$it with no version of its own" }
        if (unreviewed.isNotEmpty()) {
            throw GradleException(
                "The test graph now asks for Bouncy Castle " + unreviewed.joinToString(", ") +
                    ", which nobody has reviewed. It is being rewritten to $safeBouncyCastleVersion. " +
                    "Check the advisory for the requested release, then add a version to " +
                    "reviewedBouncyCastleRequests, or a module asking for no version of its own " +
                    "to reviewedVersionlessBouncyCastleModules once you have read what carries " +
                    "its version, or move the pin."
            )
        }
    }
}

// By type rather than by the one name. This module builds unit tests for debug only today, so
// testDebugUnitTest is the whole of it, but a second unit-test variant would otherwise start a
// test JVM on a graph nothing had looked at.
tasks.withType<Test>().configureEach {
    // The test JVMs leave jar_extract_*_tmp class files in this task's temporary folder (their
    // java.io.tmpdir) on every run, and nothing removes them. Over 16,000 piled up here, and the
    // Morphe settings plugin walks this tree before every build, which slows every build's start.
    // Emptying it first keeps one run's worth at most.
    val scratch = temporaryDir
    doFirst { scratch.listFiles()?.forEach { it.deleteRecursively() } }
    dependsOn(verifyBouncyCastleTestGraph)
    // Robolectric otherwise omits the highest SDK from names. A bare name cannot prove API 37.
    systemProperty("robolectric.alwaysIncludeVariantMarkersInTestName", "true")
}

// A filtered run or robolectric.enabledSdks can silently omit a platform. The matrix's actual
// behavioral cases must all have passed, including the dialog cases that assert SDK_INT itself.
tasks.register("verifyAndroidBoundaries") {
    group = "verification"
    description = "Requires passing Android 9/10/17 settings, recovery, storage, Cancel and provider caller cases."
    dependsOn("testDebugUnitTest")
    val results = layout.buildDirectory.dir("test-results/testDebugUnitTest")
    inputs.dir(results)
    doLast {
        val required = mapOf(
            "app.hushgram.extension.instagram.comment.CommentCopyTest" to listOf(
                "explicitTapCopiesTheOriginalVerbatimAndMarksItSensitive[28]", "explicitTapCopiesTheOriginalVerbatimAndMarksItSensitive[37]",
                "immutableAndRepeatedMenusKeepStockIdentityAndOnlyOneOwnedRow[28]", "immutableAndRepeatedMenusKeepStockIdentityAndOnlyOneOwnedRow[37]",
                "offPausedUnreadyAndUnsupportedMenusAreUntouched[28]", "offPausedUnreadyAndUnsupportedMenusAreUntouched[37]",
                "emptyTextGetsNoRowAndWhitespaceIsNeverTrimmed[28]", "emptyTextGetsNoRowAndWhitespaceIsNeverTrimmed[37]",
                "discoveryAndClipboardFailuresReturnToNativeDismissal[28]", "discoveryAndClipboardFailuresReturnToNativeDismissal[37]",
                "emptyOrNullCurrentTextRemovesStaleOwnedRowsFromImmutableMenus[28]", "emptyOrNullCurrentTextRemovesStaleOwnedRowsFromImmutableMenus[37]",
                "staleMenusAreUntouchedWhileOffPausedOrUnreadyAndFailuresRemainContained[28]", "staleMenusAreUntouchedWhileOffPausedOrUnreadyAndFailuresRemainContained[37]"),
            "app.hushgram.extension.instagram.comment.CommentPhotoTest" to listOf(
                "explicitTapSavesAnImmutableSnapshotAndReturnsForDismissal[28]", "explicitTapSavesAnImmutableSnapshotAndReturnsForDismissal[37]",
                "immutableRepeatedAndChangedMenusKeepStockRowsAndOneOwnedRow[28]", "immutableRepeatedAndChangedMenusKeepStockRowsAndOneOwnedRow[37]",
                "noPhotoNowRemovesOnlyStaleOwnedRows[28]", "noPhotoNowRemovesOnlyStaleOwnedRows[37]",
                "eachFamilyAloneAndTogetherKeepDistinctOwnedRows[28]", "eachFamilyAloneAndTogetherKeepDistinctOwnedRows[37]",
                "offPausedUnreadyAndMissingInputsLeaveStockUntouched[28]", "offPausedUnreadyAndMissingInputsLeaveStockUntouched[37]",
                "getterRowAndQueueFailuresStayContainedAndRespectALateSwitch[28]", "getterRowAndQueueFailuresStayContainedAndRespectALateSwitch[37]",
                "eachStepThatFindsNoPhotoCountsItsOwnReasonOnceAndReadsNoFurther[28]", "eachStepThatFindsNoPhotoCountsItsOwnReasonOnceAndReadsNoFurther[37]",
                "aPhotoIsReadInTheBridgesOldOrderAndLeavesItsCountToTheSizes[28]", "aPhotoIsReadInTheBridgesOldOrderAndLeavesItsCountToTheSizes[37]",
                "theUnpatchedBridgesCountAnUnselectedComment[28]", "theUnpatchedBridgesCountAnUnselectedComment[37]",
                "withoutMediaTypeOnlyAMediaWithNoVideoPassesAsAStillPhoto[28]", "withoutMediaTypeOnlyAMediaWithNoVideoPassesAsAStillPhoto[37]",
                "aMediaTypeThatIsntAPhotosNeverReadsTheVideo[28]", "aMediaTypeThatIsntAPhotosNeverReadsTheVideo[37]",
                "aGifOrStickerTheCommentOrItsMediaCarriesIsReadAsAGif[28]", "aGifOrStickerTheCommentOrItsMediaCarriesIsReadAsAGif[37]",
                "aGifsFilesAreReadInstagramsOwnCopyFirstAsPlainValues[28]", "aGifsFilesAreReadInstagramsOwnCopyFirstAsPlainValues[37]",
                "aGifRowSavesTheGifItWasShownWithAndARepeatedMenuKeepsIt[28]", "aGifRowSavesTheGifItWasShownWithAndARepeatedMenuKeepsIt[37]"),
            "app.hushgram.extension.instagram.download.CommentPhotoSaveTest" to listOf(
                "explicitCommentPhotoTapSavesTheLargestSuppliedRenditionAndCleansUp[28]", "explicitCommentPhotoTapSavesTheLargestSuppliedRenditionAndCleansUp[37]",
                "commentPhotoCancelUsesTheExistingControlAndRemovesAllTemporaryState[28]", "commentPhotoCancelUsesTheExistingControlAndRemovesAllTemporaryState[37]",
                "aCommentPhotoWithoutMediaTypeSaves[28]", "aCommentPhotoWithoutMediaTypeSaves[37]",
                "aCommentMediaWithoutMediaTypeButWithVideoGetsNoRow[28]", "aCommentMediaWithoutMediaTypeButWithVideoGetsNoRow[37]",
                "deniedLegacyStoragePermissionLeavesNoPendingPhoto[28]",
                "aCommentGifSavesInstagramsOwnGifFileAsAGif[28]", "aCommentGifSavesInstagramsOwnGifFileAsAGif[37]",
                "aCommentGifWithOnlyAnMp4SavesItAsAVideo[28]", "aCommentGifWithOnlyAnMp4SavesItAsAVideo[37]",
                "aCommentGifStickerSavesInstagramsOwnCopyAsAGif[28]", "aCommentGifStickerSavesInstagramsOwnCopyAsAGif[37]",
                "aGiphyOnlyGifOrStickerGetsNoRow[28]", "aGiphyOnlyGifOrStickerGetsNoRow[37]"),
            "app.hushgram.extension.instagram.download.CommentPhotoDownloadTest" to listOf(
                "onlySuppliedMetaPhotoAddressesAreCopiedVerbatim[28]", "onlySuppliedMetaPhotoAddressesAreCopiedVerbatim[37]",
                "missingModelsGetNoImageFallback[28]", "missingModelsGetNoImageFallback[37]",
                "copyIsDetachedAndUnmodifiable[28]", "copyIsDetachedAndUnmodifiable[37]",
                "aSaveThatCannotStartSaysSoAndNeverThrows[28]", "aSaveThatCannotStartSaysSoAndNeverThrows[37]",
                "eachWayTheSizesComeBackEmptyCountsItsOwnReasonOnce[28]", "eachWayTheSizesComeBackEmptyCountsItsOwnReasonOnce[37]",
                "aKeptSizeCountsAFoundPhotoAndNoRefusal[28]", "aKeptSizeCountsAFoundPhotoAndNoRefusal[37]",
                "everyReasonIsFixedTextTheReportKeepsAsWritten[28]", "everyReasonIsFixedTextTheReportKeepsAsWritten[37]",
                "aGifIsKeptAsAGifFileThenAWebPThenAnMp4OnMetasServersOnly[28]", "aGifIsKeptAsAGifFileThenAWebPThenAnMp4OnMetasServersOnly[37]",
                "aGifWithNoFileOnMetasServersCountsWhyOnceAndNamesNoHost[28]", "aGifWithNoFileOnMetasServersCountsWhyOnceAndNamesNoHost[37]",
                "aSnapshotIsADetachedCopyComparedByKindAndAddress[28]", "aSnapshotIsADetachedCopyComparedByKindAndAddress[37]",
                "aGifSaveThatCannotStartSaysSoAndNeverThrows[28]", "aGifSaveThatCannotStartSaysSoAndNeverThrows[37]"),
            "app.hushgram.extension.instagram.profile.ProfileSuggestionsTest" to listOf(
                "offPausedAndUnreadyLeaveInstagramsAnswers[28]", "offPausedAndUnreadyLeaveInstagramsAnswers[37]",
                "aButtonHiddenEarlierComesBackWhenTheSwitchGoesOff[28]", "aButtonHiddenEarlierComesBackWhenTheSwitchGoesOff[37]",
                "aButtonThatThrowsIsLeftAndReported[28]", "aButtonThatThrowsIsLeftAndReported[37]",
                "theFollowListSectionGoesOnlyWithItsOwnSwitch[28]", "theFollowListSectionGoesOnlyWithItsOwnSwitch[37]",
                "aThrowingFollowListSwitchFailsOpenAndIsReported[28]", "aThrowingFollowListSwitchFailsOpenAndIsReported[37]",
                "theFeaturedSectionGoesOnlyWithItsOwnSwitch[28]", "theFeaturedSectionGoesOnlyWithItsOwnSwitch[37]",
                "aThrowingFeaturedSwitchFailsOpenAndIsReported[28]", "aThrowingFeaturedSwitchFailsOpenAndIsReported[37]"),
            "app.hushgram.extension.instagram.settings.WaysIntoSettingsTest" to listOf(
                "theShortcutAndTheLogoPressStartOnWithTheirOwnRows[28]", "theShortcutAndTheLogoPressStartOnWithTheirOwnRows[37]",
                "theLastWayInStillOnIsGreyedOutAndComesBackWithASecond[28]", "theLastWayInStillOnIsGreyedOutAndComesBackWithASecond[37]",
                "theHideSwitchSaysWhenNothingElseOpensHushGram[28]", "theHideSwitchSaysWhenNothingElseOpensHushGram[37]",
                "offTheShortcutLeavesTheLauncherAndInstagramsCallsDontBringItBack[28]", "offTheShortcutLeavesTheLauncherAndInstagramsCallsDontBringItBack[37]",
                "offTheLogosLongPressIsInstagramsAndAPauseLeavesItThatWay[28]", "offTheLogosLongPressIsInstagramsAndAPauseLeavesItThatWay[37]"),
            "app.hushgram.extension.instagram.profile.ProfileHighlightsTest" to listOf(
                "withTheSwitchOnTheRowIsLeftOut[28]", "withTheSwitchOnTheRowIsLeftOut[37]",
                "offToStartAndOffKeepsTheRow[28]", "offToStartAndOffKeepsTheRow[37]",
                "offPausedAndUnreadyKeepTheRow[28]", "offPausedAndUnreadyKeepTheRow[37]",
                "aThrowingSwitchKeepsTheRowAndIsReported[28]", "aThrowingSwitchKeepsTheRowAndIsReported[37]"),
            "app.hushgram.extension.instagram.settings.ProfileHighlightsSettingsTest" to listOf(
                "missingPatchHasNoHighlightsSwitch[28]", "missingPatchHasNoHighlightsSwitch[37]",
                "highlightsSwitchStartsOffPersistsAndHonorsPause[28]", "highlightsSwitchStartsOffPersistsAndHonorsPause[37]"),
            "app.hushgram.extension.instagram.direct.NotesRowTest" to listOf(
                "withTheSwitchOnTheRowIsLeftOut[28]", "withTheSwitchOnTheRowIsLeftOut[37]",
                "offToStartAndOffKeepTheRow[28]", "offToStartAndOffKeepTheRow[37]",
                "offPausedAndUnreadyKeepTheRow[28]", "offPausedAndUnreadyKeepTheRow[37]",
                "aListWithoutTheRowGoesThroughAsItCame[28]", "aListWithoutTheRowGoesThroughAsItCame[37]",
                "aThrowingSwitchKeepsTheRowAndIsReported[28]", "aThrowingSwitchKeepsTheRowAndIsReported[37]"),
            "app.hushgram.extension.instagram.settings.NotesRowSettingsTest" to listOf(
                "missingPatchHasNoNotesRowSwitch[28]", "missingPatchHasNoNotesRowSwitch[37]",
                "notesRowSwitchStartsOffUnderMessagesPersistsAndHonorsPause[28]",
                "notesRowSwitchStartsOffUnderMessagesPersistsAndHonorsPause[37]"),
            "app.hushgram.extension.instagram.direct.InboxSearchBarTest" to listOf(
                "withTheSwitchOnTheSearchBarIsLeftOut[28]", "withTheSwitchOnTheSearchBarIsLeftOut[37]",
                "offToStartAndOffKeepTheSearchBar[28]", "offToStartAndOffKeepTheSearchBar[37]",
                "offPausedAndUnreadyKeepTheSearchBar[28]", "offPausedAndUnreadyKeepTheSearchBar[37]",
                "eachSwitchTakesOnlyItsOwnSectionAndBothTogetherTakeBoth[28]",
                "eachSwitchTakesOnlyItsOwnSectionAndBothTogetherTakeBoth[37]",
                "aListWithoutTheSearchBarGoesThroughAsItCame[28]", "aListWithoutTheSearchBarGoesThroughAsItCame[37]",
                "aThrowingSwitchKeepsTheSearchBarAndIsReported[28]", "aThrowingSwitchKeepsTheSearchBarAndIsReported[37]"),
            "app.hushgram.extension.instagram.settings.InboxSearchSettingsTest" to listOf(
                "missingPatchHasNoSearchBarSwitch[28]", "missingPatchHasNoSearchBarSwitch[37]",
                "searchBarSwitchStartsOffUnderMessagesPersistsAndHonorsPause[28]",
                "searchBarSwitchStartsOffUnderMessagesPersistsAndHonorsPause[37]",
                "withTheNotesRowBothSitTogetherAtTheTopOfMessages[28]",
                "withTheNotesRowBothSitTogetherAtTheTopOfMessages[37]"),
            "app.hushgram.extension.instagram.direct.InboxSuggestionsTest" to listOf(
                "withTheSwitchOnAccountsToFollowAreLeftOut[28]", "withTheSwitchOnAccountsToFollowAreLeftOut[37]",
                "offToStartAndOffKeepTheSection[28]", "offToStartAndOffKeepTheSection[37]",
                "offPausedAndUnreadyKeepTheSection[28]", "offPausedAndUnreadyKeepTheSection[37]",
                "aListLedByAnotherUnitGoesThroughAsItCame[28]", "aListLedByAnotherUnitGoesThroughAsItCame[37]",
                "aThrowingSwitchKeepsTheSectionAndIsReported[28]", "aThrowingSwitchKeepsTheSectionAndIsReported[37]",
                "aNameThatThrowsKeepsTheSectionAndIsReported[28]", "aNameThatThrowsKeepsTheSectionAndIsReported[37]"),
            "app.hushgram.extension.instagram.settings.InboxSuggestionsSettingsTest" to listOf(
                "missingPatchHasNoInboxSuggestionsSwitch[28]", "missingPatchHasNoInboxSuggestionsSwitch[37]",
                "inboxSuggestionsSwitchStartsOffUnderMessagesPersistsAndHonorsPause[28]",
                "inboxSuggestionsSwitchStartsOffUnderMessagesPersistsAndHonorsPause[37]"),
            "app.hushgram.extension.instagram.direct.CallButtonsTest" to listOf(
                "withTheSwitchOnEveryCallKindGoesGone", "otherKindsAndOngoingCallsStay", "offToStartLeavesTheButtonsAlone",
                "turningItOffOrPausingGivesTheButtonBackOnTheNextBind", "aViewInstagramHidSelfIsNotShownByTheSwitchOff",
                "nothingThrowsIntoInstagram", "blendGoesOnlyWithItsOwnSwitch", "theBackArrowIsLeftOutOnlyWithItsSwitchOn"
            ).flatMap { listOf("$it[28]", "$it[37]") },
            "app.hushgram.extension.instagram.direct.InstantsTest" to listOf(
                "withTheSwitchOnTheCheckAnswersNo[28]", "withTheSwitchOnTheCheckAnswersNo[37]",
                "offToStartAndOffLeaveItToInstagram[28]", "offToStartAndOffLeaveItToInstagram[37]",
                "pausedAndUnreadyLeaveItToInstagram[28]", "pausedAndUnreadyLeaveItToInstagram[37]",
                "aThrowingSwitchLeavesItToInstagramAndIsReported[28]", "aThrowingSwitchLeavesItToInstagramAndIsReported[37]"),
            "app.hushgram.extension.instagram.settings.InstantsSettingsTest" to listOf(
                "missingPatchHasNoInstantsSwitch[28]", "missingPatchHasNoInstantsSwitch[37]",
                "instantsAloneStillGetsMessages[28]", "instantsAloneStillGetsMessages[37]",
                "instantsSwitchStartsOffUnderMessagesPersistsAndHonorsPause[28]",
                "instantsSwitchStartsOffUnderMessagesPersistsAndHonorsPause[37]"),
            "app.hushgram.extension.instagram.reels.SwipeToProfileTest" to listOf(
                "withTheSwitchOnTheSwipeIsAllowed", "offToStartAndOffLeaveTheAnswerToInstagram",
                "pausedAndUnreadyLeaveTheAnswerToInstagram", "aThrowingSwitchLeavesTheAnswerToInstagramAndIsReported"
            ).flatMap { listOf("$it[28]", "$it[37]") },
            "app.hushgram.extension.instagram.settings.SwipeToProfileSettingsTest" to listOf(
                "missingPatchHasNoSwitch", "aloneItStillGetsReels", "switchStartsOffUnderReelsAndHonorsPause"
            ).flatMap { listOf("$it[28]", "$it[37]") },
            "app.hushgram.extension.instagram.direct.ThreadSeenTest" to listOf(
                "withTheSwitchOnTheReceiptIsHeld[28]", "withTheSwitchOnTheReceiptIsHeld[37]",
                "offToStartAndOffSendTheReceipt[28]", "offToStartAndOffSendTheReceipt[37]",
                "viewOnceMediaIsAnIndependentChoice[28]", "viewOnceMediaIsAnIndependentChoice[37]",
                "pausedAndUnreadySendTheReceipt[28]", "pausedAndUnreadySendTheReceipt[37]",
                "aThrowingSwitchSendsTheReceiptAndIsReported[28]", "aThrowingSwitchSendsTheReceiptAndIsReported[37]",
                "aLongPressOffersMarkAsReadOnceWhileTheSwitchIsOn[28]", "aLongPressOffersMarkAsReadOnceWhileTheSwitchIsOn[37]",
                "offPausedAndUnreadyOfferNoRow[28]", "offPausedAndUnreadyOfferNoRow[37]",
                "aThrowingSwitchOffersNoRowAndIsReported[28]", "aThrowingSwitchOffersNoRowAndIsReported[37]",
                "markAsReadSendsThatChatsReceiptThroughInstagram[28]", "markAsReadSendsThatChatsReceiptThroughInstagram[37]",
                "onlyTheMarkedChatsReceiptGoesThrough[28]", "onlyTheMarkedChatsReceiptGoesThrough[37]",
                "aReceiptLetThroughGoesThroughAgainWhenInstagramRetriesIt[28]", "aReceiptLetThroughGoesThroughAgainWhenInstagramRetriesIt[37]",
                "aNewerMessageInAMarkedChatStaysHeld[28]", "aNewerMessageInAMarkedChatStaysHeld[37]",
                "aMarkCountsOnlyForTheAccountItWasMadeOn[28]", "aMarkCountsOnlyForTheAccountItWasMadeOn[37]",
                "aMarkOutlivesARestart[28]", "aMarkOutlivesARestart[37]",
                "aMarkLastsADay[28]", "aMarkLastsADay[37]",
                "onlyTheNewestMarksAreKept[28]", "onlyTheNewestMarksAreKept[37]",
                "aFileWithTooManyOrBrokenMarksIsCleanedWhenRead[28]", "aFileWithTooManyOrBrokenMarksIsCleanedWhenRead[37]",
                "markingAChatAgainKeepsItsMarkForAnotherDay[28]", "markingAChatAgainKeepsItsMarkForAnotherDay[37]",
                "otherRowsAndTheSwitchOffLeaveTheTapToInstagram[28]", "otherRowsAndTheSwitchOffLeaveTheTapToInstagram[37]",
                "offPausedAndUnreadyLeaveTheTapToInstagram[28]", "offPausedAndUnreadyLeaveTheTapToInstagram[37]",
                "aChatWithNothingToMarkIsToldSo[28]", "aChatWithNothingToMarkIsToldSo[37]",
                "unpatchedBridgesMarkNothing[28]", "unpatchedBridgesMarkNothing[37]",
                "aFailedSendTakesItsMarkBackAndIsReported[28]", "aFailedSendTakesItsMarkBackAndIsReported[37]",
                "aFailedSendKeepsAnEarlierMarkForTheSameMessage[28]", "aFailedSendKeepsAnEarlierMarkForTheSameMessage[37]",
                "aFailedUnreadClearStillSendsAndIsReported[28]", "aFailedUnreadClearStillSendsAndIsReported[37]",
                "anUnreadableReceiptStaysHeldWhileAMarkIsKept[28]", "anUnreadableReceiptStaysHeldWhileAMarkIsKept[37]",
                "withNoMarkKeptReceiptsAreNotRead[28]", "withNoMarkKeptReceiptsAreNotRead[37]",
                "theSwitchOffSendsEveryReceiptAndKeepsTheMark[28]", "theSwitchOffSendsEveryReceiptAndKeepsTheMark[37]",
                "chatsMarkedReadTogetherLetTheirReceiptsThrough[28]", "chatsMarkedReadTogetherLetTheirReceiptsThrough[37]",
                "offPausedAndUnreadyMarkNothingTogether[28]", "offPausedAndUnreadyMarkNothingTogether[37]",
                "aThrowingSwitchOrAccountMarksNothingTogetherAndIsReported[28]", "aThrowingSwitchOrAccountMarksNothingTogetherAndIsReported[37]"),
            "app.hushgram.extension.instagram.settings.ThreadSeenSettingsTest" to listOf(
                "missingPatchHasNoSeenReceiptSwitch[28]", "missingPatchHasNoSeenReceiptSwitch[37]",
                "seenReceiptAloneStillGetsMessages[28]", "seenReceiptAloneStillGetsMessages[37]",
                "seenReceiptSwitchStartsOffUnderMessagesPersistsAndHonorsPause[28]",
                "seenReceiptSwitchStartsOffUnderMessagesPersistsAndHonorsPause[37]"),
            "app.hushgram.extension.instagram.direct.TypingStatusTest" to listOf(
                "withTheSwitchOnTypingIsKeptBack[28]", "withTheSwitchOnTypingIsKeptBack[37]",
                "aStopAlwaysRunsInstagramsCode[28]", "aStopAlwaysRunsInstagramsCode[37]",
                "offToStartAndOffSendTheIndicator[28]", "offToStartAndOffSendTheIndicator[37]",
                "pausedAndUnreadySendTheIndicator[28]", "pausedAndUnreadySendTheIndicator[37]",
                "aThrowingSwitchSendsTheIndicatorAndIsReported[28]", "aThrowingSwitchSendsTheIndicatorAndIsReported[37]",
                "theSeenReceiptSwitchIsAnIndependentChoice[28]", "theSeenReceiptSwitchIsAnIndependentChoice[37]"),
            "app.hushgram.extension.instagram.direct.ActiveStatusTest" to listOf(
                "withTheSwitchOnActiveIsSentAsIdle[28]", "withTheSwitchOnActiveIsSentAsIdle[37]",
                "everyOtherStatusIsSentAsItIs[28]", "everyOtherStatusIsSentAsItIs[37]",
                "offToStartAndOffSendActive[28]", "offToStartAndOffSendActive[37]",
                "pausedAndUnreadySendActive[28]", "pausedAndUnreadySendActive[37]",
                "aThrowingSwitchSendsActiveAndIsReported[28]", "aThrowingSwitchSendsActiveAndIsReported[37]",
                "anEnumWithoutIdleSendsActiveAndIsReported[28]", "anEnumWithoutIdleSendsActiveAndIsReported[37]",
                "theTypingSwitchIsAnIndependentChoice[28]", "theTypingSwitchIsAnIndependentChoice[37]"),
            "app.hushgram.extension.instagram.settings.ActiveStatusSettingsTest" to listOf(
                "missingPatchHasNoActiveStatusSwitch[28]", "missingPatchHasNoActiveStatusSwitch[37]",
                "activeStatusAloneStillGetsMessages[28]", "activeStatusAloneStillGetsMessages[37]",
                "activeStatusSwitchStartsOffAfterTypingPersistsAndHonorsPause[28]",
                "activeStatusSwitchStartsOffAfterTypingPersistsAndHonorsPause[37]",
                "ghostModeTurnsItAfterTyping[28]", "ghostModeTurnsItAfterTyping[37]"),
            "app.hushgram.extension.instagram.profile.PostsListTest" to listOf(
                "withTheSwitchOnTheFirstPostIsOpenedOnce[28]", "withTheSwitchOnTheFirstPostIsOpenedOnce[37]",
                "theTapGoesToWhicheverViewTakesItAndSubclassesCount[28]", "theTapGoesToWhicheverViewTakesItAndSubclassesCount[37]",
                "waitsForThePostsToShow[28]", "waitsForThePostsToShow[37]",
                "givesUpWhenNoPostShows[28]", "givesUpWhenNoPostShows[37]",
                "aHiddenFirstCellIsWaitedForNotSkipped[28]", "aHiddenFirstCellIsWaitedForNotSkipped[37]",
                "leavingTheTabFirstOpensNothing[28]", "leavingTheTabFirstOpensNothing[37]",
                "leftFirstThePostsTabOnThatPageLooksAgain[28]", "leftFirstThePostsTabOnThatPageLooksAgain[37]",
                "nothingToOpenKeepsThePageMarked[28]", "nothingToOpenKeepsThePageMarked[37]",
                "aPostsTabBuiltAgainOnTheSamePageStaysOnTheGrid[28]", "aPostsTabBuiltAgainOnTheSamePageStaysOnTheGrid[37]",
                "onlyThePostsTabOfSomeoneElsesProfile[28]", "onlyThePostsTabOfSomeoneElsesProfile[37]",
                "offToStartOffPausedAndUnreadyLeaveTheGrid[28]", "offToStartOffPausedAndUnreadyLeaveTheGrid[37]",
                "failuresOpenNothingAndAreReported[28]", "failuresOpenNothingAndAreReported[37]"),
            "app.hushgram.extension.instagram.settings.PostsListSettingsTest" to listOf(
                "missingPatchHasNoPostsListSwitch[28]", "missingPatchHasNoPostsListSwitch[37]",
                "postsListAloneStillGetsProfiles[28]", "postsListAloneStillGetsProfiles[37]",
                "postsListSwitchStartsOffLastUnderProfilesAndHonorsPause[28]",
                "postsListSwitchStartsOffLastUnderProfilesAndHonorsPause[37]"),
            "app.hushgram.extension.instagram.feed.HiddenLikeCountsTest" to listOf(
                "theKeysAreTheFieldNamesHashes[28]", "theKeysAreTheFieldNamesHashes[37]",
                "aPostThatCameWithACountHasItsHiddenCountShown[28]", "aPostThatCameWithACountHasItsHiddenCountShown[37]",
                "twoHiddenPostsGetTheirOwnAnswersFromTheDeciderAlone[28]", "twoHiddenPostsGetTheirOwnAnswersFromTheDeciderAlone[37]",
                "aReelAskedWithOnlyItsPosterIsAnsweredFromTheNotes[28]", "aReelAskedWithOnlyItsPosterIsAnsweredFromTheNotes[37]",
                "rowsNoteHiddenPostsByTheirOwnCount[28]", "rowsNoteHiddenPostsByTheirOwnCount[37]",
                "aPosterWithBothKindsOfHiddenPostsIsNeverLetThrough[28]", "aPosterWithBothKindsOfHiddenPostsIsNeverLetThrough[37]",
                "aDeciderAskedBeforeTheNoteIsStockAndAfterItFollowsIt[28]", "aDeciderAskedBeforeTheNoteIsStockAndAfterItFollowsIt[37]",
                "aPosterWhoseCountsNeverCameIsNeverLetThrough[28]", "aPosterWhoseCountsNeverCameIsNeverLetThrough[37]",
                "rowsOnlyNoteTheirHiddenPosts[28]", "rowsOnlyNoteTheirHiddenPosts[37]",
                "aPostWithoutAPosterIsNeverNoted[28]", "aPostWithoutAPosterIsNeverNoted[37]",
                "noCountLeavesItHidden[28]", "noCountLeavesItHidden[37]",
                "postsThatDidntHideTheirLikesProveNothing[28]", "postsThatDidntHideTheirLikesProveNothing[37]",
                "aShownCountStaysShown[28]", "aShownCountStaysShown[37]",
                "unpatchedTheReadersSeeNothing[28]", "unpatchedTheReadersSeeNothing[37]",
                "theNotesAreABoundedTable[28]", "theNotesAreABoundedTable[37]",
                "aPosterAskedAboutRecentlyOutlivesOlderOnes[28]", "aPosterAskedAboutRecentlyOutlivesOlderOnes[37]",
                "notesFromSeveralThreadsLoseNothing[28]", "notesFromSeveralThreadsLoseNothing[37]",
                "offToStartOffPausedAndUnreadyKeepItHidden[28]", "offToStartOffPausedAndUnreadyKeepItHidden[37]",
                "offTheReadersDontLook[28]", "offTheReadersDontLook[37]",
                "throwingKeepsItHiddenAndIsReported[28]", "throwingKeepsItHiddenAndIsReported[37]"),
            "app.hushgram.extension.instagram.settings.HiddenLikeCountsSettingsTest" to listOf(
                "missingPatchHasNoHiddenLikesSwitch[28]", "missingPatchHasNoHiddenLikesSwitch[37]",
                "hiddenLikesAloneStillGetsFeed[28]", "hiddenLikesAloneStillGetsFeed[37]",
                "hiddenLikesSwitchStartsOffLastUnderFeedAndHonorsPause[28]",
                "hiddenLikesSwitchStartsOffLastUnderFeedAndHonorsPause[37]"),
            "app.hushgram.extension.instagram.feed.BackLeavesHomeTest" to listOf(
                "withTheSwitchOnBackIsLeftToTheActivityAndCounted[28]", "withTheSwitchOnBackIsLeftToTheActivityAndCounted[37]",
                "offPausedAndUnreadyGoInstagramsWay[28]", "offPausedAndUnreadyGoInstagramsWay[37]",
                "aThrowingSwitchGoesInstagramsWayAndIsReported[28]", "aThrowingSwitchGoesInstagramsWayAndIsReported[37]",
                "aChangeAppliesAtTheNextBack[28]", "aChangeAppliesAtTheNextBack[37]"),
            "app.hushgram.extension.instagram.settings.BackLeavesHomeSettingsTest" to listOf(
                "missingPatchHasNoBackLeavesHomeSwitch[28]", "missingPatchHasNoBackLeavesHomeSwitch[37]",
                "backLeavesHomeAloneStillGetsFeed[28]", "backLeavesHomeAloneStillGetsFeed[37]",
                "backLeavesHomeSwitchStartsOffUnderFeedAndHonorsPause[28]",
                "backLeavesHomeSwitchStartsOffUnderFeedAndHonorsPause[37]"),
            "app.hushgram.extension.instagram.feed.HomePlaceTest" to listOf(
                "withTheSwitchOnEveryReturnIsAQuickOneAndCounted[28]", "withTheSwitchOnEveryReturnIsAQuickOneAndCounted[37]",
                "offPausedAndUnreadyKeepInstagramsTime[28]", "offPausedAndUnreadyKeepInstagramsTime[37]",
                "aThrowingSwitchKeepsInstagramsTimeAndIsReported[28]", "aThrowingSwitchKeepsInstagramsTimeAndIsReported[37]",
                "aChangeAppliesAtTheNextReturn[28]", "aChangeAppliesAtTheNextReturn[37]"),
            "app.hushgram.extension.instagram.settings.HomePlaceSettingsTest" to listOf(
                "missingPatchHasNoHomePlaceSwitch[28]", "missingPatchHasNoHomePlaceSwitch[37]",
                "homePlaceAloneStillGetsFeed[28]", "homePlaceAloneStillGetsFeed[37]",
                "homePlaceSwitchStartsOffUnderFeedAndHonorsPause[28]",
                "homePlaceSwitchStartsOffUnderFeedAndHonorsPause[37]"),
            "app.hushgram.extension.instagram.feed.HomeLikedPostsTest" to listOf(
                "theSwitchStartsOffAndOffReadsNothing[28]", "theSwitchStartsOffAndOffReadsNothing[37]",
                "onTakesOutOnlyLikedPosts[28]", "onTakesOutOnlyLikedPosts[37]",
                "besideATypeSwitchEachTakesOutItsOwn[28]", "besideATypeSwitchEachTakesOutItsOwn[37]",
                "pausedAndUnreadyKeepEveryPost[28]", "pausedAndUnreadyKeepEveryPost[37]",
                "aThrowingReadKeepsThePostAndIsReported[28]", "aThrowingReadKeepsThePostAndIsReported[37]",
                "asBuiltNoPostIsLiked[28]", "asBuiltNoPostIsLiked[37]",
                "aHomeEmptiedOfLikedPostsEndsUntilTheSwitchGoesOff[28]",
                "aHomeEmptiedOfLikedPostsEndsUntilTheSwitchGoesOff[37]",
                "theReportCountsEachFilter[28]", "theReportCountsEachFilter[37]"),
            "app.hushgram.extension.instagram.feed.HiddenAccountsTest" to listOf(
                "theListStartsEmptyAndHomeReadsNoAuthor[28]", "theListStartsEmptyAndHomeReadsNoAuthor[37]",
                "aTypedNameIsKeptTheWayInstagramWritesIt[28]", "aTypedNameIsKeptTheWayInstagramWritesIt[37]",
                "addingHidesAndRemovingShowsAgain[28]", "addingHidesAndRemovingShowsAgain[37]",
                "theListSurvivesARestart[28]", "theListSurvivesARestart[37]",
                "eachAccountKeepsItsOwnList[28]", "eachAccountKeepsItsOwnList[37]",
                "pausedAndUnreadyShowEveryPost[28]", "pausedAndUnreadyShowEveryPost[37]",
                "aSessionThatCantSayLeavesTheAccount[28]", "aSessionThatCantSayLeavesTheAccount[37]",
                "aThrowingAuthorReadKeepsThePostAndIsReported[28]", "aThrowingAuthorReadKeepsThePostAndIsReported[37]",
                "asBuiltNoPostHasAnAuthor[28]", "asBuiltNoPostHasAnAuthor[37]",
                "aHomeEmptiedByTheListEndsWhileANameIsOnIt[28]", "aHomeEmptiedByTheListEndsWhileANameIsOnIt[37]",
                "besideATypeSwitchEachTakesOutItsOwn[28]", "besideATypeSwitchEachTakesOutItsOwn[37]",
                "theReportCountsTheHiddenAccountsPosts[28]", "theReportCountsTheHiddenAccountsPosts[37]"),
            "app.hushgram.extension.instagram.settings.HiddenAccountsSettingsTest" to listOf(
                "theRowIsUnderFeedOnlyWhereHomeFiltersByPost[28]", "theRowIsUnderFeedOnlyWhereHomeFiltersByPost[37]",
                "anEmptyListSaysHowToAddOne[28]", "anEmptyListSaysHowToAddOne[37]",
                "aTypedNameIsHiddenForTheSignedInAccountAndListed[28]", "aTypedNameIsHiddenForTheSignedInAccountAndListed[37]",
                "tappingANameShowsItsPostsAgainAndTappingAgainHidesThem[28]", "tappingANameShowsItsPostsAgainAndTappingAgainHidesThem[37]",
                "aNameThatCantBeAUsernameIsTurnedDown[28]", "aNameThatCantBeAUsernameIsTurnedDown[37]",
                "theListIsLeftOutOfABackupAndStartsEmpty[28]", "theListIsLeftOutOfABackupAndStartsEmpty[37]"),
            "app.hushgram.extension.instagram.feed.HideAccountRowTest" to listOf(
                "someoneElsesPostGetsTheRowOnce[28]", "someoneElsesPostGetsTheRowOnce[37]",
                "noRowWhenHiddenAccountsIsNotInTheBuild[28]", "noRowWhenHiddenAccountsIsNotInTheBuild[37]",
                "noRowWhilePausedOrBeforeSettingsAreReady[28]", "noRowWhilePausedOrBeforeSettingsAreReady[37]",
                "noRowForAPostWhoseAuthorCantBeReadOrIsAlreadyHidden[28]", "noRowForAPostWhoseAuthorCantBeReadOrIsAlreadyHidden[37]",
                "aMenuWithNoPostOrNoRowOptionIsLeftAlone[28]", "aMenuWithNoPostOrNoRowOptionIsLeftAlone[37]",
                "aThrowingReadLeavesTheMenuAloneAndIsReported[28]", "aThrowingReadLeavesTheMenuAloneAndIsReported[37]",
                "asBuiltTheStubsDoNothing[28]", "asBuiltTheStubsDoNothing[37]",
                "theShortMenuKeepsTheRowOnTheEndOnce[28]", "theShortMenuKeepsTheRowOnTheEndOnce[37]",
                "theShortMenuIsAsItWasOffPausedOrWithoutTheOption[28]", "theShortMenuIsAsItWasOffPausedOrWithoutTheOption[37]",
                "aTapAddsTheAuthorToTheSignedInAccountsListWithAToast[28]", "aTapAddsTheAuthorToTheSignedInAccountsListWithAToast[37]",
                "theListBelongsToTheCurrentAccount[28]", "theListBelongsToTheCurrentAccount[37]",
                "tappingForAnAccountAlreadyOnTheListAddsItNoSecondTime[28]", "tappingForAnAccountAlreadyOnTheListAddsItNoSecondTime[37]",
                "aTapThatCantNameTheAuthorSaysSoAndChangesNothing[28]", "aTapThatCantNameTheAuthorSaysSoAndChangesNothing[37]",
                "aTapWhilePausedOrWithoutAPostDoesNothing[28]", "aTapWhilePausedOrWithoutAPostDoesNothing[37]"),
            "app.hushgram.extension.instagram.reels.ReelBlurBarsTest" to listOf(
                "aReelWithBarsGetsABlurredBackdropBehindIt[28]", "aReelWithBarsGetsABlurredBackdropBehindIt[37]",
                "theCopyIsSmallAndStaysOneBitmapAsItRefreshes[28]", "theCopyIsSmallAndStaysOneBitmapAsItRefreshes[37]",
                "aFullScreenReelIsLeftAlone[28]", "aFullScreenReelIsLeftAlone[37]",
                "aVideoScaledSmallerByItsTransformCountsAsHavingBars[28]", "aVideoScaledSmallerByItsTransformCountsAsHavingBars[37]",
                "aPageOffScreenGetsNothing[28]", "aPageOffScreenGetsNothing[37]",
                "turningTheSwitchOffGivesBackTheBlackAndRecyclesTheCopy[28]", "turningTheSwitchOffGivesBackTheBlackAndRecyclesTheCopy[37]",
                "pausingGivesBackTheBlack[28]", "pausingGivesBackTheBlack[37]",
                "aPageThatDetachesRecyclesItsCopyAndGetsItsBackgroundBack[28]", "aPageThatDetachesRecyclesItsCopyAndGetsItsBackgroundBack[37]",
                "aPageThatBecomesFullScreenGivesTheBackdropUp[28]", "aPageThatBecomesFullScreenGivesTheBackdropUp[37]",
                "noFrameYetLeavesTheBlack[28]", "noFrameYetLeavesTheBlack[37]",
                "aFrameOfNothingButBlackLeavesTheBlack[28]", "aFrameOfNothingButBlackLeavesTheBlack[37]",
                "withTheSwitchOffTheHandOverWatchesNothing[28]", "withTheSwitchOffTheHandOverWatchesNothing[37]",
                "somethingThatIsNotAPagerIsIgnored[28]", "somethingThatIsNotAPagerIsIgnored[37]",
                "aFailureLeavesTheBlackAndIsReported[28]", "aFailureLeavesTheBlackAndIsReported[37]",
                "aHandOverThatThrowsIsReported[28]", "aHandOverThatThrowsIsReported[37]",
                "blackEdgesAreTrimmedButNeverMoreThanThreeQuartersOfASide[28]", "blackEdgesAreTrimmedButNeverMoreThanThreeQuartersOfASide[37]",
                "theBlurSoftensAHardEdgeAndKeepsItOpaque[28]", "theBlurSoftensAHardEdgeAndKeepsItOpaque[37]"),
            "app.hushgram.extension.instagram.settings.ReelBlurBarsSettingsTest" to listOf(
                "missingPatchHasNoBlurSwitch[28]", "missingPatchHasNoBlurSwitch[37]",
                "blurAloneStillGetsLiquidGlass[28]", "blurAloneStillGetsLiquidGlass[37]",
                "blurSwitchStartsOffLastUnderLiquidGlassAndHonorsPause[28]", "blurSwitchStartsOffLastUnderLiquidGlassAndHonorsPause[37]"),
            "app.hushgram.extension.instagram.reels.ReelTapAndVolumeTest" to listOf(
                "theChoiceStartsAtInstagramsDefault[28]", "theChoiceStartsAtInstagramsDefault[37]",
                "muteSendsTheTapToTheAudioToggleAndCountsIt[28]", "muteSendsTheTapToTheAudioToggleAndCountsIt[37]",
                "pauseLeavesTheTapToInstagramsPauseAndCountsIt[28]", "pauseLeavesTheTapToInstagramsPauseAndCountsIt[37]",
                "pausedHushGramIsInstagramsOwnTap[28]", "pausedHushGramIsInstagramsOwnTap[37]",
                "beforeTheSettingsAreReadyItIsInstagramsOwnTap[28]", "beforeTheSettingsAreReadyItIsInstagramsOwnTap[37]",
                "keepingMutedStartsOff[28]", "keepingMutedStartsOff[37]",
                "onItSkipsTheUnmuteOnlyForVolumeUp[28]", "onItSkipsTheUnmuteOnlyForVolumeUp[37]",
                "pausedHushGramLeavesTheUnmuteAlone[28]", "pausedHushGramLeavesTheUnmuteAlone[37]",
                "beforeTheSettingsAreReadyTheUnmuteHappens[28]", "beforeTheSettingsAreReadyTheUnmuteHappens[37]"),
            "app.hushgram.extension.instagram.reels.TabBarLayoutTest" to listOf(
                "theChoiceStartsAtInstagramsBar[28]", "theChoiceStartsAtInstagramsBar[37]",
                "swipeKeepsTheNewerBarAndCountsTheTurnedAnswers[28]", "swipeKeepsTheNewerBarAndCountsTheTurnedAnswers[37]",
                "classicKeepsTheOlderBarAndCountsTheTurnedAnswers[28]", "classicKeepsTheOlderBarAndCountsTheTurnedAnswers[37]",
                "pausedHushGramIsInstagramsOwnBar[28]", "pausedHushGramIsInstagramsOwnBar[37]",
                "beforeTheSettingsAreReadyItIsInstagramsOwnBar[28]", "beforeTheSettingsAreReadyItIsInstagramsOwnBar[37]"),
            "app.hushgram.extension.instagram.settings.TabBarLayoutSettingsTest" to listOf(
                "missingPatchHasNoLayoutChoice[28]", "missingPatchHasNoLayoutChoice[37]",
                "theChoiceAloneStillGetsTabBar[28]", "theChoiceAloneStillGetsTabBar[37]",
                "choiceStartsAtInstagramsFirstUnderTabBar[28]", "choiceStartsAtInstagramsFirstUnderTabBar[37]",
                "choosingSwipeChangesTheSummary[28]", "choosingSwipeChangesTheSummary[37]"),
            "app.hushgram.extension.instagram.settings.ReelTapAndVolumeSettingsTest" to listOf(
                "missingPatchHasNoTapChoice[28]", "missingPatchHasNoTapChoice[37]",
                "theChoiceAloneStillGetsPlayback[28]", "theChoiceAloneStillGetsPlayback[37]",
                "choiceStartsAtInstagramsDefaultRightAfterTapToPlay[28]", "choiceStartsAtInstagramsDefaultRightAfterTapToPlay[37]",
                "choosingMuteChangesTheSummaryAndPauseKeepsTheSavedChoice[28]", "choosingMuteChangesTheSummaryAndPauseKeepsTheSavedChoice[37]",
                "keepMutedSwitchFollowsTheTapChoiceAndStartsOff[28]", "keepMutedSwitchFollowsTheTapChoiceAndStartsOff[37]",
                "missingPatchHasNoKeepMutedSwitch[28]", "missingPatchHasNoKeepMutedSwitch[37]"),
            "app.hushgram.extension.instagram.stories.StorySoundTest" to listOf(
                "itStartsOffAndLeavesInstagramsOwnSoundAlone[28]", "itStartsOffAndLeavesInstagramsOwnSoundAlone[37]",
                "onWithTheRingerOnAndTheVolumeUpItStartsWithSound[28]", "onWithTheRingerOnAndTheVolumeUpItStartsWithSound[37]",
                "aSilentPhoneOrNoVolumeIsInstagramsOwnChoice[28]", "aSilentPhoneOrNoVolumeIsInstagramsOwnChoice[37]",
                "pausedHushGramLeavesTheSoundAlone[28]", "pausedHushGramLeavesTheSoundAlone[37]",
                "beforeTheSettingsAreReadyItIsInstagramsOwnSound[28]", "beforeTheSettingsAreReadyItIsInstagramsOwnSound[37]",
                "withoutAViewerItSaysNo[28]", "withoutAViewerItSaysNo[37]",
                "aViewerThatTurnedTheSoundOnPutsItBackAsItIsLeft[28]", "aViewerThatTurnedTheSoundOnPutsItBackAsItIsLeft[37]",
                "aSoundAlreadyOnIsLeftOn[28]", "aSoundAlreadyOnIsLeftOn[37]",
                "aStoryMutedByHandStaysMuted[28]", "aStoryMutedByHandStaysMuted[37]",
                "aResumeWithoutTheSwitchOrTheRingerKeepsTheSoundOff[28]", "aResumeWithoutTheSwitchOrTheRingerKeepsTheSoundOff[37]",
                "viewersAreTrackedOneByOne[28]", "viewersAreTrackedOneByOne[37]"),
            "app.hushgram.extension.instagram.stories.StorySwipeReplyTest" to listOf(
                "offToStartKeepsTheSwipe[28]", "offToStartKeepsTheSwipe[37]",
                "onStopsTheSwipe[28]", "onStopsTheSwipe[37]",
                "pausedKeepsTheSwipe[28]", "pausedKeepsTheSwipe[37]",
                "beforeTheSettingsAreReadyItKeepsTheSwipe[28]", "beforeTheSettingsAreReadyItKeepsTheSwipe[37]",
                "aThrowingSwitchKeepsTheSwipeAndIsReported[28]", "aThrowingSwitchKeepsTheSwipeAndIsReported[37]"),
            "app.hushgram.extension.instagram.stories.StoryTapsTest" to listOf(
                "offToStartLetsTheTapMove[28]", "offToStartLetsTheTapMove[37]",
                "onKeepsTheStory[28]", "onKeepsTheStory[37]",
                "pausedLetsTheTapMove[28]", "pausedLetsTheTapMove[37]",
                "beforeTheSettingsAreReadyTheTapMoves[28]", "beforeTheSettingsAreReadyTheTapMoves[37]",
                "aThrowingSwitchLetsTheTapMoveAndIsReported[28]", "aThrowingSwitchLetsTheTapMoveAndIsReported[37]"),
            "app.hushgram.extension.instagram.settings.FollowListSuggestionsSettingsTest" to listOf(
                "theSwitchIsUnderProfilesAfterSuggestedPeopleAndStartsOff[28]", "theSwitchIsUnderProfilesAfterSuggestedPeopleAndStartsOff[37]",
                "aSavedSwitchAnswersOffWhilePaused[28]", "aSavedSwitchAnswersOffWhilePaused[37]",
                "missingPatchHasNoSwitch[28]", "missingPatchHasNoSwitch[37]"),
            "app.hushgram.extension.instagram.settings.SearchSuggestionsSettingsTest" to listOf(
                "theSwitchIsUnderExploreAfterTheGridAndStartsOff[28]", "theSwitchIsUnderExploreAfterTheGridAndStartsOff[37]",
                "aSavedSwitchAnswersOffWhilePaused[28]", "aSavedSwitchAnswersOffWhilePaused[37]",
                "missingPatchHasNoSwitch[28]", "missingPatchHasNoSwitch[37]"),
            "app.hushgram.extension.instagram.settings.SearchRecommendationsSettingsTest" to listOf(
                "theSwitchIsUnderExploreAfterTheSuggestionsAndStartsOff[28]", "theSwitchIsUnderExploreAfterTheSuggestionsAndStartsOff[37]",
                "aSavedSwitchAnswersOffWhilePaused[28]", "aSavedSwitchAnswersOffWhilePaused[37]",
                "missingPatchHasNoSwitch[28]", "missingPatchHasNoSwitch[37]"),
            "app.hushgram.extension.instagram.settings.ExploreTallReelsSettingsTest" to listOf(
                "theSwitchIsUnderExploreAfterYouMayAlsoLikeAndStartsOff[28]", "theSwitchIsUnderExploreAfterYouMayAlsoLikeAndStartsOff[37]",
                "aSavedSwitchAnswersOffWhilePaused[28]", "aSavedSwitchAnswersOffWhilePaused[37]",
                "missingPatchHasNoSwitch[28]", "missingPatchHasNoSwitch[37]"),
            "app.hushgram.extension.instagram.settings.StorySuggestionsSettingsTest" to listOf(
                "theSwitchIsUnderStoriesAfterTheMusicCardAndStartsOff[28]", "theSwitchIsUnderStoriesAfterTheMusicCardAndStartsOff[37]",
                "aSavedSwitchAnswersOffWhilePaused[28]", "aSavedSwitchAnswersOffWhilePaused[37]",
                "missingPatchHasNoSwitch[28]", "missingPatchHasNoSwitch[37]"),
            "app.hushgram.extension.instagram.settings.AddYoursCardsSettingsTest" to listOf(
                "theSwitchIsUnderStoriesAfterTheSuggestionsAndStartsOff[28]", "theSwitchIsUnderStoriesAfterTheSuggestionsAndStartsOff[37]",
                "aSavedSwitchAnswersOffWhilePaused[28]", "aSavedSwitchAnswersOffWhilePaused[37]",
                "missingPatchHasNoSwitch[28]", "missingPatchHasNoSwitch[37]"),
            "app.hushgram.extension.instagram.settings.DoubleTapHiddenChatsSettingsTest" to listOf(
                "theSwitchFollowsHiddenChatsUnderMessagesAndStartsOff[28]", "theSwitchFollowsHiddenChatsUnderMessagesAndStartsOff[37]",
                "aSavedSwitchAnswersOffWhilePaused[28]", "aSavedSwitchAnswersOffWhilePaused[37]",
                "missingPatchHasNoSwitch[28]", "missingPatchHasNoSwitch[37]"),
            "app.hushgram.extension.instagram.settings.PureBlackHintSettingsTest" to listOf(
                "aBuildWithoutPureBlackShowsTheHintUnderLayout[28]", "aBuildWithoutPureBlackShowsTheHintUnderLayout[37]",
                "aBuildWithPureBlackShowsItsRowAndNoHint[28]", "aBuildWithPureBlackShowsItsRowAndNoHint[37]",
                "searchFindsEitherRowByAmoled[28]", "searchFindsEitherRowByAmoled[37]"),
            "app.hushgram.extension.instagram.direct.HiddenChatsTapTest" to listOf(
                "oneTapOnMessagesGoesToInstagram[28]", "oneTapOnMessagesGoesToInstagram[37]",
                "aQuickSecondTapIsKeptFromInstagramAndOpensTheList[28]", "aQuickSecondTapIsKeptFromInstagramAndOpensTheList[37]",
                "aSlowSecondTapGoesToInstagram[28]", "aSlowSecondTapGoesToInstagram[37]",
                "tapsAwayFromMessagesDontPair[28]", "tapsAwayFromMessagesDontPair[37]",
                "aSecondTapFarFromTheFirstGoesToInstagram[28]", "aSecondTapFarFromTheFirstGoesToInstagram[37]",
                "aScrollOrAHoldIsNoFirstTap[28]", "aScrollOrAHoldIsNoFirstTap[37]",
                "aSecondFingerIsNoFirstTap[28]", "aSecondFingerIsNoFirstTap[37]",
                "aCancelledSecondTapOpensNothing[28]", "aCancelledSecondTapOpensNothing[37]",
                "offOrPausedEveryTapGoesToInstagram[28]", "offOrPausedEveryTapGoesToInstagram[37]",
                "aScreenWithoutMessagesButtonsHasNone[28]", "aScreenWithoutMessagesButtonsHasNone[37]"),
            "app.hushgram.extension.instagram.settings.KeepTrayInFeedSettingsTest" to listOf(
                "theSwitchIsUnderStoriesAfterTheTrayAndStartsOff[28]", "theSwitchIsUnderStoriesAfterTheTrayAndStartsOff[37]",
                "aSavedSwitchAnswersOffWhilePaused[28]", "aSavedSwitchAnswersOffWhilePaused[37]",
                "missingPatchHasNoSwitch[28]", "missingPatchHasNoSwitch[37]"),
            "app.hushgram.extension.instagram.settings.MusicCardSettingsTest" to listOf(
                "theSwitchIsUnderStoriesAfterTheTrayAndStartsOff[28]", "theSwitchIsUnderStoriesAfterTheTrayAndStartsOff[37]",
                "aSavedSwitchAnswersOffWhilePaused[28]", "aSavedSwitchAnswersOffWhilePaused[37]",
                "missingPatchHasNoSwitch[28]", "missingPatchHasNoSwitch[37]"),
            "app.hushgram.extension.instagram.settings.ProfileNotesSettingsTest" to listOf(
                "theSwitchIsUnderProfilesAndStartsOff[28]", "theSwitchIsUnderProfilesAndStartsOff[37]",
                "aSavedSwitchAnswersOffWhilePaused[28]", "aSavedSwitchAnswersOffWhilePaused[37]",
                "missingPatchHasNoSwitch[28]", "missingPatchHasNoSwitch[37]"),
            "app.hushgram.extension.instagram.settings.StorySoundSettingsTest" to listOf(
                "theSwitchIsUnderStoriesAfterLoopAndStartsOff[28]", "theSwitchIsUnderStoriesAfterLoopAndStartsOff[37]",
                "aSavedSwitchAnswersOffWhilePaused[28]", "aSavedSwitchAnswersOffWhilePaused[37]",
                "missingPatchHasNoSwitch[28]", "missingPatchHasNoSwitch[37]"),
            "app.hushgram.extension.instagram.settings.StorySwipeReplySettingsTest" to listOf(
                "theSwitchIsUnderStoriesAfterSoundAndStartsOff[28]", "theSwitchIsUnderStoriesAfterSoundAndStartsOff[37]",
                "aSavedSwitchPersistsAndAnswersOffWhilePaused[28]", "aSavedSwitchPersistsAndAnswersOffWhilePaused[37]",
                "missingPatchHasNoSwitch[28]", "missingPatchHasNoSwitch[37]"),
            "app.hushgram.extension.instagram.settings.StorySideTapsSettingsTest" to listOf(
                "theSwitchIsUnderStoriesAfterSwipeReplyAndStartsOff[28]", "theSwitchIsUnderStoriesAfterSwipeReplyAndStartsOff[37]",
                "aSavedSwitchPersistsAndAnswersOffWhilePaused[28]", "aSavedSwitchPersistsAndAnswersOffWhilePaused[37]",
                "missingPatchHasNoSwitch[28]", "missingPatchHasNoSwitch[37]"),
            "app.hushgram.extension.instagram.settings.StoryUploadQualitySettingsTest" to listOf(
                "theSwitchIsUnderStoriesAfterDownloadAndStartsOff[28]", "theSwitchIsUnderStoriesAfterDownloadAndStartsOff[37]",
                "aSavedSwitchAnswersOffWhilePaused[28]", "aSavedSwitchAnswersOffWhilePaused[37]",
                "missingPatchHasNoSwitch[28]", "missingPatchHasNoSwitch[37]"),
            "app.hushgram.extension.instagram.stories.StoryFontsTest" to listOf(
                "offToStartLeavesTheList[28]", "offToStartLeavesTheList[37]",
                "onAddsEachPickedFontAfterInstagrams[28]", "onAddsEachPickedFontAfterInstagrams[37]",
                "nothingToAddLeavesTheList[28]", "nothingToAddLeavesTheList[37]",
                "pausedLeavesTheList[28]", "pausedLeavesTheList[37]",
                "beforeTheSettingsAreReadyItLeavesTheList[28]", "beforeTheSettingsAreReadyItLeavesTheList[37]",
                "aThrowingStubLeavesTheListAndIsReported[28]", "aThrowingStubLeavesTheListAndIsReported[37]",
                "eachPickedFontFindsItsOwnRow[28]", "eachPickedFontFindsItsOwnRow[37]",
                "aRemovedFontNeverAnswersAnotherFontsRow[28]", "aRemovedFontNeverAnswersAnotherFontsRow[37]",
                "addingAndRemovingFiles[28]", "addingAndRemovingFiles[37]",
                "cleanNames[28]", "cleanNames[37]",
                "freeNames[28]", "freeNames[37]"),
            "app.hushgram.extension.instagram.settings.StoryFontsSettingsTest" to listOf(
                "theSwitchIsUnderStoriesAfterUploadQualityAndStartsOff[28]", "theSwitchIsUnderStoriesAfterUploadQualityAndStartsOff[37]",
                "missingPatchHasNoRows[28]", "missingPatchHasNoRows[37]"),
            "app.hushgram.extension.instagram.feed.FeedSoundTest" to listOf(
                "itStartsOffAndLeavesInstagramsOwnSoundAlone[28]", "itStartsOffAndLeavesInstagramsOwnSoundAlone[37]",
                "onWithTheRingerOnAndTheVolumeUpTheFirstVideoStartsWithSound[28]", "onWithTheRingerOnAndTheVolumeUpTheFirstVideoStartsWithSound[37]",
                "aControllerGetsOneTurnAndTheNextFeedGetsItsOwn[28]", "aControllerGetsOneTurnAndTheNextFeedGetsItsOwn[37]",
                "aSilentPhoneOrNoVolumeIsInstagramsOwnChoice[28]", "aSilentPhoneOrNoVolumeIsInstagramsOwnChoice[37]",
                "pausedHushGramLeavesTheSoundAlone[28]", "pausedHushGramLeavesTheSoundAlone[37]",
                "beforeTheSettingsAreReadyItIsInstagramsOwnSound[28]", "beforeTheSettingsAreReadyItIsInstagramsOwnSound[37]",
                "withoutAControllerItSaysNo[28]", "withoutAControllerItSaysNo[37]"),
            "app.hushgram.extension.instagram.settings.FeedSoundSettingsTest" to listOf(
                "theSwitchIsUnderFeedAfterTheHiddenLikeCountsAndStartsOff[28]", "theSwitchIsUnderFeedAfterTheHiddenLikeCountsAndStartsOff[37]",
                "theSwitchAloneStillMakesTheFeedSection[28]", "theSwitchAloneStillMakesTheFeedSection[37]",
                "aSavedSwitchAnswersOffWhilePaused[28]", "aSavedSwitchAnswersOffWhilePaused[37]",
                "missingPatchHasNoSwitch[28]", "missingPatchHasNoSwitch[37]"),
            "app.hushgram.extension.instagram.feed.FeedTapPauseTest" to listOf(
                "offItIsInstagramsTap[28]", "offItIsInstagramsTap[37]",
                "aTapOnThePlayingVideoPausesIt[28]", "aTapOnThePlayingVideoPausesIt[37]",
                "theNextTapPlaysItAgain[28]", "theNextTapPlaysItAgain[37]",
                "aPostThatIsNotPlayingIsInstagrams[28]", "aPostThatIsNotPlayingIsInstagrams[37]",
                "withNothingToPauseItIsInstagrams[28]", "withNothingToPauseItIsInstagrams[37]",
                "anAdIsInstagrams[28]", "anAdIsInstagrams[37]",
                "pausedHushGramLeavesTheTap[28]", "pausedHushGramLeavesTheTap[37]",
                "beforeTheSettingsAreReadyItIsInstagramsTap[28]", "beforeTheSettingsAreReadyItIsInstagramsTap[37]",
                "withoutItsArgumentsItSaysNo[28]", "withoutItsArgumentsItSaysNo[37]",
                "unfilledStubsLeaveTheTapAndAreReported[28]", "unfilledStubsLeaveTheTapAndAreReported[37]",
                "aFailureBeforeThePauseLeavesTheTap[28]", "aFailureBeforeThePauseLeavesTheTap[37]",
                "aFailureAfterThePauseStillEndsTheTap[28]", "aFailureAfterThePauseStillEndsTheTap[37]",
                "aHeldPressIsTakenAndItsLiftPausesTheVideo[28]", "aHeldPressIsTakenAndItsLiftPausesTheVideo[37]",
                "tapsAndHeldPressesKeepAlternating[28]", "tapsAndHeldPressesKeepAlternating[37]",
                "aPressTheTapHandlerAlsoGetsPausesOnce[28]", "aPressTheTapHandlerAlsoGetsPausesOnce[37]",
                "onlyTheLiftOfATakenPressPausesOrPlays[28]", "onlyTheLiftOfATakenPressPausesOrPlays[37]",
                "aPressThatIsNotTheirsIsInstagrams[28]", "aPressThatIsNotTheirsIsInstagrams[37]",
                "aFailureInAPressLeavesItToInstagram[28]", "aFailureInAPressLeavesItToInstagram[37]",
                "aTapThatReachesTheReelsLauncherPausesAndPlays[28]", "aTapThatReachesTheReelsLauncherPausesAndPlays[37]",
                "aTapOnTheEndScreenOpensReels[28]", "aTapOnTheEndScreenOpensReels[37]",
                "otherOpeningsGoToReels[28]", "otherOpeningsGoToReels[37]",
                "aLauncherTapThatIsNotTheirsOpensReels[28]", "aLauncherTapThatIsNotTheirsOpensReels[37]",
                "aHeldPressThatReachesTheLauncherPausesOnce[28]", "aHeldPressThatReachesTheLauncherPausesOnce[37]",
                "aFailureAtTheLauncherOpensReels[28]", "aFailureAtTheLauncherOpensReels[37]"),
            "app.hushgram.extension.instagram.settings.FeedTapPauseSettingsTest" to listOf(
                "theSwitchIsUnderFeedBetweenFeedSoundAndTheZoomAndStartsOff[28]", "theSwitchIsUnderFeedBetweenFeedSoundAndTheZoomAndStartsOff[37]",
                "theSwitchAloneStillMakesTheFeedSection[28]", "theSwitchAloneStillMakesTheFeedSection[37]",
                "aSavedSwitchAnswersOffWhilePaused[28]", "aSavedSwitchAnswersOffWhilePaused[37]",
                "missingPatchHasNoSwitch[28]", "missingPatchHasNoSwitch[37]"),
            "app.hushgram.extension.instagram.feed.LongPressZoomTest" to listOf(
                "itStartsOffAndLeavesTheLongPressToInstagram[28]", "itStartsOffAndLeavesTheLongPressToInstagram[37]",
                "aHeldPhotoZoomsAroundTheFingerUntilItLifts[28]", "aHeldPhotoZoomsAroundTheFingerUntilItLifts[37]",
                "aCarouselZoomsThePagePressed[28]", "aCarouselZoomsThePagePressed[37]",
                "aFingerThatMovedPastATapIsNotALongPress[28]", "aFingerThatMovedPastATapIsNotALongPress[37]",
                "aVideoKeepsInstagramsLongPress[28]", "aVideoKeepsInstagramsLongPress[37]",
                "aFrameWithoutAPictureKeepsInstagramsLongPress[28]", "aFrameWithoutAPictureKeepsInstagramsLongPress[37]",
                "aSecondFingerOrACancelClosesTheZoom[28]", "aSecondFingerOrACancelClosesTheZoom[37]",
                "offPausedOrNotReadyKeepsInstagramsLongPress[28]", "offPausedOrNotReadyKeepsInstagramsLongPress[37]",
                "aPressWithoutAFingerOrAPostIsInstagrams[28]", "aPressWithoutAFingerOrAPostIsInstagrams[37]",
                "aCheckThatThrowsKeepsInstagramsLongPressAndSaysSo[28]", "aCheckThatThrowsKeepsInstagramsLongPressAndSaysSo[37]",
                "aBitmapLetGoClosesTheZoom[28]", "aBitmapLetGoClosesTheZoom[37]",
                "aZoomTakenOffTheWindowIsForgotten[28]", "aZoomTakenOffTheWindowIsForgotten[37]"),
            "app.hushgram.extension.instagram.settings.LongPressZoomSettingsTest" to listOf(
                "theSwitchIsUnderFeedAfterFeedSoundAndStartsOff[28]", "theSwitchIsUnderFeedAfterFeedSoundAndStartsOff[37]",
                "theSwitchAloneStillMakesTheFeedSection[28]", "theSwitchAloneStillMakesTheFeedSection[37]",
                "aSavedSwitchAnswersOffWhilePaused[28]", "aSavedSwitchAnswersOffWhilePaused[37]",
                "missingPatchHasNoSwitch[28]", "missingPatchHasNoSwitch[37]"),
            "app.hushgram.extension.instagram.feed.RoundedCornersTest" to listOf(
                "itStartsOffAndLeavesTheFrameAsInstagramMadeIt[28]", "itStartsOffAndLeavesTheFrameAsInstagramMadeIt[37]", "onTheFrameGetsARoundedOutlineAndClipsToIt[28]", "onTheFrameGetsARoundedOutlineAndClipsToIt[37]", "theRadiusFollowsTheChoice[28]", "theRadiusFollowsTheChoice[37]",
                "aFrameAlreadyRoundedToTheChoiceIsNotTouchedTwice[28]", "aFrameAlreadyRoundedToTheChoiceIsNotTouchedTwice[37]", "turnedOffTheNextHolderPutsInstagramsOutlineAndClippingBack[28]", "turnedOffTheNextHolderPutsInstagramsOutlineAndClippingBack[37]", "aFrameInstagramDidNotClipGoesBackUnclipped[28]", "aFrameInstagramDidNotClipGoesBackUnclipped[37]",
                "pausedLeavesAFrameStockAndBringsARoundedOneBack[28]", "pausedLeavesAFrameStockAndBringsARoundedOneBack[37]", "beforeTheSettingsAreReadyTheFrameStaysStock[28]", "beforeTheSettingsAreReadyTheFrameStaysStock[37]", "aHolderWithoutAFrameOrAReadThatThrowsLeavesThingsAlone[28]", "aHolderWithoutAFrameOrAReadThatThrowsLeavesThingsAlone[37]", "theOutlineFollowsTheFramesSize[28]", "theOutlineFollowsTheFramesSize[37]"),
            "app.hushgram.extension.instagram.settings.RoundedCornersSettingsTest" to listOf(
                "theSwitchAndItsListAreUnderFeedAfterTheZoomAndStartOff[28]", "theSwitchAndItsListAreUnderFeedAfterTheZoomAndStartOff[37]", "theSwitchAloneStillMakesTheFeedSection[28]", "theSwitchAloneStillMakesTheFeedSection[37]", "aSavedSwitchAnswersOffWhilePaused[28]", "aSavedSwitchAnswersOffWhilePaused[37]", "missingPatchHasNeitherRowNorBackupKey[28]", "missingPatchHasNeitherRowNorBackupKey[37]"),
            "app.hushgram.extension.instagram.reels.FullScreenBarsTest" to listOf(
                "bothSwitchesStartOffAndNothingHides[28]", "bothSwitchesStartOffAndNothingHides[37]",
                "aViewerFillingTheWindowHidesTheBarsAndLeavingItBringsThemBack[28]", "aViewerFillingTheWindowHidesTheBarsAndLeavingItBringsThemBack[37]",
                "aViewerOnlyPartlyOnScreenIsNotReels[28]", "aViewerOnlyPartlyOnScreenIsNotReels[37]",
                "withoutAViewerTheSelectedReelsTabIsReels[28]", "withoutAViewerTheSelectedReelsTabIsReels[37]",
                "homeHidesTheBarsOnlyWithItsOwnSwitch[28]", "homeHidesTheBarsOnlyWithItsOwnSwitch[37]",
                "homesSwitchDoesNotHideReels[28]", "homesSwitchDoesNotHideReels[37]",
                "aViewerOverTheHomeTabIsReelsNotHome[28]", "aViewerOverTheHomeTabIsReelsNotHome[37]",
                "turningTheSwitchOffBringsTheBarsBack[28]", "turningTheSwitchOffBringsTheBarsBack[37]",
                "pausingTheActivityBringsTheBarsBackAndForgetsIt[28]", "pausingTheActivityBringsTheBarsBackAndForgetsIt[37]",
                "theWindowsOwnFlagsAreKeptAndPutBack[28]", "theWindowsOwnFlagsAreKeptAndPutBack[37]",
                "aScreenWithNoTabBarAndNoViewerIsLeftAlone[28]", "aScreenWithNoTabBarAndNoViewerIsLeftAlone[37]",
                "hiddenBarsLeaveNoSpaceBehind[28]", "hiddenBarsLeaveNoSpaceBehind[37]"),
            "app.hushgram.extension.instagram.settings.FullScreenBarsSettingsTest" to listOf(
                "reelsIsUnderReelsAndHomeIsUnderFeedAndBothStartOff[28]", "reelsIsUnderReelsAndHomeIsUnderFeedAndBothStartOff[37]",
                "savedSwitchesAnswerOffWhilePaused[28]", "savedSwitchesAnswerOffWhilePaused[37]",
                "missingPatchHasNoSwitches[28]", "missingPatchHasNoSwitches[37]"),
            "app.hushgram.extension.instagram.reels.ReelsTopBarTest" to listOf(
                "offIsStockAndWatchesNoFrames[28]", "offIsStockAndWatchesNoFrames[37]",
                "onHidesTheReelsTabBarAndItsCameraAndKeepsItsPlace[28]", "onHidesTheReelsTabBarAndItsCameraAndKeepsItsPlace[37]",
                "aTapWhereTheBarWasReachesTheReel[28]", "aTapWhereTheBarWasReachesTheReel[37]",
                "theCameraGoesOnlyOnTheReelsTab[28]", "theCameraGoesOnlyOnTheReelsTab[37]",
                "pausedIsStockWithNoListener[28]", "pausedIsStockWithNoListener[37]",
                "aResumeWhilePausedPutsTheBarBackAndStopsWatching[28]", "aResumeWhilePausedPutsTheBarBackAndStopsWatching[37]",
                "withNoBarNothingHidesAndNothingThrows[28]", "withNoBarNothingHidesAndNothingThrows[37]",
                "aBarThatNeverBindsStopsBeingLookedFor[28]", "aBarThatNeverBindsStopsBeingLookedFor[37]",
                "aBarInstagramShowsAgainIsHiddenBeforeTheNextFrame[28]", "aBarInstagramShowsAgainIsHiddenBeforeTheNextFrame[37]",
                "turningTheSwitchOffPutsTheBarBackAndStopsTheListenersAtTheNextFrame[28]", "turningTheSwitchOffPutsTheBarBackAndStopsTheListenersAtTheNextFrame[37]",
                "turningTheSwitchOnIsSeenWhenTheSettingsDialogCloses[28]", "turningTheSwitchOnIsSeenWhenTheSettingsDialogCloses[37]",
                "aPausedActivityStopsListeningAndAGoneOneIsForgotten[28]", "aPausedActivityStopsListeningAndAGoneOneIsForgotten[37]",
                "framesWithoutALayoutDontSearch[28]", "framesWithoutALayoutDontSearch[37]"),
            "app.hushgram.extension.instagram.settings.ReelsTopBarSettingsTest" to listOf(
                "itIsUnderReelsAfterTheOtherCleanUpSwitchesAndStartsOff[28]", "itIsUnderReelsAfterTheOtherCleanUpSwitchesAndStartsOff[37]",
                "theSavedSwitchAnswersOffWhilePaused[28]", "theSavedSwitchAnswersOffWhilePaused[37]",
                "withoutCleanUpReelsThereIsNoSwitch[28]", "withoutCleanUpReelsThereIsNoSwitch[37]"),
            "app.hushgram.extension.instagram.feed.FeedInterestTest" to listOf(
                "withTheSwitchOnTheRowIsLeftOutAndEachOneCounted[28]", "withTheSwitchOnTheRowIsLeftOutAndEachOneCounted[37]",
                "onlyTheQuestionSwitchTurnsItOn[28]", "onlyTheQuestionSwitchTurnsItOn[37]",
                "offPausedAndUnreadyAddTheRowAndCountNothing[28]", "offPausedAndUnreadyAddTheRowAndCountNothing[37]",
                "theReelsControlIsDroppedOnlyWithTheSwitchOn[28]", "theReelsControlIsDroppedOnlyWithTheSwitchOn[37]"),
            "app.hushgram.extension.instagram.settings.FeedInterestSettingsTest" to listOf(
                "itIsUnderFeedAfterHideShoppingAndStartsOff[28]", "itIsUnderFeedAfterHideShoppingAndStartsOff[37]",
                "withoutHideSuggestedPostsThereIsNoSwitch[28]", "withoutHideSuggestedPostsThereIsNoSwitch[37]"),
            "app.hushgram.extension.instagram.reels.ReelSaveButtonTest" to listOf(
                "withTheSwitchOnTheButtonAndItsCountAreLeftOutAndCounted[28]", "withTheSwitchOnTheButtonAndItsCountAreLeftOutAndCounted[37]",
                "onlyTheSaveSwitchTurnsItOnAndItTurnsNothingElseOn[28]", "onlyTheSaveSwitchTurnsItOnAndItTurnsNothingElseOn[37]",
                "offPausedAndUnreadyKeepTheButtonAndCountNothing[28]", "offPausedAndUnreadyKeepTheButtonAndCountNothing[37]"),
            "app.hushgram.extension.instagram.settings.ReelSaveButtonSettingsTest" to listOf(
                "itIsUnderReelsWithTheOtherCleanUpSwitchesAndStartsOff[28]", "itIsUnderReelsWithTheOtherCleanUpSwitchesAndStartsOff[37]",
                "withoutCleanUpReelsThereIsNoSwitch[28]", "withoutCleanUpReelsThereIsNoSwitch[37]"),
            "app.hushgram.extension.instagram.reels.ReelReplyBarTest" to listOf(
                "withTheSwitchOnOnlyAReelFromAChatLosesItsReplyBar[28]", "withTheSwitchOnOnlyAReelFromAChatLosesItsReplyBar[37]",
                "aSourceItCantReadKeepsTheBar[28]", "aSourceItCantReadKeepsTheBar[37]",
                "onlyTheReplyBarSwitchTurnsItOnAndItTurnsNothingElseOn[28]", "onlyTheReplyBarSwitchTurnsItOnAndItTurnsNothingElseOn[37]",
                "offPausedAndUnreadyKeepTheBarAndCountNothing[28]", "offPausedAndUnreadyKeepTheBarAndCountNothing[37]"),
            "app.hushgram.extension.instagram.settings.ReelReplyBarSettingsTest" to listOf(
                "itIsUnderReelsAfterTheCommentBarSwitchesAndStartsOff[28]", "itIsUnderReelsAfterTheCommentBarSwitchesAndStartsOff[37]",
                "theSavedSwitchAnswersOffWhilePaused[28]", "theSavedSwitchAnswersOffWhilePaused[37]",
                "withoutCleanUpReelsThereIsNoSwitch[28]", "withoutCleanUpReelsThereIsNoSwitch[37]"),
            "app.hushgram.extension.instagram.reels.ReelClearModeTest" to listOf(
                "clearModeYouTurnOnCarriesToEveryNextReel[28]", "clearModeYouTurnOnCarriesToEveryNextReel[37]",
                "leavingClearModeYourselfEndsItForTheNextReels[28]", "leavingClearModeYourselfEndsItForTheNextReels[37]",
                "aSwipeThatHasntLandedWaitsForThePagersNextPageOnce[28]", "aSwipeThatHasntLandedWaitsForThePagersNextPageOnce[37]",
                "aSecondTryOnTheSameReelEndsIt[28]", "aSecondTryOnTheSameReelEndsIt[37]",
                "closingTheViewerCarriesNothingIntoTheNextOne[28]", "closingTheViewerCarriesNothingIntoTheNextOne[37]",
                "aPageWithNoExitButtonEndsItWhenTheWaitRunsOut[28]", "aPageWithNoExitButtonEndsItWhenTheWaitRunsOut[37]",
                "onlyTheReelYouPutInClearModeHandsItOn[28]", "onlyTheReelYouPutInClearModeHandsItOn[37]",
                "withoutATurnOnOfYoursNothingIsAsked[28]", "withoutATurnOnOfYoursNothingIsAsked[37]",
                "offPausedAndUnreadyLeaveEveryReelAsInstagramHasIt[28]", "offPausedAndUnreadyLeaveEveryReelAsInstagramHasIt[37]",
                "aThrowingTurnOnOrReaderForgetsClearModeAndIsReported[28]", "aThrowingTurnOnOrReaderForgetsClearModeAndIsReported[37]"),
            "app.hushgram.extension.instagram.settings.ReelClearModeSettingsTest" to listOf(
                "itIsUnderReelsAfterBurnInGuardAndStartsOff[28]", "itIsUnderReelsAfterBurnInGuardAndStartsOff[37]",
                "withoutCleanUpReelsThereIsNoSwitch[28]", "withoutCleanUpReelsThereIsNoSwitch[37]"),
            "app.hushgram.extension.instagram.stories.LiveSeenTest" to listOf(
                "withTheSwitchOnTheViewerHeartbeatIsHeld[28]", "withTheSwitchOnTheViewerHeartbeatIsHeld[37]",
                "offPausedUnreadyAndThrowingLeaveItToInstagram[28]", "offPausedUnreadyAndThrowingLeaveItToInstagram[37]"),
            "app.hushgram.extension.instagram.direct.ViewOnceMarkTest" to listOf(
                "theSwitchStartsOffAndNeedsNoRestart", "offLeavesTheBubbleAsInstagramDrewIt",
                "onMarksAViewOnceBubbleAndCountsIt", "aBubbleThatIsNotViewOnceIsLeftAlone",
                "aRecycledBubbleLosesTheMarkWhenItIsNotViewOnceOrTheSwitchIsOff",
                "aForegroundInstagramSetItselfIsNeverCovered", "pausedAndUnreadyReadAsOff",
                "nullAndThrowingInputsFailOpen", "theMarkDrawsWithOrWithoutInstagramsIcon"
            ).flatMap { listOf("$it[28]", "$it[37]") },
            "app.hushgram.extension.instagram.settings.ViewOnceMarkSettingsTest" to listOf(
                "missingPatchHasNoSwitch", "aloneItStillGetsMessages", "switchStartsOffUnderMessagesRightAfterKeepInChat"
            ).flatMap { listOf("$it[28]", "$it[37]") },
            "app.hushgram.extension.instagram.direct.KeepInChatTest" to listOf(
                "withTheSwitchOnViewOnceAndReplayableStayInChat[28]", "withTheSwitchOnViewOnceAndReplayableStayInChat[37]",
                "offPausedUnreadyAndThrowingLeaveItToInstagram[28]", "offPausedUnreadyAndThrowingLeaveItToInstagram[37]",
                "aViewOncePhotoYouSentKeepsItsModeWhicheverKeyComesFirst[28]", "aViewOncePhotoYouSentKeepsItsModeWhicheverKeyComesFirst[37]",
                "mediaYouReceiveAndMessagesWithNoFlagStayKept[28]", "mediaYouReceiveAndMessagesWithNoFlagStayKept[37]",
                "withTheSwitchOffNothingIsRememberedOrRestored[28]", "withTheSwitchOffNothingIsRememberedOrRestored[37]",
                "aMessageThatCantBeReadIsReportedAndLeftKept[28]", "aMessageThatCantBeReadIsReportedAndLeftKept[37]",
                "aViewOncePhotoYouSentWithoutTheFlagIsToldByItsSender[28]", "aViewOncePhotoYouSentWithoutTheFlagIsToldByItsSender[37]",
                "aViewOncePhotoSomeoneElseSentStaysKept[28]", "aViewOncePhotoSomeoneElseSentStaysKept[37]",
                "aReaderWithNoAccountGoesByTheOnlyAccountSeen[28]", "aReaderWithNoAccountGoesByTheOnlyAccountSeen[37]",
                "withTwoAccountsAReaderWithNoAccountCantTell[28]", "withTwoAccountsAReaderWithNoAccountCantTell[37]",
                "theCacheGetsTheViewModeTheServerSent[28]", "theCacheGetsTheViewModeTheServerSent[37]",
                "withTheSwitchOffTheCacheGetsWhatItWasGiven[28]", "withTheSwitchOffTheCacheGetsWhatItWasGiven[37]"),
            "app.hushgram.extension.instagram.direct.ScreenshotBlockTest" to listOf(
                "withTheSwitchOnWindowsStayCapturable[28]", "withTheSwitchOnWindowsStayCapturable[37]",
                "offPausedUnreadyAndThrowingLeaveItToInstagram[28]", "offPausedUnreadyAndThrowingLeaveItToInstagram[37]",
                "withTheSwitchOnInstagramCantMarkAWindowSecure[28]", "withTheSwitchOnInstagramCantMarkAWindowSecure[37]",
                "offOrClearingLeavesTheFlagsAsInstagramAsked[28]", "offOrClearingLeavesTheFlagsAsInstagramAsked[37]"),
            "app.hushgram.extension.instagram.direct.ScreenshotReportsTest" to listOf(
                "withTheSwitchOnScreenshotsAreKept[28]", "withTheSwitchOnScreenshotsAreKept[37]",
                "offPausedUnreadyAndThrowingLeaveItToInstagram[28]", "offPausedUnreadyAndThrowingLeaveItToInstagram[37]"),
            "app.hushgram.extension.instagram.direct.MessagesLockTest" to listOf(
                "lockedMessageNotificationsSayOnlyThatAMessageCame[28]", "lockedMessageNotificationsSayOnlyThatAMessageCame[37]",
                "offUnreadyAndUnlockedLeaveEverythingToInstagram[28]", "offUnreadyAndUnlockedLeaveEverythingToInstagram[37]",
                "theInboxIsCoveredAndThePhoneAskedOnce[28]", "theInboxIsCoveredAndThePhoneAskedOnce[37]",
                "aRightToLeftLayoutKeepsTheCoverOverTheMessages[28]", "aRightToLeftLayoutKeepsTheCoverOverTheMessages[37]",
                "thePhoneIsAskedOnlyWhileInstagramHasTheFocus[28]", "thePhoneIsAskedOnlyWhileInstagramHasTheFocus[37]",
                "confirmedOpensUntilInstagramLeavesTheScreen[28]", "confirmedOpensUntilInstagramLeavesTheScreen[37]",
                "aScreenDestroyedWhileAskingEndsTheAsk[28]", "aScreenDestroyedWhileAskingEndsTheAsk[37]",
                "aChatIsCoveredTooAndNothingElseIs[28]", "aChatIsCoveredTooAndNothingElseIs[37]",
                "lockAllOfInstagramCoversTheWholeScreen[28]", "lockAllOfInstagramCoversTheWholeScreen[37]",
                "lockAgainWaitsAsLongAsYouPicked[28]", "lockAgainWaitsAsLongAsYouPicked[37]",
                "turningALockOnWaitsUntilYouLeave[28]", "turningALockOnWaitsUntilYouLeave[37]",
                "turningALockOnKeepsTheScreenBehindSettingsOutOfRecentsAtOnce[28]", "turningALockOnKeepsTheScreenBehindSettingsOutOfRecentsAtOnce[37]",
                "turningOnLockYourMessagesOpensNoChatLockedOnItsOwn[28]", "turningOnLockYourMessagesOpensNoChatLockedOnItsOwn[37]",
                "turningOnLockAllOfInstagramOpensNoChatLockedOnItsOwn[28]", "turningOnLockAllOfInstagramOpensNoChatLockedOnItsOwn[37]",
                "aPhoneWithoutAScreenLockLeavesTheMessagesOpenAndSaysWhy[28]", "aPhoneWithoutAScreenLockLeavesTheMessagesOpenAndSaysWhy[37]",
                "pausedOrInSafeModeALockStillLocksAndCoversEverything[28]", "pausedOrInSafeModeALockStillLocksAndCoversEverything[37]",
                "eachWindowKeepsItsOwnCovers[28]", "eachWindowKeepsItsOwnCovers[37]",
                "screenReadersSkipWhatsCovered[28]", "screenReadersSkipWhatsCovered[37]",
                "theListShowingIsTheOneCovered[28]", "theListShowingIsTheOneCovered[37]",
                "openMessagesStayOutOfTheRecentAppsPicture[28]", "openMessagesStayOutOfTheRecentAppsPicture[37]",
                "lockingAgainHidesWhatTheShadeShows[28]", "lockingAgainHidesWhatTheShadeShows[37]",
                "onlyYourCancelEndsAnAsk[28]", "onlyYourCancelEndsAnAsk[37]",
                "aListedChatIsCoveredWhetherOrNotTheMessagesAreLocked[28]", "aListedChatIsCoveredWhetherOrNotTheMessagesAreLocked[37]",
                "otherChatsOpenAsBefore[28]", "otherChatsOpenAsBefore[37]",
                "cancellingShowsNothing[28]", "cancellingShowsNothing[37]",
                "removingAChatClearsItsLock[28]", "removingAChatClearsItsLock[37]",
                "aListedChatsNotificationsLoseTheirTextAndOthersDont[28]", "aListedChatsNotificationsLoseTheirTextAndOthersDont[37]",
                "aPushIsMarkedWithEveryIdItCarries[28]", "aPushIsMarkedWithEveryIdItCarries[37]",
                "aThreadIdFromThePushIsEnoughToMatchTheChat[28]", "aThreadIdFromThePushIsEnoughToMatchTheChat[37]",
                "aChatLeavingTheFrontIsForgottenButOnlyByItself[28]", "aChatLeavingTheFrontIsForgottenButOnlyByItself[37]",
                "lockingAgainHidesTheListedChatsInTheShade[28]", "lockingAgainHidesTheListedChatsInTheShade[37]",
                "aStartedAppHidesWhatAListedChatLeftInTheShade[28]", "aStartedAppHidesWhatAListedChatLeftInTheShade[37]",
                "theChatsNameIsFoundForTheList[28]", "theChatsNameIsFoundForTheList[37]",
                "theListReadsWhatWasSavedAndNothingElse[28]", "theListReadsWhatWasSavedAndNothingElse[37]",
                "aListedChatStaysLockedWhilePausedAndWithoutContext[28]", "aListedChatStaysLockedWhilePausedAndWithoutContext[37]"),
            "app.hushgram.extension.instagram.settings.SettingsRelockTest" to listOf(
                "settingsLeftOpenAreCoveredWhenTheLockComesBack[28]", "settingsLeftOpenAreCoveredWhenTheLockComesBack[37]",
                "aSettingsFileThatArrivesAfterTheLockCameBackWaitsForANewUnlock[28]", "aSettingsFileThatArrivesAfterTheLockCameBackWaitsForANewUnlock[37]",
                "anUndoWhileLockedWaitsForANewUnlock[28]", "anUndoWhileLockedWaitsForANewUnlock[37]",
                "aWriteWhileLockedNeverSwitchesALockOff[28]", "aWriteWhileLockedNeverSwitchesALockOff[37]"),
            "app.hushgram.extension.instagram.direct.HiddenChatsTest" to listOf(
                "aHiddenChatLeavesTheInboxAndTheOthersStay[28]", "aHiddenChatLeavesTheInboxAndTheOthersStay[37]",
                "anEmptyListChangesNothing[28]", "anEmptyListChangesNothing[37]",
                "showingAChatAgainBringsItBack[28]", "showingAChatAgainBringsItBack[37]",
                "aSummaryWhoseIdCantBeReadStaysInTheInbox[28]", "aSummaryWhoseIdCantBeReadStaysInTheInbox[37]",
                "aHiddenChatsPushIsDroppedAndOthersAreNot[28]", "aHiddenChatsPushIsDroppedAndOthersAreNot[37]",
                "aDroppedPushIsNotMarkedForTheLock[28]", "aDroppedPushIsNotMarkedForTheLock[37]",
                "pausedBringsEveryChatBackWhileTheListKeepsWhatWasChosen[28]", "pausedBringsEveryChatBackWhileTheListKeepsWhatWasChosen[37]",
                "nothingIsHiddenWithoutContextAndOtherSettingsDontMatter[28]", "nothingIsHiddenWithoutContextAndOtherSettingsDontMatter[37]",
                "theListReadsAndWritesTheSameLinesAsLockedChats[28]", "theListReadsAndWritesTheSameLinesAsLockedChats[37]",
                "theLastChatOpenedIsOfferedUntilItIsHidden[28]", "theLastChatOpenedIsOfferedUntilItIsHidden[37]",
                "theListOpensBehindThePhoneLockOnlyWhileAMessagesLockIsOn[28]", "theListOpensBehindThePhoneLockOnlyWhileAMessagesLockIsOn[37]",
                "tickingAChatDrawsTheInboxAgainAtOnce[28]", "tickingAChatDrawsTheInboxAgainAtOnce[37]",
                "untickingAChatDrawsTheInboxAgainAtOnce[28]", "untickingAChatDrawsTheInboxAgainAtOnce[37]",
                "nothingHiddenOrNoRowChangedDrawsNothing[28]", "nothingHiddenOrNoRowChangedDrawsNothing[37]",
                "pausedOrNotReadyDrawsNothing[28]", "pausedOrNotReadyDrawsNothing[37]",
                "anInboxThatsGoneDrawsNothing[28]", "anInboxThatsGoneDrawsNothing[37]",
                "eachInboxDrawsFromItsNewestListAndOneThatFailsLeavesTheOthers[28]", "eachInboxDrawsFromItsNewestListAndOneThatFailsLeavesTheOthers[37]"),
            "app.hushgram.extension.instagram.settings.TypingSettingsTest" to listOf(
                "missingPatchHasNoTypingSwitch[28]", "missingPatchHasNoTypingSwitch[37]",
                "typingAloneStillGetsMessages[28]", "typingAloneStillGetsMessages[37]",
                "typingSwitchStartsOffUnderMessagesPersistsAndHonorsPause[28]",
                "typingSwitchStartsOffUnderMessagesPersistsAndHonorsPause[37]"),
            "app.hushgram.extension.instagram.settings.GhostModeEntryTest" to listOf(
                "aBuildWithoutAGhostPatchGetsNoListener[28]", "aBuildWithoutAGhostPatchGetsNoListener[37]",
                "oneGhostPatchIsEnoughToOfferIt[28]", "oneGhostPatchIsEnoughToOfferIt[37]",
                "aPressTurnsEverySwitchOnThenOffWithAToastEachTime[28]", "aPressTurnsEverySwitchOnThenOffWithAToastEachTime[37]",
                "withSomeSwitchesAlreadyOnAPressTurnsThemAllOn[28]", "withSomeSwitchesAlreadyOnAPressTurnsThemAllOn[37]",
                "eachSwitchShowsTheNewStateThroughItsOwnSetting[28]", "eachSwitchShowsTheNewStateThroughItsOwnSetting[37]",
                "pauseStillWinsAndALongPressDoesNothing[28]", "pauseStillWinsAndALongPressDoesNothing[37]",
                "theNewerBarsNewMessageButtonGetsTheLongPress[28]", "theNewerBarsNewMessageButtonGetsTheLongPress[37]",
                "aReusedButtonLosesTheLongPressWithItsNewAction[28]", "aReusedButtonLosesTheLongPressWithItsNewAction[37]",
                "otherButtonsKeepTheirOwnLongPress[28]", "otherButtonsKeepTheirOwnLongPress[37]",
                "pausedTheNewerBarsLongPressDoesNothing[28]", "pausedTheNewerBarsLongPressDoesNothing[37]",
                "withoutAGhostPatchTheNewerBarsButtonGetsNothing[28]", "withoutAGhostPatchTheNewerBarsButtonGetsNothing[37]",
                "nullsAreLeftAlone[28]", "nullsAreLeftAlone[37]"),
            "app.hushgram.extension.instagram.settings.GhostModeSettingsTest" to listOf(
                "theSwitchListFollowsTheBuild[28]", "theSwitchListFollowsTheBuild[37]",
                "oneGhostPatchGetsNoMasterSwitch[28]", "oneGhostPatchGetsNoMasterSwitch[37]",
                "itSitsFirstUnderAdsAndPrivacyAndStartsAsTheSwitchesAre[28]", "itSitsFirstUnderAdsAndPrivacyAndStartsAsTheSwitchesAre[37]",
                "aTapTurnsEverySwitchAndEachRowShowsIt[28]", "aTapTurnsEverySwitchAndEachRowShowsIt[37]",
                "itFollowsTheOwnSwitchesAndPauseStillWins[28]", "itFollowsTheOwnSwitchesAndPauseStillWins[37]",
                "searchFindsItByName[28]", "searchFindsItByName[37]"),
            "app.hushgram.extension.instagram.feed.SwipeToCreateTest" to listOf(
                "withTheSwitchOnASwipeTowardTheCameraIsHeld[28]", "withTheSwitchOnASwipeTowardTheCameraIsHeld[37]",
                "everyOtherMoveGoesOn[28]", "everyOtherMoveGoesOn[37]",
                "offPausedAndUnreadyLetTheSwipeGo[28]", "offPausedAndUnreadyLetTheSwipeGo[37]",
                "aThrowingSwitchLetsTheSwipeGoAndIsReported[28]", "aThrowingSwitchLetsTheSwipeGoAndIsReported[37]"),
            "app.hushgram.extension.instagram.settings.SwipeToCreateSettingsTest" to listOf(
                "missingPatchHasNoSwipeSwitch[28]", "missingPatchHasNoSwipeSwitch[37]",
                "swipeSwitchStartsOffPersistsAndHonorsPause[28]", "swipeSwitchStartsOffPersistsAndHonorsPause[37]"),
            "app.hushgram.extension.instagram.feed.FullResolutionTest" to listOf(
                "withTheSwitchOnTheLargestSizeOfTheSameShapeLoads[28]", "withTheSwitchOnTheLargestSizeOfTheSameShapeLoads[37]",
                "eachOutcomeIsCountedUnderItsName[28]", "eachOutcomeIsCountedUnderItsName[37]",
                "thePickersSizesAreTriedWhenThePostsOwnDontListThePick[28]", "thePickersSizesAreTriedWhenThePostsOwnDontListThePick[37]",
                "theHookReadsThroughTheBridgesThePatchFills[28]", "theHookReadsThroughTheBridgesThePatchFills[37]",
                "aPickThatIsAlreadyTheLargestStays[28]", "aPickThatIsAlreadyTheLargestStays[37]",
                "aCropOrAnotherShapeIsNeverPicked[28]", "aCropOrAnotherShapeIsNeverPicked[37]",
                "aSizeRoundedByAPixelIsStillTheSameShape[28]", "aSizeRoundedByAPixelIsStillTheSameShape[37]",
                "nothingOverTheLargestSideLoads[28]", "nothingOverTheLargestSideLoads[37]",
                "aPickThatIsntOneOfThePostsSizesStays[28]", "aPickThatIsntOneOfThePostsSizesStays[37]",
                "aSizeOfAnotherClassIsPassedOver[28]", "aSizeOfAnotherClassIsPassedOver[37]",
                "unreadableSizesLeaveThePick[28]", "unreadableSizesLeaveThePick[37]",
                "offPausedAndUnreadyKeepInstagramsPick[28]", "offPausedAndUnreadyKeepInstagramsPick[37]",
                "aThrowingReadKeepsThePickAndIsReported[28]", "aThrowingReadKeepsThePickAndIsReported[37]",
                "theStockHookKeepsThePick[28]", "theStockHookKeepsThePick[37]"),
            "app.hushgram.extension.instagram.settings.FullResolutionSettingsTest" to listOf(
                "missingPatchHasNoPhotoSwitch[28]", "missingPatchHasNoPhotoSwitch[37]",
                "photoSwitchSitsUnderFeedStartsOffAndSaysItUsesMoreData[28]", "photoSwitchSitsUnderFeedStartsOffAndSaysItUsesMoreData[37]",
                "photoSwitchPersistsAndHonorsPause[28]", "photoSwitchPersistsAndHonorsPause[37]"),
            "app.hushgram.extension.instagram.reels.ReelScrollingTest" to listOf(
                "withTheSwitchOnAReelsPagerStaysPut[28]", "withTheSwitchOnAReelsPagerStaysPut[37]",
                "otherPagersAreLeftAlone[28]", "otherPagersAreLeftAlone[37]",
                "aPagerSetUpWhileOffIsHeldOnceOn[28]", "aPagerSetUpWhileOffIsHeldOnceOn[37]",
                "offPausedAndUnreadyKeepReelsScrolling[28]", "offPausedAndUnreadyKeepReelsScrolling[37]",
                "aThrowingSwitchKeepsReelsScrollingAndIsReported[28]", "aThrowingSwitchKeepsReelsScrollingAndIsReported[37]",
                "playOneReelHoldsViewersFromHomeChatsAndSuggestedUnits[28]", "playOneReelHoldsViewersFromHomeChatsAndSuggestedUnits[37]",
                "playOneReelHoldsItsOwnViewersBesideTheStop[28]", "playOneReelHoldsItsOwnViewersBesideTheStop[37]",
                "theReelsTabsAutoScrollIsLeftAlone[28]", "theReelsTabsAutoScrollIsLeftAlone[37]",
                "aChatsReelsKeepTheirSwipeWhileSwipeThroughAChatsReelsIsOn[28]", "aChatsReelsKeepTheirSwipeWhileSwipeThroughAChatsReelsIsOn[37]",
                "playOneReelPullsOnlyAroundItsOwnViewers[28]", "playOneReelPullsOnlyAroundItsOwnViewers[37]",
                "playOneReelOffPausedAndUnreadyHoldsNothing[28]", "playOneReelOffPausedAndUnreadyHoldsNothing[37]",
                "aThrowingAutoScrollCheckLetsInstagramDecideAndIsReported[28]", "aThrowingAutoScrollCheckLetsInstagramDecideAndIsReported[37]"),
            "app.hushgram.extension.instagram.settings.ReelScrollingSettingsTest" to listOf(
                "missingPatchHasNoReelScrollingSwitch[28]", "missingPatchHasNoReelScrollingSwitch[37]",
                "reelScrollingSwitchStartsOffPersistsAndHonorsPause[28]", "reelScrollingSwitchStartsOffPersistsAndHonorsPause[37]",
                "playOnlyTheReelYouOpenedIsItsOwnSwitchAfterTheThree[28]", "playOnlyTheReelYouOpenedIsItsOwnSwitchAfterTheThree[37]"),
            "app.hushgram.extension.instagram.reels.ReelOriginTest" to listOf(
                "aReelOnTheFirstScreenIsShownAndOutlined[28]", "aReelOnTheFirstScreenIsShownAndOutlined[37]",
                "aReelFurtherDownIsScrolledToAsPagesLoad[28]", "aReelFurtherDownIsScrolledToAsPagesLoad[37]",
                "givesUpAfterItsStepsAndPutsTheGridBack[28]", "givesUpAfterItsStepsAndPutsTheGridBack[37]",
                "givesUpWhenTheGridEnds[28]", "givesUpWhenTheGridEnds[37]",
                "leavingTheTabFirstKeepsTheReelForNextTime[28]", "leavingTheTabFirstKeepsTheReelForNextTime[37]",
                "onlyTheAuthorsProfileInItsOwnScreenLooks[28]", "onlyTheAuthorsProfileInItsOwnScreenLooks[37]",
                "leavingTheProfileDropsTheReel[28]", "leavingTheProfileDropsTheReel[37]",
                "offToStartOffPausedAndUnreadyHoldNothing[28]", "offToStartOffPausedAndUnreadyHoldNothing[37]",
                "failuresHoldNothingAndAreReported[28]", "failuresHoldNothingAndAreReported[37]"),
            "app.hushgram.extension.instagram.settings.ReelOriginSettingsTest" to listOf(
                "missingPatchHasNoReelOriginSwitch[28]", "missingPatchHasNoReelOriginSwitch[37]",
                "reelOriginAloneStillGetsReels[28]", "reelOriginAloneStillGetsReels[37]",
                "reelOriginSwitchStartsOffLastUnderReelsAndHonorsPause[28]", "reelOriginSwitchStartsOffLastUnderReelsAndHonorsPause[37]"),
            "app.hushgram.extension.instagram.profile.FollowingListTest" to listOf(
                "ownFollowingListMarksOnlyWhoDoesNotFollowBack[28]", "ownFollowingListMarksOnlyWhoDoesNotFollowBack[37]",
                "aRowWithNoNameShowsTheMarkOnItsOwn[28]", "aRowWithNoNameShowsTheMarkOnItsOwn[37]",
                "anUnknownAnswerStaysUnmarked[28]", "anUnknownAnswerStaysUnmarked[37]",
                "otherListsStayUnmarked[28]", "otherListsStayUnmarked[37]",
                "offPausedAndUnreadyKeepInstagramsRow[28]", "offPausedAndUnreadyKeepInstagramsRow[37]",
                "aThrowingReaderOrSwitchKeepsTheRowAndIsReported[28]", "aThrowingReaderOrSwitchKeepsTheRowAndIsReported[37]",
                "aRecycledRowLosesItsStaleMark[28]", "aRecycledRowLosesItsStaleMark[37]",
                "ownFollowingListPutsWhoDoesNotFollowBackFirstAndKeepsTheOrder[28]", "ownFollowingListPutsWhoDoesNotFollowBackFirstAndKeepsTheOrder[37]",
                "aListAlreadyInOrderComesBackAsItIs[28]", "aListAlreadyInOrderComesBackAsItIs[37]",
                "aLaterYesKeepsAnAnsweredNoInTheSecondGroup[28]", "aLaterYesKeepsAnAnsweredNoInTheSecondGroup[37]",
                "otherListsAndAnOffSwitchKeepInstagramsOrder[28]", "otherListsAndAnOffSwitchKeepInstagramsOrder[37]",
                "aThrowingReaderKeepsTheListAndIsReported[28]", "aThrowingReaderKeepsTheListAndIsReported[37]",
                "eitherSwitchHasTheListAskAboutEveryRow[28]", "eitherSwitchHasTheListAskAboutEveryRow[37]"),
            "app.hushgram.extension.instagram.stories.StoryMarksTest" to listOf(
                "unmarkedStoriesNeverReachTheRequest[28]", "unmarkedStoriesNeverReachTheRequest[37]",
                "aMarkedStoryGoesOnceAndOnlyOnce[28]", "aMarkedStoryGoesOnceAndOnlyOnce[37]",
                "severalMarksGoTogether[28]", "severalMarksGoTogether[37]",
                "aMarkForAStoryNotInTheBatchWaitsThenLapses[28]", "aMarkForAStoryNotInTheBatchWaitsThenLapses[37]",
                "aStoryHeldBackBeforeItsMarkGoesWithTheNextSend[28]", "aStoryHeldBackBeforeItsMarkGoesWithTheNextSend[37]",
                "anUndoneMarkSendsNothing[28]", "anUndoneMarkSendsNothing[37]",
                "keysOfAnotherShapeStayHeldBack[28]", "keysOfAnotherShapeStayHeldBack[37]",
                "offPausedUnreadyOrThrowingKeepsStockBehavior[28]", "offPausedUnreadyOrThrowingKeepsStockBehavior[37]",
                "theSwitchesFollowTheSettingsAndThePause[28]", "theSwitchesFollowTheSettingsAndThePause[37]",
                "throwingDiagnosticsNeverLetTheWholeBatchOut[28]", "throwingDiagnosticsNeverLetTheWholeBatchOut[37]",
                "aMarkBelongsToTheAccountItWasMadeOn[28]", "aMarkBelongsToTheAccountItWasMadeOn[37]",
                "withNoAccountNothingIsMarkedKeptOrSent[28]", "withNoAccountNothingIsMarkedKeptOrSent[37]",
                "aBatchThatCantStartEmptyKeepsTheMarkedStoriesForLater[28]", "aBatchThatCantStartEmptyKeepsTheMarkedStoriesForLater[37]",
                "aRetriedBatchHeldBackIsCanceled[28]", "aRetriedBatchHeldBackIsCanceled[37]"),
            "app.hushgram.extension.instagram.stories.StoryRetryTest" to listOf(
                "nullFactoryCancels", "throwingFactoryCancels", "allocationFailureCancels", "nonemptyFactoryCancels",
                "unreadableMapCancels", "failingMapCancels", "failingAccountCancels", "noMarksNeedsNoEmptyFactory",
                "offPreservesTheOriginalEvenWithBrokenAdapters", "failingMarkingSwitchCancels",
                "anonymityGateExceptionCannotReviveAnEarlierHeldRetry",
                "anonymityGateAllocationFailureCannotReviveAnEarlierHeldRetry",
                "diagnosticsCannotCancelAValidMarkedSubset", "aSecondAccountCannotUseTheFirstAccountsMark",
                "repeatedFactoryFailuresKeepUnmarkedReceiptsPrivateAndTheMarkEligible",
                "aRetryDelayedPastMarkExpiryCancelsInsteadOfSendingItsOriginal",
                "accountTeardownCannotReviveHeldReceiptsOrMarks"
            ).flatMap { listOf("$it[28]", "$it[37]") },
            "app.hushgram.extension.instagram.stories.StorySeenButtonTest" to listOf(
                "theButtonGoesBeforeTheMenuAndSaysWhatItDoes[28]", "theButtonGoesBeforeTheMenuAndSaysWhatItDoes[37]",
                "aTapMarksTheStoryAndASecondTapUndoesIt[28]", "aTapMarksTheStoryAndASecondTapUndoesIt[37]",
                "aTapOnAStoryAlreadyHeldBackSendsItRightAway[28]", "aTapOnAStoryAlreadyHeldBackSendsItRightAway[37]",
                "aRecycledHeaderFollowsItsNewStory[28]", "aRecycledHeaderFollowsItsNewStory[37]",
                "aStoryThatIsntAPostHasNoButton[28]", "aStoryThatIsntAPostHasNoButton[37]",
                "offPausedOrUnreadyShowsNoButton[28]", "offPausedOrUnreadyShowsNoButton[37]",
                "aHeaderWithoutTheRowIsReported[28]", "aHeaderWithoutTheRowIsReported[37]",
                "aThrowingReaderOrSwitchIsReportedAndLeavesTheHeader[28]", "aThrowingReaderOrSwitchIsReportedAndLeavesTheHeader[37]",
                "aMarkOnOneAccountIsNeverSentForAnother[28]", "aMarkOnOneAccountIsNeverSentForAnother[37]",
                "withoutTheAccountThereIsNoButton[28]", "withoutTheAccountThereIsNoButton[37]",
                "aHiddenButtonForgetsItsStory[28]", "aHiddenButtonForgetsItsStory[37]"),
            "app.hushgram.extension.instagram.stories.StoryFollowButtonTest" to listOf(
                "onHidesOnlyTheFollowButton", "theFrameThatWouldShowItIsCanceled",
                "aLaterShowIsUndoneAtTheNextFrame", "eachHeaderGetsOneKeeper",
                "eachBindPutsItBackForInstagramToDecide", "offPutsItBackAtTheNextBind",
                "whatsPutBackIsWhatInstagramHad", "aViewStubIsLeftAlone", "aSwitchNeverOnCostsNothing",
                "pausedReadsAsOff", "aDetachedRowStopsListening", "aRowBoundBeforeItsShownListensOnceAttached",
                "aBuildWithoutTheRowOrTheIdSaysSo", "nothingThrowsIntoInstagram"
            ).flatMap { listOf("$it[28]", "$it[37]") },
            "app.hushgram.extension.instagram.settings.StoryFollowSettingsTest" to listOf(
                "missingPatchHasNoSwitch", "aloneItStillGetsStories", "switchStartsOffUnderStoriesAndHonorsPause"
            ).flatMap { listOf("$it[28]", "$it[37]") },
            "app.hushgram.extension.instagram.feed.ViewHiderTest" to listOf(
                "hidesOnlyTheNamedViewsAndCancelsTheFrameThatWouldShowThem",
                "aViewInstagramShowsAgainIsHiddenBeforeTheNextFrame",
                "aViewAddedAfterTheFirstLookIsFoundAfterTheNextLayout", "aViewStubIsLeftAlone",
                "withAScopeOnlyTheViewsInsideItGo", "aBuildWithoutTheScopeSaysSoAndChangesNothing",
                "aBuildWithoutAnIdSaysSoAndKeepsTheOtherOne", "offAtResumeListensToNothing",
                "turnedOffWhileShowingItDropsItsListenersAtTheNextFrame", "pausingAnActivityTakesItsListenersAway",
                "watchingTwiceListensOnce", "theApplicationHookWatchesEachActivityThatResumes",
                "aBuildWithoutThePatchRegistersNothing", "nothingThrowsIntoInstagram"
            ).flatMap { listOf("$it[28]", "$it[37]") },
            "app.hushgram.extension.instagram.feed.CommentEmojiRowTest" to listOf(
                "offToStartLeavesTheRowAlone", "onTakesTheRowOffAndLeavesTheBoxAndPost",
                "onlyTheStripIsHiddenWhenTheRowViewIsAnotherOne", "pausedReadsAsOff"
            ).flatMap { listOf("$it[28]", "$it[37]") },
            "app.hushgram.extension.instagram.settings.CommentEmojiRowSettingsTest" to listOf(
                "missingPatchHasNoSwitch", "aloneItStillGetsComments", "switchStartsOffUnderCommentsAndHonorsPause"
            ).flatMap { listOf("$it[28]", "$it[37]") },
            "app.hushgram.extension.instagram.feed.CommentGifsTest" to listOf(
                "offToStartLeavesEverythingAlone", "onDropsACommentWithNothingButAPicture",
                "onKeepsACommentWithWordsOrNoPicture", "onTakesThePictureOffAKeptComment",
                "onTakesOnlyTheGifKindOffTheBox", "onTakesTheOlderLayoutsButtonOff", "pausedReadsAsOff",
                "aFailingSetStaysAsItCameAndIsReported"
            ).flatMap { listOf("$it[28]", "$it[37]") },
            "app.hushgram.extension.instagram.settings.CommentGifsSettingsTest" to listOf(
                "missingPatchHasNoSwitch", "aloneItStillGetsComments", "flippingOnReachesTheScreenUnderSettings",
                "switchStartsOffUnderCommentsAndHonorsPause"
            ).flatMap { listOf("$it[28]", "$it[37]") },
            "app.hushgram.extension.instagram.feed.CommentKeyboardTest" to listOf(
                "offToStartBringsTheKeyboardUp", "onKeepsItDownEachTime", "pausedAndUnreadyBringItUp",
                "aThrowingSwitchBringsItUpAndIsReported"
            ).flatMap { listOf("$it[28]", "$it[37]") },
            "app.hushgram.extension.instagram.settings.CommentKeyboardSettingsTest" to listOf(
                "missingPatchHasNoSwitch", "aloneItStillGetsComments", "switchStartsOffUnderCommentsAndHonorsPause"
            ).flatMap { listOf("$it[28]", "$it[37]") },
            "app.hushgram.extension.instagram.settings.CommentLineBreaksSettingsTest" to listOf(
                "missingPatchHasNoSwitch", "aloneItStillGetsComments", "switchStartsOffRightUnderTheKeyboardSwitch"
            ).flatMap { listOf("$it[28]", "$it[37]") },
            "app.hushgram.extension.instagram.feed.CommentLineBreaksTest" to listOf(
                "offToStartKeepsSend", "onTheCommentBoxShowsReturn", "otherFieldsStay", "offAgainGivesSendBack",
                "pausedKeepsSend", "nothingThrowsIntoInstagram", "eachResumedActivityListensOnce",
                "theKeyboardInfoGetsReturnForTheCommentBox", "otherKeyboardInfoStays"
            ).flatMap { listOf("$it[28]", "$it[37]") },
            "app.hushgram.extension.instagram.profile.ProfileTabsTest" to listOf(
                "nothingPickedLeavesInstagramsListAlone", "eachPickedTabGoesByItsKey", "allThreePickedLeavesTheGrid",
                "aProfileWithFewerTabsWorksToo", "otherTabsAndOrderDontMatter", "theGridIsNeverDropped",
                "pausedReadsAsNothingPicked", "nothingThrowsIntoInstagram", "aDroppedTabIsCounted", "savedTextIsTidied"
            ).flatMap { listOf("$it[28]", "$it[37]") },
            "app.hushgram.extension.instagram.settings.ProfileTabsSettingsTest" to listOf(
                "missingPatchHasNoTabsRows", "everyTabStartsTickedAndTheGridIsNotOffered",
                "theOtherProfilesRowSavesItsOwnKey", "yourProfileRowSavesItsOwnKey", "aSavedChoiceShowsAndPauseKeepsIt"
            ).flatMap { listOf("$it[28]", "$it[37]") },
            "app.hushgram.extension.instagram.direct.MessageBoxTest" to listOf(
                "nothingPickedShowsEveryButton", "aPickedButtonIsHiddenAndTheRestShow", "aHideStaysAHide",
                "buttonsNotOfferedAlwaysShow", "pausedShowsEveryButton", "anythingElseShows",
                "aNewMessageBoxHidesThePickedViews", "nothingPickedOrPausedLeavesTheViewsAlone",
                "aButtonLeftOffIsCounted", "savedTextIsTidied"
            ).flatMap { listOf("$it[28]", "$it[37]") },
            "app.hushgram.extension.instagram.settings.MessageBoxSettingsTest" to listOf(
                "missingPatchHasNoMessageBoxRow", "everyButtonStartsTicked", "aChangeSavesAtOnceByKey",
                "showAllPutsEveryButtonBack", "aSavedChoiceShowsAndPauseKeepsIt"
            ).flatMap { listOf("$it[28]", "$it[37]") },
            "app.hushgram.extension.instagram.explore.ShowAllRecentSearchesTest" to listOf(
                "offToStartKeepsInstagramsLimit", "onListsEverything", "pausedAnswersInstagramsOwnLimit",
                "dontSaveStillStopsNewSearchesWhileEverythingShows", "nothingThrowsIntoInstagram"
            ).flatMap { listOf("$it[28]", "$it[37]") },
            "app.hushgram.extension.instagram.settings.ShowAllRecentSearchesSettingsTest" to listOf(
                "missingPatchHasNoShowAllSwitch", "theSwitchSitsUnderExploreAndStartsOff", "theSwitchPersistsAndHonorsPause"
            ).flatMap { listOf("$it[28]", "$it[37]") },
            "app.hushgram.extension.instagram.feed.FeedFollowButtonTest" to listOf(
                "offToStartLeavesTheButtonsAlone", "onTakesTheButtonsOffAndLeavesTheNameTimeAndMenu",
                "theSameIdOutsideAFeedPostHeaderStays", "pausedReadsAsOff"
            ).flatMap { listOf("$it[28]", "$it[37]") },
            "app.hushgram.extension.instagram.settings.FeedFollowSettingsTest" to listOf(
                "missingPatchHasNoSwitch", "aloneItStillGetsFeed", "switchStartsOffUnderFeedAndHonorsPause"
            ).flatMap { listOf("$it[28]", "$it[37]") },
            "app.hushgram.extension.instagram.feed.HideCaptionsTest" to listOf(
                "offToStartLeavesCaptionsAlone", "onHidesBothCaptionsAndLeavesTheRest", "pausedReadsAsOff",
                "withTheSwitchOnAFeedCaptionIsLeftOutAndCounted", "offPausedAndUnreadyDrawTheFeedCaption",
                "theReelsSwitchStartsOffAndNeedsNoRestart", "theReelsSwitchLeavesOutOnlyTheReelCaptionAtItsRender",
                "theReelsSwitchHidesTheReelCaptionHostAndLeavesThePosts", "turningTheFeedSwitchOffLeavesOnlyReelsHidden"
            ).flatMap { listOf("$it[28]", "$it[37]") },
            "app.hushgram.extension.instagram.settings.HideCaptionsSettingsTest" to listOf(
                "missingPatchHasNoSwitch", "aloneItStillGetsFeed", "switchStartsOffUnderFeedAndHonorsPause",
                "theReelsSwitchStartsOffUnderReelsAndHonorsPause", "theReelsSwitchNeedsThePatch"
            ).flatMap { listOf("$it[28]", "$it[37]") },
            "app.hushgram.extension.instagram.feed.FeedAudioIconTest" to listOf(
                "theSwitchStartsOffAndNeedsNoRestart", "offToStartKeepsInstagramsFlag", "onSetsTheFlagAndCountsIt",
                "anyNonZeroValueReadsAsYes", "pausedAndUnreadyReadAsOff", "flippingItOffStopsSettingTheFlag"
            ).flatMap { listOf("$it[28]", "$it[37]") },
            "app.hushgram.extension.instagram.settings.FeedAudioIconSettingsTest" to listOf(
                "missingPatchHasNoSwitch", "aloneItStillGetsFeed", "switchStartsOffUnderFeedAndHonorsPause"
            ).flatMap { listOf("$it[28]", "$it[37]") },
            "app.hushgram.extension.instagram.feed.FeedAutoScrollTest" to listOf(
                "theSwitchStartsOffAndNeedsNoRestart", "aPhotoMovesOnOnceItSatStillForTheTimePicked",
                "aVideoPostWaitsForItsVideo", "theHeadersSayWhichPostIsShownAndWhereTheNextStarts",
                "aMoveGoesToTheNextHeaderOrMostOfAScreen", "onlyWhatDrawsCountsAsCovering", "offTheHooksOnlyCount",
                "pausedAndUnreadyReadAsOff", "aTouchHoldsUntilTheFingerLifts", "aPhotoPostMovesOnToTheNextHeader",
                "aLongerTimeWaitsLonger", "aVideoPostMovesOnWhenItsVideoStartsOverOrEnds",
                "withTapToPlayAnUntouchedVideoWaitsTheTimePicked", "somethingOverHomeHoldsIt",
                "withoutTheFocusNothingMoves", "turningItOnNeedsNoRestart", "theLastPostStays",
                "withoutTheHeaderIdNothingMoves", "aListIsTakenOnceAndLetGoWhenItLeavesTheWindow",
                "aHiddenWindowHoldsIt"
            ).flatMap { listOf("$it[28]", "$it[37]") },
            "app.hushgram.extension.instagram.settings.FeedAutoScrollSettingsTest" to listOf(
                "missingPatchHasNoSwitch", "aloneItStillGetsFeed", "switchStartsOffUnderFeed",
                "timeOnEachPostSitsUnderTheSwitch"
            ).flatMap { listOf("$it[28]", "$it[37]") },
            "app.hushgram.extension.instagram.feed.HomeTopBarTest" to listOf(
                "theSwitchStartsOffAndAsksForARestart", "offToStartHandsOverInstagramsList",
                "onHandsOverNothingPutsASlidHeaderBackAndCounts", "pausedAndUnreadyReadAsOff",
                "aNullListAndAThrowingSwitchFailOpen"
            ).flatMap { listOf("$it[28]", "$it[37]") },
            "app.hushgram.extension.instagram.settings.HomeTopBarSettingsTest" to listOf(
                "missingPatchHasNoSwitch", "aloneItStillGetsFeed", "switchStartsOffUnderFeedAfterHideCaptions"
            ).flatMap { listOf("$it[28]", "$it[37]") },
            "app.hushgram.extension.instagram.reels.ReelsTopBarScrollTest" to listOf(
                "theSwitchStartsOffAndNeedsNoRestart", "offToStartPassesInstagramsAnswer",
                "onKeepsTheBarAndCountsOnlyWhatItChanged", "pausedAndUnreadyReadAsOff", "aThrowingSwitchFailsOpen"
            ).flatMap { listOf("$it[28]", "$it[37]") },
            "app.hushgram.extension.instagram.settings.ReelsTopBarScrollSettingsTest" to listOf(
                "missingPatchHasNoSwitch", "aloneItStillGetsReels", "switchStartsOffUnderReelsAfterCleanUpReels"
            ).flatMap { listOf("$it[28]", "$it[37]") },
            "app.hushgram.extension.instagram.reels.ReelsSuggestionsTest" to listOf(
                "offPausedAndUnreadyKeepEveryItem[28]", "offPausedAndUnreadyKeepEveryItem[37]",
                "aThrowingReaderOrSwitchKeepsTheItemAndIsReported[28]", "aThrowingReaderOrSwitchKeepsTheItemAndIsReported[37]"),
            "app.hushgram.extension.instagram.reels.PaidPartnershipReelsTest" to listOf(
                "offPausedAndUnreadyKeepEveryReel[28]", "offPausedAndUnreadyKeepEveryReel[37]",
                "aThrowingReaderOrSwitchKeepsThePageAndIsReported[28]", "aThrowingReaderOrSwitchKeepsThePageAndIsReported[37]"),
            "app.hushgram.extension.instagram.reels.ReelPostTimeTest" to listOf(
                "aReelWithATimeGetsALineAfterInstagramsParts[28]", "aReelWithATimeGetsALineAfterInstagramsParts[37]",
                "theSecondsShowOnlyWhenAskedFor[28]", "theSecondsShowOnlyWhenAskedFor[37]",
                "a24HourPhoneGetsItsOwnClock[28]", "a24HourPhoneGetsItsOwnClock[37]",
                "aTimeThatIsntOneGetsNoLine[28]", "aTimeThatIsntOneGetsNoLine[37]",
                "aTimeInTheFutureGetsNoLine[28]", "aTimeInTheFutureGetsNoLine[37]",
                "aTitleDrawnAgainForAReelWithoutATimeHasNoLine[28]", "aTitleDrawnAgainForAReelWithoutATimeHasNoLine[37]",
                "offPausedAndUnreadyAddNoLine[28]", "offPausedAndUnreadyAddNoLine[37]",
                "aThrowingReaderOrListAddsNoLineAndIsReported[28]", "aThrowingReaderOrListAddsNoLineAndIsReported[37]"),
            "app.hushgram.extension.instagram.settings.ReelPostTimeSettingsTest" to listOf(
                "missingPatchHasNoReelTimeSwitches[28]", "missingPatchHasNoReelTimeSwitches[37]",
                "reelTimeAloneStillGetsReels[28]", "reelTimeAloneStillGetsReels[37]",
                "reelTimeSwitchStartsOffUnderReelsAfterTheSpeedAndHonorsPause[28]",
                "reelTimeSwitchStartsOffUnderReelsAfterTheSpeedAndHonorsPause[37]",
                "theSecondsStartOffAndWaitForTheSwitch[28]", "theSecondsStartOffAndWaitForTheSwitch[37]"),
            "app.hushgram.extension.instagram.reels.ReelSeekBarTest" to listOf(
                "offPausedAndUnreadyLeaveInstagramsAnswers[28]", "offPausedAndUnreadyLeaveInstagramsAnswers[37]",
                "aThrowingSwitchLeavesInstagramsAnswersAndIsReported[28]", "aThrowingSwitchLeavesInstagramsAnswersAndIsReported[37]",
                "rightToLeftPutsTheLabelAtTheLeftEnd[28]", "rightToLeftPutsTheLabelAtTheLeftEnd[37]",
                "twiceTheTextSizeStillFits[28]", "twiceTheTextSizeStillFits[37]",
                "aContainerWithNoRoomPutsTheWholeLabelOnTheViewAboveIt[28]",
                "aContainerWithNoRoomPutsTheWholeLabelOnTheViewAboveIt[37]",
                "aBarSetBeforeItsLayoutGetsItsLabelOnceLaidOut[28]", "aBarSetBeforeItsLayoutGetsItsLabelOnceLaidOut[37]",
                "theLabelLeavesWithItsBar[28]", "theLabelLeavesWithItsBar[37]",
                "theLabelHidesWithItsBarOrAnyViewAbove[28]", "theLabelHidesWithItsBarOrAnyViewAbove[37]",
                "aHostRecycledForAnItemWithNoBarKeepsNoLabel[28]", "aHostRecycledForAnItemWithNoBarKeepsNoLabel[37]",
                "aReplacedBarLeavesOneLabelOnItsHost[28]", "aReplacedBarLeavesOneLabelOnItsHost[37]",
                "aBarWithNoRoomKeepsOneLabelAndOneListener[28]", "aBarWithNoRoomKeepsOneLabelAndOneListener[37]",
                "anOrdinaryReelBoundAgainKeepsItsLabelUp[28]", "anOrdinaryReelBoundAgainKeepsItsLabelUp[37]",
                "twoBarsSharingAHostKeepOneLabelAcrossAMove[28]", "twoBarsSharingAHostKeepOneLabelAcrossAMove[37]",
                "aBarFurtherDownItsContainerStillCounts[28]", "aBarFurtherDownItsContainerStillCounts[37]",
                "adsAndOtherScreensGetNoLabel[28]", "adsAndOtherScreensGetNoLabel[37]"),
            "app.hushgram.extension.instagram.settings.CommentCopySettingsTest" to listOf(
                "missingPatchHasNoCommentSwitch[28]", "missingPatchHasNoCommentSwitch[37]",
                "commentsSwitchStartsOffPersistsAndHonorsPause[28]", "commentsSwitchStartsOffPersistsAndHonorsPause[37]",
                "aBuildWithoutCopyUsernameKeepsCopyWithoutTheSecondSwitch[28]", "aBuildWithoutCopyUsernameKeepsCopyWithoutTheSecondSwitch[37]",
                "aBuildCopyingUsernamesReportsNothingMissing[28]", "aBuildCopyingUsernamesReportsNothingMissing[37]"),
            "app.hushgram.extension.instagram.settings.CommentPhotoSettingsTest" to listOf(
                "missingPatchHasNoCommentPhotoSwitch[28]", "missingPatchHasNoCommentPhotoSwitch[37]",
                "commentPhotoSwitchStartsOffPersistsAndHonorsPause[28]", "commentPhotoSwitchStartsOffPersistsAndHonorsPause[37]",
                "bothCommentSwitchesShareOneCategoryAndStayIndependent[28]", "bothCommentSwitchesShareOneCategoryAndStayIndependent[37]"),
            "app.hushgram.extension.instagram.settings.FollowingListSettingsTest" to listOf(
                "missingPatchHasNoFollowingListSwitch[28]", "missingPatchHasNoFollowingListSwitch[37]",
                "followingListSwitchStartsOffPersistsAndHonorsPause[28]", "followingListSwitchStartsOffPersistsAndHonorsPause[37]",
                "orderSwitchStartsOffUnderTheMarkAndHonorsPause[28]", "orderSwitchStartsOffUnderTheMarkAndHonorsPause[37]"),
            "app.hushgram.extension.instagram.reels.ReelAutoScrollTest" to listOf(
                "anOnAnswerIsRememberedAndOutlivesInstagramsOff[28]", "anOnAnswerIsRememberedAndOutlivesInstagramsOff[37]",
                "turningItOffIsRemembered[28]", "turningItOffIsRemembered[37]",
                "turningItOnWaitsForInstagram[28]", "turningItOnWaitsForInstagram[37]",
                "aChoiceInstagramKeepsIsRememberedAtOnce[28]", "aChoiceInstagramKeepsIsRememberedAtOnce[37]",
                "aStaleSavedOnDoesNotTurnItBackOn[28]", "aStaleSavedOnDoesNotTurnItBackOn[37]",
                "theSavedPreferenceIsAnsweredButNeverRemembered[28]", "theSavedPreferenceIsAnsweredButNeverRemembered[37]",
                "nothingIsWrittenWhenTheChoiceIsUnchanged[28]", "nothingIsWrittenWhenTheChoiceIsUnchanged[37]",
                "offPausedAndUnreadyKeepInstagramsAnswer[28]", "offPausedAndUnreadyKeepInstagramsAnswer[37]",
                "aThrowingSwitchOrMemoryKeepsInstagramsAnswerAndIsReported[28]", "aThrowingSwitchOrMemoryKeepsInstagramsAnswerAndIsReported[37]",
                "moveOnBuildsTheScrollerAndAnswersOn[28]", "moveOnBuildsTheScrollerAndAnswersOn[37]",
                "moveOnNeverWritesTheRememberedChoice[28]", "moveOnNeverWritesTheRememberedChoice[37]",
                "moveOnStandsDownWhilePausedOrUnread[28]", "moveOnStandsDownWhilePausedOrUnread[37]"),
            "app.hushgram.extension.instagram.settings.ReelAutoScrollSettingsTest" to listOf(
                "missingPatchHasNoAutoScrollSwitch[28]", "missingPatchHasNoAutoScrollSwitch[37]",
                "autoScrollSwitchStartsOffPersistsAndHonorsPause[28]", "autoScrollSwitchStartsOffPersistsAndHonorsPause[37]",
                "moveOnSwitchStartsOffUnderKeepAsksForARestartAndHonorsPause[28]",
                "moveOnSwitchStartsOffUnderKeepAsksForARestartAndHonorsPause[37]"),
            "app.hushgram.extension.instagram.media.TapToPlayTest" to listOf(
                "autoScrollStartsTheReelItMovesToAndArmsIt[28]", "autoScrollStartsTheReelItMovesToAndArmsIt[37]",
                "aMoveStartsOnePlayerOnly[28]", "aMoveStartsOnePlayerOnly[37]",
                "aStartLaterThanALoadAfterTheMoveIsHeld[28]", "aStartLaterThanALoadAfterTheMoveIsHeld[37]",
                "anArmedPlayerOrNoPlayerLeavesTheMoveToTheNextReel[28]", "anArmedPlayerOrNoPlayerLeavesTheMoveToTheNextReel[37]",
                "aSwipeEndsAMoveNoStartHasUsed[28]", "aSwipeEndsAMoveNoStartHasUsed[37]",
                "theAutoScrollHookStartsTheNextReelThroughTheGate[28]", "theAutoScrollHookStartsTheNextReelThroughTheGate[37]",
                "offPausedOrNotReadyAMoveRecordsNothing[28]", "offPausedOrNotReadyAMoveRecordsNothing[37]",
                "aFailingMoveRecordsNothingAndTheReportSaysSo[28]", "aFailingMoveRecordsNothingAndTheReportSaysSo[37]"),
            "app.hushgram.extension.instagram.settings.StorySeenSettingsTest" to listOf(
                "missingPatchHasNoMarkAsSeenSwitch[28]", "missingPatchHasNoMarkAsSeenSwitch[37]",
                "markAsSeenSwitchStartsOffPersistsAndHonorsPause[28]", "markAsSeenSwitchStartsOffPersistsAndHonorsPause[37]"),
            "app.hushgram.extension.instagram.stories.StoryTimeTest" to listOf(
                "aTwelveHourPhoneGetsTheDateAndTimeWithPm[28]", "aTwelveHourPhoneGetsTheDateAndTimeWithPm[37]",
                "aTwentyFourHourPhoneGetsTheTwentyFourHourTime[28]", "aTwentyFourHourPhoneGetsTheTwentyFourHourTime[37]",
                "theLabelFollowsThePhonesLanguage[28]", "theLabelFollowsThePhonesLanguage[37]",
                "offPausedAndUnreadyKeepInstagramsLabel[28]", "offPausedAndUnreadyKeepInstagramsLabel[37]",
                "theChoiceStartsAtTheDateAndTime[28]", "theChoiceStartsAtTheDateAndTime[37]",
                "timeLeftCountsDownToADayAfterPosting[28]", "timeLeftCountsDownToADayAfterPosting[37]",
                "theHookCountsTimeLeftFromNow[28]", "theHookCountsTimeLeftFromNow[37]",
                "aStoryADayOldShowsTheDateAndTimeInsteadOfTimeLeft[28]", "aStoryADayOldShowsTheDateAndTimeInsteadOfTimeLeft[37]",
                "timePostedShowsOnlyTheTimeOfDay[28]", "timePostedShowsOnlyTheTimeOfDay[37]",
                "timePostedOnAnEarlierDayShowsTheDateToo[28]", "timePostedOnAnEarlierDayShowsTheDateToo[37]",
                "oneMinuteLeftTakesTheSingularInSpanish[28]", "oneMinuteLeftTakesTheSingularInSpanish[37]",
                "oneMinuteLeftTakesTheSingularInPortuguese[28]", "oneMinuteLeftTakesTheSingularInPortuguese[37]",
                "everyModeKeepsInstagramsLabelOffPausedAndUnready[28]", "everyModeKeepsInstagramsLabelOffPausedAndUnready[37]"),
            "app.hushgram.extension.instagram.settings.StoryTimeSettingsTest" to listOf(
                "missingPatchHasNoStoryTimeSwitch[28]", "missingPatchHasNoStoryTimeSwitch[37]",
                "storyTimeSwitchStartsOffUnderStoriesPersistsAndHonorsPause[28]", "storyTimeSwitchStartsOffUnderStoriesPersistsAndHonorsPause[37]",
                "theChoiceSitsBelowTheSwitchStartsAtTheDateAndTimeAndSaysWhatItShows[28]",
                "theChoiceSitsBelowTheSwitchStartsAtTheDateAndTimeAndSaysWhatItShows[37]"),
            "app.hushgram.extension.instagram.direct.LastActiveTest" to listOf(
                "todayGetsTheTimeOnAnyHourSetting[28]", "todayGetsTheTimeOnAnyHourSetting[37]",
                "yesterdayGetsYesterdayAndTheTime[28]", "yesterdayGetsYesterdayAndTheTime[37]",
                "earlierInTheWeekGetsTheDateAndTime[28]", "earlierInTheWeekGetsTheDateAndTime[37]",
                "aTimeSevenDaysBackOrMoreKeepsInstagramsNothing[28]", "aTimeSevenDaysBackOrMoreKeepsInstagramsNothing[37]",
                "activeNowIsLeftToInstagram[28]", "activeNowIsLeftToInstagram[37]",
                "aMissingOrImpossibleTimeKeepsInstagramsText[28]", "aMissingOrImpossibleTimeKeepsInstagramsText[37]",
                "offPausedAndUnreadyKeepInstagramsText[28]", "offPausedAndUnreadyKeepInstagramsText[37]",
                "offPausedAndUnreadyFormatNothing[28]", "offPausedAndUnreadyFormatNothing[37]",
                "theHookReadsThePhonesClock[28]", "theHookReadsThePhonesClock[37]"),
            "app.hushgram.extension.instagram.settings.LastActiveSettingsTest" to listOf(
                "missingPatchHasNoLastActiveSwitch[28]", "missingPatchHasNoLastActiveSwitch[37]",
                "lastActiveSwitchStartsOffUnderMessagesPersistsAndHonorsPause[28]", "lastActiveSwitchStartsOffUnderMessagesPersistsAndHonorsPause[37]"),
            "app.hushgram.extension.instagram.stories.StoryLoopTest" to listOf(
                "onEveryStoryLoops[28]", "onEveryStoryLoops[37]",
                "offPausedAndUnreadyKeepInstagramsAnswer[28]", "offPausedAndUnreadyKeepInstagramsAnswer[37]",
                "bothOnAStoryThatCanLoopLoops[28]", "bothOnAStoryThatCanLoopLoops[37]",
                "bothOnAStoryThatCantLoopIsStillHeld[28]", "bothOnAStoryThatCantLoopIsStillHeld[37]",
                "stopAloneHoldsEveryStory[28]", "stopAloneHoldsEveryStory[37]",
                "loopAloneLeavesStopOutOfIt[28]", "loopAloneLeavesStopOutOfIt[37]",
                "pausedAndUnreadyHoldNothing[28]", "pausedAndUnreadyHoldNothing[37]",
                "withoutTheLoopPatchStopHoldsAsBefore[28]", "withoutTheLoopPatchStopHoldsAsBefore[37]"),
            "app.hushgram.extension.instagram.settings.StoryLoopSettingsTest" to listOf(
                "missingPatchHasNoStoryLoopSwitch[28]", "missingPatchHasNoStoryLoopSwitch[37]",
                "storyLoopSwitchStartsOffUnderStoriesPersistsAndHonorsPause[28]", "storyLoopSwitchStartsOffUnderStoriesPersistsAndHonorsPause[37]"),
            "app.hushgram.extension.instagram.settings.SettingsDialogBoundaryTest" to listOf(
                "sdk28DialogKeepsLegacyBarsOutsideLargeTextContent[28]", "sdk37DialogKeepsSystemBarsOutsideLargeTextContent[37]",
                "sdk28DialogMirrorsItsLargeTextHeader[28]", "sdk37DialogMirrorsItsLargeTextHeader[37]",
                "diagnosticChooserClosesWithItsSettingsPage[28]", "diagnosticChooserClosesWithItsSettingsPage[29]", "diagnosticChooserClosesWithItsSettingsPage[37]",
                "aLateReportTapCannotOpenAChooserAfterPageTeardown[28]", "aLateReportTapCannotOpenAChooserAfterPageTeardown[29]", "aLateReportTapCannotOpenAChooserAfterPageTeardown[37]"),
            "app.hushgram.extension.instagram.settings.PauseRecoveryTest" to listOf(
                "aWorkerCommitDisablesBothRecoveryInputsAndIgnoresDuplicateTaps[28]", "aWorkerCommitDisablesBothRecoveryInputsAndIgnoresDuplicateTaps[29]", "aWorkerCommitDisablesBothRecoveryInputsAndIgnoresDuplicateTaps[37]",
                "aFailedCommitKeepsTheSavedPauseAndRestoresTheRetryControls[28]", "aFailedCommitKeepsTheSavedPauseAndRestoresTheRetryControls[29]", "aFailedCommitKeepsTheSavedPauseAndRestoresTheRetryControls[37]",
                "aFailedRollbackShowsThePauseValueThatActuallySurvived[28]", "aFailedRollbackShowsThePauseValueThatActuallySurvived[29]", "aFailedRollbackShowsThePauseValueThatActuallySurvived[37]",
                "aFullWorkerQueueLeavesPauseSavedAndBothControlsReadyToRetry[28]", "aFullWorkerQueueLeavesPauseSavedAndBothControlsReadyToRetry[29]", "aFullWorkerQueueLeavesPauseSavedAndBothControlsReadyToRetry[37]",
                "recoveryFinishesAfterTeardownWithoutUpdatingDetachedControlsOrAcceptingALateTap[28]", "recoveryFinishesAfterTeardownWithoutUpdatingDetachedControlsOrAcceptingALateTap[29]", "recoveryFinishesAfterTeardownWithoutUpdatingDetachedControlsOrAcceptingALateTap[37]"),
            "app.hushgram.extension.instagram.settings.NavigationSettingsTest" to listOf(
                "selectedGestureOpensOnceWithoutCallingHomeDeveloperHandler[28]", "selectedGestureOpensOnceWithoutCallingHomeDeveloperHandler[37]",
                "everyNativeTabCanBeChosenWithoutInventingAButton[28]", "everyNativeTabCanBeChosenWithoutInventingAButton[37]",
                "offAndUnselectedReturnTheExactNativeListener[28]", "offAndUnselectedReturnTheExactNativeListener[37]",
                "pausedListenerDelegatesWithoutChangingSavedChoice[28]", "pausedListenerDelegatesWithoutChangingSavedChoice[37]",
                "aPausedStartKeepsTheNativeHandlerAndTheNextStartBindsTheSavedGesture[28]", "aPausedStartKeepsTheNativeHandlerAndTheNextStartBindsTheSavedGesture[37]",
                "rebindUsesNewestNativeHandlerAndDoesNotStackWrappers[28]", "rebindUsesNewestNativeHandlerAndDoesNotStackWrappers[37]",
                "nullTeardownStaysNullAndNormalTapStaysNative[28]", "nullTeardownStaysNullAndNormalTapStaysNative[37]",
                "selectedTabWithNoNativeLongPressStillOpensSettings[28]", "selectedTabWithNoNativeLongPressStillOpensSettings[37]",
                "detachedHiddenAndDisabledButtonsCannotOpenSettings[28]", "detachedHiddenAndDisabledButtonsCannotOpenSettings[37]",
                "offAndUnreadyDoNotAddALongClickAction[28]", "offAndUnreadyDoNotAddALongClickAction[37]",
                "retainedListenerUsesStockWhileSettingsBecomeUnready[28]", "retainedListenerUsesStockWhileSettingsBecomeUnready[37]",
                "reelsGestureKeepsItsNativeActionUnlessReelsIsChosen[28]", "reelsGestureKeepsItsNativeActionUnlessReelsIsChosen[37]",
                "accessibilityLongClickPreservesLabelAndKeyboardFocus[28]", "accessibilityLongClickPreservesLabelAndKeyboardFocus[37]",
                "stoppedOrDestroyedOwnerCannotReceiveADeferredGesture[28]", "stoppedOrDestroyedOwnerCannotReceiveADeferredGesture[37]",
                "gestureSettingsFollowSignedOutModalAndCloseStaysClosed[28]", "gestureSettingsFollowSignedOutModalAndCloseStaysClosed[37]",
                "inactiveWrapperKeepsTheNativeHapticDecision[37]"),
            "app.hushgram.extension.instagram.settings.NavigationChoiceTest" to listOf(
                "choiceStartsOffOffersEveryNativeNameAndPersistsOneSelection[28]", "choiceStartsOffOffersEveryNativeNameAndPersistsOneSelection[37]",
                "pauseShowsTheSavedChoiceWhileTheHookAnswersOff[28]", "pauseShowsTheSavedChoiceWhileTheHookAnswersOff[37]",
                "theChooserAndSelectedSummaryUseTranslatedLabels[28]", "theChooserAndSelectedSummaryUseTranslatedLabels[37]",
                "defaultAndSelectedSettingsRowsRenderWithoutTruncatingTheirText[28]", "defaultAndSelectedSettingsRowsRenderWithoutTruncatingTheirText[37]"),
            "app.hushgram.extension.instagram.settings.SettingsEntryOpenTest" to listOf(
                "movesToAScreenInstagramOpensOverIt[28]", "movesToAScreenInstagramOpensOverIt[37]",
                "staysClosedOnceThePersonClosedIt[28]", "staysClosedOnceThePersonClosedIt[37]"),
            "app.hushgram.extension.instagram.settings.SettingsThemeWaitTest" to listOf(
                "waitsForAThemeThatCanDrawText[28]", "waitsForAThemeThatCanDrawText[37]",
                "aScreenPutBackOverAnUnthemedHostClosesAndComesBack[28]", "aScreenPutBackOverAnUnthemedHostClosesAndComesBack[37]",
                "aFailedScreenPutBackOverAnUnthemedHostClosesAndComesBack[28]", "aFailedScreenPutBackOverAnUnthemedHostClosesAndComesBack[37]"),
            "app.hushgram.extension.instagram.settings.SettingsScreenRowLayoutTest" to listOf(
                "theTitleWrapsAtTwiceTheTextSize[28]", "theTitleWrapsAtTwiceTheTextSize[37]",
                "rightToLeftPutsTheMarkOnTheRight[28]", "rightToLeftPutsTheMarkOnTheRight[37]"),
            "app.hushgram.extension.shared.settings.HushgramPauseTest" to listOf(
                "android9CountsOnlyTheHandlersMark[28]", "android11CountsCrashesNativeCrashesAndHangsButNotBeingSwipedAway[37]"),
            "app.hushgram.extension.shared.settings.preference.LogBufferManagerExportTest" to listOf(
                "android9SavesTheReportInInstagramsOwnFolder[28]", "noExitOnRecordMeansNoLastExitSection[28]",
                "theReportSaysWhyTheProcessWentAwayLastTime[37]", "repeatedExportsEachGetTheirOwnDownloadsEntry[37]",
                "reportRowAndChooserNameTheFolderThatTheWriterUses[28]", "reportRowAndChooserNameTheFolderThatTheWriterUses[29]", "reportRowAndChooserNameTheFolderThatTheWriterUses[37]"),
            "app.hushgram.extension.instagram.download.MediaSaveTest" to listOf(
                "onAndroid9ASaveWritesTheFileIntoTheFolderItself[28]",
                "onAndroid9OverlappingSavesOwnSeparateWorkFilesAndLedgerRows[28]",
                "onAndroid9ARefusedLedgerRemovesOnlyItsReservedWorkFile[28]",
                "onAndroid9ConcurrentCommitsKeepEveryCompletedFile[28]"),
            "app.hushgram.extension.instagram.download.SaveInterruptionTest" to listOf(
                "sdk28InterruptedSaveRemovesItsHiddenStorageFileBeforeNotice[28]",
                "anInaccessibleAbsentRowRetiresAfterAnExactQuery[30]", "anInaccessibleAbsentRowRetiresAfterAnExactQuery[37]",
                "anInaccessiblePublishedRowIsKeptButItsStaleLedgerRetires[30]", "anInaccessiblePublishedRowIsKeptButItsStaleLedgerRetires[37]",
                "aDeleteExceptionNeverAcknowledgesAStillPendingRow[30]", "aDeleteExceptionNeverAcknowledgesAStillPendingRow[37]",
                "aDeleteExceptionWithUnknownQueryStateKeepsTheRetryRecord[30]", "aDeleteExceptionWithUnknownQueryStateKeepsTheRetryRecord[37]"),
            "app.hushgram.extension.instagram.settings.SettingsRowAccessibilityTest" to listOf(
                "offSwitchHasAReadableRoleStateAndOneWorkingClick",
                "disabledSwitchOffersNoClickAndCannotChangeItsSavedValue",
                "anActionRunsOnceAndRetainedRowsCannotRunAfterPageTeardown",
                "disablingAnAlreadyBoundSwitchImmediatelyRemovesItsAction",
                "hiddenAndNonselectableSwitchesNeverChangeSettings",
                "aFilteredRowCannotClickTheNewItemAtItsOldPosition",
                "aRetainedSwitchCannotMutateAfterItsListLeavesTheWindow",
                "pausedSwitchesDescribeSavedChoicesAndStillOfferDeliberateChanges",
                "translatedLabelsAndDisabledExplanationsAreExposedByTheNodes",
                "rtlLargeTextRetainsTheSwitchRoleAndReadableLabels",
                "focusedRowsKeepTheirIdentityAndCurrentStateDuringRebinding",
                "aDisabledActionCannotOpenItsDialog",
                "aRefusedSwitchChangeRunsItsListenerOnceAndKeepsTheOffState",
                "anAccessibleChoiceOpensItsNativeDialogAndUpdatesTheReadableValue",
                "anAccessibleNavigationChoiceSavesAndAnnouncesItsSelectedTab",
                "missingFamiliesAndInformationalRowsOfferNoFeatureAction",
                "accessibilitySearchAndClearKeepInputFocusAndRestoreTheSameControls",
                "searchFocusHoldsBalanceAcrossRepeatedActionsAndPageTeardown",
                "searchFocusNeverReleasesAnotherOwnersTransientState",
                "disablingAccessibilityThenClearingFocusReleasesSearchHold",
                "retainedClosedSearchClearCannotAdvertiseOrPerformClick",
                "aDisabledSettingsListCannotToggleItsChildSwitch",
                "aRemovedSectionCannotStillToggleItsChildBeforeRebinding",
                "aReplacedScreenCannotAcceptItsPreviousRowBeforeRebinding",
                "searchControlsRespectDisabledAncestorsAndRejectClosedPageEdits"
            ).flatMap { listOf("$it[28]", "$it[37]") },
            "app.hushgram.extension.instagram.settings.SettingsSearchTest" to listOf(
                "clearingRestoresTheOriginalObjectsOrderAndChoices[28]", "clearingRestoresTheOriginalObjectsOrderAndChoices[37]",
                "hiddenRowsStillSynchronizeStoredChangesAndParentAvailability[28]", "hiddenRowsStillSynchronizeStoredChangesAndParentAvailability[37]",
                "noMatchIsLocalizedWhilePauseAndRecoveryStayReachable[28]", "noMatchIsLocalizedWhilePauseAndRecoveryStayReachable[37]",
                "typingAndClearUseTheInlineAccessibleControls[28]", "typingAndClearUseTheInlineAccessibleControls[37]",
                "frameworkStateDoesNotRetainTheSearchQuery[28]", "frameworkStateDoesNotRetainTheSearchQuery[37]",
                "theLiveInlineControlsFitAndMirrorAtTwiceTheTextSize[28]", "theLiveInlineControlsFitAndMirrorAtTwiceTheTextSize[37]",
                "aSaveStartedDuringFilteringKeepsOneWorkingCancelRow[28]", "aSaveStartedDuringFilteringKeepsOneWorkingCancelRow[37]",
                "aCarouselKeepsItsCancelIdentityAcrossFilteredPageChanges[28]", "aCarouselKeepsItsCancelIdentityAcrossFilteredPageChanges[37]",
                "aCompleteCarouselOutcomeSurvivesFilteringAndReopeningSettings[28]", "aCompleteCarouselOutcomeSurvivesFilteringAndReopeningSettings[37]",
                "aCancelledCarouselShowsEveryCountAndQualityWarningAtLargeText[28]", "aCancelledCarouselShowsEveryCountAndQualityWarningAtLargeText[37]"),
            "app.hushgram.extension.instagram.download.CarouselSaveTest" to listOf(
                "aMixedBatchPreservesOrderSnapshotsAndQuality[30]", "failedAndDisabledPagesHaveExactCountsAndNoRetry[30]",
                "tooManyPagesAreRejectedAndTheExactLimitIsAccepted[30]", "oneCancelStopsTheTransferAndAllRemainingPages[30]",
                "cancelBeforeCommitRemovesThePendingRowAndKeepsEarlierFiles[30]", "aBatchUsesOneSlotAndASecondWaitsItsTurn[30]",
                "aSecondDownloadAllWaitsForTheFirstAndKeepsItsOrder[30]", "aFullLineSaysSoAndTheWaitingOnesStillRun[30]",
                "currentPageDownloadAndSaveAllReadDifferentSnapshots[30]", "theSeparateMenuActionUsesItsLabelAndKeepsNativeOptionsIntact[30]",
                "exhaustedPreferenceRetirementDoesNotTurnTheBatchIntoAnInterruption[30]", "cancellationSurvivesExhaustedPreferenceRetirementToo[30]",
                "completeCountsArePublishedBeforeTheRowEndsAndRefusedStartsKeepThem[30]",
                "theSameNotificationCancelSurvivesEveryPageAndPhase[28]", "theSameNotificationCancelSurvivesEveryPageAndPhase[37]",
                "theFeedButtonGoesOnlyWhereTheMenuWouldSave[30]"),
            "app.hushgram.extension.instagram.download.SaveProgressTest" to listOf(
                "aSaveShowsItsProgressAtOnceAndCancelStopsIt[28]", "aSaveShowsItsProgressAtOnceAndCancelStopsIt[37]",
                "belowAndroid13TheCancelReceiverIsRegisteredWithNoFlag[30]", "onAndroid17TheCancelReceiverIsNotExported[37]",
                "aFinishedSaveTakesItsNotificationAwayAndLeavesNoRowPending[37]", "startingInstagramRemovesWhatAStoppedSaveLeft[37]",
                "aPendingRowSweepRetriesAfterTheGalleryThrows[37]"),
            "app.hushgram.extension.instagram.misc.InstagramSignatureTest" to listOf(
                "thisAppStillGetsInstagramsTwoCertificates[28]", "thisAppStillGetsInstagramsTwoCertificates[37]",
                "aRecordThatOnlyNamesThisAppSeedsNoSigners[28]", "aRecordThatOnlyNamesThisAppSeedsNoSigners[37]",
                "aSameKeyThreadsGetsThreadsMetaCertificate[28]", "aSameKeyThreadsGetsThreadsMetaCertificate[37]",
                "aSameKeyFacebookOrMessengerGetsFacebooksMetaCertificate[28]", "aSameKeyFacebookOrMessengerGetsFacebooksMetaCertificate[37]",
                "ownSignersAreReadFromPackageManagerWhenNotSeenYet[28]", "ownSignersAreReadFromPackageManagerWhenNotSeenYet[37]",
                "aMissingSigningInfoIsReadAgainFromPackageManager[28]", "aMissingSigningInfoIsReadAgainFromPackageManager[37]",
                "anOldSignaturesEntryDoesNotOutlastARotation[28]", "anOldSignaturesEntryDoesNotOutlastARotation[37]",
                "aMissingSigningInfoThatCantBeReadAgainGivesNoTrust[28]", "aMissingSigningInfoThatCantBeReadAgainGivesNoTrust[37]",
                "aRotatedFamilyAppIsJudgedByItsCurrentSigner[28]", "aRotatedFamilyAppIsJudgedByItsCurrentSigner[37]",
                "severalSignersHaveToMatchExactly[28]", "severalSignersHaveToMatchExactly[37]",
                "aFamilyAppWithAnotherKeyIsLeftToInstagram[28]", "aFamilyAppWithAnotherKeyIsLeftToInstagram[37]",
                "anyOtherPackageIsLeftToInstagram[28]", "anyOtherPackageIsLeftToInstagram[37]",
                "aMetaSignedBuildLeavesFamilyAppsToInstagram[28]", "aMetaSignedBuildLeavesFamilyAppsToInstagram[37]",
                "unknownOwnSignersGiveNoTrust[28]", "unknownOwnSignersGiveNoTrust[37]",
                "aThrowingSignerIsReportedAndLeftToInstagram[28]", "aThrowingSignerIsReportedAndLeftToInstagram[37]",
                "aThrowingPackageManagerIsReportedAndLeftToInstagram[28]", "aThrowingPackageManagerIsReportedAndLeftToInstagram[37]"),
            "app.hushgram.extension.instagram.misc.SameKeyProviderCallerTest" to listOf(
                "exactlyNamedFamilyCallersWithCurrentMatchingKeysAreAccepted[28]", "exactlyNamedFamilyCallersWithCurrentMatchingKeysAreAccepted[37]",
                "aColdProviderReadsItsOwnContextWithoutSettingsOrCachedSigners[28]", "aColdProviderReadsItsOwnContextWithoutSettingsOrCachedSigners[37]",
                "everyCurrentSignerMustMatchAndSigningHistoryEarnsNoTrust[28]", "everyCurrentSignerMustMatchAndSigningHistoryEarnsNoTrust[37]",
                "metaSignedBuildsKeepTheNativePolicy[28]", "metaSignedBuildsKeepTheNativePolicy[37]",
                "anotherKeyOrUnlistedPackageIsRefused[28]", "anotherKeyOrUnlistedPackageIsRefused[37]",
                "callerUidMustIdentifyOneUnambiguousNamedPackage[28]", "callerUidMustIdentifyOneUnambiguousNamedPackage[37]",
                "callerAndSelfPackageRecordsMustAgreeWithTheirUids[28]", "callerAndSelfPackageRecordsMustAgreeWithTheirUids[37]",
                "aCallerInAnotherAndroidUserIsRefused[28]", "aCallerInAnotherAndroidUserIsRefused[37]",
                "oldSignatureArraysAndUnreadableCurrentSignersEarnNoTrust[28]", "oldSignatureArraysAndUnreadableCurrentSignersEarnNoTrust[37]",
                "missingPackagesAndContextFailuresKeepTheNativeDecision[28]", "missingPackagesAndContextFailuresKeepTheNativeDecision[37]"),
            "app.hushgram.extension.instagram.download.HoldDownloadTest" to listOf(
                "aTwoFingerHoldPastTheTimeSavesOnceAndCancelsInstagramsGesture[28]", "aTwoFingerHoldPastTheTimeSavesOnceAndCancelsInstagramsGesture[37]",
                "releasedEarlyDoesNothing[28]", "releasedEarlyDoesNothing[37]",
                "oneFingerNeverTriggers[28]", "oneFingerNeverTriggers[37]",
                "aThirdFingerOrAMovePastTheTouchSlopCancels[28]", "aThirdFingerOrAMovePastTheTouchSlopCancels[37]",
                "aLateSecondFingerAFingerOffThePostOrASlidFirstFingerDoNothing[28]", "aLateSecondFingerAFingerOffThePostOrASlidFirstFingerDoNothing[37]",
                "threeFingersAndTheTimeAreTheChosenOnes[28]", "threeFingersAndTheTimeAreTheChosenOnes[37]",
                "aReelSavesWhatItsDetectorKeepsAndNeedsDownloadOnReels[28]", "aReelSavesWhatItsDetectorKeepsAndNeedsDownloadOnReels[37]",
                "offPausedOrNotReadyWatchNothing[28]", "offPausedOrNotReadyWatchNothing[37]",
                "turnedOffOrPausedTheWatcherStepsOut[28]", "turnedOffOrPausedTheWatcherStepsOut[37]",
                "underAnotherWrapperItStaysAPassThroughAndWakesAgain[28]", "underAnotherWrapperItStaysAPassThroughAndWakesAgain[37]",
                "losingTheWindowsFocusEndsAHold[28]", "losingTheWindowsFocusEndsAHold[37]",
                "aSaveThatThrowsIsCountedNotThrown[28]", "aSaveThatThrowsIsCountedNotThrown[37]",
                "aFeedVideoSavesThroughDownload[28]", "aFeedVideoSavesThroughDownload[37]",
                "aFeedCarouselSavesThePageOnScreen[28]", "aFeedCarouselSavesThePageOnScreen[37]",
                "aReelSavesThroughDownloadOnReels[28]", "aReelSavesThroughDownloadOnReels[37]",
                "nothingToSaveSaysSo[28]", "nothingToSaveSaysSo[37]"),
            "app.hushgram.extension.instagram.settings.DownloadSettingsTest" to listOf(
                "holdToDownloadSitsUnderTheDownloadButtonWithItsTwoLists[28]", "holdToDownloadSitsUnderTheDownloadButtonWithItsTwoLists[37]")
        )
        val factory = javax.xml.parsers.DocumentBuilderFactory.newInstance()
        factory.setFeature(javax.xml.XMLConstants.FEATURE_SECURE_PROCESSING, true)
        factory.setAttribute(javax.xml.XMLConstants.ACCESS_EXTERNAL_DTD, "")
        factory.setAttribute(javax.xml.XMLConstants.ACCESS_EXTERNAL_SCHEMA, "")
        for ((suiteName, names) in required) {
            val file = results.get().file("TEST-$suiteName.xml").asFile
            if (!file.isFile) throw GradleException("Missing Android boundary results: $suiteName. Run the unfiltered tests.")
            val suite = factory.newDocumentBuilder().parse(file).documentElement
            for (attribute in listOf("failures", "errors", "skipped")) {
                if (suite.getAttribute(attribute).toIntOrNull() != 0) {
                    throw GradleException("Android boundary suite $suiteName has $attribute=${suite.getAttribute(attribute)}.")
                }
            }
            val cases = suite.getElementsByTagName("testcase")
            for (name in names) {
                val matching = (0 until cases.length).map { cases.item(it) as org.w3c.dom.Element }
                    .filter { it.getAttribute("name") == name }
                if (matching.size != 1 || listOf("failure", "error", "skipped").any {
                        matching.singleOrNull()?.getElementsByTagName(it)?.length != 0
                    }) throw GradleException("Android boundary case did not pass exactly once: $suiteName.$name")
            }
        }
        logger.lifecycle("Verified Android API 28/29/37 boundary cases with the Instagram 453 target SDK (37).")
    }
}

dependencies {
    compileOnly(project(":extensions:shared:library"))
    compileOnly(libs.annotation)
    testImplementation(project(":extensions:shared:library"))
    compileOnly(libs.kotlin.stdlib)
    testImplementation(libs.kotlin.stdlib)
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18.1")
}

extension {
    name = "extensions/instagram.mpe"
}

android {
    namespace = "app.hushgram.extension.instagram"

    defaultConfig {
        // Instagram 453's arm64 builds declare minSdk 28 and the patch raises the others' 26 to
        // it, so nothing below it can run this code.
        minSdk = 28
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    // The payload runs inside Instagram. javac and Robolectric run on a modern JDK, so a call above
    // Instagram's floor is green all the way to a phone, where it throws. NewApi reads the SDK_INT
    // guards; ObsoleteSdkInt catches a guard at or below the floor.
    lint {
        checkOnly += "NewApi"
        error += "NewApi"
        checkOnly += "ObsoleteSdkInt"
        error += "ObsoleteSdkInt"
        abortOnError = true
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            // Robolectric builds a sandbox (about 35 MB of heap and 45 MB of metaspace) for each SDK,
            // graphics mode and set of shadows a test class asks for, and keeps every one until its JVM
            // ends (from SDK 35 up each loads Robolectric's native runtime, whose JNI references hold it
            // for good). In one JVM for the whole suite the heap grew with the test count: at 3877 tests
            // 1g ran out, at 10644 1536m, and at about 13800 (the 0.0.24 gate, in SettingsRelockTest) 2g.
            // A new JVM every 50 classes holds each one to what its 50 classes need (under 500 MB after a
            // full GC over the first 120 classes, where one JVM reached 620 MB and kept growing), for
            // about 10 s per new JVM. 1536m leaves room for that, and fails a run whose heap grows again.
            it.maxHeapSize = "1536m"
            it.setForkEvery(50L)
            // LicenseNoticeTest holds NOTICE against the copy generated into the payload, and
            // NOTICE is outside this module, so without this Gradle calls the task up to date
            // after NOTICE changes and the comparison never runs.
            it.inputs.file(rootProject.layout.projectDirectory.file("NOTICE"))
                .withPropertyName("licenseNotice")
                .withPathSensitivity(PathSensitivity.RELATIVE)
            // ReportProblemFormTest holds Report a problem's field ids to the bug form, which is
            // outside this module too, so a renamed field there has to rerun it.
            it.inputs.file(rootProject.layout.projectDirectory.file(".github/ISSUE_TEMPLATE/bug_report.yml"))
                .withPropertyName("bugReportForm")
                .withPathSensitivity(PathSensitivity.RELATIVE)
            // PatchStatusWiringTest reads each patch's enableStatus call from the patch sources, so
            // a patch-only change (a misspelled status name) has to rerun these tests too.
            it.inputs.dir(rootProject.layout.projectDirectory.dir("patches/src/main/kotlin"))
                .withPropertyName("patchSources")
                .withPathSensitivity(PathSensitivity.RELATIVE)
            it.jvmArgs(
                "-XX:ActiveProcessorCount=2",
                "--add-opens=java.base/java.lang=ALL-UNNAMED",
                "--add-opens=java.base/java.util=ALL-UNNAMED",
                "--add-opens=java.base/java.io=ALL-UNNAMED",
                "--add-opens=java.base/java.net=ALL-UNNAMED",
                "--add-opens=java.base/java.security=ALL-UNNAMED",
                "--add-opens=java.base/java.text=ALL-UNNAMED",
                // Robolectric's FileDescriptor interceptor reaches the fd through SharedSecrets.
                "--add-opens=java.base/jdk.internal.access=ALL-UNNAMED",
                "--add-opens=java.desktop/java.awt.font=ALL-UNNAMED",
                "--add-opens=jdk.compiler/com.sun.tools.javac.api=ALL-UNNAMED",
            )
        }
    }
}
