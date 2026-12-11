package com.example.messaggi

import android.accounts.AccountManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import android.provider.Telephony
import android.telephony.SmsManager
import android.telephony.SubscriptionManager

data class Conv(val threadId: Long, val address: String, val name: String, val snippet: String, val date: Long, val unread: Boolean)
data class Msg(val id: Long, val body: String, val date: Long, val mine: Boolean, val type: Int)
data class PContact(val name: String, val number: String, val srcKey: String)
data class Src(val key: String, val label: String)

object Repo {
    fun digits(s: String) = s.filter { it.isDigit() }.takeLast(9)

    fun isDefault(ctx: Context): Boolean =
        try { Telephony.Sms.getDefaultSmsPackage(ctx) == ctx.packageName } catch (e: Exception) { false }

    fun nameFor(ctx: Context, number: String): String? = try {
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        ctx.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
    } catch (e: Exception) { null }

    fun conversations(ctx: Context): List<Conv> {
        val out = LinkedHashMap<Long, Conv>()
        val unread = HashSet<Long>()
        val names = HashMap<String, String?>()
        try {
            ctx.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                arrayOf("thread_id", "address", "body", "date", "read", "type"),
                null, null, "date DESC"
            )?.use { c ->
                while (c.moveToNext()) {
                    val t = c.getLong(0)
                    if (c.getInt(4) == 0 && c.getInt(5) == 1) unread.add(t)
                    if (!out.containsKey(t)) {
                        val addr = c.getString(1) ?: ""
                        val nm = names.getOrPut(addr) { nameFor(ctx, addr) } ?: addr
                        out[t] = Conv(t, addr, nm, c.getString(2) ?: "", c.getLong(3), false)
                    }
                }
            }
        } catch (e: Exception) {}
        return out.values.map { it.copy(unread = it.threadId in unread) }
    }

    fun messages(ctx: Context, threadId: Long): List<Msg> {
        val out = ArrayList<Msg>()
        try {
            ctx.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                arrayOf("_id", "body", "date", "type"),
                "thread_id=?", arrayOf(threadId.toString()), "date ASC"
            )?.use { c ->
                while (c.moveToNext()) {
                    val type = c.getInt(3)
                    out.add(Msg(c.getLong(0), c.getString(1) ?: "", c.getLong(2), type != 1, type))
                }
            }
        } catch (e: Exception) {}
        return out
    }

    fun markRead(ctx: Context, threadId: Long) {
        try {
            val w = "thread_id=? AND read=0"
            val a = arrayOf(threadId.toString())
            val n = ctx.contentResolver.query(Telephony.Sms.CONTENT_URI, arrayOf("_id"), w, a, null)?.use { it.count } ?: 0
            if (n > 0) ctx.contentResolver.update(Telephony.Sms.CONTENT_URI, ContentValues().apply { put("read", 1) }, w, a)
        } catch (e: Exception) {}
    }

    fun markAllRead(ctx: Context) {
        try {
            ctx.contentResolver.update(Telephony.Sms.CONTENT_URI, ContentValues().apply { put("read", 1) }, "read=0", null)
        } catch (e: Exception) {}
    }

    fun deleteThread(ctx: Context, threadId: Long) {
        try { ctx.contentResolver.delete(Telephony.Sms.CONTENT_URI, "thread_id=?", arrayOf(threadId.toString())) } catch (e: Exception) {}
    }

    fun deleteMsg(ctx: Context, id: Long) {
        try { ctx.contentResolver.delete(Uri.parse("content://sms/$id"), null, null) } catch (e: Exception) {}
    }

    fun markType(ctx: Context, uri: Uri?, type: Int) {
        if (uri == null) return
        try { ctx.contentResolver.update(uri, ContentValues().apply { put("type", type) }, null, null) } catch (e: Exception) {}
    }

    fun threadFor(ctx: Context, address: String): Long =
        try { Telephony.Threads.getOrCreateThreadId(ctx, address) } catch (e: Exception) { 0L }

    fun sims(ctx: Context): List<Pair<Int, Int>> = try {
        ctx.getSystemService(SubscriptionManager::class.java)?.activeSubscriptionInfoList
            ?.map { (it.simSlotIndex + 1) to it.subscriptionId }?.sortedBy { it.first } ?: emptyList()
    } catch (e: Exception) { emptyList() }

    private fun sentIntent(ctx: Context, uri: Uri?): PendingIntent {
        val i = Intent(ctx, SentReceiver::class.java)
        if (uri != null) i.data = uri
        return PendingIntent.getBroadcast(ctx, 0, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    // Ritorna null se ok, "NODEFAULT" se il messaggio parte ma non si può salvare, altrimenti il testo dell'errore
    fun send(ctx: Context, address: String, body: String, subId: Int?): String? {
        var uri: Uri? = null
        try {
            val cv = ContentValues().apply {
                put("address", address); put("body", body)
                put("date", System.currentTimeMillis()); put("read", 1)
            }
            uri = ctx.contentResolver.insert(Telephony.Sms.Outbox.CONTENT_URI, cv)
        } catch (e: Exception) {}
        try {
            @Suppress("DEPRECATION")
            val sm = if (subId != null && subId >= 0) SmsManager.getSmsManagerForSubscriptionId(subId) else SmsManager.getDefault()
            val parts = sm.divideMessage(body)
            val pis = ArrayList<PendingIntent>()
            repeat(parts.size) { pis.add(sentIntent(ctx, uri)) }
            sm.sendMultipartTextMessage(address, null, parts, pis, null)
        } catch (e: Exception) {
            markType(ctx, uri, 5)
            return e.message ?: "Errore"
        }
        return if (uri == null) "NODEFAULT" else null
    }

    private val skipTypes = listOf("whatsapp", "telegram", "signal", "facebook", "instagram", "twitter", "viber", "linkedin", "skype", "tachyon")

    private fun classify(type: String?, name: String?): String {
        val t = (type ?: "").lowercase()
        val n = (name ?: "").lowercase()
        return when {
            t == "com.google" -> "g:$name"
            t.contains("sim") -> if (t.contains("2") || n.contains("sim2") || n.contains("sim 2")) "sim2" else "sim1"
            skipTypes.any { t.contains(it) } -> "skip"
            else -> "phone"
        }
    }

    fun contacts(ctx: Context): List<PContact> {
        val res = ArrayList<PContact>()
        val seen = HashSet<String>()
        fun add(n: String, num: String, key: String) {
            if (num.isNotBlank() && seen.add(key + "|" + digits(num))) res.add(PContact(n.ifBlank { num }, num, key))
        }
        val acc = HashMap<Long, String>()
        try {
            ctx.contentResolver.query(
                ContactsContract.RawContacts.CONTENT_URI,
                arrayOf("_id", "account_type", "account_name"),
                "deleted=0", null, null
            )?.use { c -> while (c.moveToNext()) acc[c.getLong(0)] = classify(c.getString(1), c.getString(2)) }
        } catch (e: Exception) {}
        try {
            ctx.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf("display_name", "data1", "raw_contact_id"), null, null, null
            )?.use { c ->
                while (c.moveToNext()) {
                    val key = acc[c.getLong(2)] ?: "phone"
                    if (key != "skip") add(c.getString(0) ?: "", c.getString(1) ?: "", key)
                }
            }
        } catch (e: Exception) {}
        try {
            val subs = ctx.getSystemService(SubscriptionManager::class.java)?.activeSubscriptionInfoList ?: emptyList()
            if (subs.isEmpty()) readIcc(ctx, Uri.parse("content://icc/adn"), "sim1") { n, num, k -> add(n, num, k) }
            else subs.forEach {
                readIcc(ctx, Uri.parse("content://icc/adn/subId/${it.subscriptionId}"), "sim${it.simSlotIndex + 1}") { n, num, k -> add(n, num, k) }
            }
        } catch (e: Exception) {}
        return res.sortedBy { it.name.lowercase() }
    }

    private fun readIcc(ctx: Context, uri: Uri, key: String, add: (String, String, String) -> Unit) {
        try {
            ctx.contentResolver.query(uri, arrayOf("name", "number"), null, null, null)?.use { c ->
                while (c.moveToNext()) add(c.getString(0) ?: "", c.getString(1) ?: "", key)
            }
        } catch (e: Exception) {}
    }

    fun sources(ctx: Context, list: List<PContact>): List<Src> {
        val m = LinkedHashMap<String, Src>()
        m["all"] = Src("all", "All")
        m["sim1"] = Src("sim1", "SIM 1")
        m["sim2"] = Src("sim2", "SIM 2")
        m["phone"] = Src("phone", "Phone")
        try {
            AccountManager.get(ctx).getAccountsByType("com.google").forEach { m["g:" + it.name] = Src("g:" + it.name, it.name) }
        } catch (e: Exception) {}
        list.map { it.srcKey }.filter { it.startsWith("g:") }.forEach { m.getOrPut(it) { Src(it, it.removePrefix("g:")) } }
        return m.values.toList()
    }
}
