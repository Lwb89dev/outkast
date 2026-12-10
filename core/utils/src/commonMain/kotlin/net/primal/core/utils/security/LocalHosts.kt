package net.primal.core.utils.security

/** Tells whether a host name or address literal points at this device or its local network. */
// The numbers are the address ranges themselves.
@Suppress("MagicNumber")
object LocalHosts {

    private val LOCAL_SUFFIXES = listOf(".localhost", ".local", ".lan", ".internal", ".home.arpa")

    /** Anything a URL parser would take for an IPv4 address, in dotted, short, decimal or hex form. */
    private val NUMERIC_HOST = Regex("^(0x[0-9a-f]*|[0-9]+)(\\.(0x[0-9a-f]*|[0-9]+))*$")

    fun isLocal(host: String): Boolean {
        val name = host.trim().removePrefix("[").removeSuffix("]").lowercase().removeSuffix(".")
        return when {
            name.isEmpty() -> true
            ':' in name -> isLocalIpv6(name)
            NUMERIC_HOST.matches(name) -> isLocalIpv4(name)
            // A name without a dot can only be resolved by the local network.
            '.' !in name -> true
            else -> LOCAL_SUFFIXES.any { name.endsWith(it) }
        }
    }

    private fun isLocalIpv4(address: String): Boolean {
        val parts = address.split('.')
        // Only the ordinary four-part decimal form is read; the others exist mostly to get past checks
        // like this one, so they count as local.
        val octets = parts.mapNotNull { part ->
            part.toIntOrNull()?.takeIf { it in 0..MAX_OCTET && it.toString() == part }
        }
        if (parts.size != IPV4_PARTS || octets.size != IPV4_PARTS) return true

        val (first, second) = octets
        return when (first) {
            0, 10, 127 -> true
            100 -> second in CARRIER_GRADE_NAT
            169 -> second == 254
            172 -> second in PRIVATE_172
            192 -> second == 168
            else -> first >= FIRST_MULTICAST_OCTET
        }
    }

    @Suppress("ReturnCount")
    private fun isLocalIpv6(address: String): Boolean {
        // `::`, `::1` and the addresses that embed an IPv4 one (`::ffff:127.0.0.1`).
        if (address.startsWith("::")) return true
        val firstGroup = address.substringBefore(':').toIntOrNull(radix = 16) ?: return true
        val isUniqueLocal = firstGroup and 0xfe00 == 0xfc00
        val isLinkLocal = firstGroup and 0xffc0 == 0xfe80
        val isMulticast = firstGroup and 0xff00 == 0xff00
        return isUniqueLocal || isLinkLocal || isMulticast
    }

    private const val IPV4_PARTS = 4
    private const val MAX_OCTET = 255
    private const val FIRST_MULTICAST_OCTET = 224
    private val CARRIER_GRADE_NAT = 64..127
    private val PRIVATE_172 = 16..31
}
