/*
 * Forked from https://github.com/SysAdminDoc/HushPinterest at ebdf03cda1c931565a32a8120864d3d8010d8f57
 * (GmsCoreSupportPatch.kt and GoogleSignInSpoofPatch.kt), which took it from
 * https://github.com/MorpheApp/morphe-patches at e72fe6e (GPL-3.0).
 *
 * Original hard forked code:
 * https://gitlab.com/ReVanced/revanced-patches at 724e6d6
 *
 * Copyright 2026 Morphe
 * Copyright 2026 HushPinterest contributors
 * Copyright 2026 HushGram contributors
 *
 * Modified for HushGram (Instagram), 2026.
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to Morphe contributions.
 */
package app.morphe.patches.instagram.misc.gmscore

import app.morphe.patcher.StringComparisonType
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.settings.EXTENSION_ROOT
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.readOnly
import app.morphe.util.returnEarly
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21c
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction31c
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference
import org.w3c.dom.Document
import org.w3c.dom.Element

internal const val GMS_CORE_PATCH = "GmsCore support"

/** microG-RE's package, which stands in for Google Play services. */
internal const val GMS_CORE_PACKAGE = "app.revanced.android.gms"

/** The vendor prefix microG-RE answers to wherever Play services would answer to com.google. */
internal const val GMS_CORE_VENDOR = "app.revanced"
internal const val GOOGLE_VENDOR = "com.google"
internal const val PLAY_SERVICES = "com.google.android.gms"

/** Firebase Cloud Messaging's manifest names, and the ones microG-RE delivers to instead. */
internal const val GOOGLE_C2DM = "com.google.android.c2dm."
internal const val GMS_CORE_C2DM = "app.revanced.android.c2dm."

/** Instagram's own package, which microG-RE shows Google whatever the build is renamed to. */
internal const val INSTAGRAM_PACKAGE = "com.instagram.android"

/**
 * The application meta-data microG-RE reads for the package to show Google. Without it microG-RE
 * shows the running package, so a renamed copy reaches Google as a package Google has never seen
 * with Instagram's certificate.
 */
internal const val SPOOFED_PACKAGE_METADATA = "app.revanced.android.gms.SPOOFED_PACKAGE_NAME"

/** The application meta-data microG-RE reads: the SHA-1 of the certificate to show Google. */
internal const val SPOOFED_SIGNATURE_METADATA = "app.revanced.android.gms.SPOOFED_PACKAGE_SIGNATURE"

/**
 * SHA-1 of Instagram's original signing certificate, the one InstagramSignature answers as the
 * oldest in its signing history. Android hands that oldest certificate to anything reading a
 * rotated app's signatures, so it is the one Google knows Instagram's push registration by.
 */
internal const val INSTAGRAM_CERTIFICATE_SHA1 = "c56fb7d591ba6704df047fd98f535372fea00211"

/**
 * What microG-RE reads to stand in for Instagram, in the order it's written. HushPinterest also
 * writes the certificate itself for XSpoofSignatures; microG-RE never reads it, so it's left out.
 */
internal val SIGNATURE_SPOOF_METADATA: Map<String, String> = linkedMapOf(
    SPOOFED_PACKAGE_METADATA to INSTAGRAM_PACKAGE,
    SPOOFED_SIGNATURE_METADATA to INSTAGRAM_CERTIFICATE_SHA1,
)

