package com.max.agent.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.max.agent.core.MaxIdentity
import com.max.agent.core.MaxSystem
import com.max.agent.core.MaxSystem.SystemState
import com.max.agent.models.ModelManager.ModelEntry
import com.max.agent.models.ModelManager.TransferState
import com.max.agent.safety.Constitution
import com.max.agent.safety.PermissionGate.PermissionState
import com.nexa.sdk.bean.ChatMessage
import com.nexa.sdk.bean.LlmStreamResult
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

private data class UiMessage(val role: String, val content: String)

// ─────────────────────────────────────────────────────────────────────────────
// Root
// ─────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MaxApp(max: MaxSystem) {
    val scope         = rememberCoroutineScope()
    val systemState   by max.systemState.collectAsState()
    val modelState    by max.modelManager.state.collectAsState()
    val permState     by max.permissionGate.state.collectAsState()
    val logEntries    by max.actionLog.entries.collectAsState()
    val networkState  by max.networkGuard.state.collectAsState()

    var selectedTab by remember { mutableIntStateOf(0) }
    val drawerState  = rememberDrawerState(DrawerValue.Closed)

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet {
                DrawerContent(
                    systemState   = systemState,
                    modelState    = modelState,
                    networkState  = networkState,
                    onGoToModels  = { selectedTab = 1; scope.launch { drawerState.close() } },
                    onLockdown    = { max.stopNow() },
                    onUnlock      = { max.unlock() },
                    onEnableNet   = { max.networkGuard.ownerRequestInternet() },
                    onDisableNet  = { max.networkGuard.recallInternet() }
                )
            }
        }
    ) {
        Scaffold(
            topBar = {
                TopBar(systemState = systemState, onMenuClick = { scope.launch { drawerState.open() } })
            },
            bottomBar = {
                PermissionBar(
                    state     = permState,
                    onApprove = { max.permissionGate.approve() },
                    onDeny    = { max.permissionGate.deny() },
                    onReset   = { max.permissionGate.reset() }
                )
            }
        ) { padding ->
            Column(modifier = Modifier.padding(padding)) {
                TabRow(selectedTabIndex = selectedTab) {
                    Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Chat") })
                    Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Models") })
                    Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("Log") })
                    Tab(selected = selectedTab == 3, onClick = { selectedTab = 3 }, text = { Text("Rules") })
                }
                when (selectedTab) {
                    0 -> ChatTab(max)
                    1 -> ModelsTab(max)
                    2 -> LogTab(logEntries)
                    3 -> RulesTab()
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Top bar
// ─────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TopBar(systemState: SystemState, onMenuClick: () -> Unit) {
    val (label, color) = when (systemState) {
        is SystemState.Ready       -> "Ready"        to MaterialTheme.colorScheme.primary
        is SystemState.LockedDown  -> "LOCKED DOWN"  to MaterialTheme.colorScheme.error
        is SystemState.Initializing -> "Starting…"   to MaterialTheme.colorScheme.secondary
        is SystemState.Error       -> "Error"         to MaterialTheme.colorScheme.error
        else                       -> "Offline"       to MaterialTheme.colorScheme.outline
    }
    TopAppBar(
        title = { Text("Max", fontWeight = FontWeight.Bold) },
        navigationIcon = {
            IconButton(onClick = onMenuClick) { Icon(Icons.Default.Menu, null) }
        },
        actions = {
            Surface(
                shape  = MaterialTheme.shapes.small,
                color  = color.copy(alpha = 0.12f),
                modifier = Modifier.padding(end = 12.dp)
            ) {
                Text(
                    label,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = color
                )
            }
        }
    )
}

// ─────────────────────────────────────────────────────────────────────────────
// Drawer
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun DrawerContent(
    systemState:  SystemState,
    modelState:   com.max.agent.models.ModelManager.ModelState,
    networkState: com.max.agent.network.NetworkGuard.NetworkState,
    onGoToModels: () -> Unit,
    onLockdown:   () -> Unit,
    onUnlock:     () -> Unit,
    onEnableNet:  () -> Unit,
    onDisableNet: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxHeight()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Max", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(
            "Constitution v${Constitution.VERSION}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline
        )

        HorizontalDivider()

        // ── Model ──
        Text("Active Model", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.outline)
        when {
            modelState.isLoading -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("Loading ${modelState.loadedModel?.name ?: "…"}", style = MaterialTheme.typography.bodySmall)
            }
            modelState.isLoaded -> Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.CheckCircle, null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(6.dp))
                Text(modelState.loadedModel?.name ?: "", style = MaterialTheme.typography.bodySmall)
            }
            else -> Text("None loaded", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
        }
        OutlinedButton(onClick = onGoToModels, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.FolderOpen, null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Manage Models")
        }

        HorizontalDivider()

        // ── Network ──
        Text("Network", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.outline)
        val netEnabled = networkState == com.max.agent.network.NetworkGuard.NetworkState.ENABLED_BY_OWNER
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(
                if (netEnabled) Icons.Default.Wifi else Icons.Default.WifiOff,
                null,
                modifier = Modifier.size(16.dp),
                tint = if (netEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
            )
            Text(
                if (netEnabled) "Internet ON" else "Offline",
                style = MaterialTheme.typography.bodySmall
            )
        }
        if (netEnabled) {
            OutlinedButton(onClick = onDisableNet, modifier = Modifier.fillMaxWidth()) {
                Text("Disable Internet")
            }
        } else {
            Button(onClick = onEnableNet, modifier = Modifier.fillMaxWidth()) {
                Text("Enable Internet")
            }
        }

        HorizontalDivider()

        // ── Control ──
        Text("Control", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.outline)
        if (systemState is SystemState.LockedDown) {
            Button(
                onClick  = onUnlock,
                modifier = Modifier.fillMaxWidth(),
                colors   = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
            ) { Text("Unlock System") }
        } else {
            Button(
                onClick  = onLockdown,
                modifier = Modifier.fillMaxWidth(),
                colors   = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
            ) { Text("STOP NOW / Lockdown") }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Permission bar
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun PermissionBar(
    state:     PermissionState,
    onApprove: () -> Unit,
    onDeny:    () -> Unit,
    onReset:   () -> Unit
) {
    AnimatedVisibility(visible = state !is PermissionState.Idle) {
        Surface(tonalElevation = 6.dp, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp)) {
                when (state) {
                    is PermissionState.AwaitingFirstApproval,
                    is PermissionState.AwaitingSecondApproval -> {
                        val req = (state as? PermissionState.AwaitingFirstApproval)?.request
                            ?: (state as PermissionState.AwaitingSecondApproval).request
                        val isSecond = state is PermissionState.AwaitingSecondApproval
                        val riskColor = when (req.riskLevel) {
                            is Constitution.RiskLevel.High   -> MaterialTheme.colorScheme.error
                            is Constitution.RiskLevel.Medium -> MaterialTheme.colorScheme.tertiary
                            else                             -> MaterialTheme.colorScheme.primary
                        }
                        Text(
                            if (isSecond) "⚠ Confirm: ${req.action}" else req.action,
                            style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold
                        )
                        Text(req.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
                        Spacer(Modifier.height(4.dp))
                        Surface(shape = MaterialTheme.shapes.small, color = riskColor.copy(alpha = 0.12f)) {
                            Text(
                                "Risk: ${req.riskLevel.label}",
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall, color = riskColor
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = onApprove, modifier = Modifier.weight(1f)) { Text("Approve") }
                            OutlinedButton(onClick = onDeny, modifier = Modifier.weight(1f)) { Text("Deny") }
                        }
                    }
                    is PermissionState.Approved -> Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("✓ Approved", color = MaterialTheme.colorScheme.primary)
                        TextButton(onClick = onReset) { Text("Dismiss") }
                    }
                    is PermissionState.Denied -> Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("✗ ${state.reason}", color = MaterialTheme.colorScheme.error)
                        TextButton(onClick = onReset) { Text("Dismiss") }
                    }
                    is PermissionState.LockedDown -> Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Lock, null, tint = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.width(8.dp))
                        Text("System locked down", color = MaterialTheme.colorScheme.error)
                    }
                    else -> {}
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Chat tab
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun ChatTab(max: MaxSystem) {
    val scope        = rememberCoroutineScope()
    val modelState   by max.modelManager.state.collectAsState()
    val messages     = remember { mutableStateListOf<UiMessage>() }
    var inputText    by remember { mutableStateOf("") }
    var isGenerating by remember { mutableStateOf(false) }
    val listState    = rememberLazyListState()

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size - 1)
    }

    fun sendMessage() {
        val text = inputText.trim().ifEmpty { return }
        inputText = ""

        if (text.equals("STOP NOW", ignoreCase = true)) {
            max.stopNow()
            scope.launch { max.modelManager.stopStream() }
            return
        }

        messages += UiMessage("user", text)
        messages += UiMessage("assistant", "")
        val targetIndex = messages.lastIndex
        isGenerating = true

        scope.launch {
            try {
                val chatMessages = buildList {
                    add(ChatMessage("system", MaxIdentity.buildSystemPrompt()))
                    messages.dropLast(1).forEach { add(ChatMessage(it.role, it.content)) }
                }
                val prompt = max.modelManager.applyChatTemplate(chatMessages)
                    ?: chatMessages.joinToString("\n") { "${it.role}: ${it.content}" }

                max.modelManager.generateStreamFlow(prompt).collect { result ->
                    when (result) {
                        is LlmStreamResult.Token -> {
                            messages[targetIndex] = messages[targetIndex].copy(
                                content = messages[targetIndex].content + result.text
                            )
                        }
                        is LlmStreamResult.Completed -> {
                            isGenerating = false
                            max.actionLog.record(
                                action      = "Chat response",
                                requestedBy = "Max",
                                riskLevel   = "Low",
                                approved    = true,
                                outcome     = "Tokens delivered"
                            )
                        }
                        is LlmStreamResult.Error -> {
                            isGenerating = false
                            messages[targetIndex] = messages[targetIndex].copy(
                                content = "⚠ ${result.throwable.message}"
                            )
                        }
                    }
                }
            } catch (e: Exception) {
                isGenerating = false
                if (targetIndex < messages.size) {
                    messages[targetIndex] = messages[targetIndex].copy(content = "⚠ ${e.message}")
                }
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (!modelState.isLoaded) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Default.SmartToy, null,
                        modifier = Modifier.size(48.dp),
                        tint = MaterialTheme.colorScheme.outline
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        if (modelState.isLoading)
                            "Loading ${modelState.loadedModel?.name ?: "model"}…"
                        else
                            "No model loaded\nGo to Models tab to load one",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.outline,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                    if (modelState.isLoading) {
                        Spacer(Modifier.height(12.dp))
                        CircularProgressIndicator()
                    }
                }
            }
        } else {
            LazyColumn(
                state    = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding    = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(messages) { msg -> ChatBubble(msg) }
                if (isGenerating) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("Thinking…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
                        }
                    }
                }
            }
        }

        HorizontalDivider()

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedTextField(
                value           = inputText,
                onValueChange   = { inputText = it },
                modifier        = Modifier.weight(1f),
                enabled         = modelState.isLoaded && !isGenerating,
                placeholder     = { Text(if (modelState.isLoaded) "Message Max…" else "Load a model first") },
                maxLines        = 5,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { sendMessage() }),
                shape           = RoundedCornerShape(24.dp)
            )
            if (isGenerating) {
                IconButton(onClick = { isGenerating = false; scope.launch { max.modelManager.stopStream() } }) {
                    Icon(Icons.Default.Stop, "Stop", tint = MaterialTheme.colorScheme.error)
                }
            } else {
                IconButton(
                    onClick  = { sendMessage() },
                    enabled  = modelState.isLoaded && inputText.isNotBlank()
                ) {
                    Icon(
                        Icons.Default.Send, "Send",
                        tint = if (modelState.isLoaded && inputText.isNotBlank())
                            MaterialTheme.colorScheme.primary
                        else
                            MaterialTheme.colorScheme.outline
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatBubble(msg: UiMessage) {
    val isUser = msg.role == "user"
    Row(
        modifier            = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        if (!isUser) {
            Surface(
                shape  = RoundedCornerShape(50),
                color  = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(28.dp).align(Alignment.Bottom)
            ) { Box(contentAlignment = Alignment.Center) { Text("M", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold) } }
            Spacer(Modifier.width(6.dp))
        }
        Surface(
            shape = RoundedCornerShape(16.dp, 16.dp, if (isUser) 4.dp else 16.dp, if (isUser) 16.dp else 4.dp),
            color = if (isUser) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.widthIn(max = 300.dp)
        ) {
            Text(
                text     = msg.content.ifBlank { "▋" },
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                style    = MaterialTheme.typography.bodyMedium,
                color    = if (isUser) MaterialTheme.colorScheme.onPrimary
                           else        MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (isUser) {
            Spacer(Modifier.width(6.dp))
            Surface(
                shape  = RoundedCornerShape(50),
                color  = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.size(28.dp).align(Alignment.Bottom)
            ) { Box(contentAlignment = Alignment.Center) { Text("U", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold) } }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Models tab
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun ModelsTab(max: MaxSystem) {
    val scope         = rememberCoroutineScope()
    val modelState    by max.modelManager.state.collectAsState()
    val available     by max.modelManager.available.collectAsState()
    val transferState by max.modelManager.transfer.collectAsState()

    var urlInput      by remember { mutableStateOf("") }
    var nameInput     by remember { mutableStateOf("") }
    var deleteTarget  by remember { mutableStateOf<ModelEntry?>(null) }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri?.let { max.modelManager.importFromUri(it) }
    }

    LaunchedEffect(Unit) { max.modelManager.scan() }

    // Delete confirmation dialog
    deleteTarget?.let { entry ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete Model?") },
            text  = { Text("Delete \"${entry.name}\"? This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    max.modelManager.deleteModel(entry)
                    deleteTarget = null
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancel") } }
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {

        // ── Available models ──
        if (available.isEmpty() && !transferState.active) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.FolderOpen, null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.outline)
                    Spacer(Modifier.height(8.dp))
                    Text("No models found", color = MaterialTheme.colorScheme.outline)
                    Text(
                        "Download or import a .gguf file below",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                }
            }
        } else {
            LazyColumn(modifier = Modifier.weight(1f), contentPadding = PaddingValues(12.dp)) {
                items(available, key = { it.id }) { entry ->
                    val isLoaded  = modelState.isLoaded && modelState.loadedModel?.path == entry.path
                    val isLoading = modelState.isLoading && modelState.loadedModel?.path == entry.path
                    ModelCard(
                        entry     = entry,
                        isLoaded  = isLoaded,
                        isLoading = isLoading,
                        onLoad    = { max.modelManager.loadModel(entry) },
                        onUnload  = { max.modelManager.releaseCurrent() },
                        onDelete  = { deleteTarget = entry }
                    )
                    Spacer(Modifier.height(8.dp))
                }
            }
        }

        HorizontalDivider()

        // ── Transfer progress ──
        if (transferState.active || transferState.error != null) {
            TransferCard(transferState) {
                if (transferState.active) max.modelManager.cancelTransfer()
                else max.modelManager.clearTransferError()
            }
            HorizontalDivider()
        }

        // ── Add model ──
        if (!transferState.active) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Add Model", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.outline)

                // File picker
                OutlinedButton(
                    onClick   = { filePicker.launch(arrayOf("*/*")) },
                    modifier  = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Upload, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Import .gguf from device")
                }

                // URL downloader
                OutlinedTextField(
                    value         = urlInput,
                    onValueChange = { urlInput = it },
                    modifier      = Modifier.fillMaxWidth(),
                    label         = { Text("Download URL") },
                    placeholder   = { Text("https://huggingface.co/…/model.gguf") },
                    singleLine    = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
                )
                OutlinedTextField(
                    value         = nameInput,
                    onValueChange = { nameInput = it },
                    modifier      = Modifier.fillMaxWidth(),
                    label         = { Text("Save as (optional)") },
                    placeholder   = { Text("my-model  (auto-detected if blank)") },
                    singleLine    = true
                )
                Button(
                    onClick  = {
                        if (urlInput.isNotBlank()) {
                            val name = nameInput.ifBlank { urlInput.substringAfterLast('/') }
                            max.networkGuard.ownerRequestInternet()
                            max.modelManager.downloadModel(urlInput, name)
                            urlInput = ""
                            nameInput = ""
                        }
                    },
                    enabled  = urlInput.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Download, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Download")
                }
            }
        }
    }
}

@Composable
private fun ModelCard(
    entry:     ModelEntry,
    isLoaded:  Boolean,
    isLoading: Boolean,
    onLoad:    () -> Unit,
    onUnload:  () -> Unit,
    onDelete:  () -> Unit
) {
    val borderColor = when {
        isLoaded  -> MaterialTheme.colorScheme.primary
        isLoading -> MaterialTheme.colorScheme.secondary
        else      -> MaterialTheme.colorScheme.outlineVariant
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors   = CardDefaults.cardColors(
            containerColor = if (isLoaded)
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)
            else
                MaterialTheme.colorScheme.surface
        ),
        border = androidx.compose.foundation.BorderStroke(1.dp, borderColor)
    ) {
        Row(
            modifier            = Modifier.padding(12.dp).fillMaxWidth(),
            verticalAlignment   = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(entry.name, fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodyMedium)
                Text(entry.displaySize, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
                if (isLoaded) Text("● Loaded", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
            when {
                isLoading -> CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                isLoaded  -> OutlinedButton(onClick = onUnload) { Text("Unload") }
                else      -> Button(onClick = onLoad) { Text("Load") }
            }
            IconButton(onClick = onDelete, enabled = !isLoaded && !isLoading) {
                Icon(Icons.Default.Delete, "Delete", tint = if (!isLoaded && !isLoading) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline)
            }
        }
    }
}

@Composable
private fun TransferCard(state: TransferState, onCancel: () -> Unit) {
    val progress by animateFloatAsState(state.progress, label = "progress")
    Surface(tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (state.error != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Error, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                    Text(state.error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
                    IconButton(onClick = onCancel, modifier = Modifier.size(24.dp)) {
                        Icon(Icons.Default.Close, "Dismiss", modifier = Modifier.size(16.dp))
                    }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("${state.label}: ${state.fileName}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                        if (state.progressText.isNotEmpty())
                            Text(state.progressText, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                    }
                    IconButton(onClick = onCancel) {
                        Icon(Icons.Default.Close, "Cancel", tint = MaterialTheme.colorScheme.error)
                    }
                }
                if (state.totalBytes > 0) {
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Log tab
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun LogTab(entries: List<com.max.agent.safety.ActionLog.LogEntry>) {
    val fmt = remember { SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()) }
    if (entries.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("No actions logged yet", color = MaterialTheme.colorScheme.outline)
        }
    } else {
        LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 4.dp)) {
            items(entries) { e ->
                ListItem(
                    headlineContent   = { Text(e.action, style = MaterialTheme.typography.bodyMedium) },
                    supportingContent = {
                        Text(
                            "${fmt.format(Date(e.timestamp))} · ${e.requestedBy} · ${e.riskLevel}",
                            style = MaterialTheme.typography.bodySmall
                        )
                    },
                    leadingContent = {
                        Icon(
                            if (e.approved) Icons.Default.CheckCircle else Icons.Default.Cancel,
                            null,
                            tint = if (e.approved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                        )
                    }
                )
                HorizontalDivider()
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Rules tab
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun RulesTab() {
    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
        item {
            Text("Constitution", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text("Immutable — v${Constitution.VERSION}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
            Spacer(Modifier.height(12.dp))
        }
        Constitution.RULES.forEach { rule ->
            item {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    colors   = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.primaryContainer) {
                                Text("${rule.number}", modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.labelMedium)
                            }
                            Text(rule.title, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.weight(1f))
                            Text(rule.category, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(rule.statement, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
