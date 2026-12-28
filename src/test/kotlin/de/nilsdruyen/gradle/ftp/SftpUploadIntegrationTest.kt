package de.nilsdruyen.gradle.ftp

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import org.apache.sshd.common.file.virtualfs.VirtualFileSystemFactory
import org.apache.sshd.server.SshServer
import org.apache.sshd.server.auth.password.PasswordAuthenticator
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider
import org.apache.sshd.sftp.server.SftpSubsystemFactory
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText

class SftpUploadIntegrationTest {

    @TempDir
    lateinit var tempDir: Path

    private lateinit var sshServer: SshServer
    private lateinit var remoteRoot: Path
    private lateinit var sourceDir: Path
    private lateinit var projectDir: Path
    private var serverPort: Int = 0

    @BeforeEach
    fun setUp() {
        remoteRoot = tempDir.resolve("remote").createDirectories()
        sourceDir = tempDir.resolve("source").createDirectories()
        projectDir = tempDir.resolve("project").createDirectories()
        val hostKeyFile = tempDir.resolve("hostkey.ser")

        sshServer = SshServer.setUpDefaultServer().apply {
            host = HOST
            port = 0
            keyPairProvider = SimpleGeneratorHostKeyProvider(hostKeyFile)
            passwordAuthenticator = PasswordAuthenticator { username, password, _ ->
                username == USERNAME && password == PASSWORD
            }
            subsystemFactories = listOf(SftpSubsystemFactory.Builder().build())
            fileSystemFactory = VirtualFileSystemFactory(remoteRoot)
            start()
        }
        serverPort = sshServer.port
    }

    @AfterEach
    fun tearDown() {
        if (::sshServer.isInitialized) {
            sshServer.stop(true)
        }
    }

    @Test
    fun `bouncy castle is not on the classpath`() {
        assertThrows(ClassNotFoundException::class.java) {
            Class.forName("org.bouncycastle.jce.provider.BouncyCastleProvider")
        }
    }

    @Test
    fun `plugin classes target java 17 bytecode`() {
        val resourcePath = UploadPlugin::class.java.name.replace('.', '/') + ".class"
        val classBytes = checkNotNull(UploadPlugin::class.java.classLoader.getResourceAsStream(resourcePath)) {
            "Could not load $resourcePath"
        }.use { it.readBytes() }

        val (magic, majorVersion) = DataInputStream(ByteArrayInputStream(classBytes)).use { input ->
            val header = input.readInt()
            input.readUnsignedShort()
            header to input.readUnsignedShort()
        }

        assertThat(magic).isEqualTo(CLASS_FILE_MAGIC)
        assertThat(majorVersion).isEqualTo(JAVA_17_MAJOR_VERSION)
    }

    @Test
    fun `kotlin dsl uploads root and nested files via sftp`() {
        val targetDir = remoteRoot.resolve("site").createDirectories()
        sourceDir.resolve("index.html").writeText("hello root")
        sourceDir.resolve("assets/js").createDirectories()
        sourceDir.resolve("assets/js/app.js").writeText("console.log('ok')")

        projectDir.resolve("settings.gradle.kts").writeText("")
        projectDir.resolve("build.gradle.kts").writeText(
            """
            import de.nilsdruyen.gradle.ftp.UploadExtension

            plugins {
                id("de.nilsdruyen.gradle-ftp-upload-plugin")
            }

            configure<UploadExtension> {
                host = "$HOST"
                port = $serverPort
                username = "$USERNAME"
                password = "$PASSWORD"
                sourceDir = "${sourceDir.toUnixPath()}"
                targetDir = "/site"
                clearDirectoryBeforeUpload = false
            }
            """.trimIndent()
        )

        val result = createRunner("uploadFilesToFtp").build()

        assertThat(result.task(":uploadFilesToFtp")!!.outcome).isEqualTo(TaskOutcome.SUCCESS)
        assertThat(targetDir.resolve("index.html").readText()).isEqualTo("hello root")
        assertThat(targetDir.resolve("assets/js/app.js").readText()).isEqualTo("console.log('ok')")
    }

    @Test
    fun `groovy dsl clears stale remote files before upload`() {
        val targetDir = remoteRoot.resolve("deploy").createDirectories()
        targetDir.resolve("stale.txt").writeText("old")
        targetDir.resolve("old-dir").createDirectories()
        targetDir.resolve("old-dir/nested.txt").writeText("old nested")

        sourceDir.resolve("fresh.txt").writeText("new content")

        projectDir.resolve("settings.gradle").writeText("")
        projectDir.resolve("build.gradle").writeText(
            """
            plugins {
                id 'de.nilsdruyen.gradle-ftp-upload-plugin'
            }

            ftpUploadExtension {
                host = "$HOST"
                port = $serverPort
                username = "$USERNAME"
                password = "$PASSWORD"
                sourceDir = "${sourceDir.toUnixPath()}"
                targetDir = "/deploy"
                clearDirectoryBeforeUpload = true
            }
            """.trimIndent()
        )

        val result = createRunner("uploadFilesToFtp").build()

        assertThat(result.task(":uploadFilesToFtp")!!.outcome).isEqualTo(TaskOutcome.SUCCESS)
        assertThat(targetDir.resolve("stale.txt").exists()).isFalse()
        assertThat(targetDir.resolve("old-dir").exists()).isFalse()
        assertThat(targetDir.resolve("fresh.txt").readText()).isEqualTo("new content")
    }

    @Test
    fun `clearTargetDirectory removes remote contents`() {
        val targetDir = remoteRoot.resolve("cleanup").createDirectories()
        targetDir.resolve("file.txt").writeText("remove me")
        targetDir.resolve("sub").createDirectories()
        targetDir.resolve("sub/deep.txt").writeText("remove me too")

        projectDir.resolve("settings.gradle.kts").writeText("")
        projectDir.resolve("build.gradle.kts").writeText(
            """
            import de.nilsdruyen.gradle.ftp.UploadExtension

            plugins {
                id("de.nilsdruyen.gradle-ftp-upload-plugin")
            }

            configure<UploadExtension> {
                host = "$HOST"
                port = $serverPort
                username = "$USERNAME"
                password = "$PASSWORD"
                sourceDir = "${sourceDir.toUnixPath()}"
                targetDir = "/cleanup"
            }
            """.trimIndent()
        )

        val result = createRunner("clearTargetDirectory").build()

        assertThat(result.task(":clearTargetDirectory")!!.outcome).isEqualTo(TaskOutcome.SUCCESS)
        assertThat(targetDir.exists()).isTrue()
        assertThat(Files.list(targetDir).use { it.count() }).isEqualTo(0L)
    }

    private fun createRunner(taskName: String): GradleRunner = GradleRunner.create()
        .withPluginClasspath()
        .withProjectDir(projectDir.toFile())
        .withTestKitDir(tempDir.resolve("testkit").createDirectories().toFile())
        .withArguments(taskName, "--warning-mode=fail")

    private fun Path.toUnixPath(): String = toAbsolutePath().toString().replace('\\', '/')

    private companion object {
        const val HOST = "127.0.0.1"
        const val USERNAME = "testuser"
        const val PASSWORD = "testpassword"
        const val CLASS_FILE_MAGIC = 0xCAFEBABE.toInt()
        const val JAVA_17_MAJOR_VERSION = 61
    }
}