/** Play services permissions microG-RE defines under its own vendor. Morphe's list. */
internal val GMS_PERMISSIONS = setOf(
    "com.google.android.c2dm.permission.RECEIVE",
    "com.google.android.c2dm.permission.SEND",
    "com.google.android.gms.auth.api.phone.permission.SEND",
    "com.google.android.gms.permission.AD_ID",
    "com.google.android.gms.permission.AD_ID_NOTIFICATION",
    "com.google.android.gms.permission.CAR_FUEL",
    "com.google.android.gms.permission.CAR_INFORMATION",
    "com.google.android.gms.permission.CAR_MILEAGE",
    "com.google.android.gms.permission.CAR_SPEED",
    "com.google.android.gms.permission.CAR_VENDOR_EXTENSION",
    "com.google.android.googleapps.permission.GOOGLE_AUTH",
    "com.google.android.googleapps.permission.GOOGLE_AUTH.cp",
    "com.google.android.googleapps.permission.GOOGLE_AUTH.local",
    "com.google.android.googleapps.permission.GOOGLE_AUTH.mail",
    "com.google.android.googleapps.permission.GOOGLE_AUTH.writely",
    "com.google.android.gtalkservice.permission.GTALK_SERVICE",
    "com.google.android.providers.gsf.permission.READ_GSERVICES",
)

/**
 * Play services intent actions microG-RE serves only under its own vendor. Morphe's list, and the
 * last four, which HushPinterest added for Pinterest 14.43.0 because microG-RE 7.2.2 declares them
 * only as app.revanced actions: Credential Manager's identity credentials, App set ID, the SMS
 * retriever and ads.
 */
