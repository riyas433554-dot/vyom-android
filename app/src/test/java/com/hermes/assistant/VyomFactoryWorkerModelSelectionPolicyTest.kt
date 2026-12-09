package com.hermes.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VyomFactoryWorkerModelSelectionPolicyTest {
    @Test fun retiredBuiltInNemotronModelMigratesToSuperVisionModel() {
        assertEquals(
            "nvidia/nemotron-3.5-super-vl-120b-a12b",
            VyomFactoryWorkerModelSelectionPolicy.resolve(
                NvidiaNemotronWorkerModelProvider.PROVIDER_ID,
                VyomFactoryWorkerModelSelectionPolicy.LEGACY_NVIDIA_MODEL_ID
            )
        )
    }

    @Test fun ownerSelectedModelIdIsNeverOverwritten() {
        assertEquals(
            "nvidia/nemotron-3.5-super-vl-120b-a12b",
            VyomFactoryWorkerModelSelectionPolicy.resolve(
                NvidiaNemotronWorkerModelProvider.PROVIDER_ID,
                "nvidia/nemotron-3.5-super-vl-120b-a12b"
            )
        )
        assertEquals(
            "custom/provider-model",
            VyomFactoryWorkerModelSelectionPolicy.resolve(
                NvidiaNemotronWorkerModelProvider.PROVIDER_ID,
                "custom/provider-model"
            )
        )
    }

    @Test fun missingModelRemainsDisabledRatherThanSilentlySelectingAProvider() {
        assertNull(
            VyomFactoryWorkerModelSelectionPolicy.resolve(
                NvidiaNemotronWorkerModelProvider.PROVIDER_ID,
                null
            )
        )
    }
}
