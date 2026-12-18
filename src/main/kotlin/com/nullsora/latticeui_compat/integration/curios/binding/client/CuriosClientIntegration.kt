package com.nullsora.latticeui_compat.integration.curios.binding.client

import com.nullsora.latticeui.api.client.ClientModuleRegistrationResult
import com.nullsora.latticeui.api.client.ClientModules
import com.nullsora.latticeui_compat.integration.curios.shared.ACCESSORIES_ID
import net.minecraft.resources.ResourceLocation

/** Optional-target entry point. The inventory port distinguishes waiting from unavailable. */
object CuriosClientIntegration {
    @JvmStatic
    fun registerClient(): ClientModuleRegistrationResult =
        ClientModules.register(ACCESSORIES_ID, CuriosModule.factory, inventory = true,
            taskbarIcon = ResourceLocation.withDefaultNamespace("amethyst_shard"))
}
