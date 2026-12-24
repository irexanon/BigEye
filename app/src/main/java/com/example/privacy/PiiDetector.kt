package com.example.privacy

enum class PiiCategory(val key: String, val label: String) {
    LOCATION("LOCATION", "Possible location"),
    DEVICE_ID("DEVICE_ID", "Possible device ID"),
    ADVERTISING_ID("ADVERTISING_ID", "Possible ad ID"),
    EMAIL("EMAIL", "Possible email"),
    PHONE("PHONE", "Possible phone"),
    CONTACTS("CONTACTS", "Possible contacts"),
    INSTALLED_APPS("INSTALLED_APPS", "Possible installed apps"),
}

data class PiiMatch(
    val category: PiiCategory,
    val label: String,
    val matchedText: String,
    val startIndex: Int,
    val endIndex: Int,
)

/**
 * Strictly on-device personal data detector.
 * Flags "Possible ..." matches with exact character ranges for UI highlighting.
 */
object PiiDetector {

    private val emailRegex = Regex("""[A-Za-z0-9._%+\-]{2,64}@[A-Za-z0-9.\-]{2,253}\.[A-Za-z]{2,12}""")

    private val macRegex = Regex("""(?i)\b(?:[0-9a-f]{2}:){5}[0-9a-f]{2}\b""")

    private val imeiContextRegex = Regex("""(?i)(?:imei|device_?id|meid)["'=:\s]{1,4}(\d{15})\b""")

    private val androidIdRegex = Regex("""(?i)(?:android_?id|device_?fingerprint|ssa_?id)["'=:\s]{1,4}([0-9a-f]{16})\b""")

    private val adIdRegex = Regex(
        """(?i)(?:aaid|adid|gaid|idfa|gps_?adid|advertising_?id|advertiser_?id)["'=:\s]{1,4}([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})\b"""
    )

    private val latRegex = Regex("""(?i)(?:lat|latitude)["'=:\s]{1,4}(-?(?:[1-8]?\d(?:\.\d{3,8})|90(?:\.0+)?))""")
    private val lonRegex = Regex("""(?i)(?:lon|lng|longitude)["'=:\s]{1,4}(-?(?:1[0-7]\d(?:\.\d{3,8})|[1-9]?\d(?:\.\d{3,8})|180(?:\.0+)?))""")

    private val phoneContextRegex = Regex("""(?i)(?:phone|msisdn|mobile|tel|phone_?number)["'=:\s]{1,4}(\+?\d[\d\s\-]{8,16}\d)""")
    private val e164PhoneRegex = Regex("""(?<!\w)\+[1-9]\d{9,14}\b""")

    private val contactsKeyRegex = Regex("""(?i)"(?:contacts|phonebook|address_?book|contact_?list)"\s*:\s*\[""")

    private val installedAppsKeyRegex = Regex("""(?i)"(?:installed_?apps|installed_?packages|package_?list|app_?list)"\s*:\s*\[""")
    private val packageNameRegex = Regex("""\b(?:com|org|net|io|app)\.[a-z][a-z0-9_]{1,24}\.[a-z][a-z0-9_]{1,32}\b""")

