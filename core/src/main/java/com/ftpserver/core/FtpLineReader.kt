package com.ftpserver.core

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

internal class FtpLineReader(private val input: InputStream) {

    private val strictUtf8 = Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)

    private val fallback: Charset = when {
        Charset.isSupported("GBK") -> Charset.forName("GBK")
        else -> Charsets.ISO_8859_1
    }

    fun readLine(): String? {
        val buffer = ByteArrayOutputStream(96)
        var byte = input.read()
        if (byte == -1) return null
        while (byte != -1) {
            if (byte == LF) return decode(buffer.toByteArray())
            if (byte != CR) {
                if (buffer.size() >= MAX_LINE) throw IOException("control line too long")
                buffer.write(byte)
            }
            byte = input.read()
        }
        return if (buffer.size() == 0) null else decode(buffer.toByteArray())
    }

    private fun decode(bytes: ByteArray): String = try {
        strictUtf8.reset()
        strictUtf8.decode(ByteBuffer.wrap(bytes)).toString()
    } catch (e: CharacterCodingException) {
        String(bytes, fallback)
    }

    private companion object {
        const val CR = 13
        const val LF = 10
        const val MAX_LINE = 8192
    }
}
