package com.jarvis.assistant.ai

/** Catalog metadata only. A model is not usable until a compatible runtime and verified weights exist. */
object LocalModelCatalog {
    val options = listOf(
        ModelOption("qwen-small", "Qwen 1.5B–3B class (quantized)", "Qwen", 2_800, 1_800,
            listOf("fa", "en"), "For lower-memory devices; exact build and license must be verified."),
        ModelOption("qwen-medium", "Qwen 7B–8B class (quantized)", "Qwen", 6_000, 4_500,
            listOf("fa", "en"), "For high-memory tablets; requires substantial free RAM."),
        ModelOption("qwen-large", "Qwen 14B class (quantized)", "Qwen", 10_000, 9_000,
            listOf("fa", "en"), "Only for very capable devices; not recommended on typical phones.")
    )

    fun recommended(profile: DeviceProfile): List<ModelOption> {
        val tier = profile.recommendedTier()
        val maxRam = when (tier) {
            "tiny" -> 2_500
            "small" -> 4_000
            "medium" -> 6_000
            else -> 12_000
        }
        return options.filter { it.approximateRamMb <= maxRam }
    }
}
