package dev.stackward.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.stackward.BuildConfig
import dev.stackward.R
import dev.stackward.connection.HostKeyFingerprint
import dev.stackward.onboarding.BootstrapAuthMethod
import dev.stackward.onboarding.OnboardingFlow
import dev.stackward.onboarding.ServerProfile
import dev.stackward.ui.onboarding.OnboardingUiState
import dev.stackward.ui.onboarding.OnboardingViewModel
import dev.stackward.ui.onboarding.ProvisionStep
import dev.stackward.ui.security.BiometricGate
import dev.stackward.ui.theme.DcCard
import dev.stackward.ui.theme.DcCodeBlock
import dev.stackward.ui.theme.DcDangerCard
import dev.stackward.ui.theme.DcDesign
import dev.stackward.ui.theme.DcLabeledValue
import dev.stackward.ui.theme.DcOutlinedButton
import dev.stackward.ui.theme.DcPrimaryButton
import dev.stackward.ui.theme.DcSectionLabel
import dev.stackward.ui.theme.DcSuccessCard
import dev.stackward.ui.theme.DcTonalButton
import dev.stackward.ui.theme.LocalDcPalette
import dev.stackward.ui.theme.StackwardColor
import dev.stackward.ui.theme.StackwardScreenScaffold
import dev.stackward.util.findFragmentActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnboardingScreen(
    viewModel: OnboardingViewModel,
    onProvisioned: () -> Unit = {},
    onCancel: (() -> Unit)? = null,
) {
    val uiState by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val clipboardManager = LocalClipboardManager.current
    val context = LocalContext.current
    val dc = LocalDcPalette.current
    val biometricGate = remember(context) {
        BiometricGate(context.findFragmentActivity())
    }
    val scope = rememberCoroutineScope()

    var sshPasswordDraft by remember {
        mutableStateOf(devPrefillOrEmpty(BuildConfig.DEV_SSH_PASSWORD))
    }
    var privateKeyPemDraft by remember { mutableStateOf("") }
    var privateKeyPassphraseDraft by remember { mutableStateOf("") }

    LaunchedEffect(uiState.secretsEpoch) {
        if (BuildConfig.DEBUG && BuildConfig.DEV_PREFILL) {
            sshPasswordDraft = BuildConfig.DEV_SSH_PASSWORD
            privateKeyPemDraft = ""
            privateKeyPassphraseDraft = ""
            viewModel.resealDevSecretDrafts()
        } else {
            sshPasswordDraft = ""
            privateKeyPemDraft = ""
            privateKeyPassphraseDraft = ""
        }
    }

    val commandCopiedMessage = stringResource(R.string.onb_command_copied)

    LaunchedEffect(uiState.message) {
        uiState.message?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.clearMessage()
        }
    }

    StackwardScreenScaffold(
        title = {
            Text(
                stringResource(R.string.onb_title),
                fontSize = DcDesign.TitleBarFontSize,
                fontWeight = DcDesign.TitleBarFontWeight,
            )
        },
        navigationIcon = {
            if (onCancel != null) {
                IconButton(onClick = onCancel) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            when (uiState.step) {
                ProvisionStep.SUCCESS -> SuccessContent(
                    uiState = uiState,
                    onViewLogs = onProvisioned,
                )
                ProvisionStep.PROVISIONING -> ProvisioningContent()
                ProvisionStep.CONFIRM -> ConfirmContent(
                    uiState = uiState,
                    onBack = viewModel::backToInput,
                    onInstall = { viewModel.startSetup(biometricGate) },
                    onElevatedPrivilegeAcknowledgedChange = viewModel::onElevatedPrivilegeAcknowledgedChange,
                )
                ProvisionStep.INPUT -> InputContent(
                    uiState = uiState,
                    viewModel = viewModel,
                    clipboardManager = clipboardManager,
                    snackbarHostState = snackbarHostState,
                    scope = scope,
                    sshPasswordDraft = sshPasswordDraft,
                    privateKeyPemDraft = privateKeyPemDraft,
                    privateKeyPassphraseDraft = privateKeyPassphraseDraft,
                    onSshPasswordChange = { value ->
                        sshPasswordDraft = value
                        viewModel.onSshPasswordChange(value)
                    },
                    onPrivateKeyPemChange = { value ->
                        privateKeyPemDraft = value
                        viewModel.onPrivateKeyPemChange(value)
                    },
                    onPrivateKeyPassphraseChange = { value ->
                        privateKeyPassphraseDraft = value
                        viewModel.onPrivateKeyPassphraseChange(value)
                    },
                )
                ProvisionStep.PREP_INFO -> PrepInfoContent(
                    onContinue = viewModel::acknowledgePrepInfo,
                    onCopyCommand = {
                        clipboardManager.setText(AnnotatedString(OnboardingFlow.PREP_ADDUSER_COMMAND))
                        scope.launch {
                            snackbarHostState.showSnackbar(commandCopiedMessage)
                        }
                    },
                )
            }

            uiState.error?.let { error ->
                Text(
                    text = error,
                    color = dc.errorText,
                    fontSize = 14.sp,
                )
            }
        }
    }
}

