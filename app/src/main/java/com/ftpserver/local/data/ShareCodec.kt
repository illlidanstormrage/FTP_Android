package com.ftpserver.local.data

import com.ftpserver.core.FtpPermissions
import org.json.JSONArray
import org.json.JSONObject

object ShareCodec {

    const val VERSION = 2

    fun encode(profiles: List<ShareProfile>): String {
        val array = JSONArray()
        profiles.forEach { array.put(toJson(it)) }
        return JSONObject()
            .put("version", VERSION)
            .put("profiles", array)
            .toString()
    }

    fun decode(raw: String?): List<ShareProfile>? {
        if (raw.isNullOrBlank()) return null
        return try {
            val root = JSONObject(raw)
            if (root.optInt("version", 0) != VERSION) return null
            val array = root.optJSONArray("profiles") ?: return emptyList()
            val profiles = ArrayList<ShareProfile>(array.length())
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val profile = fromJson(item) ?: continue
                profiles.add(profile)
            }
            profiles
        } catch (e: Exception) {
            null
        }
    }

    private fun toJson(profile: ShareProfile): JSONObject = JSONObject().apply {
        put("id", profile.id)
        put("name", profile.name)
        put("enabled", profile.enabled)
        put("port", profile.port)
        put("username", profile.username)
        put("password", profile.password)
        put("anonymous", profile.anonymous)
        put("rootPath", profile.rootPath)
        put("maxConnections", profile.maxConnections)
        put(
            "permissions",
            JSONObject().apply {
                put("list", profile.permissions.list)
                put("download", profile.permissions.download)
                put("upload", profile.permissions.upload)
                put("overwrite", profile.permissions.overwrite)
                put("deleteFile", profile.permissions.deleteFile)
                put("createDir", profile.permissions.createDir)
                put("deleteDir", profile.permissions.deleteDir)
                put("rename", profile.permissions.rename)
                put("setTime", profile.permissions.setTime)
            },
        )
    }

    private fun fromJson(json: JSONObject): ShareProfile? {
        val id = json.optString("id").takeIf { it.isNotBlank() } ?: return null
        return ShareProfile(
            id = id,
            name = json.optString("name"),
            enabled = json.optBoolean("enabled", true),
            port = json.optInt("port", ShareProfile.DEFAULT_PORT),
            username = json.optString("username").ifBlank { "ftp" },
            password = json.optString("password"),
            anonymous = json.optBoolean("anonymous", false),
            rootPath = json.optString("rootPath"),
            permissions = permissionsFromJson(json.optJSONObject("permissions")),
            maxConnections = json.optInt("maxConnections", ShareProfile.DEFAULT_CONNECTIONS),
        )
    }

    private fun permissionsFromJson(json: JSONObject?): FtpPermissions {
        if (json == null) return FtpPermissions.FullAccess
        return FtpPermissions(
            list = json.optBoolean("list", true),
            download = json.optBoolean("download", true),
            upload = json.optBoolean("upload", true),
            overwrite = json.optBoolean("overwrite", true),
            deleteFile = json.optBoolean("deleteFile", true),
            createDir = json.optBoolean("createDir", true),
            deleteDir = json.optBoolean("deleteDir", true),
            rename = json.optBoolean("rename", true),
            setTime = json.optBoolean("setTime", true),
        )
    }
}
