package com.ftpserver.core

import java.io.File
import kotlin.concurrent.thread
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    val profiles = buildProfiles(args)
    val manager = FtpServerManager(object : FtpServerManagerListener {
        override fun onLog(id: String, level: FtpLogLevel, message: String) {
            println("[$id][${level.name}] $message")
        }

        override fun onSessionsChanged(id: String, count: Int) {
            println("[$id][sessions] $count")
        }

        override fun onRunningChanged(id: String, running: Boolean, error: String?) {
            val suffix = if (error == null) "" else " error=$error"
            println("[$id][state] running=$running$suffix")
        }
    })

    manager.startAll(profiles).forEach { result ->
        if (result is StartResult.Failure) println("[${result.id}][fail] ${result.message}")
    }

    profiles.forEach { profile ->
        val config = profile.config
        println(
            "id=${profile.id} root=${config.rootDir.absolutePath} port=${config.port} " +
                "user=${config.username} pass=${config.password} anonymous=${config.allowAnonymous} " +
                "permissions=readOnly:${config.permissions.readOnly}",
        )
    }
    println("running=${manager.runningCount()}/${profiles.size}")

    thread(isDaemon = true) {
        val reader = System.`in`.bufferedReader()
        while (true) {
            val line = reader.readLine() ?: break
            when (line.trim().lowercase()) {
                "stats" -> {
                    manager.snapshot().forEach {
                        println("${it.id} port=${it.stats.port} sessions=${it.stats.activeSessions}")
                    }
                    println("aggregate=${manager.aggregate()}")
                }
                "quit" -> {
                    manager.stopAll()
                    exitProcess(0)
                }
            }
        }
    }

    Runtime.getRuntime().addShutdownHook(Thread { manager.stopAll() })
    while (true) Thread.sleep(1000)
}

private fun buildProfiles(args: Array<String>): List<ServerProfile> {
    val root = File(args.getOrElse(0) { "build/devroot" })
    val port = args.getOrNull(1)?.toIntOrNull() ?: 2121
    val third = args.getOrNull(2)
    val readOnly = third?.toBooleanStrictOrNull() ?: false
    val restFrom = if (third != null && third.toBooleanStrictOrNull() != null) 3 else 2
    val primary = profileOf("0", root, port, readOnly)
    val extra = args.drop(restFrom).mapIndexedNotNull { index, raw -> profileFrom(raw, "${index + 1}") }
    return listOf(primary) + extra
}

private fun profileFrom(raw: String, id: String): ServerProfile? {
    val parts = raw.split(':')
    if (parts.size < 2) return null
    var end = parts.size
    var readOnly = false
    if (end >= 3) {
        val flag = parts.last().toBooleanStrictOrNull()
        if (flag != null) {
            readOnly = flag
            end -= 1
        }
    }
    if (end < 2) return null
    val port = parts[end - 1].toIntOrNull() ?: return null
    end -= 1
    val path = parts.subList(0, end).joinToString(":")
    return profileOf(id, File(path), port, readOnly)
}

private fun profileOf(id: String, root: File, port: Int, readOnly: Boolean): ServerProfile {
    root.mkdirs()
    return ServerProfile(
        id = id,
        config = FtpConfig(
            rootDir = root,
            port = port,
            username = "ftp",
            password = "ftp",
            allowAnonymous = true,
            permissions = FtpPermissions.fromLegacyReadOnly(readOnly),
        ),
    )
}
