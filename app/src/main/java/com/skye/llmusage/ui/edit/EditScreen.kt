package com.skye.llmusage.ui.edit

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonShapes
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.withResumed
import com.skye.llmusage.LlmUsageApp
import com.skye.llmusage.R
import com.skye.llmusage.data.AccountType
import com.skye.llmusage.data.Provider

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditRoute(accountId: Long?, onBack: () -> Unit, onSaved: (Long) -> Unit) {
    val app = LocalContext.current.applicationContext as LlmUsageApp
    val vm = viewModel<EditViewModel>(key = "edit:$accountId") { EditViewModel(accountId, app.repository) }
    val state by vm.state.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val currentOnSaved by rememberUpdatedState(onSaved)
    val savedId = (state.step as? EditStep.Saved)?.id
    LaunchedEffect(vm, lifecycle, savedId) {
        if (savedId == null) return@LaunchedEffect
        lifecycle.withResumed {
            val saved = vm.takeSaved() ?: return@withResumed
            if (saved.refreshFailed) Toast.makeText(app, R.string.edit_refresh_failed, Toast.LENGTH_LONG).show()
            currentOnSaved(saved.id)
        }
    }

    // 点击保存与重组之间也应拦截返回，避免取消正在进行的写入或刷新。
    val goBack = {
        if (lifecycle.currentState == Lifecycle.State.RESUMED && vm.state.value.canGoBack) onBack()
    }
    BackHandler(onBack = goBack)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(if (accountId == null) R.string.add_account else R.string.edit_account)) },
                navigationIcon = {
                    IconButton(onClick = goBack, enabled = state.canGoBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { padding ->
        val body = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()
        when (state.step) {
            EditStep.Loading, EditStep.Missing, EditStep.LoadFailed -> Column(
                modifier = body.verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (state.step == EditStep.Loading) {
                    CircularProgressIndicator()
                    Text(stringResource(R.string.edit_loading))
                } else {
                    Text(stringResource(if (state.step == EditStep.Missing) R.string.edit_missing else R.string.edit_load_failed))
                    TextButton(onClick = goBack) { Text(stringResource(R.string.action_back)) }
                }
            }
            else -> EditForm(state, vm, body)
        }
    }

    when (val step = state.step) {
        EditStep.ChooseAccount -> AlertDialog(
            onDismissRequest = vm::dismissDialog,
            title = { Text(stringResource(R.string.edit_key_change_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.edit_key_change_text, state.original!!.name))
                    TextButton(onClick = { vm.save(KeyChange.SAME_ACCOUNT) }) {
                        Text(stringResource(R.string.edit_rotate_key))
                    }
                    TextButton(onClick = { vm.save(KeyChange.NEW_ACCOUNT) }) {
                        Text(stringResource(R.string.edit_create_separate))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = vm::dismissDialog) { Text(stringResource(R.string.cancel)) }
            },
        )
        is EditStep.Duplicate -> AlertDialog(
            onDismissRequest = vm::dismissDialog,
            title = { Text(stringResource(R.string.duplicate_key_title)) },
            text = { Text(stringResource(R.string.duplicate_key_text, step.name), Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = {
                TextButton(onClick = vm::confirmDuplicate) { Text(stringResource(R.string.save_anyway)) }
            },
            dismissButton = {
                TextButton(onClick = vm::dismissDialog) { Text(stringResource(R.string.cancel)) }
            },
        )
        else -> Unit
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun EditForm(state: EditState, vm: EditViewModel, modifier: Modifier) {
    val provider = state.provider
    val keyFocus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    var showKey by remember(provider) { mutableStateOf(false) }
    val keyError = state.step == EditStep.KeyRequired

    Column(
        modifier = modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(stringResource(R.string.edit_type), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().height(IntrinsicSize.Max)) {
            AccountType.entries.forEachIndexed { index, type ->
                SegmentedButton(
                    selected = provider.type == type,
                    modifier = Modifier.fillMaxHeight(),
                    enabled = state.editable,
                    onClick = {
                        if (type != provider.type) vm.selectProvider(Provider.entries.first { it.type == type })
                    },
                    shape = SegmentedButtonDefaults.itemShape(index, AccountType.entries.size),
                ) {
                    Text(stringResource(if (type == AccountType.CODING_PLAN) R.string.type_coding_plan else R.string.type_payg))
                }
            }
        }

        Text(stringResource(R.string.edit_provider), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (option in Provider.entries) {
                if (option.type != provider.type) continue
                FilterChip(
                    selected = provider == option,
                    enabled = state.editable,
                    onClick = { vm.selectProvider(option) },
                    label = { Text(option.displayName) },
                )
            }
        }
        if (state.providerChanged) {
            Text(
                stringResource(R.string.edit_new_provider, state.original!!.name),
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }

        OutlinedTextField(
            value = state.name,
            onValueChange = vm::changeName,
            enabled = state.editable,
            label = { Text(stringResource(R.string.field_name)) },
            supportingText = { Text(stringResource(R.string.field_name_support)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = state.apiKey,
            onValueChange = vm::changeKey,
            enabled = state.editable,
            label = { Text(stringResource(R.string.field_api_key)) },
            supportingText = {
                Text(
                    stringResource(
                        when {
                            keyError -> R.string.error_key_required
                            provider == Provider.DEEPSEEK -> R.string.hint_deepseek_key
                            provider == Provider.KIMI_CODING -> R.string.hint_kimi_key
                            provider == Provider.MINIMAX_CN || provider == Provider.MINIMAX_INTL -> R.string.hint_minimax_key
                            else -> R.string.hint_glm_key
                        },
                    ),
                )
            },
            isError = keyError,
            visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = { showKey = !showKey }, enabled = state.editable) {
                    Icon(
                        if (showKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = stringResource(if (showKey) R.string.hide_key else R.string.show_key),
                    )
                }
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            singleLine = true,
            modifier = Modifier.fillMaxWidth().focusRequester(keyFocus),
        )

        if (state.step == EditStep.SaveFailed) {
            Text(stringResource(R.string.edit_save_failed), color = MaterialTheme.colorScheme.error)
        }
        Button(
            onClick = {
                if (state.apiKey.isBlank()) keyFocus.requestFocus() else focusManager.clearFocus()
                vm.save()
            },
            enabled = state.editable,
            shapes = ButtonShapes(
                shape = MaterialTheme.shapes.large,
                pressedShape = RoundedCornerShape(12.dp),
            ),
            modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        ) {
            val label = when (state.step) {
                is EditStep.Saving -> R.string.edit_saving
                EditStep.Refreshing, is EditStep.Saved, EditStep.Leaving -> R.string.edit_refreshing
                else -> if (state.providerChanged) R.string.edit_create_and_refresh else R.string.save_and_refresh
            }
            if (state.step is EditStep.Saving || state.step == EditStep.Refreshing) {
                CircularProgressIndicator(Modifier.padding(end = 8.dp).size(18.dp), color = LocalContentColor.current, strokeWidth = 2.dp)
            }
            Text(stringResource(label))
        }
    }
}
