package com.example.messaggi

import android.app.*
import android.content.*
import android.provider.Telephony

class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val msgs = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        val addr = msgs.firstOrNull()?.displayOriginatingAddress ?: return
        val body = msgs.joinToString("") { it.displayMessageBody ?: "" }
        try {
            val cv = ContentValues().apply {
                put("address", addr); put("body", body)
                put("date", System.currentTimeMillis()); put("read", 0)
            }
            ctx.contentResolver.insert(Telephony.Sms.Inbox.CONTENT_URI, cv)
        } catch (e: Exception) {}
        try {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel("sms", "Messages", NotificationManager.IMPORTANCE_HIGH))
            val pi = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            val n = Notification.Builder(ctx, "sms")
                .setSmallIcon(android.R.drawable.sym_action_chat)
                .setContentTitle(Repo.nameFor(ctx, addr) ?: addr)
                .setContentText(body)
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build()
            nm.notify(addr.hashCode(), n)
        } catch (e: Exception) {}
    }
}

class SentReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val uri = intent.data ?: return
        Repo.markType(ctx, uri, if (resultCode == Activity.RESULT_OK) 2 else 5)
    }
}

class MmsReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {}
}

class RespondService : Service() {
    override fun onBind(intent: Intent?) = null
}
