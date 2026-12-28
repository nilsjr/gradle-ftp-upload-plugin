package de.nilsdruyen.gradle.ftp

import de.nilsdruyen.gradle.ftp.tasks.ClearDirectoryTask
import de.nilsdruyen.gradle.ftp.tasks.UploadTask
import org.gradle.api.GradleException
import org.gradle.api.Plugin
import org.gradle.api.Project

@Suppress("UNUSED")
class UploadPlugin : Plugin<Project> {

    override fun apply(target: Project) {
        val extension = target.extensions.create(Constants.UPLOAD_EXTENSION, UploadExtension::class.java)

        with(target) {
            tasks.register(Constants.UPLOAD_TASK, UploadTask::class.java) { task ->
                configureUploadTask(task, extension)
            }
            tasks.register(Constants.CLEAR_TASK, ClearDirectoryTask::class.java) { task ->
                configureClearTask(task, extension)
            }

            val seenSuffixes = mutableMapOf<String, String>()
            extension.remoteHosts.all { remoteHost ->
                val suffix = hostTaskSuffix(remoteHost.name)
                val existingHost = seenSuffixes.putIfAbsent(suffix, remoteHost.name)
                if (existingHost != null) {
                    throw GradleException(
                        "Remote host '${remoteHost.name}' produces duplicate task suffix '$suffix' " +
                            "(conflicts with '$existingHost').",
                    )
                }

                tasks.register("${Constants.UPLOAD_TASK}$suffix", UploadTask::class.java) { task ->
                    configureUploadTask(task, extension, remoteHost.name)
                }
                tasks.register("${Constants.CLEAR_TASK}$suffix", ClearDirectoryTask::class.java) { task ->
                    configureClearTask(task, extension, remoteHost.name)
                }
            }
        }
    }

    private fun configureUploadTask(task: UploadTask, extension: UploadExtension, hostName: String? = null) {
        with(task) {
            group = DEPLOYMENT_GROUP
            description = if (hostName == null) {
                "Upload files to ftp server"
            } else {
                "Upload files to ftp server '$hostName'"
            }
            taskExtension.set(extension)
            hostName?.let { targetHostName.set(it) }
        }
    }

    private fun configureClearTask(task: ClearDirectoryTask, extension: UploadExtension, hostName: String? = null) {
        with(task) {
            group = DEPLOYMENT_GROUP
            description = if (hostName == null) {
                "Clear target directory on ftp server"
            } else {
                "Clear target directory on ftp server '$hostName'"
            }
            taskExtension.set(extension)
            hostName?.let { targetHostName.set(it) }
        }
    }

    private fun hostTaskSuffix(name: String): String {
        val suffix = name
            .split(NON_ALPHANUMERIC)
            .filter { it.isNotEmpty() }
            .joinToString(separator = "") { segment ->
                segment.replaceFirstChar { it.uppercaseChar() }
            }
        if (suffix.isEmpty()) {
            throw GradleException("Remote host name '$name' must contain at least one letter or digit.")
        }
        return suffix
    }

    private companion object {
        const val DEPLOYMENT_GROUP = "deployment"
        val NON_ALPHANUMERIC = Regex("[^A-Za-z0-9]+")
    }
}