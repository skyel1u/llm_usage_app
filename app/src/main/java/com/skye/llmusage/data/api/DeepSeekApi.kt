package com.skye.llmusage.data.api

import com.skye.llmusage.data.Balance
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient

/** DeepSeek PAYG 余额查询:GET /user/balance (Bearer)。 */
object DeepSeekApi {
    @Serializable
    data class BalanceInfo(
        val currency: String? = null,
        @SerialName("total_balance") val totalBalance: String? = null,
        @SerialName("granted_balance") val grantedBalance: String? = null,
        @SerialName("topped_up_balance") val toppedUpBalance: String? = null,
    )

    @Serializable
    data class BalanceResponse(
        @SerialName("is_available") val isAvailable: Boolean? = null,
        @SerialName("balance_infos") val balanceInfos: List<BalanceInfo> = emptyList(),
    )

    suspend fun fetch(client: OkHttpClient, apiKey: String): Balance {
        val body = httpGet(client, "https://api.deepseek.com/user/balance", "Bearer $apiKey")
        return parseResponse(body)
    }

    internal fun parseResponse(body: String): Balance = parse(decodeResponse<BalanceResponse>(body))

    private fun String.amount(): Double = toDoubleOrNull()?.takeIf { it.isFinite() }
        ?: throw UsageException("余额数据无法解析")

    /** 优先取 CNY 条目,否则第一条;总额解析失败视为无数据 */
    fun parse(resp: BalanceResponse): Balance {
        val info = resp.balanceInfos.firstOrNull { it.currency.equals("CNY", ignoreCase = true) }
            ?: resp.balanceInfos.firstOrNull()
            ?: throw UsageException("响应中没有余额数据")
        val total = info.totalBalance?.amount() ?: throw UsageException("响应缺少余额总额")
        return Balance(
            currency = info.currency,
            total = total,
            granted = info.grantedBalance?.amount() ?: 0.0,
            toppedUp = info.toppedUpBalance?.amount() ?: 0.0,
            available = resp.isAvailable ?: true,
        )
    }
}