internal val GMS_ACTIONS = setOf(
    "com.google.android.c2dm.intent.RECEIVE",
    "com.google.android.c2dm.intent.REGISTER",
    "com.google.android.c2dm.intent.UNREGISTER",
    "com.google.android.contextmanager.service.ContextManagerService.START",
    "com.google.android.gcm.intent.SEND",
    "com.google.android.gms.accounts.ACCOUNT_SERVICE",
    "com.google.android.gms.accountsettings.ACCOUNT_PREFERENCES_SETTINGS",
    "com.google.android.gms.accountsettings.action.BROWSE_SETTINGS",
    "com.google.android.gms.accountsettings.action.VIEW_SETTINGS",
    "com.google.android.gms.accountsettings.MY_ACCOUNT",
    "com.google.android.gms.accountsettings.PRIVACY_SETTINGS",
    "com.google.android.gms.accountsettings.SECURITY_SETTINGS",
    "com.google.android.gms.ads.gservice.START",
    "com.google.android.gms.ads.identifier.service.EVENT_ATTESTATION",
    "com.google.android.gms.ads.service.CACHE",
    "com.google.android.gms.ads.service.CONSENT_LOOKUP",
    "com.google.android.gms.ads.service.HTTP",
    "com.google.android.gms.analytics.service.START",
    "com.google.android.gms.appstate.service.START",
    "com.google.android.gms.appusage.service.START",
    "com.google.android.gms.asterism.service.START",
    "com.google.android.gms.audiomodem.service.AudioModemService.START",
    "com.google.android.gms.audit.service.START",
    "com.google.android.gms.auth.account.authapi.START",
    "com.google.android.gms.auth.account.authenticator.auto.service.START",
    "com.google.android.gms.auth.account.authenticator.chromeos.START",
    "com.google.android.gms.auth.account.authenticator.tv.service.START",
    "com.google.android.gms.auth.account.data.service.START",
    "com.google.android.gms.auth.api.credentials.PICKER",
    "com.google.android.gms.auth.api.credentials.service.START",
    "com.google.android.gms.auth.api.identity.service.authorization.START",
    "com.google.android.gms.auth.api.identity.service.credentialsaving.START",
    "com.google.android.gms.auth.api.identity.service.signin.START",
    "com.google.android.gms.auth.api.phone.service.InternalService.START",
    "com.google.android.gms.auth.api.signin.service.START",
    "com.google.android.gms.auth.be.appcert.AppCertService",
    "com.google.android.gms.auth.blockstore.service.START",
    "com.google.android.gms.auth.config.service.START",
    "com.google.android.gms.auth.cryptauth.cryptauthservice.START",
    "com.google.android.gms.auth.GOOGLE_SIGN_IN",
    "com.google.android.gms.auth.login.LOGIN",
    "com.google.android.gms.auth.proximity.devicesyncservice.START",
    "com.google.android.gms.auth.proximity.securechannelservice.START",
    "com.google.android.gms.auth.proximity.START",
    "com.google.android.gms.auth.service.START",
    "com.google.android.gms.backup.ACTION_BACKUP_SETTINGS",
    "com.google.android.gms.backup.G1_BACKUP",
    "com.google.android.gms.backup.G1_RESTORE",
    "com.google.android.gms.backup.GMS_MODULE_RESTORE",
    "com.google.android.gms.beacon.internal.IBleService.START",
    "com.google.android.gms.car.service.START",
    "com.google.android.gms.carrierauth.service.START",
    "com.google.android.gms.cast.firstparty.START",
    "com.google.android.gms.cast.remote_display.service.START",
    "com.google.android.gms.cast.service.BIND_CAST_DEVICE_CONTROLLER_SERVICE",
    "com.google.android.gms.cast_mirroring.service.START",
    "com.google.android.gms.checkin.BIND_TO_SERVICE",
    "com.google.android.gms.chromesync.service.START",
    "com.google.android.gms.clearcut.service.START",
    "com.google.android.gms.common.account.CHOOSE_ACCOUNT",
    "com.google.android.gms.common.download.START",
    "com.google.android.gms.common.service.START",
    "com.google.android.gms.common.telemetry.service.START",
    "com.google.android.gms.config.START",
    "com.google.android.gms.constellation.service.START",
    "com.google.android.gms.credential.manager.service.firstparty.START",
    "com.google.android.gms.deviceconnection.service.START",
    "com.google.android.gms.drive.ApiService.RESET_AFTER_BOOT",
    "com.google.android.gms.drive.ApiService.START",
    "com.google.android.gms.drive.ApiService.STOP",
    "com.google.android.gms.droidguard.service.INIT",
    "com.google.android.gms.droidguard.service.PING",
    "com.google.android.gms.droidguard.service.START",
    "com.google.android.gms.enterprise.loader.service.START",
    "com.google.android.gms.facs.cache.service.START",
    "com.google.android.gms.facs.internal.service.START",
    "com.google.android.gms.feedback.internal.IFeedbackService",
    "com.google.android.gms.fido.credentialstore.internal_service.START",
    "com.google.android.gms.fido.fido2.privileged.START",
    "com.google.android.gms.fido.fido2.regular.START",
    "com.google.android.gms.fido.fido2.zeroparty.START",
    "com.google.android.gms.fido.sourcedevice.service.START",
    "com.google.android.gms.fido.targetdevice.internal_service.START",
    "com.google.android.gms.fido.u2f.privileged.START",
    "com.google.android.gms.fido.u2f.thirdparty.START",
    "com.google.android.gms.fido.u2f.zeroparty.START",
    "com.google.android.gms.fitness.BleApi",
    "com.google.android.gms.fitness.ConfigApi",
    "com.google.android.gms.fitness.GoalsApi",
    "com.google.android.gms.fitness.GoogleFitnessService.START",
    "com.google.android.gms.fitness.HistoryApi",
    "com.google.android.gms.fitness.InternalApi",
    "com.google.android.gms.fitness.RecordingApi",
    "com.google.android.gms.fitness.SensorsApi",
    "com.google.android.gms.fitness.SessionsApi",
    "com.google.android.gms.fonts.service.START",
    "com.google.android.gms.freighter.service.START",
    "com.google.android.gms.games.internal.connect.service.START",
    "com.google.android.gms.games.PLAY_GAMES_UPGRADE",
    "com.google.android.gms.games.service.START",
    "com.google.android.gms.gass.START",
    "com.google.android.gms.gmscompliance.service.START",
    "com.google.android.gms.googlehelp.HELP",
    "com.google.android.gms.googlehelp.service.GoogleHelpService.START",
    "com.google.android.gms.growth.service.START",
    "com.google.android.gms.herrevad.services.LightweightNetworkQualityAndroidService.START",
    "com.google.android.gms.icing.INDEX_SERVICE",
    "com.google.android.gms.icing.LIGHTWEIGHT_INDEX_SERVICE",
    "com.google.android.gms.identity.service.BIND",
    "com.google.android.gms.inappreach.service.START",
    "com.google.android.gms.instantapps.START",
    "com.google.android.gms.kids.service.START",
    "com.google.android.gms.languageprofile.service.START",
    "com.google.android.gms.learning.internal.dynamitesupport.START",
    "com.google.android.gms.learning.intservice.START",
    "com.google.android.gms.learning.predictor.START",
    "com.google.android.gms.learning.trainer.START",
    "com.google.android.gms.learning.training.background.START",
    "com.google.android.gms.location.places.GeoDataApi",
    "com.google.android.gms.location.places.PlaceDetectionApi",
    "com.google.android.gms.location.places.PlacesApi",
    "com.google.android.gms.location.reporting.service.START",
    "com.google.android.gms.location.settings.LOCATION_HISTORY",
    "com.google.android.gms.location.settings.LOCATION_REPORTING_SETTINGS",
    "com.google.android.location.internal.GoogleLocationManagerService",
    "com.google.android.gms.locationsharing.api.START",
    "com.google.android.gms.locationsharingreporter.service.START",
    "com.google.android.gms.lockbox.service.START",
    "com.google.android.gms.matchstick.lighter.service.START",
    "com.google.android.gms.mdm.services.DeviceManagerApiService.START",
    "com.google.android.gms.mdm.services.START",
    "com.google.android.gms.mdns.service.START",
    "com.google.android.gms.measurement.START",
    "com.google.android.gms.nearby.bootstrap.service.NearbyBootstrapService.START",
    "com.google.android.gms.nearby.connection.service.START",
    "com.google.android.gms.nearby.fastpair.START",
    "com.google.android.gms.nearby.messages.service.NearbyMessagesService.START",
    "com.google.android.gms.nearby.sharing.service.NearbySharingService.START",
    "com.google.android.gms.nearby.sharing.START_SERVICE",
    "com.google.android.gms.notifications.service.START",
    "com.google.android.gms.ocr.service.internal.START",
    "com.google.android.gms.ocr.service.START",
    "com.google.android.gms.oss.licenses.service.START",
    "com.google.android.gms.payse.service.BIND",
    "com.google.android.gms.people.contactssync.service.START",
    "com.google.android.gms.people.service.START",
    "com.google.android.gms.phenotype.service.START",
    "com.google.android.gms.photos.autobackup.service.START",
    "com.google.android.gms.playlog.service.START",
    "com.google.android.gms.plus.service.default.INTENT",
    "com.google.android.gms.plus.service.image.INTENT",
    "com.google.android.gms.plus.service.internal.START",
    "com.google.android.gms.plus.service.START",
    "com.google.android.gms.potokens.service.START",
    "com.google.android.gms.pseudonymous.service.START",
    "com.google.android.gms.rcs.START",
    "com.google.android.gms.reminders.service.START",
    "com.google.android.gms.romanesco.MODULE_BACKUP_AGENT",
    "com.google.android.gms.romanesco.service.START",
    "com.google.android.gms.safetynet.service.START",
    "com.google.android.gms.scheduler.ACTION_PROXY_SCHEDULE",
    "com.google.android.gms.search.service.SEARCH_AUTH_START",
    "com.google.android.gms.semanticlocation.service.START_ODLH",
    "com.google.android.gms.sesame.service.BIND",
    "com.google.android.gms.settings.EXPOSURE_NOTIFICATION_SETTINGS",
    "com.google.android.gms.setup.auth.SecondDeviceAuth.START",
    "com.google.android.gms.signin.service.START",
    "com.google.android.gms.smartdevice.d2d.SourceDeviceService.START",
    "com.google.android.gms.smartdevice.d2d.TargetDeviceService.START",
    "com.google.android.gms.smartdevice.directtransfer.SourceDirectTransferService.START",
    "com.google.android.gms.smartdevice.directtransfer.TargetDirectTransferService.START",
    "com.google.android.gms.smartdevice.postsetup.PostSetupService.START",
    "com.google.android.gms.smartdevice.setup.accounts.AccountsService.START",
    "com.google.android.gms.smartdevice.wifi.START_WIFI_HELPER_SERVICE",
    "com.google.android.gms.social.location.activity.service.START",
    "com.google.android.gms.speech.service.START",
    "com.google.android.gms.statementservice.EXECUTE",
    "com.google.android.gms.stats.ACTION_UPLOAD_DROPBOX_ENTRIES",
    "com.google.android.gms.tapandpay.service.BIND",
    "com.google.android.gms.telephonyspam.service.START",
    "com.google.android.gms.testsupport.service.START",
    "com.google.android.gms.thunderbird.service.START",
    "com.google.android.gms.trustagent.BridgeApi.START",
    "com.google.android.gms.trustagent.StateApi.START",
    "com.google.android.gms.trustagent.trustlet.trustletmanagerservice.BIND",
    "com.google.android.gms.trustlet.bluetooth.service.BIND",
    "com.google.android.gms.trustlet.connectionlessble.service.BIND",
    "com.google.android.gms.trustlet.face.service.BIND",
    "com.google.android.gms.trustlet.nfc.service.BIND",
    "com.google.android.gms.trustlet.onbody.service.BIND",
    "com.google.android.gms.trustlet.place.service.BIND",
    "com.google.android.gms.trustlet.voiceunlock.service.BIND",
    "com.google.android.gms.udc.service.START",
    "com.google.android.gms.update.START_API_SERVICE",
    "com.google.android.gms.update.START_SERVICE",
    "com.google.android.gms.update.START_SINGLE_USER_API_SERVICE",
    "com.google.android.gms.update.START_TV_API_SERVICE",
    "com.google.android.gms.usagereporting.service.START",
    "com.google.android.gms.userlocation.service.START",
    "com.google.android.gms.vehicle.cabin.service.START",
    "com.google.android.gms.vehicle.climate.service.START",
    "com.google.android.gms.vehicle.info.service.START",
    "com.google.android.gms.wallet.firstparty.ACTION_PURCHASE_MANAGER",
    "com.google.android.gms.wallet.service.BIND",
    "com.google.android.gms.walletp2p.service.firstparty.BIND",
    "com.google.android.gms.walletp2p.service.zeroparty.BIND",
    "com.google.android.gms.wearable.BIND",
    "com.google.android.gms.wearable.BIND_LISTENER",
    "com.google.android.gms.wearable.DATA_CHANGED",
    "com.google.android.gms.wearable.MESSAGE_RECEIVED",
    "com.google.android.gms.wearable.NODE_CHANGED",
    "com.google.android.gsf.action.GET_GLS",
    "com.google.android.location.settings.LOCATION_REPORTING_SETTINGS",
    "com.google.android.mdd.service.START",
    "com.google.android.mdh.service.listener.START",
    "com.google.android.mdh.service.START",
    "com.google.android.mobstore.service.START",
    "com.google.iid.TOKEN_REQUEST",
    "com.google.android.gms.location.places.ui.PICK_PLACE",
    "com.google.android.gms.identitycredentials.service.START",
    "com.google.android.gms.appset.service.START",
    "com.google.android.gms.auth.api.phone.service.SmsRetrieverApiService.START",
    "com.google.android.gms.ads.service.START",
)

