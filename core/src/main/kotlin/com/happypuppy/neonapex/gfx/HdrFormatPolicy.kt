package com.happypuppy.neonapex.gfx

/**
 * Pure-Kotlin HDR color-buffer capability policy.
 *
 * Checks whether the current OpenGL ES context supports rendering into `GL_RGBA16F` color
 * attachments before attempting FBO allocation, avoiding avoidable driver errors on devices
 * lacking float/half-float render-target extensions.
 */
object HdrFormatPolicy {
    const val EXT_COLOR_BUFFER_FLOAT = "GL_EXT_color_buffer_float"
    const val EXT_COLOR_BUFFER_HALF_FLOAT = "GL_EXT_color_buffer_half_float"

    fun supportsRgba16fColorBuffer(extensions: String?, glesMajor: Int): Boolean {
        if (glesMajor < 3) return false
        if (extensions.isNullOrBlank()) return false
        var start = 0
        val len = extensions.length
        while (start < len) {
            while (start < len && extensions[start].isWhitespace()) start++
            if (start >= len) break
            var end = start
            while (end < len && !extensions[end].isWhitespace()) end++
            val tokenLen = end - start
            if (
                matchesToken(extensions, start, tokenLen, EXT_COLOR_BUFFER_FLOAT) ||
                matchesToken(extensions, start, tokenLen, EXT_COLOR_BUFFER_HALF_FLOAT)
            ) {
                return true
            }
            start = end
        }
        return false
    }

    fun parseGlesMajorVersion(versionString: String?): Int {
        if (versionString.isNullOrBlank()) return 0
        // Typical format: "OpenGL ES 3.2 v1.r38p1" or "OpenGL ES 3.0 ..."
        val match = GLES_VERSION_REGEX.find(versionString) ?: return 0
        return match.groupValues[1].toIntOrNull() ?: 0
    }

    private fun matchesToken(src: String, offset: Int, len: Int, target: String): Boolean {
        if (len != target.length) return false
        return src.regionMatches(offset, target, 0, len, ignoreCase = false)
    }

    private val GLES_VERSION_REGEX = Regex("""OpenGL ES(?:-CM)?\s+(\d+)""", RegexOption.IGNORE_CASE)
}
