package top.yogiczy.lemonlnch.data.repositories.iptv.parser

import top.yogiczy.lemonlnch.data.entities.Iptv
import top.yogiczy.lemonlnch.data.entities.IptvGroup
import top.yogiczy.lemonlnch.data.entities.IptvGroupList
import top.yogiczy.lemonlnch.data.entities.IptvList

/**
 * 常见的纯文本 IPTV 格式：
 * CCTV1,http://...
 * CCTV1,http://...#http://...
 * 分组,CCTV1,http://... 也可被安全地按最后两个字段识别。
 */
class SimpleTextIptvParser : IptvParser {
    private val urlRegex = Regex("(?i)^(?:https?|rtsp)://\\S+$")

    override fun isSupport(url: String, data: String): Boolean {
        if (data.trim().startsWith("#EXTM3U") || data.contains("#EXTINF")) return false
        // 常见 TXT 直播源可能使用 #genre# 分组标记。
        return data.lineSequence().take(200).count { line ->
            val parts = line.replace("，", ",").split(",")
            parts.size >= 2 && parts.drop(1).any { it.trim().split("#").any(urlRegex::matches) }
        } >= 1
    }

    override suspend fun parse(data: String): IptvGroupList {
        val entries = mutableListOf<Entry>()
        var currentGroup = "其他"
        data.lineSequence().forEach { raw ->
            val line = raw.trim()
            if (line.isBlank()) return@forEach

            if (line.startsWith("#genre#", ignoreCase = true)) {
                currentGroup = line.removePrefix("#genre#").trim().ifBlank { "其他" }
                return@forEach
            }
            if (line.startsWith("#")) return@forEach

            val parts = line.replace("，", ",").split(",").map { it.trim() }
            if (parts.size < 2) return@forEach

            val urls = parts.drop(1).flatMap { field -> field.split("#") }
                .map { it.trim() }
                .filter { urlRegex.matches(it) }
            if (urls.isEmpty()) return@forEach

            val name = parts.first().ifBlank { "未知频道" }
            entries += Entry(name = name, group = currentGroup, urls = urls)
        }

        if (entries.isEmpty()) throw IllegalArgumentException("纯文本直播源中未找到有效频道")

        return IptvGroupList(
            entries.groupBy { it.group }.map { (group, groupEntries) ->
                IptvGroup(
                    name = group,
                    iptvList = IptvList(
                        groupEntries.groupBy { it.name }.map { (name, sameName) ->
                            Iptv(
                                name = name,
                                channelName = name,
                                urlList = sameName.flatMap { it.urls }.distinct(),
                            )
                        }
                    )
                )
            }
        )
    }

    private data class Entry(
        val name: String,
        val group: String,
        val urls: List<String>,
    )
}
