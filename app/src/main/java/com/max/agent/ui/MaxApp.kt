package com.max.agent.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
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
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.max.agent.core.MaxIdentity
import com.max.agent.core.MaxSystem
import com.max.agent.core.MaxSystem.SystemState
import com.max.agent.models.ModelManager.ModelSlot
import com.max.agent.safety.Constitution
import com.max.agent.safety.Constitution.RiskLevel
import com.max.agent.safety.PermissionGate.PermissionState
import com.nexa.sdk.bean.ChatMessage
import com.nexa.sdk.bean.LlmStreamResult
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

private data class UiMessage(val role: String, val content: String)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MaxApp(max: MaxSystem) {
    val scope = rememberCoroutineScope()
    val systemState by max.systemState.collectAsState()
    val modelState by max.modelManager.currentState.collectAsState()
    val permissionState by max.permissionGate.state.collectAsState()
    val logEntries by max.actionLog.entries.collectAsState()
    val networkState by max.networkGuard.state.collectAsState()

    var selectedTab by remember { mutableIntStateOf(0) }
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet {
                DrawerContent(
                    systemState = systemState,
                    modelState = modelState,
                    networkState = networkState,
                    onLoadEveryday = { max.modelManager.loadModel(ModelSlot.Everyday) },
                    onLoadCoding = { max.modelManager.loadModel(ModelSlot.Coding) },
                    onReleaseModel = { max.modelManager.releaseCurrent() },
                    onLockdown = { max.stopNow() },
                    onUnlock = { max.unlock() },
                    onRequestInternet = { max.networkGuard.ownerRequestInternet() },
                    onRecallInternet = { max.networkGuard.recallInternet() }
                )
            }
        }
    ) {
        Scaffold(
            topBar = {
                MaxTopBar(
                    systemState = systemState,
                    onMenuClick = { scope.launch { drawerState.open() } }
                )
            },
            bottomBar = {
                MaxBottomBar(
                    permissionState = permissionState,
                    onApprove = { max.permissionGate.approve() },
                    onDeny = { max.permissionGate.deny() },
                    onReset = { max.permissionGate.reset() }
                )
            }
        ) { padding ->
            Column(modifier = Modifier.padding(padding)) {
                TabRow(selectedTabIndex = selectedTab) {
                    Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Chat") })
                    Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Log") })
                    Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("Rules") })
                }
                when (selectedTab) {
                    0 -> ChatTab(max = max)
                    1 -> LogTab(entries = logEntries)
                    2 -> RulesTab()
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MaxTopBar(
    systemState: SystemState,
    onMenuClick: () -> Unit
) {
    val statusColor = when (systemState) {
        is SystemState.Ready -> MaterialTheme.colorScheme.primary
        is SystemState.LockedDown -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.outline
    }
    val statusText = when (systemState) {
        is SystemState.Uninitialized -> "Starting..."
        is SystemState.Initializing -> "Initializing..."
        is SystemState.Ready -> "Ready"
        is SystemState.LockedDown -> "LOCKED DOWN"
        is SystemState.Error -> "Error"
    }

    TopAppBar(
        title = { Text("Max", fontWeight = FontWeight.Bold) },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        navigationIcon = {
            IconButton(onClick = onMenuClick) {
                Icon(Icons.Default.Menu, contentDescription = "Menu")
            }
        },
        actions = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(end = 12.dp)
            ) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = statusColor.copy(alpha = 0.15f)
                ) {
                    Text(
                        text = statusText,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor
                    )
                }
            }
        }
    )
}

