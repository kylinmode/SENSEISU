package com.senseisu.ssu.ui.sensei.adb

import android.util.Log
import com.senseisu.ssu.ui.sensei.adb.BuildUtils
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.net.ssl.SSLSocket

private const val TAG = "AdbClient"
private const val CONNECT_TIMEOUT_MILLIS = 3_000
private const val AUTH_TIMEOUT_MILLIS = 5_000

class AdbClient(private val host: String, private val port: Int, private val key: AdbKey) : Closeable {

    private lateinit var socket: Socket
    private lateinit var plainInputStream: DataInputStream
    private lateinit var plainOutputStream: DataOutputStream

    private var useTls = false

    private lateinit var tlsSocket: SSLSocket
    private lateinit var tlsInputStream: DataInputStream
    private lateinit var tlsOutputStream: DataOutputStream

    private val inputStream get() = if (useTls) tlsInputStream else plainInputStream
    private val outputStream get() = if (useTls) tlsOutputStream else plainOutputStream

    fun connect() {
        socket = Socket()
        socket.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MILLIS)
        socket.tcpNoDelay = true
        socket.soTimeout = AUTH_TIMEOUT_MILLIS
        plainInputStream = DataInputStream(socket.getInputStream())
        plainOutputStream = DataOutputStream(socket.getOutputStream())

        write(AdbProtocol.A_CNXN, AdbProtocol.A_VERSION, AdbProtocol.A_MAXDATA, "host::")

        var message = read()
        if (message.command == AdbProtocol.A_STLS) {
            if (!BuildUtils.atLeast29) {
                error("Android 9 之前不支持通过 TLS 连接 adb")
            }
            write(AdbProtocol.A_STLS, AdbProtocol.A_STLS_VERSION, 0)

            val sslContext = key.sslContext
            tlsSocket = sslContext.socketFactory.createSocket(socket, host, port, true) as SSLSocket
            tlsSocket.soTimeout = AUTH_TIMEOUT_MILLIS
            tlsSocket.startHandshake()
            Log.d(TAG, "握手成功")

            tlsInputStream = DataInputStream(tlsSocket.inputStream)
            tlsOutputStream = DataOutputStream(tlsSocket.outputStream)
            useTls = true

            message = read()
        } else if (message.command == AdbProtocol.A_AUTH) {
            if (message.command != AdbProtocol.A_AUTH && message.arg0 != AdbProtocol.ADB_AUTH_TOKEN) error("不是 AdbProtocol.A_AUTH AdbProtocol.ADB_AUTH_TOKEN")
            write(AdbProtocol.A_AUTH, AdbProtocol.ADB_AUTH_SIGNATURE, 0, key.sign(message.data))

            message = read()
            if (message.command != AdbProtocol.A_CNXN) {
                write(AdbProtocol.A_AUTH, AdbProtocol.ADB_AUTH_RSAPUBLICKEY, 0, key.adbPublicKey)
                message = read()
            }
        }

        if (message.command != AdbProtocol.A_CNXN) error("不是 AdbProtocol.A_CNXN")

