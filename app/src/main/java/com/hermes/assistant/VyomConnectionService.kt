package com.hermes.assistant

import android.telecom.Connection
import android.telecom.ConnectionRequest
import android.telecom.ConnectionService
import android.telecom.DisconnectCause

/**
 * O (N3-A scaffold): self-managed calling hook declared in the manifest
 * (MANAGE_OWN_CALLS). Deliberately dormant: Vyom never registers a
 * PhoneAccount with this service, so Android never routes calls here and
 * the system-dialer path (TelecomManager.placeCall in MainActivity, under
 * TelecomSafetyPolicy) stays the only caller. If a future in-app calling
 * UI lands, connections are created here; until then any stray connection
 * ends immediately with a clear cause instead of hanging fake-active.
 */
internal class VyomConnectionService : ConnectionService() {

    override fun onCreateOutgoingConnection(connectionId: String, request: ConnectionRequest): Connection =
        endImmediately(connectionId)

    override fun onCreateIncomingConnection(connectionId: String, request: ConnectionRequest): Connection =
        endImmediately(connectionId)

    private fun endImmediately(connectionId: String): Connection {
        val connection = createConnection(connectionId)
        connection.setDisconnected(
            DisconnectCause(
                DisconnectCause.ERROR,
                "Vyom in-app calling abhi active nahi hai - system dialer use hota hai."
            )
        )
        connection.destroy()
        return connection
    }
}
