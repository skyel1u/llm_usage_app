package com.skye.llmusage.ui.edit

import android.database.sqlite.SQLiteException
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.skye.llmusage.data.Provider
import com.skye.llmusage.data.UsageRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal class EditViewModel(accountId: Long?, private val repo: UsageRepository) : ViewModel() {
    private val _state = MutableStateFlow(
        if (accountId == null) EditState() else EditState(step = EditStep.Loading),
    )
    val state = _state.asStateFlow()

    init {
        if (accountId != null) viewModelScope.launch {
            val original = try {
                repo.getAccount(accountId)
            } catch (_: SQLiteException) {
                setStep(EditStep.LoadFailed)
                return@launch
            }
            _state.value = if (original == null || Provider.entries.none { it.name == original.provider }) {
                EditState(step = EditStep.Missing)
            } else {
                EditState(original)
            }
        }
    }

    private fun setStep(step: EditStep) {
        _state.value = state.value.copy(step = step)
    }

    private inline fun edit(change: (EditState) -> EditState) {
        val current = state.value
        if (current.editable) _state.value = change(current)
    }

    fun selectProvider(provider: Provider) = edit { it.selectProvider(provider) }
    fun changeName(name: String) = edit { it.copy(name = name) }
    fun changeKey(apiKey: String) = edit { it.withKey(apiKey) }

    fun dismissDialog() {
        when (state.value.step) {
            is EditStep.Duplicate, EditStep.ChooseAccount -> setStep(EditStep.Editing)
            else -> return
        }
    }

    fun save(choice: KeyChange? = null) = advance(state.value.submit(choice))
    fun confirmDuplicate() = advance(state.value.confirmDuplicate())

    private fun advance(next: EditStep?) {
        if (next == null) return
        // 主线程先切换状态，再启动查重和写入。确认重复时复用已经选定归属的账户。
        setStep(next)
        if (next !is EditStep.Saving) return
        viewModelScope.launch {
            val account = next.account
            val id = try {
                if (!next.duplicateConfirmed) {
                    val duplicate = repo.findDuplicateAccount(account.provider, account.apiKey, account.id)
                    if (duplicate != null) {
                        setStep(EditStep.Duplicate(duplicate.name, account))
                        return@launch
                    }
                }
                repo.upsertAccount(account)
            } catch (e: CancellationException) {
                throw e
            } catch (_: IllegalStateException) {
                setStep(EditStep.Missing)
                return@launch
            } catch (_: SQLiteException) {
                setStep(EditStep.SaveFailed)
                return@launch
            }
            setStep(EditStep.Refreshing)
            try {
                repo.refresh(id, force = true)
                setStep(EditStep.Saved(id))
            } catch (_: SQLiteException) {
                // 已完成写入，不能让用户重新提交一次新增。
                setStep(EditStep.Saved(id, refreshFailed = true))
            }
        }
    }

    /** 导航只在当前页面恢复到前台时消费一次，旋转期间由 ViewModel 保留结果。 */
    fun takeSaved(): EditStep.Saved? {
        val saved = state.value.step as? EditStep.Saved ?: return null
        setStep(EditStep.Leaving)
        return saved
    }
}