        socket.soTimeout = 0
        if (useTls) tlsSocket.soTimeout = 0
    }

    fun shellCommand(command: String, listener: ((ByteArray) -> Unit)?) {
        val localId = 1
        write(AdbProtocol.A_OPEN, localId, 0, "shell:$command")

        var message = read()
        when (message.command) {
            AdbProtocol.A_OKAY -> {
                while (true) {
                    message = read()
                    val remoteId = message.arg0
                    if (message.command == AdbProtocol.A_WRTE) {
                        if (message.data_length > 0) {
                            listener?.invoke(message.data!!)
                        }
                        write(AdbProtocol.A_OKAY, localId, remoteId)
                    } else if (message.command == AdbProtocol.A_CLSE) {
                        write(AdbProtocol.A_CLSE, localId, remoteId)
                        break
                    } else {
                        error("不是 AdbProtocol.A_WRTE 或 AdbProtocol.A_CLSE")
                    }
                }
            }
            AdbProtocol.A_CLSE -> {
                val remoteId = message.arg0
                write(AdbProtocol.A_CLSE, localId, remoteId)
            }
            else -> {
                error("不是 AdbProtocol.A_OKAY 或 AdbProtocol.A_CLSE")
            }
        }
    }

    fun root(listener: ((ByteArray) -> Unit)?) {
        val localId = 1
        write(AdbProtocol.A_OPEN, localId, 0, "root:")

        var message = read()
        when (message.command) {
            AdbProtocol.A_OKAY -> {
                while (true) {
                    message = read()
                    val remoteId = message.arg0
                    if (message.command == AdbProtocol.A_WRTE) {
                        if (message.data_length > 0) {
                            listener?.invoke(message.data!!)
                        }
                        write(AdbProtocol.A_OKAY, localId, remoteId)
                    } else if (message.command == AdbProtocol.A_CLSE) {
                        write(AdbProtocol.A_CLSE, localId, remoteId)
                        break
                    } else {
                        error("不是 AdbProtocol.A_WRTE 或 AdbProtocol.A_CLSE")
                    }
                }
            }

            else -> {
                Log.e(TAG, "不是A_OKAY响应")
                error("不是 AdbProtocol.A_OKAY")
            }
        }
    }

    fun tcpip(port: Int, listener: ((ByteArray) -> Unit)?) {
        val localId = 1
        write(AdbProtocol.A_OPEN, localId, 0, "tcpip:$port")

        var message = read()
        when (message.command) {
            AdbProtocol.A_OKAY -> {
                while (true) {
                    message = read()
                    val remoteId = message.arg0
                    if (message.command == AdbProtocol.A_WRTE) {
                        if (message.data_length > 0) {
                            listener?.invoke(message.data!!)
                        }
                        write(AdbProtocol.A_OKAY, localId, remoteId)
                    } else if (message.command == AdbProtocol.A_CLSE) {
                        write(AdbProtocol.A_CLSE, localId, remoteId)
                        break
                    } else {
                        error("不是 AdbProtocol.A_WRTE 或 AdbProtocol.A_CLSE")
                    }
                }
            }

            else -> {
                Log.e(TAG, "not AdbProtocol.A_OKAY")
                error("不是 AdbProtocol.A_OKAY")
            }
        }
    }

    private fun write(command: Int, arg0: Int, arg1: Int, data: ByteArray? = null) = write(
        AdbMessage(command, arg0, arg1, data)
    )

    private fun write(command: Int, arg0: Int, arg1: Int, data: String) = write(
        AdbMessage(
            command,
            arg0,
            arg1,
            data
        )
    )

    private fun write(message: AdbMessage) {
        outputStream.write(message.toByteArray())
        outputStream.flush()
        Log.d(TAG, "写入 ${message.toStringShort()}")
    }

    private fun read(): AdbMessage {
        val buffer = ByteBuffer.allocate(AdbMessage.HEADER_LENGTH).order(ByteOrder.LITTLE_ENDIAN)

        inputStream.readFully(buffer.array(), 0, 24)

        val command = buffer.int
        val arg0 = buffer.int
        val arg1 = buffer.int
        val dataLength = buffer.int
        val checksum = buffer.int
        val magic = buffer.int
        
        val data: ByteArray?
        if (dataLength >= 0) {
            data = ByteArray(dataLength)
            inputStream.readFully(data, 0, dataLength)
        } else {
            data = null
        }
        
        val message = AdbMessage(command, arg0, arg1, dataLength, checksum, magic, data)
        message.validateOrThrow()
        Log.d(TAG, "读取 ${message.toStringShort()}")
        return message
    }

    override fun close() {
        runCatching { plainInputStream.close() }
        runCatching { plainOutputStream.close() }
        runCatching { socket.close() }

        if (useTls) {
            runCatching { tlsInputStream.close() }
            runCatching { tlsOutputStream.close() }
            runCatching { tlsSocket.close() }
        }
    }
}

