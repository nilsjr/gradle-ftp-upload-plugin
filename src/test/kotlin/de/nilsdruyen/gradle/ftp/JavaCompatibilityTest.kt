package de.nilsdruyen.gradle.ftp

import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThanOrEqualTo
import assertk.assertions.isTrue
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.jar.JarFile
import kotlin.io.path.writeText

class JavaCompatibilityTest {

    @Test
    fun `all compiled plugin classes target Java 17 bytecode or lower`() {
        val codeSourceLocation = UploadPlugin::class.java.protectionDomain.codeSource.location
        val classesRoot = File(codeSourceLocation.toURI())
        val checkedClasses = mutableSetOf<String>()

        forEachPluginClass(classesRoot) { entryName, bytes ->
            assertThat(bytes.size >= MIN_CLASS_HEADER_BYTES, name = "header size for $entryName").isTrue()

            val magic = readIntBigEndian(bytes, 0)
            assertThat(magic, name = "magic header for $entryName").isEqualTo(CLASS_MAGIC)

            val majorVersion = readUnsignedShortBigEndian(bytes, 6)
            assertThat(majorVersion, name = "major class file version for $entryName")
                .isLessThanOrEqualTo(JAVA_17_MAJOR_VERSION)

            checkedClasses.add(entryName)
        }

        val missingClasses = REQUIRED_CLASSES - checkedClasses
        assertThat(missingClasses, name = "missing required plugin classes").isEmpty()
    }

    @Test
    fun `plugin executes with 0_5_0 configuration and no deprecation warnings`(@TempDir testProjectDir: Path) {
        val missingSourceDir = testProjectDir.resolve("missing-dist").toAbsolutePath().toString()
            .replace("\\", "/")
        testProjectDir.resolve("settings.gradle.kts").writeText("")
        testProjectDir.resolve("build.gradle.kts").writeText(
            """
            import de.nilsdruyen.gradle.ftp.UploadExtension

            plugins {
                id("java")
                id("de.nilsdruyen.gradle-ftp-upload-plugin")
            }

            configure<UploadExtension> {
                host = "example.com"
                port = 22
                username = "testuser"
                password = "test123"
                sourceDir = "$missingSourceDir"
                targetDir = "/folder/"
                clearDirectoryBeforeUpload = false
            }
            """.trimIndent()
        )

        val result = GradleRunner.create()
            .withPluginClasspath()
            .withProjectDir(testProjectDir.toFile())
            .withTestKitDir(Files.createTempDirectory("testkit").toFile())
            .withArguments("uploadFilesToFtp", "--warning-mode=fail")
            .build()

        assertThat(result.task(":uploadFilesToFtp")?.outcome).isEqualTo(TaskOutcome.SUCCESS)
    }

    private fun forEachPluginClass(classesRoot: File, action: (String, ByteArray) -> Unit) {
        if (classesRoot.isDirectory) {
            forEachClassInDirectory(classesRoot, action)
        } else {
            forEachClassInJar(classesRoot, action)
        }
    }

    private fun forEachClassInDirectory(classesRoot: File, action: (String, ByteArray) -> Unit) {
        classesRoot.walkTopDown()
            .filter { it.isFile && it.extension == "class" }
            .forEach { classFile ->
                val entryName = classFile.relativeTo(classesRoot).invariantSeparatorsPath
                if (entryName.startsWith(PLUGIN_PACKAGE_PREFIX)) {
                    action(entryName, classFile.readBytes())
                }
            }
    }

    private fun forEachClassInJar(jarFile: File, action: (String, ByteArray) -> Unit) {
        JarFile(jarFile).use { jar ->
            jar.entries().asSequence()
                .filter {
                    !it.isDirectory &&
                        it.name.startsWith(PLUGIN_PACKAGE_PREFIX) &&
                        it.name.endsWith(".class")
                }
                .forEach { entry ->
                    jar.getInputStream(entry).use { input ->
                        action(entry.name, input.readBytes())
                    }
                }
        }
    }

    private fun readIntBigEndian(bytes: ByteArray, offset: Int): Int {
        return ((bytes[offset].toInt() and BYTE_MASK) shl 24) or
            ((bytes[offset + 1].toInt() and BYTE_MASK) shl 16) or
            ((bytes[offset + 2].toInt() and BYTE_MASK) shl 8) or
            (bytes[offset + 3].toInt() and BYTE_MASK)
    }

    private fun readUnsignedShortBigEndian(bytes: ByteArray, offset: Int): Int {
        return ((bytes[offset].toInt() and BYTE_MASK) shl 8) or
            (bytes[offset + 1].toInt() and BYTE_MASK)
    }

    private companion object {
        private const val PLUGIN_PACKAGE_PREFIX = "de/nilsdruyen/gradle/ftp/"
        private const val CLASS_MAGIC = 0xCAFEBABE.toInt()
        private const val JAVA_17_MAJOR_VERSION = 61
        private const val MIN_CLASS_HEADER_BYTES = 8
        private const val BYTE_MASK = 0xFF

        private val REQUIRED_CLASSES = setOf(
            "de/nilsdruyen/gradle/ftp/UploadPlugin.class",
            "de/nilsdruyen/gradle/ftp/UploadExtension.class",
            "de/nilsdruyen/gradle/ftp/Constants.class",
            "de/nilsdruyen/gradle/ftp/SFTPConnection.class",
            "de/nilsdruyen/gradle/ftp/tasks/UploadTask.class",
            "de/nilsdruyen/gradle/ftp/tasks/ClearDirectoryTask.class"
        )
    }
}