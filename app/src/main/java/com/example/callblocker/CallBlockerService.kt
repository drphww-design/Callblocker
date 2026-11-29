package com.example.callblocker

import android.net.Uri
import android.provider.ContactsContract
import android.telecom.Call
import android.telecom.CallScreeningService
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager

class CallBlockerService : CallScreeningService() {

    override fun onScreenCall(details: Call.Details) {
        val prefs = getSharedPreferences("settings", MODE_PRIVATE)
        val enabled = prefs.getBoolean("enabled", true)
        val mode = prefs.getInt("mode", MODE_BOTH)

        val allow = CallResponse.Builder().build()
        val block = CallResponse.Builder()
            .setDisallowCall(true)
            .setRejectCall(true)
            .setSkipCallLog(false)
            .setSkipNotification(true)
            .build()

        if (!enabled || details.callDirection != Call.Details.DIRECTION_INCOMING) {
            respondToCall(details, allow); return
        }

        if (mode != MODE_BOTH) {
            val slot = slotOf(details)
            if (slot == null || slot + 1 != mode) {
                respondToCall(details, allow); return
            }
        }

        val number = details.handle?.schemeSpecificPart
        if (number.isNullOrBlank() || !isInContacts(number)) {
            respondToCall(details, block)
        } else {
            respondToCall(details, allow)
        }
    }

    private fun slotOf(details: Call.Details): Int? {
        try {
            val handle = details.accountHandle
            if (handle == null) return null
            val tm = getSystemService(TelephonyManager::class.java)
                .createForPhoneAccountHandle(handle)
            if (tm == null) return null
            val info = getSystemService(SubscriptionManager::class.java)
                .getActiveSubscriptionInfo(tm.subscriptionId)
            return info?.simSlotIndex
        } catch (e: SecurityException) {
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
