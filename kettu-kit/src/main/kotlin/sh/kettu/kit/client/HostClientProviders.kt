package sh.kettu.kit.client

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import sh.kettu.kit.core.HostRpcException
import sh.kettu.kit.model.AgentProvidersConfig
import sh.kettu.kit.model.DiscoveredConfigProvider
import sh.kettu.kit.model.HostModelProvider
import sh.kettu.kit.model.HostProviderBalance
import sh.kettu.kit.model.ProviderCreateInput
import sh.kettu.kit.model.ProviderImportInput
import sh.kettu.kit.model.ProviderImportResult
import sh.kettu.kit.model.ProviderPresetsState
import sh.kettu.kit.model.ProviderSyncApplyInput
import sh.kettu.kit.model.ProviderSyncModelsResult
import sh.kettu.kit.model.ProviderTestInput
import sh.kettu.kit.model.ProviderTestResult
import sh.kettu.kit.model.ProviderUpdatePatch

// Model provider management RPCs (`providers.*` & `agentProviders.*`).

suspend fun HostClient.listProviders(): List<HostModelProvider> =
    call("providers.list")

suspend fun HostClient.getProvider(providerId: String): HostModelProvider? =
    callNullable("providers.get", buildJsonObject { put("providerId", providerId) })

suspend fun HostClient.providerPresets(refresh: Boolean = false): ProviderPresetsState =
    call("providers.presets", buildJsonObject { put("refresh", refresh) })

suspend fun HostClient.createProvider(input: ProviderCreateInput): HostModelProvider =
    call("providers.create", input.toJson())

suspend fun HostClient.updateProvider(providerId: String, patch: ProviderUpdatePatch): HostModelProvider =
    call(
        "providers.update",
        buildJsonObject {
            put("providerId", providerId)
            put("patch", patch.toJson())
        },
    )

suspend fun HostClient.setProviderApiKey(providerId: String, apiKey: String): HostModelProvider =
    call(
        "providers.setKey",
        buildJsonObject {
            put("providerId", providerId)
            put("apiKey", apiKey)
        },
    )

suspend fun HostClient.clearProviderApiKey(providerId: String): HostModelProvider =
    call("providers.clearKey", buildJsonObject { put("providerId", providerId) })

suspend fun HostClient.removeProvider(providerId: String) {
    send("providers.remove", buildJsonObject { put("providerId", providerId) })
}

suspend fun HostClient.testProvider(input: ProviderTestInput): ProviderTestResult =
    call("providers.test", input.toJson())

suspend fun HostClient.refreshProviderBalance(providerId: String): HostProviderBalance? =
    callNullable("providers.refreshBalance", buildJsonObject { put("providerId", providerId) })

suspend fun HostClient.syncProviderModels(providerId: String): ProviderSyncModelsResult =
    call("providers.syncModels", buildJsonObject { put("providerId", providerId) })

suspend fun HostClient.applyProviderModelSync(input: ProviderSyncApplyInput): HostModelProvider =
    call("providers.applyModelSync", input.toJson())

suspend fun HostClient.discoverConfigProviders(agentId: String? = null): List<DiscoveredConfigProvider> =
    call(
        "providers.discover",
        buildJsonObject {
            if (agentId != null) put("agentId", agentId)
        },
    )

suspend fun HostClient.importConfigProvider(input: ProviderImportInput): ProviderImportResult =
    call("providers.import", input.toJson())

suspend fun HostClient.listAllAgentProviders(): Map<String, AgentProvidersConfig> = try {
    call("agentProviders.listAll")
} catch (e: HostRpcException) {
    if (e.isMethodUnavailable) emptyMap() else throw e
}
