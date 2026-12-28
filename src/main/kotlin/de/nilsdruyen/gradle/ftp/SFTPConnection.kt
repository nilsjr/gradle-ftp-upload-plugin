package de.nilsdruyen.gradle.ftp

import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.sftp.SFTPClient
import net.schmizz.sshj.transport.verification.PromiscuousVerifier
import java.io.IOException

class SFTPConnection(
    host: String,
    port: Int,
    username: String,
    password: String,
) {

    private val ssh = SSHClient()
    private val client: SFTPClient

    init {
        try {
            ssh.loadKnownHosts()
        } catch (_: IOException) {
            /* no local known_hosts file */
        }
        ssh.addHostKeyVerifier(PromiscuousVerifier())
        ssh.connect(host, port)
        ssh.authPassword(username, password)
        client = ssh.newSFTPClient()
    }

    fun with(block: SFTPClient.() -> Unit) {
        client.use {
            it.block()
        }
    }

    fun disconnect() {
        if (ssh.isConnected) {
            ssh.disconnect()
        }
    }
}