@Composable
private fun MaxBottomBar(
    permissionState: PermissionState,
    onApprove: () -> Unit,
    onDeny: () -> Unit,
    onReset: () -> Unit
) {
    AnimatedVisibility(visible = permissionState !is PermissionState.Idle) {
        Surface(
            tonalElevation = 3.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            when (permissionState) {
                is PermissionState.AwaitingFirstApproval -> {
                    PermissionRow(
                        title = permissionState.request.action,
                        risk = permissionState.request.riskLevel,
                        onApprove = onApprove,
                        onDeny = onDeny
                    )
                }
                is PermissionState.AwaitingSecondApproval -> {
                    PermissionRow(
                        title = "Confirm: ${permissionState.request.action}",
                        risk = permissionState.request.riskLevel,
                        onApprove = onApprove,
                        onDeny = onDeny
                    )
                }
                is PermissionState.Approved -> {
                    Row(
                        modifier = Modifier.padding(12.dp).fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Approved", color = MaterialTheme.colorScheme.primary)
                        TextButton(onClick = onReset) { Text("OK") }
                    }
                }
                is PermissionState.Denied -> {
                    Row(
                        modifier = Modifier.padding(12.dp).fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "Denied: ${permissionState.reason}",
                            color = MaterialTheme.colorScheme.error
                        )
                        TextButton(onClick = onReset) { Text("OK") }
                    }
                }
                is PermissionState.LockedDown -> {
                    Text(
                        "LOCKDOWN ACTIVE",
                        modifier = Modifier.padding(12.dp),
                        color = MaterialTheme.colorScheme.error
                    )
                }
                else -> {}
            }
        }
    }
}

