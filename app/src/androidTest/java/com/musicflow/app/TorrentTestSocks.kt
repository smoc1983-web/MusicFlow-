package com.musicflow.app

import java.io.DataInputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** Private CI relay: accepts only connections to the synthetic fixture seeder. */
internal class TorrentTestSocks(private val seedPort: Int) : AutoCloseable {
    private val loopback = InetAddress.getByName("127.0.0.1")
    private val server = ServerSocket(0, 8, loopback)
    private val sockets = ConcurrentHashMap.newKeySet<Socket>()
    val port: Int get() = server.localPort
    val connects = AtomicInteger()
    init {
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val client = try { server.accept() } catch (_: Exception) { break }
                sockets.add(client)
                thread(isDaemon = true) { relay(client) }
            }
        }
    }
    private fun relay(client: Socket) {
        var upstream: Socket? = null
        try {
            client.soTimeout = 5000
            val input = DataInputStream(client.getInputStream())
            val output = client.getOutputStream()
            require(input.readUnsignedByte() == 5)
            val methods = ByteArray(input.readUnsignedByte())
            input.readFully(methods)
            require(methods.any { it == 0.toByte() })
            output.write(byteArrayOf(5,0)); output.flush()
            require(input.readUnsignedByte() == 5)
            val command = input.readUnsignedByte()
            input.readUnsignedByte()
            val host = when (input.readUnsignedByte()) {
                1 -> ByteArray(4).also { input.readFully(it) }.let { InetAddress.getByAddress(it).hostAddress }
                3 -> ByteArray(input.readUnsignedByte()).also { input.readFully(it) }.toString(Charsets.UTF_8)
                4 -> ByteArray(16).also { input.readFully(it) }.let { InetAddress.getByAddress(it).hostAddress }
                else -> null
            }
            val destination = input.readUnsignedShort()
            if (command != 1 || destination != seedPort || host !in setOf("127.0.0.1","localhost")) {
                output.write(byteArrayOf(5,7,0,1,0,0,0,0,0,0)); output.flush()
                return
            }
            val target = Socket()
            upstream = target
            sockets.add(target)
            target.connect(InetSocketAddress(loopback, seedPort), 5000)
            output.write(byteArrayOf(5,0,0,1,127,0,0,1,0,0)); output.flush()
            connects.incrementAndGet()
            client.soTimeout = 0
            thread(isDaemon = true) {
                try { input.copyTo(target.getOutputStream()); target.shutdownOutput() } catch (_: Exception) { }
            }
            target.getInputStream().copyTo(output)
        } catch (_: Exception) {
        } finally {
            runCatching { client.close() }; sockets.remove(client)
            upstream?.let { runCatching { it.close() }; sockets.remove(it) }
        }
    }
    override fun close() {
        runCatching { server.close() }
        sockets.toList().forEach { runCatching { it.close() } }
    }
}