@Composable
private fun PrepInfoContent(
    onContinue: () -> Unit,
    onCopyCommand: () -> Unit,
) {
    val dc = LocalDcPalette.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            Icons.Default.Info,
            contentDescription = null,
            tint = dc.primary,
            modifier = Modifier.size(28.dp),
        )
        Text(
            text = stringResource(R.string.onb_prep_title),
            fontSize = 20.sp,
            lineHeight = 26.sp,
            fontWeight = FontWeight.Medium,
            color = dc.onSurface,
        )
    }
    Text(
        text = stringResource(R.string.onb_prep_body),
        fontSize = 15.sp,
        lineHeight = 22.sp,
        color = dc.onSurface,
    )

    DcCard {
        DcSectionLabel(stringResource(R.string.onb_prep_create))
        DcCodeBlock(OnboardingFlow.PREP_ADDUSER_COMMAND)
        DcOutlinedButton(onClick = onCopyCommand) {
            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(
                stringResource(R.string.onb_copy_command),
                modifier = Modifier.padding(start = 8.dp),
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }

    Text(
        text = stringResource(R.string.onb_prep_after),
        fontSize = 14.sp,
        lineHeight = 21.sp,
        color = dc.onSurfaceMuted,
    )
    Text(
        text = stringResource(R.string.onb_build, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
        fontSize = 12.sp,
        color = dc.onSurfaceMuted,
    )

    DcPrimaryButton(onClick = onContinue) {
        Text(stringResource(R.string.onb_continue), fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun InputContent(
    uiState: OnboardingUiState,
    viewModel: OnboardingViewModel,
    clipboardManager: androidx.compose.ui.platform.ClipboardManager,
    snackbarHostState: SnackbarHostState,
    scope: CoroutineScope,
    sshPasswordDraft: String,
    privateKeyPemDraft: String,
    privateKeyPassphraseDraft: String,
    onSshPasswordChange: (String) -> Unit,
    onPrivateKeyPemChange: (String) -> Unit,
    onPrivateKeyPassphraseChange: (String) -> Unit,
) {
    val dc = LocalDcPalette.current
    val keyCopiedMessage = stringResource(R.string.onb_key_copied)
    val agentKeyLabel = stringResource(R.string.onb_agent_key_label)
    val fieldShape = RoundedCornerShape(8.dp)

    Text(
        text = stringResource(R.string.onb_input_intro),
        fontSize = 14.sp,
        lineHeight = 21.sp,
        color = dc.onSurfaceMuted,
    )

    OutlinedTextField(
        value = uiState.host,
        onValueChange = viewModel::onHostChange,
        label = { Text(stringResource(R.string.onb_host)) },
        placeholder = { Text("192.168.1.10") },
        singleLine = true,
        shape = fieldShape,
        modifier = Modifier.fillMaxWidth(),
    )

    OutlinedTextField(
        value = uiState.port,
        onValueChange = viewModel::onPortChange,
        label = { Text(stringResource(R.string.onb_port)) },
        singleLine = true,
        shape = fieldShape,
        modifier = Modifier.fillMaxWidth(),
    )

    OutlinedTextField(
        value = uiState.agentUsername,
        onValueChange = viewModel::onAgentUsernameChange,
        label = { Text(stringResource(R.string.onb_user)) },
        placeholder = { Text(ServerProfile.DEFAULT_AGENT_USERNAME) },
        supportingText = {
            Text(stringResource(R.string.onb_user_hint))
        },
        singleLine = true,
        shape = fieldShape,
        modifier = Modifier.fillMaxWidth(),
    )

    DcSectionLabel(stringResource(R.string.onb_login_method))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(
            selected = uiState.authMethod == BootstrapAuthMethod.PASSWORD,
            onClick = { viewModel.onAuthMethodChange(BootstrapAuthMethod.PASSWORD) },
            label = { Text(stringResource(R.string.onb_login_password)) },
        )
        FilterChip(
            selected = uiState.authMethod == BootstrapAuthMethod.PRIVATE_KEY,
            onClick = { viewModel.onAuthMethodChange(BootstrapAuthMethod.PRIVATE_KEY) },
            label = { Text(stringResource(R.string.onb_login_key)) },
        )
    }

    when (uiState.authMethod) {
        BootstrapAuthMethod.PASSWORD -> {
            OutlinedTextField(
                value = sshPasswordDraft,
                onValueChange = onSshPasswordChange,
                label = { Text(stringResource(R.string.onb_password)) },
                placeholder = { Text(stringResource(R.string.onb_password_hint)) },
                singleLine = true,
                shape = fieldShape,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        BootstrapAuthMethod.PRIVATE_KEY -> {
            var preferPemPaste by remember(uiState.publicKeyOpenSsh) { mutableStateOf(false) }
            val agentKeyFillsField =
                !preferPemPaste &&
                    privateKeyPemDraft.isBlank() &&
                    uiState.publicKeyOpenSsh != null
            OutlinedTextField(
                value = if (agentKeyFillsField) {
                    agentKeyLabel
                } else {
                    privateKeyPemDraft
                },
                onValueChange = { value ->
                    if (value == agentKeyLabel) return@OutlinedTextField
                    preferPemPaste = true
                    onPrivateKeyPemChange(value)
                },
                label = { Text(stringResource(R.string.onb_pem)) },
                placeholder = { Text("-----BEGIN OPENSSH PRIVATE KEY-----") },
                supportingText = {
                    Text(
                        if (agentKeyFillsField) {
                            stringResource(R.string.onb_pem_filled)
                        } else {
                            stringResource(R.string.onb_pem_empty)
                        },
                    )
                },
                readOnly = agentKeyFillsField,
                minLines = 4,
                maxLines = 8,
                shape = fieldShape,
                modifier = Modifier.fillMaxWidth(),
            )
            if (agentKeyFillsField) {
                TextButton(
                    onClick = { preferPemPaste = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.onb_pem_other))
                }
            } else {
                OutlinedTextField(
                    value = privateKeyPassphraseDraft,
                    onValueChange = onPrivateKeyPassphraseChange,
                    label = { Text(stringResource(R.string.onb_passphrase)) },
                    singleLine = true,
                    shape = fieldShape,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    OutlinedTextField(
        value = uiState.knockSequence,
        onValueChange = viewModel::onKnockSequenceChange,
        label = { Text(stringResource(R.string.onb_knock)) },
        placeholder = { Text("7000,8000,9000") },
        singleLine = true,
        shape = fieldShape,
        modifier = Modifier.fillMaxWidth(),
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(stringResource(R.string.onb_jump_use), fontSize = 16.sp, color = dc.onSurface)
            Text(
                text = stringResource(R.string.onb_jump_hint),
                fontSize = 12.sp,
                color = dc.onSurfaceMuted,
            )
        }
        Switch(
            checked = uiState.useJumpHost,
            onCheckedChange = viewModel::onUseJumpHostChange,
        )
    }

    if (uiState.useJumpHost) {
        OutlinedTextField(
            value = uiState.jumpHost,
            onValueChange = viewModel::onJumpHostChange,
            label = { Text(stringResource(R.string.onb_jump_host)) },
            placeholder = { Text("bastion.example.com") },
            singleLine = true,
            shape = fieldShape,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = uiState.jumpHostPort,
            onValueChange = viewModel::onJumpHostPortChange,
            label = { Text(stringResource(R.string.onb_jump_port)) },
            singleLine = true,
            shape = fieldShape,
            modifier = Modifier.fillMaxWidth(),
        )
    }

    DcTonalButton(
        onClick = viewModel::generateSshKey,
        enabled = !uiState.isGeneratingKey,
    ) {
        Icon(Icons.Default.Key, contentDescription = null, modifier = Modifier.size(18.dp))
        Text(
            text = if (uiState.isGeneratingKey) stringResource(R.string.onb_generating) else stringResource(R.string.onb_generate),
            modifier = Modifier.padding(start = 8.dp),
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
        )
    }

    uiState.publicKeyOpenSsh?.let { publicKey ->
        PublicKeyCard(
            publicKey = publicKey,
            usesHardwareKeystore = uiState.usesHardwareKeystore,
            onCopy = {
                clipboardManager.setText(AnnotatedString(publicKey))
                scope.launch { snackbarHostState.showSnackbar(keyCopiedMessage) }
            },
        )
    }

    DcOutlinedButton(onClick = viewModel::backToPrep) {
        Text(stringResource(R.string.onb_back_prep), fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }

    DcPrimaryButton(
        onClick = viewModel::continueToConfirm,
        enabled = uiState.canContinueToConfirm && !uiState.isTestingConnection,
    ) {
        if (uiState.isTestingConnection) {
            CircularProgressIndicator(
                modifier = Modifier
                    .size(18.dp)
                    .padding(end = 8.dp),
                strokeWidth = 2.dp,
                color = Color.White,
            )
            Text(stringResource(R.string.onb_testing), fontSize = 15.sp, fontWeight = FontWeight.Medium)
        } else {
            Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(
                stringResource(R.string.onb_connect_review),
                modifier = Modifier.padding(start = 8.dp),
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }

    uiState.connectionProbe?.let { probe ->
        DcCodeBlock(probe)
    }
}

@Composable
private fun ConfirmContent(
    uiState: OnboardingUiState,
    onBack: () -> Unit,
    onInstall: () -> Unit,
    onElevatedPrivilegeAcknowledgedChange: (Boolean) -> Unit,
) {
    val dc = LocalDcPalette.current
    val dark = isSystemInDarkTheme()
    Text(
        text = stringResource(R.string.onb_confirm_title),
        fontSize = 22.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.Medium,
        color = dc.onSurface,
    )
    Text(
        text = stringResource(R.string.onb_confirm_body, uiState.agentUsername),
        fontSize = 15.sp,
        lineHeight = 22.sp,
        color = dc.onSurface,
    )

    uiState.connectionProbe?.let { probe ->
        DcCard {
            DcCodeBlock(probe)
        }
    }

    if (uiState.elevatedPrivilegeDetected) {
        val warnTitleColor = if (dark) StackwardColor.ErrorOnDark else Color(0xFF7A1510)
        val warnBodyColor = if (dark) StackwardColor.ErrorOnDark else StackwardColor.OnErrorContainer
        DcDangerCard(strongBorder = true) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    Icons.Default.Warning,
                    contentDescription = null,
                    tint = warnTitleColor,
                    modifier = Modifier.size(24.dp),
                )
                Text(
                    text = stringResource(R.string.onb_elevated_title),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    color = warnTitleColor,
                )
            }
            Text(
                text = stringResource(R.string.onb_elevated_body),
                fontSize = 14.sp,
                lineHeight = 21.sp,
                color = warnBodyColor,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = uiState.elevatedPrivilegeAcknowledged,
                    onCheckedChange = onElevatedPrivilegeAcknowledgedChange,
                )
                Text(
                    text = stringResource(R.string.onb_elevated_ack),
                    fontSize = 15.sp,
                    lineHeight = 21.sp,
                    color = warnBodyColor,
                )
            }
        }
    }

    DcCard {
        DcCodeBlock(uiState.setupPreview.orEmpty())
    }

    Text(
        text = stringResource(R.string.onb_confirm_wipe),
        fontSize = 14.sp,
        lineHeight = 21.sp,
        color = dc.onSurfaceMuted,
    )

    DcOutlinedButton(onClick = onBack) {
        Text(stringResource(R.string.action_back), fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }

    DcPrimaryButton(
        onClick = onInstall,
        enabled = uiState.canStartSetup && !uiState.isProvisioning,
    ) {
        Text(stringResource(R.string.onb_install), fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun ProvisioningContent() {
    val dc = LocalDcPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        Spacer(modifier = Modifier.height(16.dp))
        CircularProgressIndicator(
            modifier = Modifier.size(48.dp),
            color = dc.primary,
        )
        Text(
            stringResource(R.string.onb_installing),
            fontSize = 16.sp,
            lineHeight = 22.sp,
            color = dc.onSurface,
            textAlign = TextAlign.Center,
        )
        Text(
            text = stringResource(R.string.onb_installing_jump),
            fontSize = 13.sp,
            lineHeight = 19.sp,
            color = dc.onSurfaceMuted,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun SuccessContent(
    uiState: OnboardingUiState,
    onViewLogs: () -> Unit,
) {
    val profile = uiState.provisionedProfile ?: return
    val dc = LocalDcPalette.current
    val dark = isSystemInDarkTheme()
    val badgeBg = if (dark) Color(0xFF1E3A22) else Color(0xFFDDEFDF)
    val badgeIcon = if (dark) Color(0xFF81C784) else Color(0xFF1B5E20)

    DcSuccessCard {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(badgeBg),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Default.Check,
                contentDescription = null,
                tint = badgeIcon,
                modifier = Modifier.size(28.dp),
            )
        }
        Text(
            stringResource(R.string.onb_done_title),
            fontSize = 22.sp,
            lineHeight = 28.sp,
            fontWeight = FontWeight.Medium,
            color = dc.onSurface,
        )
        DcLabeledValue(
            label = stringResource(R.string.onb_host),
            value = "${profile.host}:${profile.port}",
        )
        profile.jumpHost?.let { jump ->
            DcLabeledValue(
                label = stringResource(R.string.onb_jump_host),
                value = "$jump:${profile.jumpHostPort}",
            )
        }
        DcLabeledValue(
            label = stringResource(R.string.onb_user),
            value = profile.username,
        )
        DcLabeledValue(
            label = stringResource(R.string.onb_done_hostkey, HostKeyFingerprint.openSshLabel(profile.hostKeyFingerprint)),
            value = HostKeyFingerprint.openSshLabel(profile.hostKeyFingerprint),
        )
        profile.jumpHostKeyFingerprint?.let { jumpFp ->
            DcLabeledValue(
                label = stringResource(R.string.onb_done_jumpkey, HostKeyFingerprint.openSshLabel(jumpFp)),
                value = HostKeyFingerprint.openSshLabel(jumpFp),
            )
        }
    }

    uiState.verificationOutput?.let { output ->
        DcCard {
            DcSectionLabel(stringResource(R.string.onb_verification))
            DcCodeBlock(output)
        }
    }

    DcPrimaryButton(onClick = onViewLogs) {
        Text(stringResource(R.string.action_done), fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun PublicKeyCard(
    publicKey: String,
    usesHardwareKeystore: Boolean,
    onCopy: () -> Unit,
) {
    val dc = LocalDcPalette.current
    DcCard {
        DcSectionLabel(stringResource(R.string.onb_pubkey_title))
        DcCodeBlock(publicKey)
        Text(
            text = if (usesHardwareKeystore) {
                stringResource(R.string.onb_key_keystore)
            } else {
                stringResource(R.string.onb_key_software)
            },
            fontSize = 13.sp,
            lineHeight = 19.sp,
            color = dc.onSurfaceMuted,
        )
        DcTonalButton(onClick = onCopy) {
            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(
                stringResource(R.string.onb_copy_pubkey),
                modifier = Modifier.padding(start = 8.dp),
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

private fun devPrefillOrEmpty(value: String): String =
    if (BuildConfig.DEBUG && BuildConfig.DEV_PREFILL) value else ""
