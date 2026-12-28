package de.nilsdruyen.gradle.ftp

import assertk.assertThat
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import org.gradle.testfixtures.ProjectBuilder
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class BackwardsCompatibilityTest {

    @Test
    fun `public API contract and default plugin tasks match 0_5_0`() {
        assertThat(Constants.UPLOAD_EXTENSION).isEqualTo("ftpUploadExtension")
        assertThat(Constants.UPLOAD_TASK).isEqualTo("uploadFilesToFtp")
        assertThat(Constants.CLEAR_TASK).isEqualTo("clearTargetDirectory")

        val project = ProjectBuilder.builder().build()
        project.pluginManager.apply("de.nilsdruyen.gradle-ftp-upload-plugin")

        val ext = project.extensions.getByName(Constants.UPLOAD_EXTENSION) as UploadExtension
        assertThat(ext.host).isEqualTo("")
        assertThat(ext.port).isEqualTo(22)
        assertThat(ext.username).isEqualTo("")
        assertThat(ext.password).isEqualTo("")
        assertThat(ext.sourceDir).isEqualTo("")
        assertThat(ext.targetDir).isEqualTo("")
        assertThat(ext.clearDirectoryBeforeUpload).isFalse()
        assertThat(ext.parallel).isTrue()
        assertThat(ext.remoteHosts.isEmpty()).isTrue()

        val deploymentTasks = project.tasks
            .filter { it.group == "deployment" }
            .map { it.name }
        assertThat(deploymentTasks).containsExactlyInAnyOrder("uploadFilesToFtp", "clearTargetDirectory")
    }

    @Test
    fun `bouncycastle provider is not on classpath`() {
        assertThrows<ClassNotFoundException> {
            Class.forName("org.bouncycastle.jce.provider.BouncyCastleProvider")
        }
    }

    @Test
    fun `kotlin DSL 0_5_0 upload and clear succeed with warning-mode fail`(@TempDir tempDir: Path) {
        val projectDir = Files.createDirectories(tempDir.resolve("project"))
        val sourceDir = createSampleSourceDir(tempDir)
        val serverRoot = Files.createDirectories(tempDir.resolve("sftp-root"))
        val targetDir = Files.createDirectories(serverRoot.resolve("upload"))

        EmbeddedSftpServer(serverRoot, tempDir.resolve("hostkey.ser"), "user", "secret").start().use { server ->
            Files.writeString(projectDir.resolve("settings.gradle.kts"), "")
            Files.writeString(
                projectDir.resolve("build.gradle.kts"),
                """
                import de.nilsdruyen.gradle.ftp.UploadExtension

                plugins {
                    id("de.nilsdruyen.gradle-ftp-upload-plugin")
                }

                configure<UploadExtension> {
                    host = "127.0.0.1"
                    port = ${server.port}
                    username = "user"
                    password = "secret"
                    sourceDir = "${sourceDir.toAbsolutePath()}"
                    targetDir = "/upload"
                    clearDirectoryBeforeUpload = false
                }
                """.trimIndent(),
            )

            val runner = createGradleRunner(projectDir)
            val uploadResult = runner.withArguments("uploadFilesToFtp", "--warning-mode=fail").build()
            assertThat(uploadResult.task(":uploadFilesToFtp")?.outcome).isEqualTo(TaskOutcome.SUCCESS)
            assertThat(Files.readString(targetDir.resolve("index.html"))).isEqualTo("<html>hello</html>")
            assertThat(Files.readString(targetDir.resolve("assets/app.js"))).isEqualTo("console.log('ok')")

            val clearResult = runner.withArguments("clearTargetDirectory", "--warning-mode=fail").build()
            assertThat(clearResult.task(":clearTargetDirectory")?.outcome).isEqualTo(TaskOutcome.SUCCESS)
            assertThat(Files.exists(targetDir)).isTrue()
            assertThat(Files.list(targetDir).use { it.count() }).isEqualTo(0L)
        }
    }

    @Test
    fun `groovy DSL 0_5_0 space-call syntax still uploads on Gradle 9`(@TempDir tempDir: Path) {
        val projectDir = Files.createDirectories(tempDir.resolve("project"))
        val sourceDir = createSampleSourceDir(tempDir)
        val serverRoot = Files.createDirectories(tempDir.resolve("sftp-root"))
        val targetDir = Files.createDirectories(serverRoot.resolve("upload"))

        EmbeddedSftpServer(serverRoot, tempDir.resolve("hostkey.ser"), "user", "secret").start().use { server ->
            Files.writeString(projectDir.resolve("settings.gradle"), "")
            Files.writeString(
                projectDir.resolve("build.gradle"),
                """
                plugins {
                    id 'de.nilsdruyen.gradle-ftp-upload-plugin'
                }

                ftpUploadExtension {
                    host "127.0.0.1"
                    port ${server.port}
                    username "user"
                    password "secret"
                    sourceDir "${sourceDir.toAbsolutePath()}"
                    targetDir "/upload"
                    clearDirectoryBeforeUpload false
                }
                """.trimIndent(),
            )

            // Gradle 9.x deprecates Groovy space-assignment syntax, so omit --warning-mode=fail here.
            val result = createGradleRunner(projectDir)
                .withArguments("uploadFilesToFtp")
                .build()
            assertThat(result.task(":uploadFilesToFtp")?.outcome).isEqualTo(TaskOutcome.SUCCESS)
            assertThat(Files.readString(targetDir.resolve("index.html"))).isEqualTo("<html>hello</html>")
            assertThat(Files.readString(targetDir.resolve("assets/app.js"))).isEqualTo("console.log('ok')")
        }
    }

    @Test
    fun `groovy DSL 0_5_0 assignment syntax succeeds with warning-mode fail`(@TempDir tempDir: Path) {
        val projectDir = Files.createDirectories(tempDir.resolve("project"))
        val sourceDir = createSampleSourceDir(tempDir)
        val serverRoot = Files.createDirectories(tempDir.resolve("sftp-root"))
        val targetDir = Files.createDirectories(serverRoot.resolve("upload"))

        EmbeddedSftpServer(serverRoot, tempDir.resolve("hostkey.ser"), "user", "secret").start().use { server ->
            Files.writeString(projectDir.resolve("settings.gradle"), "")
            Files.writeString(
                projectDir.resolve("build.gradle"),
                """
                plugins {
                    id 'de.nilsdruyen.gradle-ftp-upload-plugin'
                }

                ftpUploadExtension {
                    host = "127.0.0.1"
                    port = ${server.port}
                    username = "user"
                    password = "secret"
                    sourceDir = "${sourceDir.toAbsolutePath()}"
                    targetDir = "/upload"
                    clearDirectoryBeforeUpload = false
                }
                """.trimIndent(),
            )

            val result = createGradleRunner(projectDir)
                .withArguments("uploadFilesToFtp", "--warning-mode=fail")
                .build()
            assertThat(result.task(":uploadFilesToFtp")?.outcome).isEqualTo(TaskOutcome.SUCCESS)
            assertThat(Files.readString(targetDir.resolve("index.html"))).isEqualTo("<html>hello</html>")
        }
    }

    @Test
    fun `clearDirectoryBeforeUpload true clears stale files in 0_5_0 style`(@TempDir tempDir: Path) {
        val projectDir = Files.createDirectories(tempDir.resolve("project"))
        val sourceDir = createSampleSourceDir(tempDir)
        val serverRoot = Files.createDirectories(tempDir.resolve("sftp-root"))
        val targetDir = Files.createDirectories(serverRoot.resolve("upload"))
        val staleFile = targetDir.resolve("stale.txt")
        Files.writeString(staleFile, "old")

        EmbeddedSftpServer(serverRoot, tempDir.resolve("hostkey.ser"), "user", "secret").start().use { server ->
            Files.writeString(projectDir.resolve("settings.gradle.kts"), "")
            Files.writeString(
                projectDir.resolve("build.gradle.kts"),
                """
                import de.nilsdruyen.gradle.ftp.UploadExtension

                plugins {
                    id("de.nilsdruyen.gradle-ftp-upload-plugin")
                }

                configure<UploadExtension> {
                    host = "127.0.0.1"
                    port = ${server.port}
                    username = "user"
                    password = "secret"
                    sourceDir = "${sourceDir.toAbsolutePath()}"
                    targetDir = "/upload"
                    clearDirectoryBeforeUpload = true
                }
                """.trimIndent(),
            )

            val result = createGradleRunner(projectDir)
                .withArguments("uploadFilesToFtp", "--warning-mode=fail")
                .build()
            assertThat(result.task(":uploadFilesToFtp")?.outcome).isEqualTo(TaskOutcome.SUCCESS)
            assertThat(Files.exists(staleFile)).isFalse()
            assertThat(Files.readString(targetDir.resolve("index.html"))).isEqualTo("<html>hello</html>")
            assertThat(Files.readString(targetDir.resolve("assets/app.js"))).isEqualTo("console.log('ok')")
        }
    }
}