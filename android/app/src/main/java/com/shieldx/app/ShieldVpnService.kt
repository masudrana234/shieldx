package com.shieldx.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

/**
 * DNS-only IPv4 VPN prototype.
 * Intercepts UDP/53 packets and forwards DNS messages to ShieldX over HTTPS.
 * Other IP traffic is intentionally not routed into this tunnel.
 */
class ShieldVpnService : VpnService() {
    private var tunnel: ParcelFileDescriptor? = null
    private val running = AtomicBoolean(false)
    private var worker: Thread? = null
    private val dohEndpoint = "https://shieldx-dns.masudagent.workers.dev/dns-query"

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopTunnel()
            stopSelf()
            return START_NOT_STICKY
        }
        startForeground(NOTIFICATION_ID, notification())
        if (!running.get()) startTunnel()
        return START_STICKY
    }

    private fun notification(): Notification {
        val channelId = "shieldx_vpn"
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(channelId, "ShieldX protection", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        val stopIntent = PendingIntent.getService(
            this, 1, Intent(this, ShieldVpnService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, channelId) else Notification.Builder(this)
        return builder
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle("ShieldX DNS protection")
            .setContentText("DNS filtering prototype is active")
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Stop", stopIntent).build())
            .build()
    }

    private fun startTunnel() {
        val pfd = Builder()
            .setSession("ShieldX DNS")
            .addAddress("10.77.0.1", 30)
            .addDnsServer("10.77.0.2")
            // Only route the synthetic DNS server address through this VPN.
            .addRoute("10.77.0.2", 32)
            .allowFamily(android.system.OsConstants.AF_INET)
            .establish() ?: run { stopSelf(); return }
        tunnel = pfd
        running.set(true)
        worker = Thread {
            val input = FileInputStream(pfd.fileDescriptor)
            val output = FileOutputStream(pfd.fileDescriptor)
            val buffer = ByteArray(32767)
            while (running.get()) {
                try {
                    val count = input.read(buffer)
                    if (count <= 0) continue
                    val packet = buffer.copyOf(count)
                    val response = handlePacket(packet) ?: continue
                    output.write(response)
                } catch (_: Exception) {
                    if (running.get()) continue
                }
            }
        }.apply { name = "ShieldX-DNS-Tunnel"; start() }
    }

    private fun handlePacket(packet: ByteArray): ByteArray? {
        if (packet.size < 28) return null
        val version = (packet[0].toInt() ushr 4) and 0x0f
        val ihl = (packet[0].toInt() and 0x0f) * 4
        if (version != 4 || ihl < 20 || packet.size < ihl + 8) return null
        if ((packet[9].toInt() and 0xff) != 17) return null // UDP only
        val udpOffset = ihl
        val srcPort = u16(packet, udpOffset)
        val dstPort = u16(packet, udpOffset + 2)
        if (dstPort != 53) return null
        val udpLength = u16(packet, udpOffset + 4)
        if (udpLength < 8 || udpOffset + udpLength > packet.size) return null
        val dns = packet.copyOfRange(udpOffset + 8, udpOffset + udpLength)
        val responseDns = queryDoh(dns) ?: return null
        return buildUdpResponse(packet, ihl, srcPort, dstPort, responseDns)
    }

    /**
     * Open the HTTPS request on a physical underlying network, not the VPN network.
     * Otherwise resolving the DoH hostname would itself be sent to the synthetic
     * DNS server handled by this service, creating a DNS-resolution loop.
     */
    private fun openUnderlyingDohConnection(): HttpURLConnection {
        val connectivity = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
        val candidates: List<Pair<Network, NetworkCapabilities>> = connectivity.allNetworks.mapNotNull { network ->
            val capabilities = connectivity.getNetworkCapabilities(network) ?: return@mapNotNull null
            if (capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                network to capabilities
            } else {
                null
            }
        }
        val underlying = candidates
            .sortedByDescending { it.second.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) }
            .firstOrNull()?.first
            ?: throw IllegalStateException("No connected underlying network is available")
        return underlying.openConnection(URL(dohEndpoint)) as HttpURLConnection
    }

    private fun queryDoh(dns: ByteArray): ByteArray? {
        var connection: HttpURLConnection? = null
        return try {
            connection = openUnderlyingDohConnection().apply {
                connectTimeout = 8000
                readTimeout = 8000
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/dns-message")
                setRequestProperty("Accept", "application/dns-message")
                setFixedLengthStreamingMode(dns.size)
            }
            connection.outputStream.use { it.write(dns) }
            if (connection.responseCode != 200 ||
                !connection.contentType.orEmpty().lowercase().contains("application/dns-message")) {
                null
            } else {
                connection.inputStream.use { it.readBytes() }
            }
        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun buildUdpResponse(original: ByteArray, ihl: Int, srcPort: Int, dstPort: Int, dns: ByteArray): ByteArray {
        val total = ihl + 8 + dns.size
        val out = ByteArray(total)
        // IPv4 header: swap source and destination addresses.
        System.arraycopy(original, 0, out, 0, ihl)
        for (i in 0..3) {
            out[12 + i] = original[16 + i]
            out[16 + i] = original[12 + i]
        }
        out[2] = (total shr 8).toByte(); out[3] = total.toByte()
        out[6] = 0; out[7] = 0
        out[8] = 64
        out[10] = 0; out[11] = 0
        put16(out, 10, checksum(out, 0, ihl))
        val u = ihl
        put16(out, u, dstPort)
        put16(out, u + 2, srcPort)
        put16(out, u + 4, 8 + dns.size)
        put16(out, u + 6, 0) // IPv4 UDP checksum may be zero.
        System.arraycopy(dns, 0, out, u + 8, dns.size)
        return out
    }

    private fun checksum(data: ByteArray, offset: Int, length: Int): Int {
        var sum = 0L
        var i = offset
        while (i < offset + length) {
            val hi = data[i].toInt() and 0xff
            val lo = if (i + 1 < offset + length) data[i + 1].toInt() and 0xff else 0
            sum += (hi shl 8) or lo
            i += 2
        }
        while ((sum shr 16) != 0L) sum = (sum and 0xffff) + (sum shr 16)
        return sum.inv().toInt() and 0xffff
    }

    private fun u16(b: ByteArray, i: Int) = ((b[i].toInt() and 0xff) shl 8) or (b[i + 1].toInt() and 0xff)
    private fun put16(b: ByteArray, i: Int, v: Int) { b[i] = (v shr 8).toByte(); b[i + 1] = v.toByte() }

    private fun stopTunnel() {
        running.set(false)
        try { tunnel?.close() } catch (_: Exception) {}
        tunnel = null
        worker?.interrupt()
        worker = null
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    override fun onDestroy() {
        stopTunnel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.shieldx.app.STOP"
        private const val CHANNEL_ID = "shieldx_vpn"
        private const val NOTIFICATION_ID = 7701
    }
}