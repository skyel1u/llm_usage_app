package com.skye.llmusage

import com.skye.llmusage.data.Provider
import com.skye.llmusage.data.db.AccountEntity
import com.skye.llmusage.ui.edit.EditState
import com.skye.llmusage.ui.edit.EditStep
import com.skye.llmusage.ui.edit.KeyChange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditStateTest {
    private val original = AccountEntity(
        id = 42L,
        name = "原账户",
        type = Provider.GLM_CN.type.name,
        provider = Provider.GLM_CN.name,
        apiKey = "original",
        createdAt = 100L,
        lastRefreshMs = 200L,
        lastError = "离线",
    )

    @Test
    fun `renaming trims input without changing the account or its refresh metadata`() {
        val form = EditState(original, name = "  工作  ", apiKey = " original ")
        val save = form.submit() as EditStep.Saving
        assertEquals(original.copy(name = "工作"), save.account)
    }

    @Test
    fun `key rotation and another account require distinct explicit choices`() {
        val form = EditState(original).withKey(" new ")
        val step = form.submit()
        assertEquals(EditStep.ChooseAccount, step)
        val choosing = form.copy(step = requireNotNull(step))
        assertNull(choosing.submit())
        val rotate = choosing.submit(KeyChange.SAME_ACCOUNT) as EditStep.Saving
        assertEquals(original.copy(apiKey = "new"), rotate.account)
        val separate = choosing.submit(KeyChange.NEW_ACCOUNT) as EditStep.Saving
        assertEquals(0L, separate.account.id)
        assertEquals("new", separate.account.apiKey)
        assertNull(separate.account.lastRefreshMs)
        assertNull(separate.account.lastError)
    }

    @Test
    fun `switching sites clears credentials and creates an independent row even across types`() {
        for (provider in listOf(Provider.GLM_INTL, Provider.KIMI_CODING, Provider.DEEPSEEK)) {
            val form = EditState(original).selectProvider(provider)
            assertTrue(form.providerChanged)
            assertEquals("", form.name)
            assertEquals("", form.apiKey)
            assertEquals(EditStep.KeyRequired, form.submit())
            val filled = form.withKey(" other ")
            val account = (filled.submit() as EditStep.Saving).account
            assertEquals(0L, account.id)
            assertEquals(provider.displayName, account.name)
            assertEquals(provider.type.name, account.type)
            assertEquals(provider.name, account.provider)
            assertEquals("other", account.apiKey)
            assertNull(account.lastRefreshMs)
            assertNull(account.lastError)
            val back = filled.selectProvider(Provider.GLM_CN)
            assertEquals(original, (back.submit() as EditStep.Saving).account)
        }
    }

    @Test
    fun `a blank key remains invalid until the add form has a nonblank value`() {
        val empty = EditState(name = "  ", apiKey = "\t ")
        assertEquals(EditStep.KeyRequired, empty.submit())
        val invalid = empty.copy(step = EditStep.KeyRequired).withKey("   ")
        assertEquals(EditStep.KeyRequired, invalid.step)
        val changed = invalid.selectProvider(Provider.MINIMAX_CN)
        assertEquals(EditStep.KeyRequired, changed.step)
        assertEquals("", changed.apiKey)
        val ready = changed.withKey(" sample ")
        assertEquals(EditStep.Editing, ready.step)
        val account = (ready.submit() as EditStep.Saving).account
        assertEquals("sample", account.apiKey)
        assertEquals(Provider.MINIMAX_CN.displayName, account.name)
    }

    @Test
    fun `confirming a duplicate retains the selected identity and prevents repeated submissions`() {
        val form = EditState(original, apiKey = "other", step = EditStep.ChooseAccount)
        val firstSave = form.submit(KeyChange.NEW_ACCOUNT) as EditStep.Saving
        val duplicate = form.copy(step = EditStep.Duplicate("其他", firstSave.account))
        assertNull(duplicate.submit())
        val confirmed = requireNotNull(duplicate.confirmDuplicate())
        assertTrue(confirmed.duplicateConfirmed)
        assertEquals(firstSave.account, confirmed.account)
        for (step in listOf(firstSave, confirmed, EditStep.Refreshing, EditStep.Saved(77L), EditStep.Leaving)) {
            val busy = form.copy(step = step)
            assertFalse(busy.canGoBack)
            assertNull(busy.submit())
            assertNull(busy.submit(KeyChange.NEW_ACCOUNT))
            assertNull(busy.confirmDuplicate())
        }
    }
}
