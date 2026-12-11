package com.example.messaggi

import android.accounts.AccountManager
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.provider.Telephony
import android.telephony.SmsManager
import android.telephony.SubscriptionManager

data class Conv(val threadId: Long, val address: String, val name: String, val snippet: String, val date: Long, val unread: Boolean)
data class Msg(val id: Long, val body: String, val date: Long, val mine: Boolean)
data class PContact(val name: String, val number: String, val srcKey: String)
data class Src(val key: String, val label: String)

object Repo {
    fun digits(s: String) = s.filter { it.isDigit() }.takeLast(9)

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
                while (c.moveToNext()) out.add(Msg(c.getLong(0), c.getString(1) ?: "", c.getLong(2), c.getInt(3) != 1))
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

    fun threadFor(ctx: Context, address: String): Long =
        try { Telephony.Threads.getOrCreateThreadId(ctx, address) } catch (e: Exception) { 0L }

    fun send(ctx: Context, address: String, body: String) {
        try {
            val sm = if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(SmsManager::class.java)
            else @Suppress("DEPRECATION") SmsManager.getDefault()
            sm.sendMultipartTextMessage(address, null, sm.divideMessage(body), null, null)
        } catch (e: Exception) {}
        try {
            val cv = ContentValues().apply {
                put("address", address); put("body", body)
                put("date", System.currentTimeMillis()); put("read", 1)
            }
            ctx.contentResolver.insert(Telephony.Sms.Sent.CONTENT_URI, cv)
        } catch (e: Exception) {}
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
                arrayOf(ContactsContract.RawContacts._ID, ContactsContract.RawContacts.ACCOUNT_TYPE, ContactsContract.RawContacts.ACCOUNT_NAME),
                "deleted=0", null, null
            )?.use { c -> while (c.moveToNext()) acc[c.getLong(0)] = classify(c.getString(1), c.getString(2)) }
        } catch (e: Exception) {}
        try {
            val P = ContactsContract.CommonDataKinds.Phone
            ctx.contentResolver.query(
                P.CONTENT_URI, arrayOf(P.DISPLAY_NAME, P.NUMBER, P.RAW_CONTACT_ID), null, null, null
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
