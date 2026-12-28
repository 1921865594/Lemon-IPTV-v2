package top.yogiczy.mytv.ui.screens.leanback.main.components

/** 多线路播放顺序计算：从当前线路之后开始循环，跳过本轮已尝试的线路。 */
internal object IptvLineSelection {
    fun nextUntriedIndex(
        currentIndex: Int,
        urlCount: Int,
        triedIndices: Set<Int>,
    ): Int? {
        if (urlCount <= 0) return null

        // 当前索引无效时，令下一条从第1条（索引0）开始。
        val normalizedCurrent = currentIndex.takeIf { it in 0 until urlCount } ?: (urlCount - 1)
        for (step in 1..urlCount) {
            val candidate = (normalizedCurrent + step) % urlCount
            if (candidate !in triedIndices) return candidate
        }
        return null
    }

    fun findRememberedIndex(urls: List<String>, rememberedUrl: String?): Int? {
        if (rememberedUrl.isNullOrBlank()) return null
        return urls.indexOf(rememberedUrl).takeIf { it >= 0 }
    }
}
