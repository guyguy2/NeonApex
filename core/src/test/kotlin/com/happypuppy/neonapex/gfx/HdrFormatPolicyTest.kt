package com.happypuppy.neonapex.gfx

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class HdrFormatPolicyTest {

    @Test
    fun requiresGles3AndSupportedColorBufferExtension() {
        assertFalse(HdrFormatPolicy.supportsRgba16fColorBuffer("GL_EXT_color_buffer_float", glesMajor = 2))
        assertFalse(HdrFormatPolicy.supportsRgba16fColorBuffer("GL_EXT_color_buffer_half_float", glesMajor = 2))
        assertFalse(HdrFormatPolicy.supportsRgba16fColorBuffer(null, glesMajor = 3))
        assertFalse(HdrFormatPolicy.supportsRgba16fColorBuffer("", glesMajor = 3))
        assertFalse(HdrFormatPolicy.supportsRgba16fColorBuffer("   \n\t  ", glesMajor = 3))

        assertTrue(HdrFormatPolicy.supportsRgba16fColorBuffer("GL_EXT_color_buffer_float", glesMajor = 3))
        assertTrue(HdrFormatPolicy.supportsRgba16fColorBuffer("GL_EXT_color_buffer_half_float", glesMajor = 3))
        assertTrue(
            HdrFormatPolicy.supportsRgba16fColorBuffer(
                "GL_OES_texture_float\nGL_EXT_color_buffer_float\tGL_EXT_debug_marker",
                glesMajor = 3,
            ),
        )
        assertTrue(
            HdrFormatPolicy.supportsRgba16fColorBuffer(
                "GL_OES_EGL_image GL_EXT_color_buffer_half_float GL_OES_vertex_array_object",
                glesMajor = 3,
            ),
        )
    }

    @Test
    fun rejectsSubstringFalsePositivesAndCaseMismatches() {
        assertFalse(HdrFormatPolicy.supportsRgba16fColorBuffer("GL_EXT_color_buffer_float_fake", glesMajor = 3))
        assertFalse(HdrFormatPolicy.supportsRgba16fColorBuffer("MY_GL_EXT_color_buffer_half_float", glesMajor = 3))
        assertFalse(HdrFormatPolicy.supportsRgba16fColorBuffer("gl_ext_color_buffer_float", glesMajor = 3))
        assertFalse(HdrFormatPolicy.supportsRgba16fColorBuffer("GL_OES_texture_half_float", glesMajor = 3))
    }

    @Test
    fun parsesGlesMajorVersionStrings() {
        assertEquals(3, HdrFormatPolicy.parseGlesMajorVersion("OpenGL ES 3.2 v1.r38p1"))
        assertEquals(3, HdrFormatPolicy.parseGlesMajorVersion("OpenGL ES 3.0 (Android Emulator)"))
        assertEquals(2, HdrFormatPolicy.parseGlesMajorVersion("OpenGL ES 2.0"))
        assertEquals(1, HdrFormatPolicy.parseGlesMajorVersion("OpenGL ES-CM 1.1"))
        assertEquals(0, HdrFormatPolicy.parseGlesMajorVersion(null))
        assertEquals(0, HdrFormatPolicy.parseGlesMajorVersion(""))
        assertEquals(0, HdrFormatPolicy.parseGlesMajorVersion("Vulkan 1.3"))
    }

    @Test
    fun policyIsPureKotlinWithNoAndroidOrGdxImports() {
        val coreRoot = listOf(
            File("src/main/kotlin"),
            File("core/src/main/kotlin"),
        ).firstOrNull { it.isDirectory }
            ?: error("Could not locate core/src/main/kotlin from ${File(".").absolutePath}")

        val file = File(coreRoot, "com/happypuppy/neonapex/gfx/HdrFormatPolicy.kt")
        val text = file.readText()
        assertFalse(text.contains("import android."))
        assertFalse(text.contains("import com.badlogic.gdx."))
        assertFalse(text.contains('\u2014'))
    }
}
