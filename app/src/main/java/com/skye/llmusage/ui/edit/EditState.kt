package com.skye.llmusage.ui.edit

import com.skye.llmusage.data.Provider
import com.skye.llmusage.data.db.AccountEntity

internal enum class KeyChange { SAME_ACCOUNT, NEW_ACCOUNT }

internal sealed interface EditStep {
    data object Loading : EditStep
    data object Missing : EditStep
    data object LoadFailed : EditStep
    data object Editing : EditStep
    data object KeyRequired : EditStep
    data object ChooseAccount : EditStep
    data class Duplicate(val name: String, val pending: AccountEntity) : EditStep
    data class Saving(val account: AccountEntity, val duplicateConfirmed: Boolean = false) : EditStep
    data object SaveFailed : EditStep
    data object Refreshing : EditStep
    data class Saved(val id: Long, val refreshFailed: Boolean = false) : EditStep
    data object Leaving : EditStep
}

internal data class EditState(
    val original: AccountEntity? = null,
    val provider: Provider = original?.let { Provider.valueOf(it.provider) } ?: Provider.GLM_CN,
    val name: String = original?.name.orEmpty(),
    val apiKey: String = original?.apiKey.orEmpty(),
    val step: EditStep = EditStep.Editing,
) {
    val editable: Boolean
        get() = step == EditStep.Editing || step == EditStep.KeyRequired || step == EditStep.SaveFailed

    val canGoBack: Boolean
        get() = editable || step == EditStep.Loading || step == EditStep.Missing || step == EditStep.LoadFailed

    val providerChanged: Boolean
        get() = original != null && provider.name != original.provider

    fun selectProvider(next: Provider): EditState {
        if (next == provider) return this
        // 只有切回原站点才恢复原账户。不同站点不能继承名称或 Key。
        val source = original?.takeIf { it.provider == next.name }
        val key = source?.apiKey.orEmpty()
        return copy(provider = next, name = source?.name.orEmpty(), apiKey = key, step = keyStep(key))
    }

    fun withKey(value: String): EditState = copy(apiKey = value, step = keyStep(value))

    private fun keyStep(value: String): EditStep =
        if (step == EditStep.KeyRequired && value.isBlank()) EditStep.KeyRequired else EditStep.Editing

    /** 仅接受当前步骤允许的操作，避免按钮或对话框的第二次点击重复提交。 */
    fun submit(choice: KeyChange? = null): EditStep? {
        if (choice == null && !editable) return null
        if (choice != null && step != EditStep.ChooseAccount) return null
        val key = apiKey.trim()
        if (key.isEmpty()) return EditStep.KeyRequired
        val existing = original?.takeUnless { providerChanged }
        if (existing != null && existing.apiKey.trim() != key && choice == null) {
            return EditStep.ChooseAccount
        }
        val label = name.trim().ifEmpty { provider.displayName }
        val account = if (existing != null && choice != KeyChange.NEW_ACCOUNT) {
            existing.copy(name = label, apiKey = key)
        } else {
            AccountEntity(
                name = label,
                type = provider.type.name,
                provider = provider.name,
                apiKey = key,
                createdAt = System.currentTimeMillis(),
            )
        }
        return EditStep.Saving(account)
    }

    fun confirmDuplicate(): EditStep.Saving? = (step as? EditStep.Duplicate)?.let {
        EditStep.Saving(it.pending, duplicateConfirmed = true)
    }
}