/** Play services content provider authorities microG-RE serves under its own vendor. Morphe's list. */
internal val GMS_AUTHORITIES = setOf(
    "com.google.android.gms.auth.accounts",
    "com.google.android.gms.chimera",
    "com.google.android.gms.fonts",
    "com.google.android.gms.phenotype",
    "com.google.android.gsf.gservices",
    "com.google.android.gsf.subscribedfeeds",
    "com.google.settings",
)

/** Each exact text the reroute rewrites, and what it becomes. */
internal val GMS_CORE_TEXTS: Map<String, String> = buildMap {
    put(GOOGLE_VENDOR, GMS_CORE_VENDOR)
    put(PLAY_SERVICES, GMS_CORE_PACKAGE)
    for (text in GMS_PERMISSIONS + GMS_ACTIONS + GMS_AUTHORITIES) put(text, GMS_CORE_VENDOR + text.removePrefix(GOOGLE_VENDOR))
}

/**
 * Texts Instagram has to name for the reroute to mean anything: Play services itself, the Google
 * account type, and the two requests Firebase Instance ID sends for a push token. A build missing
 * one has moved on, so the patch refuses rather than half reroute it.
 */
internal val GMS_CORE_REQUIRED_TEXTS = listOf(
    PLAY_SERVICES, GOOGLE_VENDOR, "com.google.android.c2dm.intent.REGISTER", "com.google.iid.TOKEN_REQUEST",
)

