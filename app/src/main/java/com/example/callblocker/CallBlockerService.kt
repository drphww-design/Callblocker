package com.example.callblocker

import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import android.telecom.Call
import android.telecom.CallScreeningService
import android.telephony.PhoneStateListener
import android.telephony.SubscriptionManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager

class CallBlockerService : CallScreeningService() {

    override fun onScreenCall(details: Call.Details) {
        val allow = CallResponse.Builder().build()
        val block = CallResponse.Builder()
            .setDisallowCall(true)
            .setRejectCall(true)
            .setSkipCallLog(false)
            .setSkipNotification(true)
            .build()

        if (details.callDirection != Call.Details.DIRECTION_INCOMING) {
            respondToCall(details, allow); return
        }

        val prefs = getSharedPreferences("settings", MODE_PRIVATE)
        val enabled = prefs.getBoolean("enabled", true)
        val mode = prefs.getInt("mode", MODE_BOTH)
        val number = details.handle?.schemeSpecificPart
        val known = !number.isNullOrBlank() && isInContacts(number)

        fun decide(slot: Int?, via: String) {
            val simOk = mode == MODE_BOTH || (slot != null && slot + 1 == mode)
            val shouldBlock = enabled && simOk && !known
            val slotText = if (slot == null) "غير معروفة" else (slot + 1).toString()
            val line = "الشريحة: " + slotText +
                " | مسجّل: " + (if (known) "نعم" else "لا") +
                " | القرار: " + (if (shouldBlock) "حظر" else "سماح") +
                "\n" + via
            val old = prefs.getString("log", "") ?: ""
            val all = listOf(line) + old.split("\n\n").filter { it.isNotBlank() }
            prefs.edit().putString("log", all.take(5).joinToString("\n\n")).apply()
            respondToCall(details, if (shouldBlock) block else allow)
        }

        if (mode == MODE_BOTH) {
            decide(null, "الحظر على الشريحتين: لا حاجة لتحديد الشريحة")
            return
        }

        val fromHandle = slotFromHandle(details)
        if (fromHandle != null) {
            decide(fromHandle, "تم التحديد عبر حساب الاتصال")
            return
        }

        detectSlotByRinging { slot ->
            decide(slot, if (slot == null) "لم تُكتشف شريحة ترنّ" else "تم التحديد عبر حالة الرنين")
        }
    }

    private fun slotFromHandle(details: Call.Details): Int? {
        val handle = details.accountHandle
        if (handle == null) return null
        try {
            val subs = getSystemService(SubscriptionManager::class.java)
                .activeSubscriptionInfoList ?: return null
            var subId = -1
            if (Build.VERSION.SDK_INT >= 30) {
                subId = getSystemService(TelephonyManager::class.java).getSubscriptionId(handle)
            }
            val match = subs.firstOrNull {
                it.subscriptionId == subId || it.subscriptionId.toString() == handle.id
            }
            return match?.simSlotIndex
        } catch (e: Exception) {
            return null
        }
    }

    private fun detectSlotByRinging(onResult: (Int?) -> Unit) {
        val subs = try {
            getSystemService(SubscriptionManager::class.java).activeSubscriptionInfoList
        } catch (e: Exception) {
            null
        }
        if (subs == null || subs.isEmpty()) {
            onResult(null); return
        }

        val baseTm = getSystemService(TelephonyManager::class.java)
        val cleanups = mutableListOf<() -> Unit>()
        var done = false

        fun finish(slot: Int?) {
            if (done) return
            done = true
            for (c in cleanups) {
                try {
                    c()
                } catch (e: Exception) {
                }
            }
            onResult(slot)
        }

        for (s in subs) {
            val slotIndex = s.simSlotIndex
            val tm = baseTm.createForSubscriptionId(s.subscriptionId)
            try {
                if (Build.VERSION.SDK_INT >= 31) {
                    val cb = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                        override fun onCallStateChanged(state: Int) {
                            if (state == TelephonyManager.CALL_STATE_RINGING) finish(slotIndex)
                        }
                    }
                    tm.registerTelephonyCallback(mainExecutor, cb)
                    cleanups.add { tm.unregisterTelephonyCallback(cb) }
                } else {
                    val l = object : PhoneStateListener() {
                        override fun onCallStateChanged(state: Int, phoneNumber: String?) {
                            if (state == TelephonyManager.CALL_STATE_RINGING) finish(slotIndex)
                        }
                    }
                    tm.listen(l, PhoneStateListener.LISTEN_CALL_STATE)
                    cleanups.add { tm.listen(l, PhoneStateListener.LISTEN_NONE) }
                }
            } catch (e: Exception) {
            }
        }

        Handler(Looper.getMainLooper()).postDelayed({ finish(null) }, 2500)
    }

    private fun isInContacts(number: String): Boolean {
        val uri = Uri.withAppendedPath(
            ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number)
        )
        contentResolver.query(
            uri, arrayOf(ContactsContract.PhoneLookup._ID), null, null, null
        )?.use { return it.count > 0 }
        return false
    }

    companion object {
        const val MODE_BOTH = 0
        const val MODE_SIM1 = 1
        const val MODE_SIM2 = 2
    }
}
