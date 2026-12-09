package com.jimz011apps.hki7.data

import androidx.core.net.toUri
import android.content.Intent
import android.nfc.FormatException
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.TagLostException
import android.nfc.tech.Ndef
import android.nfc.tech.NdefFormatable
import androidx.core.content.IntentCompat
import java.io.IOException

private const val HA_TAG_HOST = "www.home-assistant.io"
private const val HA_TAG_PATH_PREFIX = "/tag/"

/** The exact URL shape the official Home Assistant app writes to a tag. Tapping it fires the same
 *  `tag_scanned` event regardless of which app wrote it, which is the point: HKI 7 tags and
 *  official-app tags are interchangeable. */
fun homeAssistantTagUri(tagId: String): String = "https://$HA_TAG_HOST$HA_TAG_PATH_PREFIX$tagId"

/** The raw [Tag] off a dispatched NFC intent, for the write path (which needs a live handle to
 *  open a connection, not just the parsed identifier [extractTagId] returns). */
fun extractTag(intent: Intent): Tag? =
    IntentCompat.getParcelableExtra(intent, NfcAdapter.EXTRA_TAG, Tag::class.java)

/** Reads the tag identifier out of a dispatched NFC intent (foreground dispatch in MainActivity, or
 *  the manifest's NDEF_DISCOVERED filter on NfcTagReaderActivity). Recognizes the Home Assistant tag URL, falls back
 *  to a plain-text NDEF payload, and finally to the tag's own hardware serial so an unformatted
 *  (never-written) tag still reads as *something* identifiable. */
fun extractTagId(intent: Intent): String? {
    val messages = IntentCompat.getParcelableArrayExtra(intent, NfcAdapter.EXTRA_NDEF_MESSAGES, NdefMessage::class.java)
        ?.filterIsInstance<NdefMessage>()
        .orEmpty()

    for (message in messages) {
        for (record in message.records) {
            homeAssistantTagIdFromRecord(record)?.let { return it }
        }
        for (record in message.records) {
            plainTextFromRecord(record)?.let { return it }
        }
    }

    val serial = intent.getByteArrayExtra(NfcAdapter.EXTRA_ID) ?: return null
    return serial.joinToString("") { "%02X".format(it) }
}

private fun homeAssistantTagIdFromRecord(record: NdefRecord): String? {
    if (record.tnf != NdefRecord.TNF_WELL_KNOWN || !record.type.contentEquals(NdefRecord.RTD_URI)) return null
    val uri = runCatching { record.toUri() }.getOrNull() ?: return null
    if (uri.host != HA_TAG_HOST) return null
    val id = uri.path?.removePrefix(HA_TAG_PATH_PREFIX)?.trim('/')
    return id?.takeIf { it.isNotBlank() }
}

private fun plainTextFromRecord(record: NdefRecord): String? {
    val isText = record.tnf == NdefRecord.TNF_WELL_KNOWN && record.type.contentEquals(NdefRecord.RTD_TEXT)
    val isMimeText = record.tnf == NdefRecord.TNF_MIME_MEDIA && record.type.toString(Charsets.US_ASCII) == "text/plain"
    if (!isText && !isMimeText) return null
    return runCatching {
        if (isText) {
            // RTD_TEXT payload: byte 0 is status (bit 6 = encoding, low 6 bits = language-code
            // length), followed by that many bytes of language code, then the text itself.
            val payload = record.payload
            val languageCodeLength = payload[0].toInt() and 0x3F
            val encoding = if (payload[0].toInt() and 0x80 != 0) Charsets.UTF_16 else Charsets.UTF_8
            String(payload, 1 + languageCodeLength, payload.size - 1 - languageCodeLength, encoding)
        } else {
            String(record.payload, Charsets.UTF_8)
        }
    }.getOrNull()?.trim()?.takeIf { it.isNotBlank() }
}

