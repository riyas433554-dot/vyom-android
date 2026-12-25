package com.hermes.assistant

import android.telecom.ConnectionService

/**
 * O (N3-A scaffold): self-managed calling hook declared in the manifest
 * (MANAGE_OWN_CALLS + BIND_TELECOM_CONNECTION_SERVICE). Deliberately
 * dormant: Vyom never registers a PhoneAccount with this service, so
 * Android never routes calls here and the system-dialer path
 * (TelecomManager.placeCall in MainActivity, under TelecomSafetyPolicy)
 * stays the only caller. The inherited ConnectionService defaults
 * reject any stray connection instead of hanging fake-active. A future
 * in-app calling UI would override onCreateIncoming/OutgoingConnection.
 */
internal class VyomConnectionService : ConnectionService()
