/*
 * Copyright 2026 nullfieldloop.
 *
 * Licensed under the GNU General Public License v3.0 (see LICENSE and NOTICE).
 */

package app.morphe.patches.reddit.customclients.redditisfun.misc

import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.patch.booleanOption
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.util.getReference
import app.morphe.patches.all.misc.PatchCategory
import app.morphe.patches.reddit.customclients.AppCompatibility
import app.morphe.patches.reddit.customclients.ExtensionPatches
import app.morphe.patches.reddit.customclients.morpheBytecodePatch
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import org.w3c.dom.Element

private const val HTTPS_HOOK = "Lapp/morphe/extension/redditisfun/privacy/HttpsFirstInterceptor;"
private const val MIGRATION_PROVIDER = "com.andrewshu.android.reddit.settings.migrate.SettingsMigrationProvider"

private val AD_PERMISSIONS = setOf(
    "com.google.android.gms.permission.AD_ID",
    "com.applovin.array.apphub.permission.BIND_APPHUB_SERVICE",
)

private val AD_COMPONENT_PREFIXES = listOf(
    "com.applovin.",
    "applovin.",
    "com.google.android.gms.ads.",
)

@Suppress("unused")
val securityHardeningPatch = morpheBytecodePatch(
    name = "Security hardening",
    description = "Strips ad SDK manifest entries, disables backups and exported settings migration by default, and enforces HTTPS-first.",
    extensionPatch = ExtensionPatches.RIF,
    category = PatchCategory.FEED,
    preferenceKey = "morphe_patch_security_hardening",
    defaultEnabled = true,
) {
    compatibleWith(*AppCompatibility.RedditIsFun)

    val allowBackup by booleanOption(
        key = "allow-backup",
        default = false,
        title = "Allow Android backups",
        description = "Keep android:allowBackup enabled. Disabled by default to protect local tokens and history.",
    )

    val exportSettingsMigration by booleanOption(
        key = "export-settings-migration",
        default = false,
        title = "Export settings migration provider",
        description = "Keep SettingsMigrationProvider exported for Free-to-Platinum migration. Disabled by default.",
    )

    val httpsFirst by booleanOption(
        key = "https-first",
        default = true,
        title = "HTTPS-first",
        description = "Disable cleartext HTTP in network_security_config and upgrade http:// links to https://.",
    )

    dependsOn(resourcePatch {
        execute {
            val allowBackupValue = (allowBackup ?: false).toString()
            val exportMigrationValue = (exportSettingsMigration ?: false).toString()
            val enforceHttps = httpsFirst ?: true

            document("AndroidManifest.xml").use { manifest ->
                val root = manifest.documentElement

                // 1. Strip ad SDK <uses-permission> entries.
                val permissions = root.getElementsByTagName("uses-permission")
                val permsToRemove = (0 until permissions.length)
                    .map { permissions.item(it) as Element }
                    .filter { it.getAttribute("android:name") in AD_PERMISSIONS }
                permsToRemove.forEach { it.parentNode.removeChild(it) }

                // 2. Strip AppLovin <queries>/<intent> entries.
                val actions = root.getElementsByTagName("action")
                val intentsToRemove = (0 until actions.length)
                    .map { actions.item(it) as Element }
                    .filter { it.getAttribute("android:name").startsWith("com.applovin.") }
                    .mapNotNull { it.parentNode }
                    .distinct()
                intentsToRemove.forEach { it.parentNode?.removeChild(it) }

                val application = root.getElementsByTagName("application").item(0) as Element

                // 3. Set android:allowBackup (default false).
                application.setAttribute("android:allowBackup", allowBackupValue)

                // 4. Strip ad SDK components/meta-data and configure SettingsMigrationProvider export.
                val children = application.childNodes
                val nodesToRemove = mutableListOf<Element>()
                for (i in 0 until children.length) {
                    val el = children.item(i) as? Element ?: continue
                    val name = el.getAttribute("android:name")
                    if (AD_COMPONENT_PREFIXES.any { name.startsWith(it) }) {
                        nodesToRemove += el
                    } else if (el.tagName == "provider" && name == MIGRATION_PROVIDER) {
                        el.setAttribute("android:exported", exportMigrationValue)
                    }
                }
                nodesToRemove.forEach { application.removeChild(it) }
            }

            if (enforceHttps) {
                document("res/xml/network_security_config.xml").use { nsc ->
                    val baseConfigs = nsc.getElementsByTagName("base-config")
                    for (i in 0 until baseConfigs.length) {
                        val el = baseConfigs.item(i) as Element
                        el.setAttribute("cleartextTrafficPermitted", "false")
                    }
                }
            }
        }
    })

    execute {
        if (httpsFirst != true) return@execute

        // Upgrade http:// URLs passed to WebView.loadUrl(String) / loadUrl(String, Map) to https://.
        val classes = buildList { classDefForEach(::add) }
        for (classDef in classes) {
            if (classDef.type.startsWith("Lapp/morphe/")) continue
            var mutableClass: app.morphe.patcher.util.proxy.mutableTypes.MutableClass? = null
            for (method in classDef.methods) {
                val instructions = method.implementation?.instructions ?: continue
                val targets = mutableListOf<Pair<Int, Int>>()
                instructions.forEachIndexed { index, instruction ->
                    val ref = instruction.getReference<MethodReference>() ?: return@forEachIndexed
                    if (ref.definingClass != "Landroid/webkit/WebView;" || ref.name != "loadUrl") {
                        return@forEachIndexed
                    }
                    val params = ref.parameterTypes.map(CharSequence::toString)
                    if (params != listOf("Ljava/lang/String;") &&
                        params != listOf("Ljava/lang/String;", "Ljava/util/Map;")
                    ) return@forEachIndexed
                    val fiveReg = instruction as? FiveRegisterInstruction ?: return@forEachIndexed
                    targets += index to fiveReg.registerD
                }
                if (targets.isNotEmpty()) {
                    val mc = mutableClass ?: mutableClassDefBy(classDef.type).also { mutableClass = it }
                    val mm = mc.methods.first {
                        it.name == method.name && it.parameterTypes == method.parameterTypes && it.returnType == method.returnType
                    }
                    for ((index, urlReg) in targets.asReversed()) {
                        mm.addInstruction(
                            index,
                            "move-result-object v$urlReg",
                        )
                        mm.addInstruction(
                            index,
                            "invoke-static {v$urlReg}, $HTTPS_HOOK->upgradeUrl(Ljava/lang/String;)Ljava/lang/String;",
                        )
                    }
                }
            }
        }
    }
}
