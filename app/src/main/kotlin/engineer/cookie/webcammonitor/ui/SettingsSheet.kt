package engineer.cookie.webcammonitor.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import engineer.cookie.webcammonitor.R
import engineer.cookie.webcammonitor.data.AuthMode
import engineer.cookie.webcammonitor.data.Settings
import engineer.cookie.webcammonitor.data.SettingsDraft
import engineer.cookie.webcammonitor.data.SettingsError
import engineer.cookie.webcammonitor.ssh.HostPin
import engineer.cookie.webcammonitor.ssh.PublicKeyInfo
import kotlinx.coroutines.launch
import java.io.File

private data class TrustPrompt(
    val actual: HostPin,
    val expected: HostPin?,
    val retry: (() -> Unit)?,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    settings: Settings,
    keyState: KeyUiState,
    hostPin: HostPin?,
    recordingsDir: File,
    hasStoredPassword: Boolean,
    onSave: (SettingsDraft, String) -> SettingsError?,
    onTest: suspend (SettingsDraft, String) -> TestOutcome,
    onInstall: suspend (SettingsDraft, String) -> InstallOutcome,
    onRegenerateKey: () -> Unit,
    onForgetHostKey: () -> Unit,
    onTrustHostKey: (HostPin) -> Unit,
    onMessage: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    var host by rememberSaveable(settings.host) { mutableStateOf(settings.host) }
    var port by rememberSaveable(settings.port) { mutableStateOf(settings.port.toString()) }
    var username by rememberSaveable(settings.username) {
        mutableStateOf(settings.username)
    }
    var remotePath by rememberSaveable(settings.remotePath) {
        mutableStateOf(settings.remotePath)
    }
    var authMode by rememberSaveable(settings.authMode) {
        mutableStateOf(settings.authMode)
    }
    var autoRefresh by rememberSaveable(settings.autoRefreshOnLaunch) {
        mutableStateOf(settings.autoRefreshOnLaunch)
    }
    var password by rememberSaveable { mutableStateOf("") }
    var passwordVisible by rememberSaveable { mutableStateOf(false) }
    var validationError by remember { mutableStateOf<String?>(null) }
    var testWorking by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<String?>(null) }
    var testSucceeded by remember { mutableStateOf(false) }
    var showInstallDialog by remember { mutableStateOf(false) }
    var installPassword by remember { mutableStateOf("") }
    var installWorking by remember { mutableStateOf(false) }
    var installError by remember { mutableStateOf<String?>(null) }
    var showRegenerateDialog by remember { mutableStateOf(false) }
    var trustPrompt by remember { mutableStateOf<TrustPrompt?>(null) }

    fun draft(): SettingsDraft = SettingsDraft(
        host = host,
        port = port,
        username = username,
        remotePath = remotePath,
        authMode = authMode,
        autoRefreshOnLaunch = autoRefresh,
    )

    fun runTest() {
        val currentDraft = draft()
        val currentPassword = password
        scope.launch {
            testWorking = true
            testResult = null
            testSucceeded = false
            when (val outcome = onTest(currentDraft, currentPassword)) {
                is TestOutcome.Ok -> {
                    testSucceeded = true
                    testResult = context.getString(R.string.test_ok, outcome.count)
                }

                is TestOutcome.Failed -> {
                    testResult = context.getString(R.string.test_failed, outcome.message)
                }

                is TestOutcome.HostKeyUnknown -> {
                    trustPrompt = TrustPrompt(
                        actual = outcome.pin,
                        expected = null,
                        retry = { runTest() },
                    )
                }

                is TestOutcome.HostKeyChanged -> {
                    trustPrompt = TrustPrompt(
                        actual = outcome.actual,
                        expected = outcome.expected,
                        retry = { runTest() },
                    )
                }
            }
            testWorking = false
        }
    }

    fun runInstall(value: String) {
        val currentDraft = draft()
        scope.launch {
            showInstallDialog = true
            installWorking = true
            installError = null
            when (val outcome = onInstall(currentDraft, value)) {
                is InstallOutcome.Success -> {
                    installWorking = false
                    showInstallDialog = false
                    installPassword = ""
                    authMode = AuthMode.KEY
                    password = ""
                    onMessage(
                        context.getString(
                            if (outcome.installed) {
                                R.string.install_key_success
                            } else {
                                R.string.install_key_already
                            },
                        ),
                    )
                }

                is InstallOutcome.Failed -> {
                    installWorking = false
                    installError = context.getString(
                        R.string.install_key_failed,
                        outcome.message,
                    )
                }

                is InstallOutcome.HostKeyUnknown -> {
                    installWorking = false
                    showInstallDialog = false
                    trustPrompt = TrustPrompt(
                        actual = outcome.pin,
                        expected = null,
                        retry = { runInstall(value) },
                    )
                }

                is InstallOutcome.HostKeyChanged -> {
                    installWorking = false
                    showInstallDialog = false
                    trustPrompt = TrustPrompt(
                        actual = outcome.actual,
                        expected = outcome.expected,
                        retry = { runInstall(value) },
                    )
                }
            }
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp),
        ) {
            Text(
                text = stringResource(R.string.settings),
                style = MaterialTheme.typography.headlineSmall,
            )

            Spacer(Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.server),
                style = MaterialTheme.typography.titleMedium,
            )

            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it },
                    label = { Text(stringResource(R.string.host)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = port,
                    onValueChange = { value ->
                        if (value.all { it.isDigit() }) port = value
                    },
                    label = { Text(stringResource(R.string.port)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.width(110.dp),
                )
            }

            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = username,
                onValueChange = { username = it },
                label = { Text(stringResource(R.string.username)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = remotePath,
                onValueChange = { remotePath = it },
                label = { Text(stringResource(R.string.remote_path)) },
                supportingText = { Text(stringResource(R.string.remote_path_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 16.dp))
            Text(
                text = stringResource(R.string.authentication),
                style = MaterialTheme.typography.titleMedium,
            )
            AuthOption(
                title = stringResource(R.string.auth_key),
                summary = stringResource(R.string.auth_key_summary),
                selected = authMode == AuthMode.KEY,
                onClick = { authMode = AuthMode.KEY },
            )
            AuthOption(
                title = stringResource(R.string.auth_password),
                summary = stringResource(R.string.auth_password_summary),
                selected = authMode == AuthMode.PASSWORD,
                onClick = { authMode = AuthMode.PASSWORD },
            )

            if (authMode == AuthMode.PASSWORD) {
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text(stringResource(R.string.password)) },
                    singleLine = true,
                    visualTransformation = if (passwordVisible) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    supportingText = {
                        if (hasStoredPassword) {
                            Text(stringResource(R.string.password_saved_hint))
                        }
                    },
                    trailingIcon = {
                        TextButton(onClick = { passwordVisible = !passwordVisible }) {
                            Text(
                                stringResource(
                                    if (passwordVisible) {
                                        R.string.hide_password
                                    } else {
                                        R.string.show_password
                                    },
                                ),
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 16.dp))
            SshKeySection(
                keyState = keyState,
                onCopy = { info ->
                    clipboard.setText(AnnotatedString(info.publicKeyLine))
                    onMessage(context.getString(R.string.copied))
                },
                onShare = { info ->
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, info.publicKeyLine)
                        putExtra(Intent.EXTRA_SUBJECT, "Webcam Monitor SSH key")
                    }
                    context.startActivity(Intent.createChooser(intent, null))
                },
                onInstall = { showInstallDialog = true },
                onRegenerate = { showRegenerateDialog = true },
                onGenerate = onRegenerateKey,
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 16.dp))
            Text(
                text = stringResource(R.string.host_key),
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(6.dp))
            if (hostPin != null) {
                Text(
                    text = stringResource(
                        R.string.host_key_trusted,
                        hostPin.fingerprint,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                )
                TextButton(onClick = onForgetHostKey) {
                    Text(stringResource(R.string.host_key_forget))
                }
            } else {
                Text(
                    text = stringResource(R.string.host_key_none),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 16.dp))
            Text(
                text = stringResource(R.string.behavior),
                style = MaterialTheme.typography.titleMedium,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.auto_refresh),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = stringResource(R.string.auto_refresh_summary),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(
                    checked = autoRefresh,
                    onCheckedChange = { autoRefresh = it },
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 16.dp))
            Text(
                text = stringResource(R.string.storage_private, recordingsDir.absolutePath),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (testResult != null) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = testResult.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (testSucceeded) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.error
                    },
                )
            }
            validationError?.let { message ->
                Spacer(Modifier.height(12.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = { runTest() },
                    enabled = !testWorking && !installWorking,
                ) {
                    if (testWorking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(stringResource(R.string.test_connection))
                }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        val error = onSave(draft(), password)
                        if (error == null) {
                            onDismiss()
                        } else {
                            validationError = settingsErrorText(context, error)
                        }
                    },
                    enabled = !testWorking && !installWorking,
                ) {
                    Text(stringResource(R.string.save))
                }
            }
        }
    }

    if (showInstallDialog) {
        AlertDialog(
            onDismissRequest = {
                if (!installWorking) {
                    showInstallDialog = false
                    installError = null
                }
            },
            title = { Text(stringResource(R.string.install_key_title)) },
            text = {
                Column {
                    Text(
                        stringResource(
                            R.string.install_key_message,
                            "${username.ifBlank { "user" }}@${host.ifBlank { "server" }}",
                        ),
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = installPassword,
                        onValueChange = { installPassword = it },
                        label = { Text(stringResource(R.string.password)) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                        ),
                        enabled = !installWorking,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (installError != null) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = installError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.install_key_manual),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { runInstall(installPassword) },
                    enabled = !installWorking && installPassword.isNotEmpty(),
                ) {
                    if (installWorking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(stringResource(R.string.install_key_confirm))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showInstallDialog = false
                        installError = null
                        installPassword = ""
                    },
                    enabled = !installWorking,
                ) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    if (showRegenerateDialog) {
        AlertDialog(
            onDismissRequest = { showRegenerateDialog = false },
            title = { Text(stringResource(R.string.regenerate_key_title)) },
            text = { Text(stringResource(R.string.regenerate_key_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRegenerateDialog = false
                        onRegenerateKey()
                    },
                ) { Text(stringResource(R.string.regenerate)) }
            },
            dismissButton = {
                TextButton(onClick = { showRegenerateDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    trustPrompt?.let { prompt ->
        AlertDialog(
            onDismissRequest = {
                trustPrompt = null
                installPassword = ""
            },
            title = {
                Text(
                    stringResource(
                        if (prompt.expected == null) {
                            R.string.host_key_unknown_title
                        } else {
                            R.string.host_key_changed_title
                        },
                    ),
                )
            },
            text = {
                Text(
                    if (prompt.expected == null) {
                        stringResource(
                            R.string.host_key_unknown_message,
                            "${prompt.actual.host}:${prompt.actual.port}",
                            prompt.actual.fingerprint,
                        )
                    } else {
                        stringResource(
                            R.string.host_key_changed_message,
                            prompt.expected.fingerprint,
                            prompt.actual.fingerprint,
                        )
                    },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val retry = prompt.retry
                        onTrustHostKey(prompt.actual)
                        trustPrompt = null
                        retry?.invoke()
                    },
                ) {
                    Text(
                        stringResource(
                            if (prompt.expected == null) {
                                R.string.host_key_trust
                            } else {
                                R.string.host_key_forget_and_trust
                            },
                        ),
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        trustPrompt = null
                        installPassword = ""
                    },
                ) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun AuthOption(
    title: String,
    summary: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(
                selected = selected,
                onClick = onClick,
                role = Role.RadioButton,
            )
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(8.dp))
        Column {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SshKeySection(
    keyState: KeyUiState,
    onCopy: (PublicKeyInfo) -> Unit,
    onShare: (PublicKeyInfo) -> Unit,
    onInstall: () -> Unit,
    onRegenerate: () -> Unit,
    onGenerate: () -> Unit,
) {
    Text(
        text = stringResource(R.string.ssh_key),
        style = MaterialTheme.typography.titleMedium,
    )
    Spacer(Modifier.height(8.dp))
    when (keyState) {
        KeyUiState.Loading -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.ssh_key_loading),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        is KeyUiState.Error -> {
            Text(
                text = stringResource(R.string.key_generation_failed, keyState.message),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
            TextButton(onClick = onGenerate) {
                Text(stringResource(R.string.regenerate_key))
            }
        }

        is KeyUiState.Ready -> {
            val info = keyState.info
            Text(
                text = stringResource(R.string.ssh_key_fingerprint, info.fingerprint),
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = info.publicKeyLine,
                onValueChange = {},
                readOnly = true,
                label = { Text(stringResource(R.string.ssh_key_public)) },
                textStyle = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = FontFamily.Monospace,
                ),
                minLines = 3,
                maxLines = 4,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                TextButton(onClick = { onCopy(info) }) {
                    Text(stringResource(R.string.copy_public_key))
                }
                TextButton(onClick = { onShare(info) }) {
                    Text(stringResource(R.string.share_public_key))
                }
            }
            TextButton(onClick = onInstall) {
                Text(stringResource(R.string.install_key))
            }
            TextButton(onClick = onRegenerate) {
                Text(stringResource(R.string.regenerate_key))
            }
            Text(
                text = stringResource(R.string.install_key_manual),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun settingsErrorText(context: android.content.Context, error: SettingsError): String =
    context.getString(
        when (error) {
            SettingsError.MISSING_HOST -> R.string.missing_host
            SettingsError.INVALID_PORT -> R.string.invalid_port
            SettingsError.MISSING_USERNAME -> R.string.missing_username
            SettingsError.MISSING_PATH -> R.string.missing_path
            SettingsError.MISSING_PASSWORD -> R.string.missing_password
            SettingsError.SAVE_FAILED -> R.string.settings_save_failed_short
        },
    )
