package com.scanipcamera.app.data.ddns

import java.text.Normalizer
import kotlin.random.Random

/** Gợi ý tên miền DDNS và ghi chú nhận diện đầu ghi (SN/MAC) trên máy chủ. */
object DdnsNaming {
    private const val MIN_LEN = 3
    private const val MAX_LEN = 40
    private val VALID = Regex("^[a-z0-9](?:[a-z0-9-]*[a-z0-9])?$")

    fun suggestPrefix(customerName: String?, siteName: String?, model: String, serial: String): String {
        slugify(customerName, keepWordBreaks = false)?.let { return it }
        slugify(siteName, keepWordBreaks = true)?.let { return it }
        val modelPart = model.substringAfterLast('-').lowercase().filter { it in 'a'..'z' || it in '0'..'9' }
        val serialPart = serial.lowercase().filter { it in 'a'..'z' || it in '0'..'9' }.takeLast(4)
        val fallback = listOf(modelPart, serialPart).filter { it.isNotEmpty() }.joinToString("-")
        if (isValidPrefix(fallback)) return fallback
        return "daughi-" + Random.nextInt(1000, 10000)
    }

    fun isValidPrefix(prefix: String): Boolean =
        prefix.length in MIN_LEN..MAX_LEN && VALID.matches(prefix)

    fun buildDeviceNote(serial: String, mac: String): String =
        "SN:${serial.trim()}; MAC:${normalizeMac(mac)}; tạo từ app Scan IP"

    fun noteMatchesDevice(note: String?, serial: String, mac: String): Boolean {
        if (note.isNullOrBlank()) return false
        val tokens = note.split(';').map { it.trim() }
        val s = serial.trim()
        if (s.isNotEmpty() && tokens.any { it.equals("SN:$s", ignoreCase = true) }) return true
        val m = normalizeMac(mac)
        return m.isNotEmpty() && tokens.any { it.equals("MAC:$m", ignoreCase = true) }
    }

    private fun normalizeMac(mac: String): String = mac.trim().lowercase().replace('-', ':')

    private fun slugify(text: String?, keepWordBreaks: Boolean): String? {
        if (text.isNullOrBlank()) return null
        val base = text.trim().lowercase().replace('đ', 'd')
        val noMarks = Normalizer.normalize(base, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
        val words = if (keepWordBreaks) noMarks else noMarks.replace(Regex("\\s+"), "")
        val slug = words.replace(Regex("[^a-z0-9]+"), "-").trim('-').take(MAX_LEN).trim('-')
        return slug.takeIf { isValidPrefix(it) }
    }

    private val PREFERRED_ROOTS = listOf("cameratuson.com", "cameratrungthuc.com")

    /** cameratuson.com trước, rồi cameratrungthuc.com, rồi các tên miền khác giữ thứ tự máy chủ trả về. */
    fun orderRoots(roots: List<RootDomain>): List<RootDomain> =
        roots.withIndex().sortedWith(compareBy({ PREFERRED_ROOTS.indexOf(it.value.domain.lowercase()).let { p -> if (p < 0) PREFERRED_ROOTS.size else p } }, { it.index }))
            .map { it.value }

    fun defaultRootId(roots: List<RootDomain>): Int? = orderRoots(roots).firstOrNull()?.id
}
