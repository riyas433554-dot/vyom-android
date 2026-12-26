package com.hermes.assistant

import android.telecom.Connection
import android.telecom.ConnectionRequest
import android.telecom.ConnectionService
import android.telecom.DisconnectCause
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
 */
internal class VyomConnectionService : ConnectionService() {

    override fun onCreateOutgoingConnection(
        connectionId: String,
        request: ConnectionRequest
    ): Connection {
        val connection = object : Connection() { }
        connection.setConnectionCapabilities(Connection.CAPABILITY_MUTE)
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
        connection.setAudioMode(Connection.AUDIO_MODE_IN_CALL)
        connection.setActive()
        return connection
    }

    override fun onCreateIncomingConnection(
        connectionId: String,
        request: ConnectionRequest
    ): Connection {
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

    override fun onCreateOutgoingConnectionFailed(
        connectionId: String,
        request: ConnectionRequest
    ) {
        // Nothing to clean up: no connection object was handed out.
    }
}