/**
 * What [text] becomes under microG-RE, or null when it stays. An exact name from the lists, or a
 * content:// address whose authority is one of [GMS_AUTHORITIES], followed by nothing or a path.
 */
internal fun gmsCoreText(text: String): String? {
    GMS_CORE_TEXTS[text]?.let { return it }
    if (!text.startsWith("content://")) return null
    val rest = text.removePrefix("content://")
    val authority = GMS_AUTHORITIES.firstOrNull { rest == it || rest.startsWith("$it/") } ?: return null
    return "content://" + GMS_CORE_VENDOR + authority.removePrefix(GOOGLE_VENDOR) + rest.removePrefix(authority)
}

/** One const-string to rewrite: its method, its index, the text it loads, and the text it gets. */
internal data class GmsCoreText(val method: Method, val index: Int, val from: String, val text: String)

/** Everything the patch edits, found before any edit. */
internal data class GmsCorePlan(val availability: Method, val texts: List<GmsCoreText>)

private val CONST_STRINGS = setOf(Opcode.CONST_STRING, Opcode.CONST_STRING_JUMBO)

/**
 * The classes outside the extension whose code loads a string [gmsCoreText] could rewrite. Every
 * such string starts with com.google or content://com.google, so the patcher's string index names
 * them, and a Redex pool that hands one out by number holds it as a const-string of its own, so the
 * pool's class is among them and rewriting it there rewrites it for every caller.
 */
