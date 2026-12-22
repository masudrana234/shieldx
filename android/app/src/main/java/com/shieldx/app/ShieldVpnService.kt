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
 * DNS-only IPv4 VPN. Intercepts supported UDP/53 requests and forwards them
 * to ShieldX using DNS-over-HTTPS. This is not a full-device traffic VPN.
 */
class ShieldVpnService : VpnService() {
    private var tunnel: ParcelFileDescriptor? = null
    private val running = AtomicBoolean(false)
    private var worker: Thread? = null
    private val dohEndpoint = "https://shieldx-dns.masudagent.workers.dev/dns-query"
    private val prefs by lazy { getSharedPreferences("shieldx", MODE_PRIVATE) }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopTunnel()
            prefs.edit().putBoolean("vpn_active", false).apply()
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
            .setContentTitle("ShieldX protection")
            .setContentText("Encrypted DNS filtering is active")
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Stop", stopIntent).build())
            .build()
    }

    private fun startTunnel() {
        val pfd = Builder()
            .setSession("ShieldX DNS")
            .addAddress("10.77.0.1", 30)
            .addDnsServer("10.77.0.2")
            .addRoute("10.77.0.2", 32)
            .allowFamily(android.system.OsConstants.AF_INET)
            .establish() ?: run {
                prefs.edit().putBoolean("vpn_active", false).apply()
                stopSelf()
                return
            }
        tunnel = pfd
        running.set(true)
        prefs.edit().putBoolean("vpn_active", true).apply()
        worker = Thread {
            val input = FileInputStream(pfd.fileDescriptor)
            val output = FileOutputStream(pfd.fileDescriptor)
            val buffer = ByteArray(32767)
            while (running.get()) {
                try {
                    val count = input.read(buffer)
                    if (count <= 0) continue
                    val response = handlePacket(buffer.copyOf(count)) ?: continue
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
        if ((packet[9].toInt() and 0xff) != 17) return null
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

    private fun openUnderlyingDohConnection(): HttpURLConnection {
        val connectivity = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
        val underlying: Network = connectivity.allNetworks.mapNotNull { network ->
            val caps = connectivity.getNetworkCapabilities(network) ?: return@mapNotNull null
            if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) network to caps else null
        }.sortedByDescending { it.second.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) }
            .firstOrNull()?.first ?: throw IllegalStateException("No underlying network")
        return underlying.openConnection(URL(dohEndpoint)) as HttpURLConnection
    }

    private fun queryDoh(dns: ByteArray): ByteArray? {
        val legacyAdult = prefs.getBoolean("adult_filter", false)
        val level = prefs.getString("protection_level", if (legacyAdult) "moderate" else "basic")
            ?.takeIf { it in listOf("basic", "moderate", "strong") } ?: "basic"
        val fallbackEndpoint = when (level) {
            "strong" -> "https://doh.cleanbrowsing.org/doh/family-filter/"
            "moderate" -> "https://doh.cleanbrowsing.org/doh/adult-filter/"
            else -> "https://cloudflare-dns.com/dns-query"
        }
        val endpoints = listOf("$dohEndpoint?level=$level", fallbackEndpoint)

        // Fallback preserves the selected protection level. In Moderate/Strong
        // mode we never downgrade to an unrestricted public resolver.
        for (endpoint in endpoints) {
            var connection: HttpURLConnection? = null
            try {
                connection = openUnderlyingDohConnection(endpoint).apply {
                    connectTimeout = 5000
                    readTimeout = 5000
                    requestMethod = "POST"
                    doOutput = true
                    setRequestProperty("Content-Type", "application/dns-message")
                    setRequestProperty("Accept", "application/dns-message")
                    setFixedLengthStreamingMode(dns.size)
                }
                connection.outputStream.use { it.write(dns) }
                if (connection.responseCode != 200 ||
                    !connection.contentType.orEmpty().lowercase().contains("application/dns-message")) {
                    continue
                }
                val rawResponse = connection.inputStream.use { it.readBytes() }
                if (rawResponse.size < 12) continue
                // SafeSearch/Restricted Mode are DNS-enforced mappings. Keep their
                // DNS cache lifetime short so switching to Standard or stopping
                // ShieldX releases the mapping quickly on the next DNS refresh.
                val response = if (level == "basic") rawResponse else clampDnsTtls(rawResponse, 5)

                prefs.edit().putLong("queries", prefs.getLong("queries", 0) + 1).apply()
                if (connection.getHeaderField("X-ShieldX-Blocked") == "1") {
                    prefs.edit().putLong("blocked", prefs.getLong("blocked", 0) + 1).apply()
                }
                return response
            } catch (_: Exception) {
                // Try the next encrypted resolver.
            } finally {
                connection?.disconnect()
            }
        }
        // Keep failure visible in stats. Protected modes fail closed rather than
        // silently allowing unfiltered DNS when both protected resolvers fail.
        prefs.edit().putLong("dns_errors", prefs.getLong("dns_errors", 0) + 1).apply()
        return null
    }

    private fun openUnderlyingDohConnection(endpoint: String): HttpURLConnection {
        val connectivity = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
        val underlying = connectivity.allNetworks.mapNotNull { network ->
            val caps = connectivity.getNetworkCapabilities(network) ?: return@mapNotNull null
            if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) network to caps else null
        }.sortedByDescending { it.second.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) }
            .firstOrNull()?.first ?: throw IllegalStateException("No underlying network")
        return underlying.openConnection(URL(endpoint)) as HttpURLConnection
    }

    private fun clampDnsTtls(message: ByteArray, maxTtlSeconds: Int): ByteArray {
        val out = message.copyOf()
        if (out.size < 12) return out
        fun read16(offset: Int): Int {
            if (offset < 0 || offset + 2 > out.size) throw IllegalArgumentException("DNS bounds")
            return ((out[offset].toInt() and 0xff) shl 8) or (out[offset + 1].toInt() and 0xff)
        }
        fun skipName(start: Int): Int {
            var p = start
            var jumped = false
            var resume = -1
            var hops = 0
            while (p < out.size && hops++ < 128) {
                val len = out[p].toInt() and 0xff
                if (len == 0) return if (jumped) resume else p + 1
                if ((len and 0xc0) == 0xc0) {
                    if (p + 1 >= out.size) throw IllegalArgumentException("DNS pointer")
                    val pointer = ((len and 0x3f) shl 8) or (out[p + 1].toInt() and 0xff)
                    if (pointer >= out.size) throw IllegalArgumentException("DNS pointer range")
                    if (!jumped) resume = p + 2
                    jumped = true
                    p = pointer
                } else {
                    if ((len and 0xc0) != 0 || p + 1 + len > out.size) throw IllegalArgumentException("DNS label")
                    p += 1 + len
                }
            }
            throw IllegalArgumentException("DNS name loop")
        }
        return try {
            var p = 12
            val qd = read16(4)
            val counts = intArrayOf(read16(6), read16(8), read16(10))
            repeat(qd) {
                p = skipName(p)
                if (p + 4 > out.size) throw IllegalArgumentException("DNS question")
                p += 4
            }
            for (count in counts) {
                repeat(count) {
                    p = skipName(p)
                    if (p + 10 > out.size) throw IllegalArgumentException("DNS RR")
                    val ttlOffset = p + 4
                    val ttl = ((out[ttlOffset].toLong() and 0xff) shl 24) or
                        ((out[ttlOffset + 1].toLong() and 0xff) shl 16) or
                        ((out[ttlOffset + 2].toLong() and 0xff) shl 8) or
                        (out[ttlOffset + 3].toLong() and 0xff)
                    if (ttl > maxTtlSeconds) {
                        out[ttlOffset] = 0
                        out[ttlOffset + 1] = 0
                        out[ttlOffset + 2] = 0
                        out[ttlOffset + 3] = maxTtlSeconds.toByte()
                    }
                    val rdLength = read16(p + 8)
                    p += 10 + rdLength
                    if (p > out.size) throw IllegalArgumentException("DNS RDATA")
                }
            }
            out
        } catch (_: Exception) {
            message
        }
    }

    private fun buildUdpResponse(original: ByteArray, ihl: Int, srcPort: Int, dstPort: Int, dns: ByteArray): ByteArray {
        val total = ihl + 8 + dns.size
        val out = ByteArray(total)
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
        put16(out, u + 6, 0)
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
        prefs.edit().putBoolean("vpn_active", false).apply()
    }

    override fun onDestroy() {
        stopTunnel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.shieldx.app.STOP"
        private const val NOTIFICATION_ID = 7701
    }
}
