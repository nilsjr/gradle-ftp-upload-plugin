package de.nilsdruyen.gradle.ftp.tasks

import de.nilsdruyen.gradle.ftp.SFTPConnection
import de.nilsdruyen.gradle.ftp.ServerTarget
import de.nilsdruyen.gradle.ftp.UploadExtension
import net.schmizz.sshj.sftp.SFTPClient
import net.schmizz.sshj.xfer.FileSystemFile
import org.gradle.api.DefaultTask
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import java.io.File

@DisableCachingByDefault
abstract class UploadTask : DefaultTask() {

    @get:Internal
    abstract val taskExtension: Property<UploadExtension>

    @get:Input
    @get:Optional
    abstract val targetHostName: Property<String>

    @TaskAction
    fun run() {
        println("\uD83D\uDE80 Welcome bro, you're using upload plugin v0.5.0")
        val ext = taskExtension.get()
        val targets = ext.resolveTargets(targetHostName.orNull)
        executeOnTargets(targets, ext.parallel) { target ->
            uploadToTarget(target)
        }
    }

    private fun uploadToTarget(target: ServerTarget) {
        val root = File(target.sourceDir)
        if (!root.exists() || !root.isDirectory) {
            println("\uD83D\uDD25 Source directory not exists!")
            println("sourceDir was (${target.sourceDir})")
            return
        }

        val connection = SFTPConnection(target.host, target.port, target.username, target.password)
        try {
            connection.with {
                root.listFiles()?.toList()?.let {
                    upload(it, target.targetDir, target.clearDirectoryBeforeUpload)
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    @Throws(IllegalStateException::class)
    fun SFTPClient.upload(files: List<File>, targetDirectory: String, clearDirectoryBeforeUpload: Boolean) {
        if (clearDirectoryBeforeUpload) cleanTargetDirectory(this, targetDirectory)
        upload(files, targetDirectory, this)
    }

    @Throws(IllegalStateException::class)
    private fun upload(files: List<File>, dir: String, client: SFTPClient) {
        files.forEach { file ->
            if (file.isFile) {
                println("Upload ${file.path} - ${file.name}")
                println("to $dir - ${file.name}")
                client.put(FileSystemFile(file), dir)
            } else if (file.isDirectory) {
                println("Create dir ${file.name}")
                client.mkdirs("$dir/${file.name}")
                file.listFiles()?.toList()?.let {
                    upload(it, "$dir/${file.name}", client)
                }
            }
        }
    }
}