internal fun BytecodePatchContext.gmsCoreTextHolders(): List<ClassDef> =
    (classDefByStrings(GOOGLE_VENDOR, StringComparisonType.STARTS_WITH) +
        classDefByStrings("content://$GOOGLE_VENDOR", StringComparisonType.STARTS_WITH))
        .filterNot { it.type.startsWith(EXTENSION_ROOT) }
        .distinctBy { it.type }

/**
 * Finds both edits, refusing when either isn't exactly where 457 has it:
 *
 * - Play services' availability check, the one method taking a Context and the minimum version
 *   that reads the version metadata ("MetadataValueReader") and Play services' package. It answers
 *   success, so the library stops asking whether Google's own Play services is installed and signed
 *   by Google. One of 457's four builds has it as a static method and the other three as an
 *   instance method, so the shape leaves the receiver open. None of the four dispatches on a switch
 *   or a type test in it, so it's the check alone and not methods Redex merged.
 * - Every const-string outside the extension that [gmsCoreText] rewrites. HushPinterest also
 *   rewrote static String fields, which Pinterest keeps one of; no 457 build keeps one, and the
 *   fixture tests say so for every build.
 */
internal fun BytecodePatchContext.resolveGmsCore(): GmsCorePlan {
    val availability = classesLoadingString("MetadataValueReader").flatMap { owner ->
        owner.methods.filter { it.returnType == "I" && it.parameterTypes.map(CharSequence::toString) == listOf(CONTEXT, "I") }
            .map(Method::readOnly)
            .filter { method ->
                loadsString(method, "MetadataValueReader") && loadsString(method, "This should never happen.") &&
                    loadsString(method, PLAY_SERVICES)
            }
    }
    shape(availability.size == 1, "Play services' availability check has ${availability.size} matches")

    val texts = gmsCoreTextHolders().flatMap { owner ->
        owner.methods.flatMap { method ->
            method.readOnly().implementation?.instructions?.toList().orEmpty().withIndex().mapNotNull { (index, instruction) ->
                if (instruction.opcode !in CONST_STRINGS) return@mapNotNull null
                val from = (instruction as ReferenceInstruction).stringOf() ?: return@mapNotNull null
                gmsCoreText(from)?.let { GmsCoreText(method, index, from, it) }
            }
        }
    }
    val rewritten = texts.mapTo(HashSet()) { it.from }
    GMS_CORE_REQUIRED_TEXTS.firstOrNull { it !in rewritten }?.let { shape(false, "Instagram no longer names $it") }
    return GmsCorePlan(availability.single(), texts)
}

