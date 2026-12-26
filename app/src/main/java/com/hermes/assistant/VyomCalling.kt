package com.hermes.assistant

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Bundle
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager

/**
 * R: Vyom's own self-managed calling account. Registering it lets
 * TelecomManager route outgoing calls through VyomConnectionService
 * (Vyom's own call UI plumbing) instead of the system dialer. The
 * system dialer remains the fallback whenever this is not registered.
 */
internal object VyomCalling {

    private fun handle(context: Context): PhoneAccountHandle =
        PhoneAccountHandle(ComponentName(context, VyomConnectionService::class.java), "vyom_calls")

    private fun manager(context: Context): TelecomManager? =
        context.getSystemService(TelecomManager::class.java)

    fun isRegistered(context: Context): Boolean = try {
        manager(context)?.getPhoneAccount(handle(context)) != null
    } catch (_: Exception) {
        false
    }

    fun register(context: Context): String {
        val tm = manager(context) ?: return "TelecomManager is device par unavailable hai."
        if (context.checkSelfPermission(Manifest.permission.MANAGE_OWN_CALLS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return "MANAGE_OWN_CALLS permission mili nahi - app settings me Phone permission check karo."
        }
        val account = PhoneAccount.builder(handle(context), "Vyom Calling")
            .setCapabilities(PhoneAccount.CAPABILITY_SELF_MANAGED)
            .setShortDescription("Vyom self-managed calling")
            .setIcon(Icon.createWithResource(context, android.R.drawable.ic_dialog_info))
            .build()
        return try {
            tm.registerPhoneAccount(account)
            "Vyom Calling registered - ab calls Vyom ke through lag sakti hain."
        } catch (e: Exception) {
            "Register fail: ${e.message ?: e.javaClass.simpleName}"
        }
    }

    fun unregister(context: Context): String = try {
        manager(context)?.unregisterPhoneAccount(handle(context))
        "Vyom Calling off - calls wapas system dialer se jayengi."
    } catch (e: Exception) {
        "Unregister fail: ${e.message ?: e.javaClass.simpleName}"
    }

    fun placeCall(context: Context, number: String): Boolean {
        val tm = manager(context) ?: return false
        if (!isRegistered(context)) return false
        return try {
            val extras = Bundle().apply {
                putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle(context))
            }
            tm.placeCall(Uri.fromParts("tel", number, null), extras)
            true
        } catch (_: Exception) {
            false
        }
    }
}
