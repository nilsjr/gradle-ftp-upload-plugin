package de.nilsdruyen.gradle.ftp

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import de.nilsdruyen.gradle.ftp.tasks.executeOnTargets
import org.gradle.api.GradleException
import org.gradle.testfixtures.ProjectBuilder
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class MultiServerUploadTest {

    @Test
    fun `uploadFilesToFtp uploads to multiple servers in parallel with kotlin DSL`(@TempDir tempDir: Path) {
        val projectDir = Files.createDirectories(tempDir.resolve("project"))
        val sourceDir = createSampleSourceDir(tempDir)
        val rootA = Files.createDirectories(tempDir.resolve("rootA"))
        val rootB = Files.createDirectories(tempDir.resolve("rootB"))
        val targetA = Files.createDirectories(rootA.resolve("site"))
        val targetB = Files.createDirectories(rootB.resolve("mirror"))

        EmbeddedSftpServer(rootA, tempDir.resolve("keyA.ser"), "userA", "passA").start().use { serverA ->
            EmbeddedSftpServer(rootB, tempDir.resolve("keyB.ser"), "userB", "passB").start().use { serverB ->
                Files.writeString(projectDir.resolve("settings.gradle.kts"), "")
                Files.writeString(
                    projectDir.resolve("build.gradle.kts"),
                    """
                    import de.nilsdruyen.gradle.ftp.UploadExtension

                    plugins {
                        id("de.nilsdruyen.gradle-ftp-upload-plugin")
                    }

                    configure<UploadExtension> {
                        sourceDir = "${sourceDir.toAbsolutePath()}"
                        parallel = true
                        remoteHosts {
                            create("serverA") {
                                host = "127.0.0.1"
                                port = ${serverA.port}
                                username = "userA"
                                password = "passA"
                                targetDir = "/site"
                            }
                            create("serverB") {
                                host = "127.0.0.1"
                                port = ${serverB.port}
                                username = "userB"
                                password = "passB"
                                targetDir = "/mirror"
                            }
                        }
                    }
                    """.trimIndent(),
                )

                val result = createGradleRunner(projectDir)
                    .withArguments("uploadFilesToFtp", "--warning-mode=fail")
                    .build()
                assertThat(result.task(":uploadFilesToFtp")?.outcome).isEqualTo(TaskOutcome.SUCCESS)
                assertThat(Files.readString(targetA.resolve("index.html"))).isEqualTo("<html>hello</html>")
                assertThat(Files.readString(targetA.resolve("assets/app.js"))).isEqualTo("console.log('ok')")
                assertThat(Files.readString(targetB.resolve("index.html"))).isEqualTo("<html>hello</html>")
                assertThat(Files.readString(targetB.resolve("assets/app.js"))).isEqualTo("console.log('ok')")
            }
        }
    }

    @Test
    fun `groovy DSL multi-server upload and clear share defaults and support overrides`(@TempDir tempDir: Path) {
        val projectDir = Files.createDirectories(tempDir.resolve("project"))
        val sourceDir = createSampleSourceDir(tempDir)
        val rootA = Files.createDirectories(tempDir.resolve("rootA"))
        val rootB = Files.createDirectories(tempDir.resolve("rootB"))
        val targetA = Files.createDirectories(rootA.resolve("shared"))
        val targetB = Files.createDirectories(rootB.resolve("override"))
        Files.writeString(targetA.resolve("oldA.txt"), "staleA")
        Files.writeString(targetB.resolve("oldB.txt"), "staleB")

        EmbeddedSftpServer(rootA, tempDir.resolve("keyA.ser"), "sharedUser", "sharedPass").start().use { serverA ->
            EmbeddedSftpServer(rootB, tempDir.resolve("keyB.ser"), "otherUser", "otherPass").start().use { serverB ->
                Files.writeString(projectDir.resolve("settings.gradle"), "")
                Files.writeString(
                    projectDir.resolve("build.gradle"),
                    """
                    plugins {
                        id 'de.nilsdruyen.gradle-ftp-upload-plugin'
                    }

                    ftpUploadExtension {
                        port = ${serverA.port}
                        username = "sharedUser"
                        password = "sharedPass"
                        sourceDir = "${sourceDir.toAbsolutePath()}"
                        targetDir = "/shared"
                        clearDirectoryBeforeUpload = true
                        remoteHosts {
                            serverA {
                                host = "127.0.0.1"
                            }
                            serverB {
                                host = "127.0.0.1"
                                port = ${serverB.port}
                                username = "otherUser"
                                password = "otherPass"
                                targetDir = "/override"
                                clearDirectoryBeforeUpload = false
                            }
                        }
                    }
                    """.trimIndent(),
                )

                val runner = createGradleRunner(projectDir)
                val uploadResult = runner.withArguments("uploadFilesToFtp", "--warning-mode=fail").build()
                assertThat(uploadResult.task(":uploadFilesToFtp")?.outcome).isEqualTo(TaskOutcome.SUCCESS)
                assertThat(Files.exists(targetA.resolve("oldA.txt"))).isFalse()
                assertThat(Files.readString(targetA.resolve("index.html"))).isEqualTo("<html>hello</html>")
                assertThat(Files.exists(targetB.resolve("oldB.txt"))).isTrue()
                assertThat(Files.readString(targetB.resolve("index.html"))).isEqualTo("<html>hello</html>")

                val clearResult = runner.withArguments("clearTargetDirectory", "--warning-mode=fail").build()
                assertThat(clearResult.task(":clearTargetDirectory")?.outcome).isEqualTo(TaskOutcome.SUCCESS)
                assertThat(Files.list(targetA).use { it.count() }).isEqualTo(0L)
                assertThat(Files.list(targetB).use { it.count() }).isEqualTo(0L)
            }
        }
    }

    @Test
    fun `per-host upload and clear tasks affect only the targeted server`(@TempDir tempDir: Path) {
        val projectDir = Files.createDirectories(tempDir.resolve("project"))
        val sourceDir = createSampleSourceDir(tempDir)
        val rootA = Files.createDirectories(tempDir.resolve("rootA"))
        val rootB = Files.createDirectories(tempDir.resolve("rootB"))
        val targetA = Files.createDirectories(rootA.resolve("upload"))
        val targetB = Files.createDirectories(rootB.resolve("upload"))
        Files.writeString(targetB.resolve("keep.txt"), "untouched")

        EmbeddedSftpServer(rootA, tempDir.resolve("keyA.ser"), "user", "pass").start().use { serverA ->
            EmbeddedSftpServer(rootB, tempDir.resolve("keyB.ser"), "user", "pass").start().use { serverB ->
                Files.writeString(projectDir.resolve("settings.gradle.kts"), "")
                Files.writeString(
                    projectDir.resolve("build.gradle.kts"),
                    """
                    import de.nilsdruyen.gradle.ftp.UploadExtension

                    plugins {
                        id("de.nilsdruyen.gradle-ftp-upload-plugin")
                    }

                    configure<UploadExtension> {
                        username = "user"
                        password = "pass"
                        sourceDir = "${sourceDir.toAbsolutePath()}"
                        targetDir = "/upload"
                        remoteHosts {
                            create("eu-west-1") {
                                host = "127.0.0.1"
                                port = ${serverA.port}
                            }
                            create("serverB") {
                                host = "127.0.0.1"
                                port = ${serverB.port}
                            }
                        }
                    }
                    """.trimIndent(),
                )

                val runner = createGradleRunner(projectDir)
                val uploadResult = runner.withArguments("uploadFilesToFtpEuWest1", "--warning-mode=fail").build()
                assertThat(uploadResult.task(":uploadFilesToFtpEuWest1")?.outcome).isEqualTo(TaskOutcome.SUCCESS)
                assertThat(Files.readString(targetA.resolve("index.html"))).isEqualTo("<html>hello</html>")
                assertThat(Files.exists(targetB.resolve("index.html"))).isFalse()
                assertThat(Files.exists(targetB.resolve("keep.txt"))).isTrue()

                val clearResult = runner.withArguments("clearTargetDirectoryEuWest1", "--warning-mode=fail").build()
                assertThat(clearResult.task(":clearTargetDirectoryEuWest1")?.outcome).isEqualTo(TaskOutcome.SUCCESS)
                assertThat(Files.list(targetA).use { it.count() }).isEqualTo(0L)
                assertThat(Files.exists(targetB.resolve("keep.txt"))).isTrue()
            }
        }
    }

    @Test
    fun `mixed top-level host and remoteHosts uploads to all configured targets`(@TempDir tempDir: Path) {
        val projectDir = Files.createDirectories(tempDir.resolve("project"))
        val sourceDir = createSampleSourceDir(tempDir)
        val rootDefault = Files.createDirectories(tempDir.resolve("rootDefault"))
        val rootExtra = Files.createDirectories(tempDir.resolve("rootExtra"))
        val targetDefault = Files.createDirectories(rootDefault.resolve("upload"))
        val targetExtra = Files.createDirectories(rootExtra.resolve("upload"))

        EmbeddedSftpServer(rootDefault, tempDir.resolve("keyD.ser"), "user", "pass").start().use { serverDefault ->
            EmbeddedSftpServer(rootExtra, tempDir.resolve("keyE.ser"), "user", "pass").start().use { serverExtra ->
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
                        port = ${serverDefault.port}
                        username = "user"
                        password = "pass"
                        sourceDir = "${sourceDir.toAbsolutePath()}"
                        targetDir = "/upload"
                        remoteHosts {
                            create("extra") {
                                host = "127.0.0.1"
                                port = ${serverExtra.port}
                            }
                        }
                    }
                    """.trimIndent(),
                )

                val result = createGradleRunner(projectDir)
                    .withArguments("uploadFilesToFtp", "--warning-mode=fail")
                    .build()
                assertThat(result.task(":uploadFilesToFtp")?.outcome).isEqualTo(TaskOutcome.SUCCESS)
                assertThat(Files.readString(targetDefault.resolve("index.html"))).isEqualTo("<html>hello</html>")
                assertThat(Files.readString(targetExtra.resolve("index.html"))).isEqualTo("<html>hello</html>")
            }
        }
    }

    @Test
    fun `partial failure fails build identifying the failing server without hanging`(@TempDir tempDir: Path) {
        val projectDir = Files.createDirectories(tempDir.resolve("project"))
        val sourceDir = createSampleSourceDir(tempDir)
        val rootHealthy = Files.createDirectories(tempDir.resolve("rootHealthy"))
        val rootBroken = Files.createDirectories(tempDir.resolve("rootBroken"))
        val targetHealthy = Files.createDirectories(rootHealthy.resolve("upload"))
        Files.createDirectories(rootBroken.resolve("upload"))

        EmbeddedSftpServer(rootHealthy, tempDir.resolve("keyH.ser"), "user", "good").start().use { healthy ->
            EmbeddedSftpServer(rootBroken, tempDir.resolve("keyB.ser"), "user", "expected").start().use { broken ->
                Files.writeString(projectDir.resolve("settings.gradle.kts"), "")
                Files.writeString(
                    projectDir.resolve("build.gradle.kts"),
                    """
                    import de.nilsdruyen.gradle.ftp.UploadExtension

                    plugins {
                        id("de.nilsdruyen.gradle-ftp-upload-plugin")
                    }

                    configure<UploadExtension> {
                        username = "user"
                        sourceDir = "${sourceDir.toAbsolutePath()}"
                        targetDir = "/upload"
                        remoteHosts {
                            create("healthy") {
                                host = "127.0.0.1"
                                port = ${healthy.port}
                                password = "good"
                            }
                            create("badAuth") {
                                host = "127.0.0.1"
                                port = ${broken.port}
                                password = "wrong"
                            }
                        }
                    }
                    """.trimIndent(),
                )

                val result = createGradleRunner(projectDir)
                    .withArguments("uploadFilesToFtp", "--warning-mode=fail")
                    .buildAndFail()
                assertThat(result.output).contains("badAuth")
                assertThat(Files.readString(targetHealthy.resolve("index.html"))).isEqualTo("<html>hello</html>")
            }
        }
    }

    @Test
    fun `invalid and duplicate host task suffixes are rejected`() {
        val emptyProject = ProjectBuilder.builder().build()
        emptyProject.pluginManager.apply("de.nilsdruyen.gradle-ftp-upload-plugin")
        val emptyExt = emptyProject.extensions.getByName(Constants.UPLOAD_EXTENSION) as UploadExtension
        assertThrows<GradleException> {
            emptyExt.remoteHosts.create("---")
        }

        val dupProject = ProjectBuilder.builder().build()
        dupProject.pluginManager.apply("de.nilsdruyen.gradle-ftp-upload-plugin")
        val dupExt = dupProject.extensions.getByName(Constants.UPLOAD_EXTENSION) as UploadExtension
        dupExt.remoteHosts.create("server-a")
        assertThrows<GradleException> {
            dupExt.remoteHosts.create("serverA")
        }
    }

    @Test
    fun `executeOnTargets runs concurrently when parallel is true`() {
        val targets = listOf(target("one"), target("two"))
        val entered = CountDownLatch(2)
        val release = CountDownLatch(1)

        executeOnTargets(targets, parallel = true) {
            entered.countDown()
            assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue()
            release.countDown()
        }

        assertThat(release.await(1, TimeUnit.SECONDS)).isTrue()
    }

    @Test
    fun `executeOnTargets runs sequentially in order when parallel is false`() {
        val targets = listOf(target("first"), target("second"), target("third"))
        val order = Collections.synchronizedList(mutableListOf<String>())
        val callingThread = Thread.currentThread()

        executeOnTargets(targets, parallel = false) {
            assertThat(Thread.currentThread()).isEqualTo(callingThread)
            order.add(it.name)
        }

        assertThat(order).containsExactly("first", "second", "third")
    }

    @Test
    fun `executeOnTargets aggregates multiple failures with suppressed exceptions`() {
        val targets = listOf(target("alpha"), target("beta"), target("gamma"))

        val error = assertThrows<GradleException> {
            executeOnTargets(targets, parallel = true) { target ->
                if (target.name != "beta") {
                    error("boom-${target.name}")
                }
            }
        }

        val message = error.message.orEmpty()
        assertThat(message).contains("alpha")
        assertThat(message).contains("gamma")
        assertThat(error.cause?.message).isEqualTo("boom-alpha")
        assertThat(error.suppressed.map { it.message }).containsExactly("boom-gamma")
    }

    private fun target(name: String) = ServerTarget(
        name = name,
        host = "127.0.0.1",
        port = 22,
        username = "user",
        password = "pass",
        sourceDir = "",
        targetDir = "/upload",
        clearDirectoryBeforeUpload = false,
    )
}