package de.nilsdruyen.gradle.ftp

import org.apache.sshd.common.file.virtualfs.VirtualFileSystemFactory
import org.apache.sshd.server.SshServer
import org.apache.sshd.server.auth.password.PasswordAuthenticator
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider
import org.apache.sshd.sftp.server.SftpSubsystemFactory
import org.gradle.testkit.runner.GradleRunner
import java.io.Closeable
import java.io.File
import java.nio.file.Files
import java.nio.file.Path

internal class EmbeddedSftpServer(
    val rootDir: Path,
    private val hostKeyPath: Path,
    val username: String,
    val password: String,
) : Closeable {

    private val server: SshServer = SshServer.setUpDefaultServer().apply {
        host = "127.0.0.1"
        port = 0
        keyPairProvider = SimpleGeneratorHostKeyProvider(hostKeyPath)
        passwordAuthenticator = PasswordAuthenticator { user, pass, _ ->
            user == username && pass == password
        }
        subsystemFactories = listOf(SftpSubsystemFactory())
        fileSystemFactory = VirtualFileSystemFactory(rootDir.toAbsolutePath())
    }

    val port: Int
        get() = server.port

    fun start(): EmbeddedSftpServer {
        Files.createDirectories(rootDir)
        server.start()
        return this
    }

    override fun close() {
        server.stop(true)
    }
}

private val sharedTestKitDir: File by lazy {
    Files.createTempDirectory("ftp-plugin-testkit").toFile().also { dir ->
        Runtime.getRuntime().addShutdownHook(Thread { dir.deleteRecursively() })
    }
}

internal fun createGradleRunner(projectDir: Path): GradleRunner = GradleRunner.create()
    .withPluginClasspath()
    .withProjectDir(projectDir.toFile())
    .withTestKitDir(sharedTestKitDir)
    .apply {
        javaClass.classLoader.getResourceAsStream("testkit-gradle.properties")?.use { inputStream ->
            File(projectDir.toFile(), "gradle.properties").outputStream().use { outputStream ->
                inputStream.copyTo(outputStream)
            }
        }
    }

internal fun createSampleSourceDir(baseDir: Path, name: String = "source"): Path {
    val sourceDir = Files.createDirectories(baseDir.resolve(name))
    Files.writeString(sourceDir.resolve("index.html"), "<html>hello</html>")
    val nestedDir = Files.createDirectories(sourceDir.resolve("assets"))
    Files.writeString(nestedDir.resolve("app.js"), "console.log('ok')")
    return sourceDir
}