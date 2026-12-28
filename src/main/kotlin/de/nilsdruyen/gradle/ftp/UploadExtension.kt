package de.nilsdruyen.gradle.ftp

import org.gradle.api.Action
import org.gradle.api.GradleException
import org.gradle.api.NamedDomainObjectContainer
import org.gradle.api.model.ObjectFactory
import javax.inject.Inject

open class UploadExtension @Inject constructor(objects: ObjectFactory) {
    var host = ""
    var port = 22
    var username = ""
    var password = ""
    var sourceDir = ""
    var targetDir = ""
    var clearDirectoryBeforeUpload = false
    var parallel: Boolean = true

    val remoteHosts: NamedDomainObjectContainer<RemoteHost> = objects.domainObjectContainer(RemoteHost::class.java)

    fun remoteHosts(action: Action<in NamedDomainObjectContainer<RemoteHost>>) {
        action.execute(remoteHosts)
    }

    internal fun resolveTargets(targetHostName: String? = null): List<ServerTarget> = when {
        targetHostName != null -> {
            val remoteHost = remoteHosts.findByName(targetHostName)
                ?: throw GradleException("Remote host '$targetHostName' is not configured in ftpUploadExtension.")
            listOf(resolveRemoteHost(remoteHost))
        }
        remoteHosts.isEmpty() -> listOf(defaultTarget())
        else -> buildList {
            if (host.isNotBlank()) {
                add(defaultTarget())
            }
            remoteHosts.forEach { add(resolveRemoteHost(it)) }
        }
    }

    private fun defaultTarget() = ServerTarget(
        name = DEFAULT_TARGET_NAME,
        host = host,
        port = port,
        username = username,
        password = password,
        sourceDir = sourceDir,
        targetDir = targetDir,
        clearDirectoryBeforeUpload = clearDirectoryBeforeUpload,
    )

    private fun resolveRemoteHost(remoteHost: RemoteHost) = ServerTarget(
        name = remoteHost.name,
        host = remoteHost.host,
        port = remoteHost.port ?: port,
        username = remoteHost.username.ifBlank { username },
        password = remoteHost.password.ifBlank { password },
        sourceDir = remoteHost.sourceDir.ifBlank { sourceDir },
        targetDir = remoteHost.targetDir.ifBlank { targetDir },
        clearDirectoryBeforeUpload = remoteHost.clearDirectoryBeforeUpload ?: clearDirectoryBeforeUpload,
    )

    private companion object {
        const val DEFAULT_TARGET_NAME = "default"
    }
}