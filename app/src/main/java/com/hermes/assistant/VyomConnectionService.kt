package com.hermes.assistant

import android.telecom.Connection
import android.telecom.ConnectionRequest
import android.telecom.ConnectionService
import android.telecom.DisconnectCause
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager

/**
 * R: Vyom's self-managed calling service (declared in the manifest
 * with MANAGE_OWN_CALLS + BIND_TELECOM_CONNECTION_SERVICE). Outgoing
 * calls placed through the registered Vyom Calling account land here
 * as live audio connections. Incoming self-managed calls are not
 * supported yet (no in-app incoming UI) and are ended immediately
 * with a clear cause instead of hanging. When the Vyom Calling
 * account is NOT registered, Android never routes here and the
 * system dialer path stays the only caller (Batch O behavior).
 *
 * SDK 36 note: only the PhoneAccountHandle-based overrides exist
 * (the old String-callId variants were removed), and Connection has
 * no setAudioMode - audio mode is steered via setAudioModeIsVoip.
 */
internal class VyomConnectionService : ConnectionService() {

    private fun outgoing(request: ConnectionRequest): Connection {
        val connection = object : Connection() { }
        connection.setConnectionCapabilities(Connection.CAPABILITY_MUTE)
        // PSTN-style call: Telecom keeps managing the audio mode.
        connection.setAudioModeIsVoip(false)
        val address = request.address
        if (address != null) {
            try {
                connection.setAddress(address, TelecomManager.PRESENTATION_ALLOWED)
                connection.setCallerDisplayName(
                    address.schemeSpecificPart,
                    TelecomManager.PRESENTATION_ALLOWED
                )
            } catch (_: Exception) {
                // Display extras are cosmetic; never fail the call over them.
            }
        }
        connection.setActive()
        return connection
    }

    private fun incoming(): Connection {
        val connection = object : Connection() { }
        connection.setDisconnected(
            DisconnectCause(
                DisconnectCause.OTHER,
                "Vyom Calling incoming abhi supported nahi hai - system dialer use karo."
            )
        )
        connection.destroy()
        return connection
    }

    override fun onCreateOutgoingConnection(
        connectionAccount: PhoneAccountHandle,
        request: ConnectionRequest
    ): Connection = outgoing(request)

    override fun onCreateIncomingConnection(
        connectionAccount: PhoneAccountHandle,
        request: ConnectionRequest
    ): Connection = incoming()

    override fun onCreateOutgoingConnectionFailed(
        connectionAccount: PhoneAccountHandle,
        request: ConnectionRequest
    ) {
        // Nothing to clean up: no connection object was handed out.
    }
}