/** Why a write attempt failed, for a specific message in the UI rather than a generic "didn't work". */
sealed class NfcWriteException(message: String) : Exception(message) {
    object ReadOnly : NfcWriteException("Tag is read-only")
    object TooSmall : NfcWriteException("Tag does not have enough storage for this link")
    object Unsupported : NfcWriteException("Tag does not support NFC Data Exchange Format (NDEF)")
    object ConnectionLost : NfcWriteException("Tag was moved away before the write finished")
}

/** Writes a well-known URI record onto [tag], formatting it first if it has never held NDEF data
 *  before. Overwriting an already-written tag (the "edit" case) takes the same path as writing a
 *  blank one — [Ndef.writeNdefMessage] replaces whatever was there.
 *
 *  With [appPackage], an Android Application Record for that package follows the URI. That is the
 *  only way a closed HKI 7 receives the tap: home-assistant.io links are App-Link verified for the
 *  official app, so without the record Android hands the tag to it, or to the browser when it is
 *  not installed. The URI stays first, so the tag id still reads everywhere (iPhones, the official
 *  app while it is open). Like the official app, a tag too small for both gets the URI alone. */
fun writeUri(tag: Tag, uri: String, appPackage: String? = null): Result<Unit> {
    val uriRecord = NdefRecord.createUri(uri.toUri())
    val plainMessage = NdefMessage(arrayOf(uriRecord))
    val message = appPackage
        ?.let { NdefMessage(arrayOf(uriRecord, NdefRecord.createApplicationRecord(it))) }
        ?: plainMessage
    return try {
        val ndef = Ndef.get(tag)
        if (ndef != null) {
            ndef.connect()
            try {
                if (!ndef.isWritable) return Result.failure(NfcWriteException.ReadOnly)
                val fitting = listOf(message, plainMessage).firstOrNull { it.toByteArray().size <= ndef.maxSize }
                    ?: return Result.failure(NfcWriteException.TooSmall)
                ndef.writeNdefMessage(fitting)
                Result.success(Unit)
            } finally {
                val _ = runCatching { ndef.close() }
            }
        } else {
            val formatable = NdefFormatable.get(tag) ?: return Result.failure(NfcWriteException.Unsupported)
            formatable.connect()
            try {
                formatable.format(message)
                Result.success(Unit)
            } finally {
                val _ = runCatching { formatable.close() }
            }
        }
    } catch (_: TagLostException) {
        Result.failure(NfcWriteException.ConnectionLost)
    } catch (_: FormatException) {
        Result.failure(NfcWriteException.Unsupported)
    } catch (e: IOException) {
        Result.failure(NfcWriteException.ConnectionLost)
    }
}

/** The Settings › NFC tags Write tab's handoff: while it is waiting for a tap, it claims the next
 *  one here so `MainActivity`'s dispatch treats it as a write instead of the default read-and-
 *  report-to-Home-Assistant behavior. Cleared on success, cancel, or leaving the screen. */
object NfcTagManager {
    var pendingWrite: ((Tag) -> Unit)? = null

    private const val EXTRA_CONSUMED = "com.jimz011apps.hki7.extra.NFC_CONSUMED"

    /** The catch-all dispatch for tags no NDEF or tech filter matched. Deprecated in the SDK, but
     * foreground dispatch still delivers it for such tags, so it has to keep being recognised. */
    @Suppress("DEPRECATION")
    private val ACTION_TAG_DISCOVERED_FALLBACK = NfcAdapter.ACTION_TAG_DISCOVERED

    /** Claims a dispatched intent exactly once. Android can recreate an activity with its original
     * intent, so clearing an in-memory queue alone is not enough to prevent the same tag scan from
     * being submitted again after a configuration change. */
    fun claim(intent: Intent): Boolean {
        if (intent.getBooleanExtra(EXTRA_CONSUMED, false)) return false
        val isNfcDispatch = intent.action == NfcAdapter.ACTION_NDEF_DISCOVERED ||
            intent.action == ACTION_TAG_DISCOVERED_FALLBACK ||
            intent.action == NfcAdapter.ACTION_TECH_DISCOVERED
        if (!isNfcDispatch) return false
        intent.putExtra(EXTRA_CONSUMED, true)
        return true
    }
}
