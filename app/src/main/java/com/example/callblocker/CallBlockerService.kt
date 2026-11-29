package com.example.callblocker

import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.telecom.Call
import android.telecom.CallScreeningService
import android.telecom.PhoneAccount
import android.telecom.TelecomManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager

class CallBlockerService : CallScreeningService() {

    private var info = ""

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
        val slot = slotOf(details)
        val simOk = mode == MODE_BOTH || (slot != null && slot + 1 == mode)
        val shouldBlock = enabled && simOk && !known

        val slotText = if (slot == null) "غير معروفة" else (slot + 1).toString()
        val line = "الشريحة: " + slotText +
            " | مسجّل: " + (if (known) "نعم" else "لا") +
            " | القرار: " + (if (shouldBlock) "حظر" else "سماح") +
            "\n" + info
        val old = prefs.getString("log", "") ?: ""
        val all = listOf(line) + old.split("\n\n").filter { it.isNotBlank() }
        prefs.edit().putString("log", all.take(5).joinToString("\n\n")).apply()

        respondToCall(details, if (shouldBlock) block else allow)
    }

    private fun slotOf(details: Call.Details): Int? {
        val handle = details.accountHandle
        if (handle == null) {
            info = "لا يوجد حساب اتصال"
            return null
        }
        try {
            val sm = getSystemService(SubscriptionManager::class.java)
            val subs = sm.activeSubscriptionInfoList ?: emptyList()
            val tm = getSystemService(TelephonyManager::class.java)

            var subId = -1
            if (Build.VERSION.SDK_INT >= 30) {
                try {
                    subId = tm.getSubscriptionId(handle)
                } catch (e: Exception) {
                }
            }
            if (subId < 0) {
                try {
                    val t2 = tm.createForPhoneAccountHandle(handle)
                    if (t2 != null) subId = t2.subscriptionId
                } catch (e: Exception) {
                }
            }
            info = "handle=" + handle.id + " subId=" + subId +
                " subs=" + subs.joinToString { it.subscriptionId.toString() + ":" + it.simSlotIndex }

            var match = subs.firstOrNull { it.subscriptionId == subId }
            if (match == null) {
                match = subs.firstOrNull { it.subscriptionId.toString() == handle.id }
            }
            if (match != null) return match.simSlotIndex

            val telecom = getSystemService(TelecomManager::class.java)
            val simAccounts = telecom.callCapablePhoneAccounts.filter {
                val acc = telecom.getPhoneAccount(it)
                acc != null && acc.hasCapabilities(PhoneAccount.CAPABILITY_SIM_SUBSCRIPTION)
            }
            val idx = simAccounts.indexOf(handle)
            info = info + " idx=" + idx
            if (idx >= 0) return idx
            return null
        } catch (e: SecurityException) {
            info = "خطأ في الصلاحيات"
            return null
        }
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
