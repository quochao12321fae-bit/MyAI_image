package com.example.ui.screens

import com.example.modelcatalog.CustomCheckpoints
import com.example.modelcatalog.ModelCatalogRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LoraWorkspaceTest {
    @Test fun runtimeAdaptersIncludeWaiButExcludeCompiledQnn() {
        fun supports(id: String) = supportsManagedLora(requireNotNull(ModelCatalogRegistry.findById(id)))
        assertTrue(supports(CustomCheckpoints.WAI15))
        assertTrue(supports(ModelCatalogRegistry.ID_CYBER_XL_LORA))
        assertTrue(supports(ModelCatalogRegistry.ID_ABSOLUTE_LORA))
        assertFalse(supports(ModelCatalogRegistry.ID_ILLUSTRIOUS_V16))
        assertFalse(supports(ModelCatalogRegistry.ID_ILLUSTRIOUS_V16_DMD2))
    }
}
