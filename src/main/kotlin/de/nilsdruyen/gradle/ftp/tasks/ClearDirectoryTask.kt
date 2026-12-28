package de.nilsdruyen.gradle.ftp.tasks

import de.nilsdruyen.gradle.ftp.SFTPConnection
import de.nilsdruyen.gradle.ftp.ServerTarget
import de.nilsdruyen.gradle.ftp.UploadExtension
import org.gradle.api.DefaultTask
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import java.io.File

@DisableCachingByDefault
abstract class ClearDirectoryTask : DefaultTask() {

    @get:Internal
    abstract val taskExtension: Property<UploadExtension>

    @get:Input
    @get:Optional
    abstract val targetHostName: Property<String>

    @TaskAction
    fun run() {
        println("\uD83D\uDE80 Welcome bro, you're using upload plugin v0.5.1")
        val ext = taskExtension.get()
        val targets = ext.resolveTargets(targetHostName.orNull)
        executeOnTargets(targets, ext.parallel) { target ->
            clearTarget(target)
        }
    }

    private fun clearTarget(target: ServerTarget) {
        val root = File(target.sourceDir)
        if (root.exists() && root.isDirectory) {
            val connection = SFTPConnection(target.host, target.port, target.username, target.password)
            try {
                connection.with {
                    cleanTargetDirectory(this, target.targetDir)
                }
            } finally {
                connection.disconnect()
            }
        } else {
            println("\uD83D\uDD25 Source directory not exists!")
            println("sourceDir was (${target.sourceDir})")
        }
    }
}