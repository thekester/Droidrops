package com.readrops.app.more

import android.content.Context
import com.readrops.app.BuildConfig
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

/** Builds a CycloneDX inventory from the dependency metadata bundled with AboutLibraries. */
internal object SbomExporter {
    const val MIME_TYPE = "application/vnd.cyclonedx+json"

    fun fromAboutLibrariesJson(source: String, context: Context): String {
        val appVersion = BuildConfig.VERSION_NAME
        val timestamp = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date())
        val appPurl = "pkg:generic/${context.packageName}@${appVersion.ifBlank { "unknown" }}"
        val sourceLibraries = JSONObject(source).optJSONArray("libraries") ?: JSONArray()
        val components = JSONArray()
        val includedPurls = mutableSetOf<String>()

        for (index in 0 until sourceLibraries.length()) {
            val library = sourceLibraries.optJSONObject(index) ?: continue
            val coordinates = library.optString("uniqueId").split(':', limit = 2)
            val group = coordinates.getOrNull(0).orEmpty()
            val artifact = coordinates.getOrNull(1).orEmpty()
            val version = library.optString("artifactVersion")
            if (group.isBlank() || artifact.isBlank() || version.isBlank()) continue

            val purl = "pkg:maven/$group/$artifact@$version"
            if (!includedPurls.add(purl)) continue

            val component = JSONObject()
                .put("type", "library")
                .put("bom-ref", purl)
                .put("group", group)
                .put("name", artifact)
                .put("version", version)
                .put("purl", purl)

            library.optString("description").takeIf(String::isNotBlank)?.let {
                component.put("description", it)
            }
            library.optString("website").takeIf(String::isNotBlank)?.let { website ->
                component.put(
                    "externalReferences",
                    JSONArray().put(JSONObject().put("type", "website").put("url", website))
                )
            }

            val sourceLicenses = library.optJSONArray("licenses") ?: JSONArray()
            val licenses = JSONArray()
            for (licenseIndex in 0 until sourceLicenses.length()) {
                val licenseId = sourceLicenses.optString(licenseIndex)
                if (licenseId.isNotBlank()) {
                    licenses.put(JSONObject().put("license", JSONObject().put("id", licenseId)))
                }
            }
            if (licenses.length() > 0) component.put("licenses", licenses)
            components.put(component)
        }

        val appComponent = JSONObject()
            .put("type", "application")
            .put("bom-ref", appPurl)
            .put("name", "Droidrops")
            .put("version", appVersion)
            .put("purl", appPurl)

        return JSONObject()
            .put("bomFormat", "CycloneDX")
            .put("specVersion", "1.6")
            .put("serialNumber", "urn:uuid:${UUID.randomUUID()}")
            .put("version", 1)
            .put(
                "metadata",
                JSONObject()
                    .put("timestamp", timestamp)
                    .put("component", appComponent)
                    .put(
                        "tools",
                        JSONArray().put(
                            JSONObject()
                                .put("vendor", "Droidrops")
                                .put("name", "Droidrops bundled dependency metadata")
                                .put("version", appVersion)
                        )
                    )
            )
            .put("components", components)
            .toString(2)
    }
}
