package be.elbejjati.filezz.app.server

import be.elbejjati.filezz.app.util.tr

import be.elbejjati.filezz.app.data.ServerConfig
import org.apache.ftpserver.ConnectionConfigFactory
import org.apache.ftpserver.DataConnectionConfigurationFactory
import org.apache.ftpserver.FtpServer
import org.apache.ftpserver.FtpServerFactory
import org.apache.ftpserver.ftplet.Authentication
import org.apache.ftpserver.ftplet.AuthenticationFailedException
import org.apache.ftpserver.ftplet.Authority
import org.apache.ftpserver.ftplet.DefaultFtplet
import org.apache.ftpserver.ftplet.FtpRequest
import org.apache.ftpserver.ftplet.FtpSession
import org.apache.ftpserver.ftplet.Ftplet
import org.apache.ftpserver.ftplet.FtpletResult
import org.apache.ftpserver.ftplet.User
import org.apache.ftpserver.ftplet.UserManager
import org.apache.ftpserver.listener.ListenerFactory
import org.apache.ftpserver.usermanager.AnonymousAuthentication
import org.apache.ftpserver.usermanager.UsernamePasswordAuthentication
import org.apache.ftpserver.usermanager.impl.BaseUser
import org.apache.ftpserver.usermanager.impl.ConcurrentLoginPermission
import org.apache.ftpserver.usermanager.impl.TransferRatePermission
import org.apache.ftpserver.usermanager.impl.WritePermission

/** Serveur FTP (Apache FtpServer). Mode passif sur les ports 50000 à 50040. */
class FilezzFtp(private val cfg: ServerConfig) {
    private var server: FtpServer? = null

    fun start() {
        val factory = FtpServerFactory()

        val listenerFactory = ListenerFactory()
        listenerFactory.setPort(cfg.ftpPort)
        listenerFactory.setIdleTimeout(600)
        val data = DataConnectionConfigurationFactory()
        data.setPassivePorts(PASSIVE_PORTS)
        // Mode actif (PORT) seulement vers le client lui-même : pas de rebond FTP vers une autre machine du réseau.
        data.setActiveEnabled(true)
        data.setActiveIpCheck(true)
        // Mode passif : seul l'appareil connecté peut venir chercher ses données, pas un autre arrivé avant lui.
        data.setPassiveIpCheck(true)
        listenerFactory.setDataConnectionConfiguration(data.createDataConnectionConfiguration())
        factory.addListener("default", listenerFactory.createListener())

        val connection = ConnectionConfigFactory()
        connection.setAnonymousLoginEnabled(cfg.anonymous)
        connection.setMaxLogins(20)
        connection.setMaxAnonymousLogins(10)
        factory.setConnectionConfig(connection.createConnectionConfig())

        factory.setUserManager(FilezzUserManager(cfg))
        factory.setFtplets(mapOf<String, Ftplet>("filezz" to FilezzFtplet()))

        val s = factory.createServer()
        s.start()
        server = s
    }

    fun stop() {
        runCatching { server?.stop() }
        server = null
    }

    companion object {
        const val PASSIVE_PORTS = "50000-50040"
    }
}

/** Un seul compte (celui des réglages), plus « anonymous » en lecture seule si activé. */
private class FilezzUserManager(private val cfg: ServerConfig) : UserManager {

    private fun build(name: String, canWrite: Boolean): User {
        val user = BaseUser()
        user.setName(name)
        user.setHomeDirectory(cfg.root)
        user.setEnabled(true)
        user.setMaxIdleTime(0)
        val authorities = ArrayList<Authority>()
        authorities.add(ConcurrentLoginPermission(20, 20))
        authorities.add(TransferRatePermission(0, 0))
        if (canWrite) authorities.add(WritePermission())
        user.setAuthorities(authorities)
        return user
    }

    override fun getUserByName(username: String?): User? = when {
        username == cfg.user -> build(cfg.user, true)
        username == ANONYMOUS && cfg.anonymous -> build(ANONYMOUS, false)
        else -> null
    }

    override fun getAllUserNames(): Array<String> =
        if (cfg.anonymous) arrayOf(cfg.user, ANONYMOUS) else arrayOf(cfg.user)

    override fun delete(username: String?) = Unit

    override fun save(user: User?) = Unit

    override fun doesExist(username: String?): Boolean = getUserByName(username) != null

    override fun authenticate(authentication: Authentication?): User {
        when (authentication) {
            is UsernamePasswordAuthentication ->
                if (authentication.username == cfg.user && authentication.password == cfg.password) {
                    return build(cfg.user, true)
                }
            is AnonymousAuthentication ->
                if (cfg.anonymous) return build(ANONYMOUS, false)
        }
        throw AuthenticationFailedException(tr("Identifiants incorrects"))
    }

    override fun getAdminName(): String = cfg.user

    override fun isAdmin(username: String?): Boolean = false

    companion object {
        const val ANONYMOUS = "anonymous"
    }
}

/** Suit les connexions et les transferts pour l'écran « Transfert Wi-Fi ». */
private class FilezzFtplet : DefaultFtplet() {

    private fun id(session: FtpSession) = "ftp-" + session.sessionId.toString()

    private fun address(session: FtpSession): String =
        session.clientAddress?.address?.hostAddress ?: "?"

    override fun onConnect(session: FtpSession): FtpletResult? {
        ServerState.clientConnected(
            Client(id(session), address(session), "FTP", null, System.currentTimeMillis())
        )
        return super.onConnect(session)
    }

    override fun onDisconnect(session: FtpSession): FtpletResult? {
        ServerState.clientDisconnected(id(session))
        return super.onDisconnect(session)
    }

    override fun onUploadEnd(session: FtpSession, request: FtpRequest): FtpletResult? {
        record(session, request, incoming = true)
        return super.onUploadEnd(session, request)
    }

    override fun onUploadUniqueEnd(session: FtpSession, request: FtpRequest): FtpletResult? {
        record(session, request, incoming = true)
        return super.onUploadUniqueEnd(session, request)
    }

    override fun onAppendEnd(session: FtpSession, request: FtpRequest): FtpletResult? {
        record(session, request, incoming = true)
        return super.onAppendEnd(session, request)
    }

    override fun onDownloadEnd(session: FtpSession, request: FtpRequest): FtpletResult? {
        record(session, request, incoming = false)
        return super.onDownloadEnd(session, request)
    }

    private fun record(session: FtpSession, request: FtpRequest, incoming: Boolean) {
        val arg = request.argument ?: return
        val size = runCatching { session.fileSystemView.getFile(arg).size }.getOrDefault(0L)
        ServerState.event(
            TransferEvent(arg.substringAfterLast('/'), incoming, size, System.currentTimeMillis(), address(session))
        )
    }
}
