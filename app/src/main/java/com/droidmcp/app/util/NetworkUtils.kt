package com.droidmcp.app.util

import java.net.NetworkInterface
import java.util.Collections

object NetworkUtils {
    fun localIpv4Address(): String {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.let { Collections.list(it) }.orEmpty()
            interfaces
                .asSequence()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { Collections.list(it.inetAddresses).asSequence() }
                .firstOrNull { addr ->
                    !addr.isLoopbackAddress &&
                        addr.hostAddress?.contains(":") == false
                }
                ?.hostAddress
        }.getOrNull() ?: "127.0.0.1"
    }
}
