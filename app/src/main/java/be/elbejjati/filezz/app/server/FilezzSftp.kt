package be.elbejjati.filezz.app.server

import be.elbejjati.filezz.app.data.ServerConfig
import org.apache.sshd.common.file.virtualfs.VirtualFileSystemFactory
import org.apache.sshd.common.session.Session
import org.apache.sshd.common.session.SessionListener
import org.apache.sshd.server.SshServer
import org.apache.sshd.server.auth.password.PasswordAuthenticator
import org.apache.sshd.server.auth.pubkey.RejectAllPublickeyAuthenticator
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider
import org.apache.sshd.server.session.ServerSession
import org.apache.sshd.sftp.server.FileHandle
import org.apache.sshd.sftp.server.Handle
import org.apache.sshd.sftp.server.SftpEventListener
import org.apache.sshd.sftp.server.SftpSubsystemFactory
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardOpenOption

/** Serveur SFTP (Apache MINA SSHD), limité au sous-système SFTP et enfermé dans le dossier partagé. */
class FilezzSftp(private val cfg: ServerConfig, private val hostKeyFile: Path) {
    private var server: SshServer? = null

    fun start() {
        val sshd = SshServer.setUpDefaultServer()
        sshd.setPort(cfg.sftpPort)

        // Clé d'hôte ECDSA P-256 générée au premier démarrage, puis réutilisée
        // (FileZilla ne redemande pas de confirmer l'empreinte à chaque fois).
        val hostKeys = SimpleGeneratorHostKeyProvider(hostKeyFile)
        hostKeys.setAlgorithm("EC")
        hostKeys.setKeySize(256)
        sshd.setKeyPairProvider(hostKeys)

        sshd.setPasswordAuthenticator(PasswordAuthenticator { username, password, _ ->
            username == cfg.user && password == cfg.password
        })
        sshd.setPublickeyAuthenticator(RejectAllPublickeyAuthenticator.INSTANCE)

        sshd.setFileSystemFactory(VirtualFileSystemFactory(Paths.get(cfg.root)))

        val sftp = SftpSubsystemFactory()
        sftp.addSftpEventListener(TransferListener())
        sshd.setSubsystemFactories(listOf(sftp))

        sshd.addSessionListener(ConnectionListener())
        sshd.start()
        server = sshd
    }

    fun stop() {
        runCatching { server?.stop(true) }
        server = null
    }

    private fun address(session: Session): String =
        (session.ioSession?.remoteAddress as? InetSocketAddress)?.address?.hostAddress ?: "?"

    private fun id(session: Session) = "sftp-" + System.identityHashCode(session)

    private inner class ConnectionListener : SessionListener {
        override fun sessionEvent(session: Session, event: SessionListener.Event) {
            if (event == SessionListener.Event.Authenticated) {
                val software = session.clientVersion
                    ?.removePrefix("SSH-2.0-")
                    ?.substringBefore(' ')
                    ?.substringBefore('_')
                ServerState.clientConnected(Client(id(session), address(session), "SFTP", software, System.currentTimeMillis()))
            }
        }

        override fun sessionClosed(session: Session) {
            ServerState.clientDisconnected(id(session))
        }
    }

    private inner class TransferListener : SftpEventListener {
        override fun closed(session: ServerSession, remoteHandle: String, localHandle: Handle, thrown: Throwable?) {
            val fh = localHandle as? FileHandle ?: return
            val options = fh.openOptions
            val incoming = options.contains(StandardOpenOption.WRITE) || options.contains(StandardOpenOption.APPEND)
            val path = localHandle.file
            val size = runCatching { Files.size(path) }.getOrDefault(0L)
            ServerState.event(
                TransferEvent(path.fileName?.toString() ?: "?", incoming, size, System.currentTimeMillis(), address(session))
            )
        }
    }
}