    fun scan(text: String): List<PiiMatch> {
        if (text.isBlank()) return emptyList()
        val sample = if (text.length > 65_536) text.substring(0, 65_536) else text
        val matches = mutableListOf<PiiMatch>()

        // 1. Emails
        emailRegex.findAll(sample).take(8).forEach { m ->
            if (!m.value.endsWith(".png", true) && !m.value.endsWith(".jpg", true)) {
                matches.add(
                    PiiMatch(
                        category = PiiCategory.EMAIL,
                        label = PiiCategory.EMAIL.label,
                        matchedText = m.value,
                        startIndex = m.range.first,
                        endIndex = m.range.last + 1,
                    )
                )
            }
        }

        // 2. Location (requires both latitude and longitude in payload to minimize false positives)
        val latMatches = latRegex.findAll(sample).toList()
        val lonMatches = lonRegex.findAll(sample).toList()
        if (latMatches.isNotEmpty() && lonMatches.isNotEmpty()) {
            latMatches.take(4).forEach { m ->
                matches.add(
                    PiiMatch(
                        category = PiiCategory.LOCATION,
                        label = PiiCategory.LOCATION.label,
                        matchedText = m.value,
                        startIndex = m.range.first,
                        endIndex = m.range.last + 1,
                    )
                )
            }
            lonMatches.take(4).forEach { m ->
                matches.add(
                    PiiMatch(
                        category = PiiCategory.LOCATION,
                        label = PiiCategory.LOCATION.label,
                        matchedText = m.value,
                        startIndex = m.range.first,
                        endIndex = m.range.last + 1,
                    )
                )
            }
        }

        // 3. Advertising ID
        adIdRegex.findAll(sample).take(4).forEach { m ->
            val group = m.groups[1] ?: return@forEach
            matches.add(
                PiiMatch(
                    category = PiiCategory.ADVERTISING_ID,
                    label = PiiCategory.ADVERTISING_ID.label,
                    matchedText = group.value,
                    startIndex = group.range.first,
                    endIndex = group.range.last + 1,
                )
            )
        }

        // 4. Device IDs (IMEI with Luhn check, Android ID, MAC)
        imeiContextRegex.findAll(sample).take(4).forEach { m ->
            val group = m.groups[1] ?: return@forEach
            if (passesLuhn(group.value)) {
                matches.add(
                    PiiMatch(
                        category = PiiCategory.DEVICE_ID,
                        label = PiiCategory.DEVICE_ID.label,
                        matchedText = group.value,
                        startIndex = group.range.first,
                        endIndex = group.range.last + 1,
                    )
                )
            }
        }
        androidIdRegex.findAll(sample).take(4).forEach { m ->
            val group = m.groups[1] ?: return@forEach
            matches.add(
                PiiMatch(
                    category = PiiCategory.DEVICE_ID,
                    label = PiiCategory.DEVICE_ID.label,
                    matchedText = group.value,
                    startIndex = group.range.first,
                    endIndex = group.range.last + 1,
                )
            )
        }
        macRegex.findAll(sample).take(4).forEach { m ->
            if (m.value != "00:00:00:00:00:00" && !m.value.equals("02:00:00:00:00:00", true)) {
                matches.add(
                    PiiMatch(
                        category = PiiCategory.DEVICE_ID,
                        label = PiiCategory.DEVICE_ID.label,
                        matchedText = m.value,
                        startIndex = m.range.first,
                        endIndex = m.range.last + 1,
                    )
                )
            }
        }

        // 5. Phone numbers
        val seenPhoneRanges = HashSet<IntRange>()
        phoneContextRegex.findAll(sample).take(4).forEach { m ->
            val group = m.groups[1] ?: return@forEach
            seenPhoneRanges.add(group.range)
            matches.add(
                PiiMatch(
                    category = PiiCategory.PHONE,
                    label = PiiCategory.PHONE.label,
                    matchedText = group.value,
                    startIndex = group.range.first,
                    endIndex = group.range.last + 1,
                )
            )
        }
        e164PhoneRegex.findAll(sample).take(4).forEach { m ->
            if (seenPhoneRanges.none { it.first <= m.range.first && it.last >= m.range.last }) {
                matches.add(
                    PiiMatch(
                        category = PiiCategory.PHONE,
                        label = PiiCategory.PHONE.label,
                        matchedText = m.value,
                        startIndex = m.range.first,
                        endIndex = m.range.last + 1,
                    )
                )
            }
        }

        // 6. Contacts list
        contactsKeyRegex.findAll(sample).take(2).forEach { m ->
            matches.add(
                PiiMatch(
                    category = PiiCategory.CONTACTS,
                    label = PiiCategory.CONTACTS.label,
                    matchedText = m.value,
                    startIndex = m.range.first,
                    endIndex = m.range.last + 1,
                )
            )
        }

        // 7. Installed apps list
        val appKeyMatch = installedAppsKeyRegex.find(sample)
        if (appKeyMatch != null) {
            matches.add(
                PiiMatch(
                    category = PiiCategory.INSTALLED_APPS,
                    label = PiiCategory.INSTALLED_APPS.label,
                    matchedText = appKeyMatch.value,
                    startIndex = appKeyMatch.range.first,
                    endIndex = appKeyMatch.range.last + 1,
                )
            )
        } else {
            val pkgs = packageNameRegex.findAll(sample).map { it.value to it.range }.distinctBy { it.first }.toList()
            if (pkgs.size >= 4) {
                val first = pkgs.first()
                matches.add(
                    PiiMatch(
                        category = PiiCategory.INSTALLED_APPS,
                        label = PiiCategory.INSTALLED_APPS.label,
                        matchedText = "${first.first} (+${pkgs.size - 1} apps)",
                        startIndex = first.second.first,
                        endIndex = first.second.last + 1,
                    )
                )
            }
        }

        return matches.sortedBy { it.startIndex }
    }

    fun scanFlow(url: String, headersJson: String, requestBody: String): List<PiiMatch> {
        val combined = buildString {
            append(url)
            append('\n')
            append(headersJson)
            append('\n')
            append(requestBody)
        }
        return scan(combined)
    }

    fun summarizeCategoriesCsv(matches: List<PiiMatch>): String {
        return matches.map { it.category.key }.distinct().joinToString(",")
    }

    fun parseCategoriesCsv(csv: String): List<PiiCategory> {
        if (csv.isBlank()) return emptyList()
        return csv.split(',')
            .mapNotNull { token -> PiiCategory.entries.firstOrNull { it.key == token.trim() } }
            .distinct()
    }

    internal fun passesLuhn(digits: String): Boolean {
        if (digits.length < 14 || !digits.all { it.isDigit() }) return false
        var sum = 0
        var doubleDigit = false
        for (i in digits.length - 1 downTo 0) {
            var n = digits[i] - '0'
            if (doubleDigit) {
                n *= 2
                if (n > 9) n -= 9
            }
            sum += n
            doubleDigit = !doubleDigit
        }
        return sum % 10 == 0
    }
}
