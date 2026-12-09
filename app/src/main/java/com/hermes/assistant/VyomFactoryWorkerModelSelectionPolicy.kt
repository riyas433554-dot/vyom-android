package com.hermes.assistant

/** Migrates only the retired built-in Nemotron default; owner-selected custom IDs are preserved. */
internal object VyomFactoryWorkerModelSelectionPolicy {
    const val LEGACY_NVIDIA_MODEL_ID = "nvidia/nemotron-3-super-120b-a12b"

    fun resolve(providerId: String, savedModelId: String?): String? {
        val saved = savedModelId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return if (providerId == NvidiaNemotronWorkerModelProvider.PROVIDER_ID &&
            saved == LEGACY_NVIDIA_MODEL_ID
        ) {
            NvidiaNemotronWorkerModelProvider.DEFAULT_MODEL_ID
        } else {
            saved
        }
    }
}