/**
 * Rewrites every planned text in place, then answers the availability check. Each text is replaced
 * by a const-string of the same register and width, so nothing that jumps to it moves, and every
 * site is checked to load what the plan read before the first one changes.
 */
internal fun BytecodePatchContext.applyGmsCore(plan: GmsCorePlan) {
    val sites = plan.texts.groupBy { it.method.definingClass }.flatMap { (type, held) ->
        val owner = mutableClassDefBy(type)
        held.map { site ->
            val method = owner.methods.single { it.same(site.method) }
            val loaded = method.implementation!!.instructions.elementAtOrNull(site.index)
            shape(loaded != null && loaded.opcode in CONST_STRINGS && (loaded as ReferenceInstruction).stringOf() == site.from,
                "${site.method.definingClass}->${site.method.name} no longer loads ${site.from} at ${site.index}")
            Triple(method, site, loaded as OneRegisterInstruction)
        }
    }
    for ((method, site, loaded) in sites) {
        val reference = ImmutableStringReference(site.text)
        method.replaceInstruction(site.index, when (loaded.opcode) {
            Opcode.CONST_STRING -> BuilderInstruction21c(Opcode.CONST_STRING, loaded.registerA, reference)
            else -> BuilderInstruction31c(Opcode.CONST_STRING_JUMBO, loaded.registerA, reference)
        })
    }
    mutableClassDefBy(plan.availability.definingClass).methods.single { it.same(plan.availability) }.returnEarly(0)
}

/**
 * Sends Firebase Cloud Messaging's manifest names to microG-RE and names Instagram to it: the
 * receive permission Instagram asks for, the send permission its Firebase receiver demands of a
 * sender, and the receive action that receiver listens for. microG-RE's package joins the first
 * query block, which a manifest without one gets, so Instagram can see it on Android 11 and later,
 * and the application gets the package and certificate microG-RE shows Google in its place. Those
 * stay Instagram's whatever the build is renamed to: Install next to Instagram moves the package,
 * permissions and authorities, never a meta-data value.
 *
 * Everything is checked before the first edit: a manifest with no c2dm name, one already naming
 * microG-RE or one already carrying either meta-data refuses unchanged.
 */
