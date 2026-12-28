package top.yogiczy.mytv.data.repositories.iptv

import top.yogiczy.mytv.data.entities.Iptv
import top.yogiczy.mytv.data.entities.IptvGroup
import top.yogiczy.mytv.data.entities.IptvGroupList
import top.yogiczy.mytv.data.entities.IptvList

/**
 * 把不同直播源中常见的频道分组统一整理成选台界面的标准分类。
 * 央视专版并入央视；其它中的地方频道、国际频道单独归类；未知自定义分组原样保留。
 */
object IptvChannelCategoryOrganizer {
    private val categoryOrder = listOf("央视", "卫视", "地方台", "其他", "国际台")
    private val cctvGroupNames = setOf("央视", "央视专版", "央视频道", "CCTV")
    private val satelliteGroupNames = setOf("卫视", "卫星频道")
    private val otherGroupNames = setOf("其他", "其它", "other", "others")

    private val localPrefixes = listOf(
        "黑龙江", "内蒙古", "宁夏", "新疆", "西藏", "广西", "吉林", "辽宁", "河北", "山西",
        "山东", "江苏", "浙江", "安徽", "福建", "江西", "河南", "湖北", "湖南", "广东",
        "海南", "四川", "贵州", "云南", "陕西", "甘肃", "青海", "北京", "天津", "上海",
        "重庆", "深圳", "广州", "南京", "苏州", "无锡", "常州", "徐州", "南通", "泰州",
        "淮安", "盐城", "连云港", "镇江", "宜兴", "溧水", "宝鸡", "西安", "南方", "上视",
    )
    private val localMarkers = listOf(
        "新闻综合", "新闻资讯", "生活频道", "都市频道", "城市频道", "教科频道", "公共频道",
        "乡村频道", "地方频道", "县融媒体", "本地频道", "公共新闻",
    )

    fun organize(source: IptvGroupList): IptvGroupList {
        if (source.isEmpty()) return source

        val standardGroups = categoryOrder.associateWith { linkedMapOf<String, Iptv>() }
        val customGroups = linkedMapOf<String, LinkedHashMap<String, Iptv>>()

        source.forEach { group ->
            group.iptvList.forEach { channel ->
                val category = categoryFor(group.name, channel)
                val bucket = standardGroups[category]
                    ?: customGroups.getOrPut(category) { linkedMapOf() }
                val key = normalize(channel.name).ifBlank { normalize(channel.channelName) }
                if (key.isNotBlank()) {
                    val current = bucket[key]
                    bucket[key] = if (current == null) {
                        channel.copy(urlList = channel.urlList.map { it.trim() }.filter { it.isNotBlank() }.distinct())
                    } else {
                        current.copy(
                            urlList = (current.urlList + channel.urlList)
                                .map { it.trim() }
                                .filter { it.isNotBlank() }
                                .distinct(),
                            localUrlList = (current.localUrlList + channel.localUrlList)
                                .map { it.trim() }
                                .filter { it.isNotBlank() }
                                .distinct(),
                            logoUrl = current.logoUrl?.takeIf { it.isNotBlank() }
                                ?: channel.logoUrl?.takeIf { it.isNotBlank() },
                            userAgent = current.userAgent?.takeIf { it.isNotBlank() }
                                ?: channel.userAgent?.takeIf { it.isNotBlank() },
                            referer = current.referer?.takeIf { it.isNotBlank() }
                                ?: channel.referer?.takeIf { it.isNotBlank() },
                        )
                    }
                }
            }
        }

        val normalizedGroups = buildList {
            categoryOrder.forEach { name ->
                val channels = standardGroups.getValue(name).values.toList()
                if (channels.isNotEmpty()) add(IptvGroup(name, IptvList(channels)))
            }
            customGroups.forEach { (name, channels) ->
                if (channels.isNotEmpty()) add(IptvGroup(name, IptvList(channels.values.toList())))
            }
        }
        return IptvGroupList(normalizedGroups)
    }

    private fun categoryFor(groupName: String, channel: Iptv): String {
        val group = groupName.trim()
        val name = channel.name.trim()
        val upperName = name.uppercase()
        val isCctvChannel = upperName.startsWith("CCTV") || channel.channelName.uppercase().startsWith("CCTV")

        if (group == "国际台" || group == "国际") return "国际台"
        if (upperName.contains("CGTN") || (!isCctvChannel && name.contains("国际"))) return "国际台"
        if (group in cctvGroupNames) return "央视"
        if (group in satelliteGroupNames) return "卫视"
        if (group == "地方台" || group == "地方") return "地方台"
        if (group in otherGroupNames) {
            return when {
                isLocalChannel(name) -> "地方台"
                else -> "其他"
            }
        }

        // 沿用用户自定义分组名称，不把电影、体育等专题分组强行并入“其他”。
        return group.ifBlank { "其他" }
    }

    private fun isLocalChannel(name: String): Boolean {
        return localPrefixes.any { name.startsWith(it, ignoreCase = true) }
            || localMarkers.any { name.contains(it, ignoreCase = true) }
    }

    private fun normalize(value: String): String = value.trim()
        .lowercase()
        .replace(Regex("[\\s_\\-·.•]+"), "")
        .replace("频道", "")
}
