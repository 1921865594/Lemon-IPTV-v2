package top.yogiczy.mytv.data.repositories.iptv

import top.yogiczy.mytv.data.entities.Iptv
import top.yogiczy.mytv.data.entities.IptvGroup
import top.yogiczy.mytv.data.entities.IptvGroupList
import top.yogiczy.mytv.data.entities.IptvList
import top.yogiczy.mytv.ui.utils.SP
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

/**
 * 频道分类和排序的本地覆盖配置。
 * 配置以 channelName 为稳定标识，不直接修改直播源解析结果；刷新直播源后仍可重新应用。
 */
object IptvChannelListCustomization {
    const val LOCAL_GROUP_NAME = "本地台"

    /** 供 Compose 观察的配置修订号，设置页恢复分类后可立即刷新播放序列。 */
    var revision by mutableIntStateOf(0)
        private set

    fun hiddenCategoryNames(): Set<String> = SP.iptvHiddenCategoryList

    fun hideCategory(groupName: String): Boolean {
        val normalized = groupName.trim()
        if (normalized.isBlank() || normalized in SP.iptvHiddenCategoryList) return false
        SP.iptvHiddenCategoryList = SP.iptvHiddenCategoryList + normalized
        revision++
        return true
    }

    fun restoreCategory(groupName: String): Boolean {
        if (groupName !in SP.iptvHiddenCategoryList) return false
        SP.iptvHiddenCategoryList = SP.iptvHiddenCategoryList - groupName
        revision++
        return true
    }

    fun restoreAllCategories() {
        if (SP.iptvHiddenCategoryList.isEmpty()) return
        SP.iptvHiddenCategoryList = emptySet()
        revision++
    }

    fun channelKey(iptv: Iptv): String = iptv.channelName.trim().ifBlank {
        iptv.name.trim().ifBlank { iptv.urlList.firstOrNull().orEmpty().trim() }
    }

    fun apply(source: IptvGroupList): IptvGroupList {
        if (source.isEmpty()) return source

        val categoryOverrides = SP.iptvChannelCategoryOverrideMap
        val orderOverrides = SP.iptvChannelOrderMap
        val sourceGroupNames = source.map { it.name }.toSet()
        val groupedChannels = linkedMapOf<String, MutableList<Iptv>>()
        source.forEach { group -> groupedChannels.putIfAbsent(group.name, mutableListOf()) }
        val localChannels = mutableListOf<Iptv>()

        source.forEach { originalGroup ->
            originalGroup.iptvList.forEach { iptv ->
                val overrideGroup = categoryOverrides[channelKey(iptv)]
                when {
                    overrideGroup == LOCAL_GROUP_NAME ||
                        (originalGroup.name == LOCAL_GROUP_NAME && overrideGroup == null) ->
                        localChannels.add(iptv)

                    overrideGroup != null && overrideGroup in sourceGroupNames ->
                        groupedChannels.getOrPut(overrideGroup) { mutableListOf() }.add(iptv)

                    originalGroup.name == LOCAL_GROUP_NAME ->
                        localChannels.add(iptv)

                    else -> groupedChannels.getOrPut(originalGroup.name) { mutableListOf() }.add(iptv)
                }
            }
        }

        fun sortChannels(groupName: String, channels: List<Iptv>): IptvList {
            val orderIndex = orderOverrides[groupName].orEmpty()
                .withIndex()
                .associate { it.value to it.index }

            val sorted = channels.withIndex()
                .sortedWith(
                    compareBy<IndexedValue<Iptv>> { orderIndex[channelKey(it.value)] ?: Int.MAX_VALUE }
                        .thenBy { it.index }
                )
                .map { it.value }
            return IptvList(sorted)
        }

        val result = mutableListOf<IptvGroup>()

        // 本地台固定置于直播源分类之前；没有频道时不创建该分组，界面会自动隐藏分类名称。
        if (localChannels.isNotEmpty()) {
            result += IptvGroup(
                name = LOCAL_GROUP_NAME,
                iptvList = sortChannels(LOCAL_GROUP_NAME, localChannels),
            )
        }

        // 即使直播源本身定义了“本地台”，也由上方的统一本地台分组承接，避免出现重复分类。
        source.forEach { group ->
            if (group.name != LOCAL_GROUP_NAME) {
                result += group.copy(
                    iptvList = sortChannels(group.name, groupedChannels[group.name].orEmpty())
                )
            }
        }

        // 隐藏分类从可见列表和统一播放序列中同时排除。
        val hiddenNames = SP.iptvHiddenCategoryList
        return IptvGroupList(result.filterNot { it.name in hiddenNames })
    }

    fun saveCategory(iptv: Iptv, targetGroupName: String) {
        val key = channelKey(iptv)
        if (key.isBlank() || targetGroupName.isBlank()) return
        SP.iptvChannelCategoryOverrideMap = SP.iptvChannelCategoryOverrideMap + (key to targetGroupName)
    }

    fun saveOrder(groupName: String, channels: List<Iptv>) {
        if (groupName.isBlank()) return
        val keys = channels.map(::channelKey).filter(String::isNotBlank)
        SP.iptvChannelOrderMap = SP.iptvChannelOrderMap + (groupName to keys)
    }

    fun clearCategoryOverride(iptv: Iptv) {
        val key = channelKey(iptv)
        SP.iptvChannelCategoryOverrideMap = SP.iptvChannelCategoryOverrideMap - key
    }
}