internal fun rerouteManifestToGmsCore(document: Document) {
    val manifest = document.documentElement
    val elements = mutableListOf<Element>()
    fun walk(element: Element) {
        elements += element
        val children = element.childNodes
        for (index in 0 until children.length) (children.item(index) as? Element)?.let(::walk)
    }
    walk(manifest)
    fun Element.attributeList() = (0 until attributes.length).map { attributes.item(it) }
    val renamed = elements.flatMap { element -> element.attributeList().filter { it.nodeValue.startsWith(GOOGLE_C2DM) } }
    val requested = elements.any {
        it.tagName == "uses-permission" && it.getAttribute("android:name") == "com.google.android.c2dm.permission.RECEIVE"
    }
    if (!requested) refuse("AndroidManifest.xml doesn't ask for Firebase Cloud Messaging's receive permission")
    elements.flatMap { it.attributeList() }
        .firstOrNull { it.nodeValue.startsWith(GMS_CORE_C2DM) || (it.nodeName == "android:name" && it.nodeValue == GMS_CORE_PACKAGE) }
        ?.let { refuse("AndroidManifest.xml already names ${it.nodeValue}") }
    val application = elements.singleOrNull { it.tagName == "application" && it.parentNode === manifest }
        ?: refuse("AndroidManifest.xml has no single application element")
    val declared = elements.filter { it.tagName == "meta-data" && it.parentNode === application }.map { it.getAttribute("android:name") }
    SIGNATURE_SPOOF_METADATA.keys.firstOrNull { it in declared }?.let { refuse("AndroidManifest.xml already declares $it") }

    renamed.forEach { it.nodeValue = GMS_CORE_C2DM + it.nodeValue.removePrefix(GOOGLE_C2DM) }
    val queries = elements.firstOrNull { it.tagName == "queries" && it.parentNode === manifest }
        ?: document.createElement("queries").also { manifest.insertBefore(it, application) }
    queries.appendChild(document.createElement("package").apply { setAttribute("android:name", GMS_CORE_PACKAGE) })
    for ((name, value) in SIGNATURE_SPOOF_METADATA) {
        application.appendChild(document.createElement("meta-data").apply {
            setAttribute("android:name", name)
            setAttribute("android:value", value)
        })
    }
}

/** Checks the status flag and every bytecode edit first, so nothing refuses after the manifest changed. */
internal val gmsCorePreflightPatch = bytecodePatch {
    dependsOn(settingsPatch, instagramExtensionPatch)
    execute {
        requireStatusMethod("gmsCoreSupport")
        resolveGmsCore()
    }
}

/**
 * A resource patch, so Manager decodes and rebuilds Instagram's resources to edit the manifest, the
 * way Remove the advertising ID does.
 */
internal val gmsCoreManifestPatch = resourcePatch {
    dependsOn(gmsCorePreflightPatch)
    execute { document("AndroidManifest.xml").use(::rerouteManifestToGmsCore) }
}

/**
 * Sends Instagram's requests to Google Play services to microG-RE (ReVanced GmsCore) instead, for
 * a phone that has microG-RE and not Play services (#748).
 *
 * Port of HushPinterest's patch, which forked Morphe's. Its Google sign-in half is left out: it
 * hooks androidx Credential Manager's provider choice, a static method taking its own class and the
 * request, and the sign-in failure listener, a static method of HiddenActivity. Instagram 457's
 * Redex has the choice as an instance method beside a static one taking only its class, and the
 * failure listener as an instance method of a plain class, so neither shape is there to hook.
 * Without them Instagram's Google sign-in keeps its own route, and the texts it names still go to
 * microG-RE with the rest.
 */
@Suppress("unused")
val gmsCoreSupportPatch = bytecodePatch(
    name = "GmsCore support",
    description = "For a phone that runs microG-RE in place of Google Play services. Instagram asks microG-RE for " +
        "push notifications and everything else it wanted from Play services, so pick it only if microG-RE is " +
        "installed. It isn't selected by default and works as soon as you patch it in, with no switch.",
    default = false,
) {
    category("Updates")
    dependsOn(settingsPatch, instagramExtensionPatch, gmsCoreManifestPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        // Found again rather than carried over: patches that ran since may have edited these classes.
        applyGmsCore(resolveGmsCore())
        enableStatus("gmsCoreSupport")
    }
}

private const val CONTEXT = "Landroid/content/Context;"

private fun ReferenceInstruction.stringOf(): String? = (reference as? StringReference)?.string

private fun Method.same(other: Method) = definingClass == other.definingClass && name == other.name &&
    returnType == other.returnType && parameterTypes.map(CharSequence::toString) == other.parameterTypes.map(CharSequence::toString)

private fun refuse(why: String): Nothing = throw PatchException("$GMS_CORE_PATCH: $why")

private fun shape(valid: Boolean, reason: String) {
    if (!valid) throw PatchException("$GMS_CORE_PATCH: $reason; refuses before any edit")
}
