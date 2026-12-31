package com.scarletia.folio.data.security

import java.net.IDN
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI
import java.net.URL

data class HostPolicy(
    val allowedHosts: Set<String> = emptySet(),
    val restrictToAllowedHosts: Boolean = false,
    val lanOrigins: Set<String> = emptySet(),
    val allowLoopback: Boolean = false,
    val allowHttpPublic: Boolean = false,
)

object UrlSafety {
    private val BLOCKED_SCHEMES = setOf("file", "content", "javascript", "intent", "data", "about")

    fun parseAndCheck(raw: String, policy: HostPolicy, base: String? = null): URI {
        if (raw.isBlank()) throw SourceSecurityException("UNSAFE_URL", "空 URL")
        if (raw.any { it.code < 32 } || raw.contains('\\')) {
            throw SourceSecurityException("UNSAFE_URL", "URL 含非法字符")
        }
        val resolved = if (base != null) URI(base).resolve(raw) else URI(raw)
        val scheme = resolved.scheme?.lowercase()
            ?: throw SourceSecurityException("UNSAFE_URL", "缺少协议")
        if (scheme in BLOCKED_SCHEMES) {
            throw SourceSecurityException("UNSAFE_URL", "禁止的协议: $scheme")
        }
        if (scheme != "https" && scheme != "http") {
            throw SourceSecurityException("UNSAFE_URL", "仅允许 http/https")
        }
        if (resolved.userInfo != null) {
            throw SourceSecurityException("UNSAFE_URL", "禁止 URL 内嵌凭据")
        }
        val host = resolved.host ?: throw SourceSecurityException("UNSAFE_URL", "缺少主机名")
        if (looksLikeAmbiguousNumericHost(host)) {
            throw SourceSecurityException("UNSAFE_URL", "拒绝歧义数字主机")
        }
        val asciiHost = try {
            IDN.toASCII(host).lowercase()
        } catch (_: Exception) {
            throw SourceSecurityException("UNSAFE_URL", "非法主机名")
        }
        val origin = originOf(resolved)
        val lanAllowed = origin in policy.lanOrigins ||
            policy.lanOrigins.any { it.equals(origin, ignoreCase = true) }
        if (scheme == "http" && !lanAllowed && !policy.allowHttpPublic && !policy.allowLoopback) {
            throw SourceSecurityException("UNSAFE_URL", "默认仅允许 HTTPS")
        }
        if (policy.restrictToAllowedHosts) {
            val allowed = policy.allowedHosts.map { it.lowercase() }.toSet()
            if (asciiHost !in allowed && !lanAllowed) {
                throw SourceSecurityException("UNSAFE_URL", "主机不在书源白名单: $asciiHost")
            }
        }
        val addresses = resolveAll(asciiHost)
        for (addr in addresses) {
            checkAddress(addr, policy, lanAllowed)
        }
        return resolved
    }

    fun originOf(uri: URI): String {
        val scheme = uri.scheme.lowercase()
        val host = uri.host.lowercase()
        val port = if (uri.port == -1) defaultPort(scheme) else uri.port
        return "$scheme://$host:$port"
    }

    fun originOf(url: String): String = originOf(URI(url))

    fun defaultPort(scheme: String) = if (scheme.equals("https", true)) 443 else 80

    fun resolveAll(host: String): List<InetAddress> {
        return try {
            InetAddress.getAllByName(host).toList()
        } catch (e: Exception) {
            throw SourceSecurityException("UNSAFE_URL", "DNS 解析失败: $host")
        }
    }

    fun checkAddress(address: InetAddress, policy: HostPolicy, lanAllowed: Boolean) {
        val mapped = unwrap(address)
        if (isAlwaysBlocked(mapped, policy.allowLoopback)) {
            throw SourceSecurityException("UNSAFE_URL", "禁止访问地址 ${mapped.hostAddress}")
        }
        if (isPrivate(mapped) && !lanAllowed && !policy.allowLoopback) {
            throw SourceSecurityException("UNSAFE_URL", "禁止访问内网地址 ${mapped.hostAddress}")
        }
    }

    fun isAlwaysBlocked(address: InetAddress, allowLoopback: Boolean): Boolean {
        if (address.isAnyLocalAddress || address.isMulticastAddress) return true
        if (address.isLoopbackAddress) return !allowLoopback
        if (address.isLinkLocalAddress) return true
        val ip = address.hostAddress ?: return true
        if (ip == "169.254.169.254" || ip == "100.100.100.200" || ip.equals("fd00:ec2::254", true)) {
            return true
        }
        if (address is Inet4Address) {
            val b = address.address
            val a0 = b[0].toInt() and 0xff
            if (a0 == 0) return !allowLoopback
            if (a0 >= 224) return true
        }
        return false
    }

    fun isPrivate(address: InetAddress): Boolean {
        if (address.isSiteLocalAddress) return true
        if (address is Inet4Address) {
            val b = address.address
            val a0 = b[0].toInt() and 0xff
            val a1 = b[1].toInt() and 0xff
            if (a0 == 10) return true
            if (a0 == 172 && a1 in 16..31) return true
            if (a0 == 192 && a1 == 168) return true
            if (a0 == 100 && a1 in 64..127) return true
            if (a0 == 127) return true
        }
        if (address is Inet6Address) {
            val b = address.address
            if ((b[0].toInt() and 0xfe) == 0xfc) return true
        }
        return false
    }

    fun unwrap(address: InetAddress): InetAddress {
        if (address is Inet6Address) {
            val b = address.address
            val mapped = b.copyOfRange(0, 10).all { it == 0.toByte() } &&
                b[10] == 0xff.toByte() && b[11] == 0xff.toByte()
            val compat = b.copyOfRange(0, 12).all { it == 0.toByte() }
            if (mapped || compat) {
                return InetAddress.getByAddress(b.copyOfRange(12, 16))
            }
        }
        return address
    }

    fun looksLikeAmbiguousNumericHost(host: String): Boolean {
        if (host.all { it.isDigit() } && host.length > 3) return true
        if (host.startsWith("0x", true)) return true
        if (Regex("""^\d+\.\d+$""").matches(host)) return true
        return false
    }

    fun resolveRelative(baseFinalUrl: String, maybeRelative: String): String {
        val resolved = URI(baseFinalUrl).resolve(maybeRelative).toString()
        return resolved
    }

    fun stripCredentialsOnCrossOrigin(original: URL, next: URL): Boolean {
        return original.protocol != next.protocol ||
            original.host != next.host ||
            effectivePort(original) != effectivePort(next)
    }

    private fun effectivePort(url: URL): Int = if (url.port == -1) url.defaultPort else url.port
}
