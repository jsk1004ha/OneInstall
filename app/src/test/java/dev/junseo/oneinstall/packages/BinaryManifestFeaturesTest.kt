package dev.junseo.oneinstall.packages

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

class BinaryManifestFeaturesTest {
    @Test fun featureDefaultRequiredOptionalVersionAndGlesAreRead() {
        val parsed = BinaryManifest.parse(manifest(listOf(
            Element("uses-feature", listOf(attr("name", "android.hardware.camera"))),
            Element("uses-feature", listOf(attr("name", "android.hardware.nfc"), attr("required", false))),
            Element("uses-feature", listOf(attr("name", "android.hardware.vulkan.version"), attr("version", 0x00401000))),
            Element("uses-feature", listOf(attr("glEsVersion", 0x00030002))),
        )))
        assertEquals(4, parsed.requiredFeatures.size)
        assertTrue(parsed.requiredFeatures[0].required)
        assertFalse(parsed.requiredFeatures[1].required)
        assertEquals(0x00401000, parsed.requiredFeatures[2].version)
        assertNull(parsed.requiredFeatures[3].name)
        assertEquals(0x00030002, parsed.requiredFeatures[3].glEsVersion)
    }

    @Test fun unqualifiedFalseCannotSuppressAndroidRequiredDefault() {
        val parsed = BinaryManifest.parse(manifest(listOf(Element("uses-feature", listOf(
            attr("name", "android.hardware.camera"), Attr("required", false, null),
        )))))
        assertTrue(parsed.requiredFeatures.single().required)
    }

    @Test fun hexGlesAndStringBooleansAreHandled() {
        val parsed = BinaryManifest.parse(manifest(listOf(Element("uses-feature", listOf(
            attr("glEsVersion", "0x00030000"), attr("required", "false"),
        )))))
        assertEquals(0x00030000, parsed.requiredFeatures.single().glEsVersion)
        assertFalse(parsed.requiredFeatures.single().required)
    }

    @Test fun sdkCodenamesRemainUnknownInsteadOfBecomingAndroid1() {
        val parsed = BinaryManifest.parse(manifest(listOf(Element("uses-sdk", listOf(attr("minSdkVersion", "PreviewCodename"))))))
        assertEquals("PreviewCodename", parsed.minSdkCodename)
        assertEquals("PreviewCodename", parsed.targetSdkCodename)
        val target = BinaryManifest.parse(manifest(listOf(Element("uses-sdk", listOf(
            attr("minSdkVersion", "PreviewCodename"), attr("targetSdkVersion", 36),
        )))))
        assertNull(target.targetSdkCodename)
        assertEquals(36, target.targetSdk)
    }

    @Test fun oversizedFeatureDeclarationsAndNegativeVersionsAreRejected() {
        val feature = Element("uses-feature", listOf(attr("name", "android.hardware.camera")))
        assertThrows(IOException::class.java) { BinaryManifest.parse(manifest(List(257) { feature })) }
        assertThrows(IOException::class.java) { BinaryManifest.parse(manifest(listOf(Element("uses-feature", listOf(
            attr("name", "vendor.feature"), attr("version", -1),
        ))))) }
    }

    private data class Attr(val name: String, val value: Any, val namespace: String?)
    private data class Element(val tag: String, val attrs: List<Attr>)
    private fun attr(name: String, value: Any) = Attr(name, value, "http://schemas.android.com/apk/res/android")

    /** Encodes real string pools and typed Android attributes, without requiring Android runtime APIs. */
    private fun manifest(extra: List<Element>): ByteArray {
        val elements = listOf(Element("manifest", listOf(Attr("package", "dev.example.app", null)))) + extra
        val strings = linkedSetOf<String>()
        elements.forEach { element ->
            strings += element.tag
            element.attrs.forEach { attr ->
                strings += attr.name
                attr.namespace?.let { strings += it }
                (attr.value as? String)?.let { strings += it }
            }
        }
        val list = strings.toList()
        val data = ByteArrayOutputStream()
        val offsets = list.map { value ->
            val bytes = value.toByteArray(Charsets.UTF_8)
            require(bytes.size < 128)
            val offset = data.size()
            data.write(value.length); data.write(bytes.size); data.write(bytes); data.write(0)
            offset
        }
        while (data.size() % 4 != 0) data.write(0)
        val start = 28 + list.size * 4
        val stringSize = start + data.size()
        val capacity = 8 + stringSize + elements.sumOf { 36 + it.attrs.size * 20 }
        val b = ByteBuffer.allocate(capacity).order(ByteOrder.LITTLE_ENDIAN)
        b.putShort(3); b.putShort(8); b.putInt(capacity)
        b.putShort(1); b.putShort(28); b.putInt(stringSize)
        b.putInt(list.size); b.putInt(0); b.putInt(0x100); b.putInt(start); b.putInt(0)
        offsets.forEach { b.putInt(it) }; b.put(data.toByteArray())
        elements.forEach { element ->
            b.putShort(0x0102); b.putShort(16); b.putInt(36 + element.attrs.size * 20)
            b.putInt(1); b.putInt(-1); b.putInt(-1); b.putInt(list.indexOf(element.tag))
            b.putShort(20); b.putShort(20); b.putShort(element.attrs.size.toShort())
            b.putShort(0); b.putShort(0); b.putShort(0)
            element.attrs.forEach { attr ->
                val raw = (attr.value as? String)?.let(list::indexOf) ?: -1
                b.putInt(attr.namespace?.let(list::indexOf) ?: -1); b.putInt(list.indexOf(attr.name)); b.putInt(raw)
                b.putShort(8); b.put(0)
                when (val value = attr.value) {
                    is String -> { b.put(3); b.putInt(raw) }
                    is Boolean -> { b.put(0x12); b.putInt(if (value) -1 else 0) }
                    is Int -> { b.put(0x10); b.putInt(value) }
                    else -> error("Unsupported test attribute")
                }
            }
        }
        return b.array()
    }
}
