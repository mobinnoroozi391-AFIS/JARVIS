package com.jarvis.assistant.ai

/** Curated Android-ready LiteRT-LM catalog. Weights are downloaded only after explicit user action. */
data class LocalModelSpec(
    val id: String, val name: String, val family: String, val repository: String,
    val fileName: String, val approximateDownloadMb: Int, val recommendedMinRamMb: Long,
    val languages: List<String>, val license: String, val description: String, val tier: String
) {
    val downloadUrl: String get() = "https://huggingface.co/$repository/resolve/main/$fileName?download=true"
}

object LocalModelCatalog {
    val models = listOf(
        LocalModelSpec("qwen3-06b", "Qwen3 0.6B INT4", "Qwen3",
            "litert-community/Qwen3-0.6B", "Qwen3-0.6B_dynamic_wi4b32_afp32.litertlm",
            328, 3_500, listOf("fa", "en"), "Apache-2.0",
            "سبک‌ترین گزینه؛ مناسب دستگاه‌های اقتصادی و کارهای روزمره. توانایی آن از مدل‌های بزرگ‌تر کمتر است.", "سبک"),
        LocalModelSpec("qwen25-15b", "Qwen2.5 1.5B INT8", "Qwen2.5",
            "litert-community/Qwen2.5-1.5B-Instruct", "Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv4096.litertlm",
            1_598, 5_500, listOf("fa", "en"), "Apache-2.0",
            "گزینه متعادل برای مکالمه و پاسخ‌های عمومی؛ مصرف RAM و فضای ذخیره‌سازی بیشتر.", "متوسط"),
        LocalModelSpec("gemma4-e2b", "Gemma 4 E2B", "Gemma 4",
            "litert-community/gemma-4-E2B-it-litert-lm", "gemma-4-E2B-it.litertlm",
            2_583, 6_000, listOf("fa", "en"), "Gemma Terms",
            "مدل چندمنظوره قوی‌تر؛ نسخه متنی سبک‌تر از خانواده Gemma 4 و مناسب گوشی‌های قدرتمند.", "قوی"),
        LocalModelSpec("gemma4-e4b", "Gemma 4 E4B", "Gemma 4",
            "litert-community/gemma-4-E4B-it-litert-lm", "gemma-4-E4B-it.litertlm",
            3_654, 8_000, listOf("fa", "en"), "Apache-2.0",
            "قوی‌ترین گزینه این فهرست برای دستگاه‌های اندرویدی بسیار قدرتمند؛ به RAM آزاد کافی نیاز دارد.", "بسیار قوی")
    )
    fun recommended(profile: DeviceProfile): List<LocalModelSpec> {
        val safeRam = minOf(profile.totalRamMb, profile.availableRamMb + profile.totalRamMb / 3)
        return models.filter { safeRam >= it.recommendedMinRamMb }
    }
    fun find(id: String): LocalModelSpec? = models.firstOrNull { it.id == id }
}
