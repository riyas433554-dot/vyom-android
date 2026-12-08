package com.hermes.assistant

internal class SessionExpiredException : IllegalStateException(
    "Saved Vyom session expired. Pair Vyom again."
)

internal object SessionPolicy {
    fun requireAccessToken(token: String?): String {
        return token?.takeIf { it.isNotBlank() } ?: throw SessionExpiredException()
    }

    fun isUnauthorizedStatus(statusCode: Int): Boolean =
        statusCode == 401
}
