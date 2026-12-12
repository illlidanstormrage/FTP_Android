package com.ftpserver.core

import java.io.File

class Vfs(val root: File, val readOnly: Boolean) {

    private val rootCanonical: String = runCatching { root.canonicalPath }.getOrElse { root.absolutePath }

    fun normalize(cwd: String, raw: String): String? {
        val replaced = raw.replace('\\', '/')
        if (replaced.contains('\u0000')) return null
        val base = when {
            replaced.startsWith("/") -> replaced
            cwd == "/" -> "/$replaced"
            else -> "$cwd/$replaced"
        }
        val stack = ArrayList<String>()
        for (segment in base.split('/')) {
            when {
                segment.isEmpty() || segment == "." -> Unit
                segment == ".." -> if (stack.isNotEmpty()) stack.removeAt(stack.size - 1)
                else -> stack.add(segment)
            }
        }
        return "/" + stack.joinToString("/")
    }

    fun fileOf(virtual: String): File = if (virtual == "/" || virtual.isEmpty()) root else File(root, virtual.removePrefix("/"))

    fun resolve(virtual: String): File? {
        if (!virtual.startsWith("/")) return null
        val file = fileOf(virtual)
        if (virtual == "/") return file
        val canonical = runCatching { file.canonicalPath }.getOrNull() ?: return null
        if (canonical == rootCanonical) return file
        val prefix = if (rootCanonical.endsWith(File.separator)) rootCanonical else rootCanonical + File.separator
        return if (canonical.startsWith(prefix)) file else null
    }

    fun virtualOf(file: File): String {
        val absolute = file.absolutePath.replace('\\', '/')
        val rootPath = root.absolutePath.replace('\\', '/').trimEnd('/')
        return if (absolute.length > rootPath.length) absolute.substring(rootPath.length) else "/"
    }
}
