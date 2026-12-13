package com.skye.llmusage.data.api

import com.skye.llmusage.data.CodingPlanUsage
import com.skye.llmusage.data.Provider
import com.skye.llmusage.data.Tier
import kotlinx.serialization.Required
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient

/**
 * GLM Coding Plan 配额查询。
 * 端点规格参考 cc-switch(farion1231/cc-switch)coding_plan.rs:
 * GET {host}/api/monitor/usage/quota/limit,Authorization 为裸 key(无 Bearer 前缀)。
 */
object GlmApi {
    @Serializable
    data class LimitItem(
        val type: String? = null,
        val percentage: Double? = null,
        @SerialName("nextResetTime") val nextResetTime: Long? = null,
        val unit: Int? = null,
    )

    @Serializable
    data class QuotaData(
        val level: String? = null,
        @Required val limits: List<LimitItem> = emptyList(),
    )

    @Serializable
    data class QuotaResponse(
        val success: Boolean? = null,
        val msg: String? = null,
        val data: QuotaData? = null,
    )

    suspend fun fetch(client: OkHttpClient, provider: Provider, apiKey: String): CodingPlanUsage =
        parseResponse(
            httpGet(
                client,
                provider.baseUrl + "/api/monitor/usage/quota/limit",
                apiKey, // 智谱特殊:Authorization 为裸 key,无 Bearer 前缀
                mapOf("Accept-Language" to "en-US,en"),
            ),
        )

    /** 解析响应体:校验 success/data 后交给 [parse];坏响应抛 UsageException */
    internal fun parseResponse(body: String): CodingPlanUsage {
        val parsed = decodeResponse<QuotaResponse>(body)
        if (parsed.success == false) throw UsageException(parsed.msg ?: "服务返回错误")
        val data = parsed.data ?: throw UsageException("响应缺少 data 字段")
        return parse(data)
    }

    /** unit=3 → 5 小时限制,unit=6 → 周限制;unit 缺失时按序填入空缺槽位(兜底) */
    fun parse(data: QuotaData): CodingPlanUsage {
        // 智谱已切换积分制,现网返回 CREDIT_LIMIT;TOKENS_LIMIT 为旧字段,两者都认
        var fiveHour: Tier? = null
        var weekly: Tier? = null
        var firstFallback: Tier? = null
        var secondFallback: Tier? = null
        var malformed = false
        for (item in data.limits) {
            if (item.type.isNullOrBlank()) {
                malformed = true
                continue
            }
            if (!item.type.equals("TOKENS_LIMIT", true) && !item.type.equals("CREDIT_LIMIT", true)) continue
            val pct = item.percentage.validPercentage()
            if (pct == null) {
                malformed = true
                continue
            }
            val tier = Tier(pct.toFloat(), item.nextResetTime?.takeIf { it > 0 })
            when (item.unit) {
                3 -> if (fiveHour == null) fiveHour = tier
                6 -> if (weekly == null) weekly = tier
                else -> {
                    if (firstFallback == null) firstFallback = tier
                    else if (secondFallback == null) secondFallback = tier
                }
            }
            if (fiveHour != null && weekly != null) break
        }
        if (fiveHour == null) {
            fiveHour = firstFallback
            if (weekly == null) weekly = secondFallback
        } else if (weekly == null) {
            weekly = firstFallback
        }
        if (malformed && fiveHour == null && weekly == null) throw UsageException("套餐用量数据无效")
        return CodingPlanUsage(level = data.level, fiveHour = fiveHour, weekly = weekly)
    }
}
