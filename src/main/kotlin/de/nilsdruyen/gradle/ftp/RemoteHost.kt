package de.nilsdruyen.gradle.ftp

import org.gradle.api.Named

open class RemoteHost(private val hostName: String) : Named {

    var host: String = ""
    var port: Int? = null
    var username: String = ""
    var password: String = ""
    var sourceDir: String = ""
    var targetDir: String = ""
    var clearDirectoryBeforeUpload: Boolean? = null

    override fun getName(): String = hostName
}

internal data class ServerTarget(
    val name: String,
    val host: String,
    val port: Int,
    val username: String,
    val password: String,
    val sourceDir: String,
    val targetDir: String,
    val clearDirectoryBeforeUpload: Boolean,
)