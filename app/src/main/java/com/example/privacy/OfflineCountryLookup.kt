package com.example.privacy

/**
 * 100% offline country/region tagger using ccTLDs, known operator host suffixes, and RFC1918/IPv4 ranges.
 * Never performs any network lookup.
 */
object OfflineCountryLookup {

    private val ccTldMap = mapOf(
        "pk" to "PK",
        "us" to "US",
        "uk" to "GB",
        "gb" to "GB",
        "de" to "DE",
        "fr" to "FR",
        "jp" to "JP",
        "cn" to "CN",
        "in" to "IN",
        "ca" to "CA",
        "au" to "AU",
        "br" to "BR",
        "sg" to "SG",
        "nl" to "NL",
        "se" to "SE",
        "ch" to "CH",
        "kr" to "KR",
        "eu" to "EU",
        "ru" to "RU",
        "tr" to "TR",
        "ae" to "AE",
        "sa" to "SA",
        "ie" to "IE",
        "it" to "IT",
        "es" to "ES",
        "pl" to "PL",
        "fi" to "FI",
        "no" to "NO",
        "dk" to "DK",
        "hk" to "HK",
        "tw" to "TW",
        "my" to "MY",
        "id" to "ID",
        "za" to "ZA",
        "mx" to "MX",
        "il" to "IL",
        "ua" to "UA",
    )

    private val countryNames = mapOf(
        "LAN" to "Local",
        "PK" to "Pakistan",
        "US" to "United States",
        "GB" to "United Kingdom",
        "DE" to "Germany",
        "FR" to "France",
        "JP" to "Japan",
        "CN" to "China",
        "IN" to "India",
        "CA" to "Canada",
        "AU" to "Australia",
        "BR" to "Brazil",
        "SG" to "Singapore",
        "NL" to "Netherlands",
        "SE" to "Sweden",
        "CH" to "Switzerland",
        "KR" to "South Korea",
        "EU" to "Europe",
        "RU" to "Russia",
        "TR" to "Turkey",
        "AE" to "UAE",
        "SA" to "Saudi Arabia",
        "IE" to "Ireland",
        "IT" to "Italy",
        "ES" to "Spain",
        "PL" to "Poland",
        "FI" to "Finland",
        "NO" to "Norway",
        "DK" to "Denmark",
        "HK" to "Hong Kong",
        "TW" to "Taiwan",
        "MY" to "Malaysia",
        "ID" to "Indonesia",
        "ZA" to "South Africa",
        "MX" to "Mexico",
        "IL" to "Israel",
        "UA" to "Ukraine",
    )

    fun lookupCode(domain: String, ip: String = ""): String {
        val cleanIp = ip.trim()
        if (isPrivateOrLoopback(cleanIp) || isPrivateOrLoopback(domain)) return "LAN"

        val cleanDomain = domain.lowercase().trimEnd('.')
        if (cleanDomain.isNotBlank() && !cleanDomain.all { it.isDigit() || it == '.' || it == ':' }) {
            val tld = cleanDomain.substringAfterLast('.', "")
            ccTldMap[tld]?.let { return it }

            // Well-known regional infrastructure hostnames
            when {
                cleanDomain.contains(".eu-") || cleanDomain.endsWith("europa.eu") -> return "EU"
                cleanDomain.contains(".ap-southeast-1.") -> return "SG"
                cleanDomain.contains(".ap-northeast-1.") -> return "JP"
                cleanDomain.contains(".ap-south-1.") -> return "IN"
                cleanDomain.contains(".us-east-") || cleanDomain.contains(".us-west-") -> return "US"
                cleanDomain.endsWith("byteoversea.com") || cleanDomain.endsWith("tiktokv.com") -> return "SG"
                cleanDomain.endsWith("qq.com") || cleanDomain.endsWith("baidu.com") || cleanDomain.endsWith("alibaba.com") || cleanDomain.endsWith("xiaomi.com") -> return "CN"
                cleanDomain.endsWith("yandex.net") || cleanDomain.endsWith("vk.com") -> return "RU"
                cleanDomain.endsWith("google.com") || cleanDomain.endsWith("googleapis.com") ||
                    cleanDomain.endsWith("gstatic.com") || cleanDomain.endsWith("facebook.com") ||
                    cleanDomain.endsWith("fbcdn.net") || cleanDomain.endsWith("instagram.com") ||
                    cleanDomain.endsWith("whatsapp.net") || cleanDomain.endsWith("apple.com") ||
                    cleanDomain.endsWith("amazonaws.com") || cleanDomain.endsWith("cloudfront.net") ||
                    cleanDomain.endsWith("cloudflare.com") || cleanDomain.endsWith("microsoft.com") ||
                    cleanDomain.endsWith("github.com") -> return "US"
            }
        }

        // Well-known public IPv4 blocks (offline RIR / major cloud prefix table)
        val firstOctet = cleanIp.substringBefore('.').toIntOrNull()
        val secondOctet = cleanIp.substringAfter('.', "").substringBefore('.').toIntOrNull()
        if (firstOctet != null && secondOctet != null) {
            return when {
                firstOctet == 1 && secondOctet == 1 -> "US"
                firstOctet == 8 && secondOctet == 8 -> "US"
                firstOctet == 142 && secondOctet == 250 -> "US"
                firstOctet == 172 && secondOctet == 217 -> "US"
                firstOctet == 104 && secondOctet in 16..31 -> "US"
                firstOctet == 157 && secondOctet == 240 -> "US"
                firstOctet == 31 && secondOctet == 13 -> "IE"
                firstOctet == 185 -> "EU"
                firstOctet == 116 || firstOctet == 119 -> "CN"
                firstOctet == 202 || firstOctet == 203 -> "SG"
                else -> ""
            }
        }
        return ""
    }

    fun displayName(code: String): String = countryNames[code] ?: code

    private fun isPrivateOrLoopback(value: String): Boolean {
        if (value.isBlank()) return false
        return value == "localhost" ||
            value.endsWith(".local") ||
            value.startsWith("127.") ||
            value.startsWith("10.") ||
            value.startsWith("192.168.") ||
            value.startsWith("169.254.") ||
            value == "::1" ||
            value.startsWith("fe80:", ignoreCase = true) ||
            value.startsWith("fc00:", ignoreCase = true) ||
            value.startsWith("fd", ignoreCase = true) ||
            (value.startsWith("172.") && (value.split('.').getOrNull(1)?.toIntOrNull() in 16..31))
    }
}