@Composable
private fun PermissionRow(
    title: String,
    risk: RiskLevel,
    onApprove: () -> Unit,
    onDeny: () -> Unit
) {
    val riskColor = when (risk) {
        RiskLevel.Low -> MaterialTheme.colorScheme.primary
        RiskLevel.Medium -> Color(0xFFFF9800)
        RiskLevel.High -> MaterialTheme.colorScheme.error
    }

    Row(
        modifier = Modifier.padding(12.dp).fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(
                "Risk: ${risk.label}",
                style = MaterialTheme.typography.labelSmall,
                color = riskColor
            )
        }
        Row {
            TextButton(onClick = onApprove) {
                Text("Approve", color = MaterialTheme.colorScheme.primary)
            }
            TextButton(onClick = onDeny) {
                Text("Deny", color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun DrawerContent(
    systemState: SystemState,
    modelState: com.max.agent.models.ModelManager.ModelState,
    networkState: com.max.agent.network.NetworkGuard.NetworkState,
    onLoadEveryday: () -> Unit,
    onLoadCoding: () -> Unit,
    onReleaseModel: () -> Unit,
    onLockdown: () -> Unit,
    onUnlock: () -> Unit,
    onRequestInternet: () -> Unit,
    onRecallInternet: () -> Unit
) {
    Column(
        modifier = Modifier
            .padding(16.dp)
            .fillMaxHeight()
    ) {
        Text("Max Control", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(16.dp))

        Text("Model", style = MaterialTheme.typography.labelLarge)
        when {
            modelState.isLoading -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(6.dp))
                    Text("Loading ${modelState.modelName}...", style = MaterialTheme.typography.bodySmall)
                }
            }
            modelState.isLoaded -> Text(
                "✓ ${modelState.modelName}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
            modelState.error != null -> Text(
                modelState.error,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
            else -> Text("No model loaded", style = MaterialTheme.typography.bodySmall)
        }

        Spacer(Modifier.height(8.dp))
        Button(
            onClick = onLoadEveryday,
            modifier = Modifier.fillMaxWidth(),
            enabled = !modelState.isLoading
        ) {
            Text("Load Everyday (Qwen3-4B)")
        }
        Spacer(Modifier.height(4.dp))
        Button(
            onClick = onLoadCoding,
            modifier = Modifier.fillMaxWidth(),
            enabled = !modelState.isLoading
        ) {
            Text("Load Coding (Qwen2.5-Coder-7B)")
        }
        Spacer(Modifier.height(4.dp))
        OutlinedButton(
            onClick = onReleaseModel,
            modifier = Modifier.fillMaxWidth(),
            enabled = modelState.isLoaded
        ) {
            Text("Release Model")
        }

        Spacer(Modifier.height(24.dp))
        HorizontalDivider()
        Spacer(Modifier.height(16.dp))

        Text("Network", style = MaterialTheme.typography.labelLarge)
        val isOnline = networkState == com.max.agent.network.NetworkGuard.NetworkState.ENABLED_BY_OWNER
        Text(
            if (isOnline) "● Online (owner-enabled)" else "○ Offline (default)",
            style = MaterialTheme.typography.bodySmall,
            color = if (isOnline) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
        )
        Spacer(Modifier.height(8.dp))
        if (isOnline) {
            OutlinedButton(onClick = onRecallInternet, modifier = Modifier.fillMaxWidth()) {
                Text("Recall Internet")
            }
        } else {
            Button(onClick = onRequestInternet, modifier = Modifier.fillMaxWidth()) {
                Text("Request Internet")
            }
        }

        Spacer(Modifier.weight(1f))
        HorizontalDivider()
        Spacer(Modifier.height(16.dp))

        if (systemState is SystemState.LockedDown) {
            Button(
                onClick = onUnlock,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
            ) {
                Text("UNLOCK SYSTEM")
            }
        } else {
            Button(
                onClick = onLockdown,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
            ) {
                Text("STOP NOW — Lockdown")
            }
        }
    }
}

@Composable
private fun ChatTab(max: MaxSystem) {
    val scope = rememberCoroutineScope()
    val modelState by max.modelManager.currentState.collectAsState()
    val systemState by max.systemState.collectAsState()
    val messages = remember { mutableStateListOf<UiMessage>() }
    var inputText by remember { mutableStateOf("") }
    var isGenerating by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    LaunchedEffect(systemState) {
        if (systemState is SystemState.LockedDown && isGenerating) {
            isGenerating = false
            max.modelManager.stopStream()
        }
    }

    fun sendMessage() {
        val text = inputText.trim()
        if (text.isBlank() || !modelState.isLoaded || isGenerating) return
        inputText = ""

        if (text.equals("STOP NOW", ignoreCase = true)) {
            max.stopNow()
            scope.launch { max.modelManager.stopStream() }
            return
        }

        messages.add(UiMessage("user", text))
        val replyIndex = messages.size
        messages.add(UiMessage("assistant", ""))
        isGenerating = true

        scope.launch {
            try {
                val chatMessages = buildList {
                    add(ChatMessage("system", MaxIdentity.buildSystemPrompt()))
                    messages.dropLast(1).forEach { m ->
                        add(ChatMessage(m.role, m.content))
                    }
                }

                val prompt = max.modelManager.applyChatTemplate(chatMessages)
                    ?: chatMessages.joinToString("\n") { "[${it.role}]: ${it.content}" }

                max.modelManager.generateStreamFlow(prompt).collect { result ->
                    when (result) {
                        is LlmStreamResult.Token -> {
                            val current = messages[replyIndex]
                            messages[replyIndex] = current.copy(content = current.content + result.text)
                        }
                        is LlmStreamResult.Completed -> {
                            isGenerating = false
                            max.actionLog.record(
                                action = "Chat response generated",
                                requestedBy = Constitution.OWNER_HANDLE,
                                riskLevel = "Low",
                                approved = true,
                                outcome = "OK"
                            )
                        }
                        is LlmStreamResult.Error -> {
                            isGenerating = false
                            val current = messages[replyIndex]
                            messages[replyIndex] = current.copy(
                                content = current.content.ifBlank { "" } + "\n[Error: ${result.throwable.message}]"
                            )
                        }
                    }
                }
            } catch (e: Exception) {
                isGenerating = false
                if (replyIndex < messages.size) {
                    messages[replyIndex] = messages[replyIndex].copy(content = "[Error: ${e.message}]")
                }
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        when {
            !modelState.isLoaded && !modelState.isLoading -> {
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            Icons.Default.Chat,
                            contentDescription = null,
                            modifier = Modifier.size(48.dp),
                            tint = MaterialTheme.colorScheme.outline
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Open the menu to load a model",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.outline
                        )
                        if (modelState.error != null) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                modelState.error!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
            modelState.isLoading -> {
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "Loading ${modelState.modelName}…",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
            else -> {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(messages) { msg ->
                        MessageBubble(msg)
                    }
                    if (isGenerating) {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.Start
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "Max is thinking…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.outline
                                )
                            }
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
            verticalAlignment = Alignment.Bottom
        ) {
            OutlinedTextField(
                value = inputText,
                onValueChange = { inputText = it },
                modifier = Modifier.weight(1f),
                enabled = modelState.isLoaded && !isGenerating,
                placeholder = { Text(if (modelState.isLoaded) "Message Max…" else "Load a model first") },
                maxLines = 5,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { sendMessage() }),
                shape = RoundedCornerShape(24.dp)
            )
            Spacer(Modifier.width(8.dp))
            if (isGenerating) {
                IconButton(
                    onClick = {
                        isGenerating = false
                        scope.launch { max.modelManager.stopStream() }
                    }
                ) {
                    Icon(
                        Icons.Default.Stop,
                        contentDescription = "Stop",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            } else {
                IconButton(
                    onClick = { sendMessage() },
                    enabled = modelState.isLoaded && inputText.isNotBlank()
                ) {
                    Icon(
                        Icons.Default.Send,
                        contentDescription = "Send",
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
private fun MessageBubble(message: UiMessage) {
    val isUser = message.role == "user"

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        if (!isUser) {
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                modifier = Modifier.size(28.dp).align(Alignment.Bottom)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text("M", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.width(6.dp))
        }

        Surface(
            shape = RoundedCornerShape(
                topStart = 16.dp,
                topEnd = 16.dp,
                bottomStart = if (isUser) 16.dp else 4.dp,
                bottomEnd = if (isUser) 4.dp else 16.dp
            ),
            color = if (isUser)
                MaterialTheme.colorScheme.primary
            else
                MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.widthIn(max = 300.dp)
        ) {
            Text(
                text = message.content.ifBlank { "▋" },
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = if (isUser)
                    MaterialTheme.colorScheme.onPrimary
                else
                    MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (isUser) {
            Spacer(Modifier.width(6.dp))
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                modifier = Modifier.size(28.dp).align(Alignment.Bottom)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text("U", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun LogTab(entries: List<com.max.agent.safety.ActionLog.LogEntry>) {
    val dateFormat = remember { SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()) }
    val listState = rememberLazyListState()

    if (entries.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("No actions recorded yet", color = MaterialTheme.colorScheme.outline)
        }
    } else {
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
            items(entries) { entry ->
                val approvedColor = if (entry.approved)
                    MaterialTheme.colorScheme.primary
                else
                    MaterialTheme.colorScheme.error

                ListItem(
                    headlineContent = {
                        Text(entry.action, style = MaterialTheme.typography.bodyMedium)
                    },
                    supportingContent = {
                        Text(
                            "${dateFormat.format(Date(entry.timestamp))} — ${entry.requestedBy} — Risk: ${entry.riskLevel}",
                            style = MaterialTheme.typography.bodySmall
                        )
                    },
                    leadingContent = {
                        Icon(
                            if (entry.approved) Icons.Default.CheckCircle else Icons.Default.Cancel,
                            contentDescription = null,
                            tint = approvedColor
                        )
                    }
                )
            }
        }
    }
}

@Composable
private fun RulesTab() {
    LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        item {
            Text(
                "Constitution",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                "Immutable — Version ${Constitution.VERSION}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline
            )
            Spacer(Modifier.height(16.dp))
        }
        Constitution.RULES.forEach { rule ->
            item {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    )
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                            ) {
                                Text(
                                    "Rule ${rule.number}",
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(rule.title, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(rule.statement, style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            rule.category,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline
                        )
                    }
                }
            }
        }
    }
}
