package com.ftpserver.core

import java.io.File
import kotlin.concurrent.thread
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    val root = File(args.getOrElse(0) { "build/devroot" })
    val port = args.getOrNull(1)?.toIntOrNull() ?: 2121
    val readOnly = args.getOrNull(2)?.toBoolean() ?: false
    root.mkdirs()

    val config = FtpConfig(
        rootDir = root,
        port = port,
        username = "ftp",
        password = "ftp",
        allowAnonymous = true,
        readOnly = readOnly,
    )

    val server = FtpServer(
        config,
        object : FtpServerListener {
            override fun onLog(level: FtpLogLevel, message: String) {
                println("[${level.name}] $message")
            }

            override fun onSessionCountChanged(count: Int) {
                println("[sessions] $count")
            }
        },
    )

    server.start()
    println("root=${root.absolutePath}")
    println("port=$port user=ftp pass=ftp anonymous=true readOnly=$readOnly")

    thread(isDaemon = true) {
        val reader = System.`in`.bufferedReader()
        while (true) {
            val line = reader.readLine() ?: break
            when (line.trim().lowercase()) {
                "stats" -> println(server.stats())
                "quit" -> {
                    server.stop()
                    exitProcess(0)
                }
            }
        }
    }

    Runtime.getRuntime().addShutdownHook(Thread { server.stop() })
    while (true) Thread.sleep(1000)
}
