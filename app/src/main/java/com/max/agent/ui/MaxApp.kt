package com.max.agent.ui

import android.Manifest
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloat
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.max.agent.core.MaxIdentity
import com.max.agent.core.MaxSystem
import com.max.agent.core.MaxSystem.SystemState
import com.max.agent.models.ModelManager
import com.max.agent.models.ModelManager.ModelEntry
import com.max.agent.models.ModelManager.TransferState
import com.max.agent.safety.Constitution
import com.max.agent.safety.PermissionGate.PermissionState
import com.nexa.sdk.bean.ChatMessage
import com.nexa.sdk.bean.LlmStreamResult
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*
import com.max.agent.voice.VoiceEngine
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.RepeatMode
import com.max.agent.auth.OwnerAuth
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Lock

private data class UiMessage(val role: String, val content: String)

// ─────────────────────────────────────────────────────────────────────────────
// Root
// ─────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MaxApp(max: MaxSystem) {
    val authState by max.ownerAuth.state.collectAsState()
    val crashLog = remember {
        try { max.context.filesDir.resolve("crash.log").takeIf { it.exists() }?.readText() }
        catch (_: Exception) { null }
    }

    when (authState) {
        OwnerAuth.State.NOT_SETUP -> SetupScreen(max.ownerAuth)
        OwnerAuth.State.LOCKED   -> UnlockScreen(max.ownerAuth, max)
        OwnerAuth.State.UNLOCKED -> MaxMainContent(max)
    }
}

@Composable
private fun SetupScreen(auth: OwnerAuth) {
    var step       by remember { mutableStateOf(0) }
    var name       by remember { mutableStateOf("") }
    var pass1      by remember { mutableStateOf("") }
    var pass2      by remember { mutableStateOf("") }
    var error      by remember { mutableStateOf("") }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier            = Modifier
                .fillMaxWidth(0.85f)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            when (step) {
                0 -> {
                    Text("I'm Max.", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Your autonomous AI agent.\n\nBefore we begin — I need to know who you are. " +
                        "You'll be the only person who can give me commands.",
                        style = MaterialTheme.typography.bodyLarge,
                        textAlign = TextAlign.Center
                    )
                    Button(onClick = { step = 1 }, modifier = Modifier.fillMaxWidth()) {
                        Text("Let's do this")
                    }
                }
                1 -> {
                    Text("What's your name?", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value         = name,
                        onValueChange = { name = it },
                        label         = { Text("Your name or handle") },
                        singleLine    = true,
                        modifier      = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick  = { if (name.isNotBlank()) step = 2 else error = "Enter your name." },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Next") }
                    if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
                }
                2 -> {
                    Text("Create your passphrase.", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Text("This is your master key. Memorise it. I'll ask for it every time.",
                        style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                    OutlinedTextField(
                        value         = pass1,
                        onValueChange = { pass1 = it },
                        label         = { Text("Passphrase") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine    = true,
                        modifier      = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value         = pass2,
                        onValueChange = { pass2 = it },
                        label         = { Text("Confirm passphrase") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine    = true,
                        modifier      = Modifier.fillMaxWidth()
                    )
                    if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
                    Button(
                        onClick = {
                            when {
                                pass1.length < 8     -> error = "Passphrase must be at least 8 characters."
                                pass1 != pass2       -> error = "Passphrases don't match."
                                else                 -> { auth.saveOwner(name, pass1); step = 3 }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Set passphrase") }
                }
                3 -> {
                    Icon(Icons.Default.Lock, null, modifier = Modifier.size(64.dp),
                        tint = MaterialTheme.colorScheme.primary)
                    Text("Identity saved.", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Text("I know who you are, $name.\nNow set up biometric authentication — " +
                        "you'll use it every time you open me.",
                        style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                    Text("Open your device biometric settings to enroll if you haven't already, " +
                        "then tap below.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center)
                    Button(onClick = { auth.lock() }, modifier = Modifier.fillMaxWidth()) {
                        Text("Done — take me to Max")
                    }
                }
            }
        }
    }
}

@Composable
private fun UnlockScreen(auth: OwnerAuth, max: MaxSystem) {
    val activity    = LocalContext.current as? androidx.fragment.app.FragmentActivity
    var showPass    by remember { mutableStateOf(false) }
    var passInput   by remember { mutableStateOf("") }
    var error       by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        activity?.let {
            auth.showBiometric(
                activity  = it,
                onSuccess = { /* state updates automatically */ },
                onFail    = { showPass = true }
            )
        } ?: run { showPass = true }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier            = Modifier.fillMaxWidth(0.8f),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Icon(Icons.Default.Lock, null, modifier = Modifier.size(64.dp),
                tint = MaterialTheme.colorScheme.primary)
            Text("Verify your identity.", style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)

            if (showPass) {
                OutlinedTextField(
                    value                = passInput,
                    onValueChange        = { passInput = it; error = "" },
                    label                = { Text("Passphrase") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine           = true,
                    modifier             = Modifier.fillMaxWidth()
                )
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
                Button(
                    onClick  = {
                        if (!auth.verifyPassphrase(passInput)) {
                            error     = "Wrong passphrase."
                            passInput = ""
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Unlock") }
            } else {
                Text("Biometric prompt shown.\nUse passphrase instead?",
                    style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { showPass = true }) { Text("Use passphrase") }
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
// Chat Tab — Voice First
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun ChatTab(max: MaxSystem) {
    val scope        = rememberCoroutineScope()
    val modelState   by max.modelManager.state.collectAsState()
    val voiceMode    by max.voiceEngine.mode.collectAsState()
    val transcript   by max.voiceEngine.transcript.collectAsState()
    val rms          by max.voiceEngine.rms.collectAsState()
    val voiceConfig  by max.voiceEngine.config.collectAsState()
    val voiceError   by max.voiceEngine.error.collectAsState()

    val messages     = max.conversationHistory
    var inputText     by remember { mutableStateOf("") }
    var isGenerating  by remember { mutableStateOf(max.isGenerating) }
    var generationJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var hasPermission by remember { mutableStateOf(false) }
    val listState     = rememberLazyListState()

    // Permission launcher
    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> hasPermission = granted }

    // Check permission on first compose
    val ctx = LocalContext.current
    LaunchedEffect(Unit) {
        val pm = ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
        hasPermission = (pm == android.content.pm.PackageManager.PERMISSION_GRANTED)
    }

    // Scroll to bottom on new messages
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size - 1)
    }

    // ── Core send logic shared by voice + text ───────────────────────────────
    fun sendMessage(text: String) {
        if (text.isBlank() || isGenerating) return
        if (text.trim().equals("STOP NOW", ignoreCase = true)) {
            max.stopNow(); return
        }

        messages.add(UiMessage("user", text))
        val replyIdx = messages.size
        messages.add(UiMessage("assistant", "…"))
        isGenerating = true
        max.isGenerating = true

        // Build history from current messages (excluding the placeholder we just added)
        val history = messages.dropLast(1).dropLast(1).map {
            ChatMessage(it.role, it.content)
        }
        val systemPrompt = MaxIdentity.buildSystemPrompt()

        max.agentLoop.onToken = null
        max.agentLoop.onStep  = null

        generationJob = scope.launch {
            try {
                val finalAnswer = max.agentLoop.run(
                    systemPrompt = MaxIdentity.buildSystemPrompt(),
                    history      = history,
                    userMessage  = text
                )
                val clean = finalAnswer
                    .replace(Regex("(?m)^Thought:.*$"), "")
                    .replace(Regex("<action>[\\s\\S]*?</action>"), "")
                    .replace(Regex("(?m)^\\[.*?\\].*$"), "")
                    .replace(Regex("(?m)^\\d+\\.\\s+"), "")
                    .replace(Regex("(?m)^Final:\\s*"), "")
                    .replace(Regex("\\n{3,}"), "\n\n")
                    .trim()
                messages[replyIdx] = messages[replyIdx].copy(
                    content = clean.ifBlank { "Done." }
                )

                isGenerating = false
                max.isGenerating = false

                val voiceCfg = max.voiceEngine.config.value
                if (voiceCfg.autoSpeak && clean.isNotBlank()) {
                    max.voiceEngine.speak(clean) {
                        if (voiceCfg.handsFree && hasPermission) {
                            max.voiceEngine.startListening(
                                onResult = { spoken -> sendMessage(spoken) },
                                onError  = {
                                    if (max.voiceEngine.config.value.handsFree)
                                        max.voiceEngine.startListening(
                                            onResult = { spoken -> sendMessage(spoken) }
                                        )
                                }
                            )
                        }
                    }
                }
            } catch (e: Exception) {
                messages[replyIdx] = messages[replyIdx].copy(content = "Error: ${e.message}")
                isGenerating = false
                max.isGenerating = false
            }
        }
    }

    // ── Layout ───────────────────────────────────────────────────────────────
    Column(modifier = Modifier.fillMaxSize()) {

        // ── Message list ─────────────────────────────────────────────────────
        if (messages.isEmpty()) {
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (!modelState.isLoaded) {
                        Icon(Icons.Default.Psychology, null,
                            modifier = Modifier.size(56.dp),
                            tint = MaterialTheme.colorScheme.outline)
                        Spacer(Modifier.height(12.dp))
                        Text("Load a model to start",
                            color = MaterialTheme.colorScheme.outline,
                            style = MaterialTheme.typography.bodyLarge)
                        Text("Models tab → pick a .gguf",
                            color = MaterialTheme.colorScheme.outline,
                            style = MaterialTheme.typography.bodySmall)
                    } else {
                        Icon(Icons.Default.Mic, null,
                            modifier = Modifier.size(56.dp),
                            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f))
                        Spacer(Modifier.height(12.dp))
                        Text("Tap the mic and talk to Max",
                            color = MaterialTheme.colorScheme.outline,
                            style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        } else {
            LazyColumn(
                state    = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
            ) {
                items(messages) { msg -> ChatBubble(msg) }
                if (isGenerating) {
                    item {
                        Row(modifier = Modifier.padding(start = 8.dp, top = 4.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(6.dp))
                            Text("Max is thinking…", fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.outline)
                        }
                    }
                }
            }
        }

        // ── Live transcript ──────────────────────────────────────────────────
        AnimatedVisibility(
            visible = voiceMode == VoiceEngine.Mode.LISTENING && transcript.isNotBlank()
        ) {
            Surface(
                modifier  = Modifier.fillMaxWidth(),
                color     = MaterialTheme.colorScheme.surfaceVariant,
                tonalElevation = 2.dp
            ) {
                Text(
                    text     = transcript,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    style    = MaterialTheme.typography.bodyMedium,
                    color    = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // ── Error banner ─────────────────────────────────────────────────────
        voiceError?.let { err ->
            Surface(
                modifier  = Modifier.fillMaxWidth(),
                color     = MaterialTheme.colorScheme.errorContainer
            ) {
                Text(
                    text     = err,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    style    = MaterialTheme.typography.labelSmall,
                    color    = MaterialTheme.colorScheme.onErrorContainer
                )
            }
        }

        HorizontalDivider()

        // ── Voice controls ───────────────────────────────────────────────────
        Column(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // ── STOP button — large, always visible when Max is active ────────────
            AnimatedVisibility(visible = voiceMode == VoiceEngine.Mode.SPEAKING || isGenerating) {
                Button(
                    onClick = {
                        generationJob?.cancel()
                        isGenerating = false
                        max.isGenerating = false
                        max.voiceEngine.stopSpeaking()
                        max.voiceEngine.stopListening()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 6.dp)
                        .height(52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Icon(Icons.Default.Stop, null, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(10.dp))
                    Text("STOP", fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, fontSize = 17.sp)
                }
            }

            // Mic button (pulsing when listening, different color when speaking)
            val micScale by animateFloatAsState(
                targetValue = when (voiceMode) {
                    VoiceEngine.Mode.LISTENING -> 1f + (rms.coerceIn(0f, 10f) / 30f)
                    else -> 1f
                },
                animationSpec = spring(stiffness = Spring.StiffnessHigh),
                label = "micScale"
            )

            val micColor = when {
                !modelState.isLoaded -> MaterialTheme.colorScheme.outline
                voiceMode == VoiceEngine.Mode.LISTENING -> MaterialTheme.colorScheme.error
                voiceMode == VoiceEngine.Mode.SPEAKING  -> MaterialTheme.colorScheme.tertiary
                isGenerating -> MaterialTheme.colorScheme.secondary
                else -> MaterialTheme.colorScheme.primary
            }

            Box(contentAlignment = Alignment.Center) {
                // Ripple ring when listening
                if (voiceMode == VoiceEngine.Mode.LISTENING) {
                    val infiniteTransition = rememberInfiniteTransition(label = "ripple")
                    val rippleAlpha by infiniteTransition.animateFloat(
                        initialValue = 0.3f, targetValue = 0f,
                        animationSpec = infiniteRepeatable(
                            animation = tween(1000),
                            repeatMode = RepeatMode.Restart
                        ), label = "rippleAlpha"
                    )
                    val rippleScale by infiniteTransition.animateFloat(
                        initialValue = 1f, targetValue = 2f,
                        animationSpec = infiniteRepeatable(
                            animation = tween(1000),
                            repeatMode = RepeatMode.Restart
                        ), label = "rippleScale"
                    )
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .graphicsLayer { scaleX = rippleScale; scaleY = rippleScale; alpha = rippleAlpha }
                            .background(micColor.copy(alpha = 0.2f), shape = androidx.compose.foundation.shape.CircleShape)
                    )
                }

                FloatingActionButton(
                    onClick = {
                        when {
                            !hasPermission -> permLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            voiceMode == VoiceEngine.Mode.LISTENING -> max.voiceEngine.stopListening()
                            voiceMode == VoiceEngine.Mode.SPEAKING  -> max.voiceEngine.stopSpeaking()
                            isGenerating -> { /* do nothing while generating */ }
                            else -> max.voiceEngine.startListening(
                                onResult = { spokenText -> sendMessage(spokenText) }
                            )
                        }
                    },
                    modifier = Modifier.size(72.dp).graphicsLayer { scaleX = micScale; scaleY = micScale },
                    containerColor = micColor
                ) {
                    when (voiceMode) {
                        VoiceEngine.Mode.LISTENING ->
                            Icon(Icons.Default.Stop, "Stop listening",
                                modifier = Modifier.size(32.dp), tint = MaterialTheme.colorScheme.onError)
                        VoiceEngine.Mode.SPEAKING  ->
                            Icon(Icons.Default.VolumeOff, "Stop speaking",
                                modifier = Modifier.size(32.dp))
                        else ->
                            Icon(Icons.Default.Mic, "Speak to Max",
                                modifier = Modifier.size(32.dp))
                    }
                }
            }

            Spacer(Modifier.height(4.dp))

            // Status label
            Text(
                text = when {
                    !hasPermission -> "Tap mic to grant permission"
                    !modelState.isLoaded -> "No model loaded"
                    voiceMode == VoiceEngine.Mode.LISTENING -> "Listening…"
                    voiceMode == VoiceEngine.Mode.SPEAKING  -> "Max is speaking — tap to stop"
                    isGenerating -> "Generating…"
                    else -> "Tap to speak"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline
            )

            Spacer(Modifier.height(6.dp))

            // Toggles row
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
            ) {
                FilterChip(
                    selected = voiceConfig.autoSpeak,
                    onClick  = { max.voiceEngine.updateConfig { copy(autoSpeak = !autoSpeak) } },
                    label    = { Text("Auto-speak", fontSize = 11.sp) },
                    leadingIcon = { Icon(Icons.Default.VolumeUp, null, modifier = Modifier.size(14.dp)) }
                )
                FilterChip(
                    selected = voiceConfig.handsFree,
                    onClick  = { max.voiceEngine.updateConfig { copy(handsFree = !handsFree) } },
                    label    = { Text("Hands-free", fontSize = 11.sp) },
                    leadingIcon = { Icon(Icons.Default.Hearing, null, modifier = Modifier.size(14.dp)) }
                )
                FilterChip(
                    selected = voiceConfig.preferOffline,
                    onClick  = { max.voiceEngine.updateConfig { copy(preferOffline = !preferOffline) } },
                    label    = { Text("Offline STT", fontSize = 11.sp) }
                )
            }
        }

        HorizontalDivider()

        // ── Text input (secondary) ────────────────────────────────────────────
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value         = inputText,
                onValueChange = { inputText = it },
                modifier      = Modifier.weight(1f),
                enabled       = modelState.isLoaded && !isGenerating && voiceMode == VoiceEngine.Mode.IDLE,
                placeholder   = { Text("or type…", fontSize = 13.sp) },
                singleLine    = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = {
                    sendMessage(inputText.trim()); inputText = ""
                })
            )
            Spacer(Modifier.width(6.dp))
            IconButton(
                onClick  = { sendMessage(inputText.trim()); inputText = "" },
                enabled  = inputText.isNotBlank() && modelState.isLoaded && !isGenerating && voiceMode == VoiceEngine.Mode.IDLE
            ) { Icon(Icons.Default.Send, "Send") }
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

        // ── Dual Slot Config ───────────────────────────────────────────────
        val everydaySlotState by max.modelManager.everydayState.collectAsState()
        val coderSlotState    by max.modelManager.coderState.collectAsState()
        var configuredCoderName by remember {
            mutableStateOf(max.modelManager.getSlotEntry(ModelManager.Slot.CODER)?.name)
        }
        var configuredEverydayPath by remember {
            mutableStateOf(max.modelManager.getSlotEntry(ModelManager.Slot.EVERYDAY)?.path)
        }
        Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Dual Model Slots", style = MaterialTheme.typography.titleSmall,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                Text("EVERYDAY — always-on conversation model",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
                Text(
                    text  = if (everydaySlotState.isLoaded) "● ${everydaySlotState.loadedModel?.name}" else "○ Not assigned",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (everydaySlotState.isLoaded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                )
                available.forEach { entry ->
                    OutlinedButton(onClick = {
                        max.modelManager.saveSlotConfig(entry.path, max.modelManager.getSlotEntry(ModelManager.Slot.CODER)?.path)
                        max.modelManager.loadSlot(ModelManager.Slot.EVERYDAY, entry)
                        configuredEverydayPath = entry.path
                    }, modifier = Modifier.fillMaxWidth()) {
                        Text("Set EVERYDAY: ${entry.name}", style = MaterialTheme.typography.bodySmall)
                    }
                }
                HorizontalDivider()
                Text("CODER — loads on demand for code tasks, unloads after",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
                Text(
                    text  = if (coderSlotState.isLoaded) "● ${coderSlotState.loadedModel?.name}"
                            else if (configuredCoderName != null) "○ Configured: $configuredCoderName (loads when Max needs code work)"
                            else "○ Not configured — pick a model below",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (coderSlotState.isLoaded || configuredCoderName != null)
                                MaterialTheme.colorScheme.tertiary
                            else MaterialTheme.colorScheme.error
                )
                available.forEach { entry ->
                    if (entry.name != configuredCoderName) {
                        OutlinedButton(onClick = {
                            max.modelManager.saveSlotConfig(configuredEverydayPath, entry.path)
                            configuredCoderName = entry.name
                        }, modifier = Modifier.fillMaxWidth()) {
                            Text("Set CODER: ${entry.name}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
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

// ─────────────────────────────────────────────────────────────────────────────
// Terminal Tab
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun TerminalTab(max: MaxSystem) {
    val scope = rememberCoroutineScope()
    val history by max.terminal.history.collectAsState()
    val isRunning by max.terminal.isRunning.collectAsState()
    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(history.size) {
        if (history.isNotEmpty()) listState.animateScrollToItem(history.size - 1)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Output
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth().padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (history.isEmpty()) {
                item {
                    Text(
                        text = max.terminal.diagnoseSelf(),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(8.dp)
                    )
                }
            }
            items(history, key = { it.id }) { entry ->
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "$ ${entry.command}",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (entry.output.isNotBlank()) {
                        Text(
                            text = entry.output,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = if (entry.isError) MaterialTheme.colorScheme.error
                                    else MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Text(
                        text = "exit: ${entry.exitCode}",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        if (isRunning) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        // Input row
        Row(
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("$ ", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary)
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                enabled = !isRunning,
                textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
                placeholder = { Text("command...", fontFamily = FontFamily.Monospace) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = {
                    val cmd = input.trim()
                    if (cmd.isNotBlank()) { input = ""; scope.launch { max.terminal.exec(cmd) } }
                })
            )
            IconButton(
                onClick = {
                    val cmd = input.trim()
                    if (cmd.isNotBlank()) { input = ""; scope.launch { max.terminal.exec(cmd) } }
                },
                enabled = input.isNotBlank() && !isRunning
            ) { Icon(Icons.Default.Send, contentDescription = "Run") }
            IconButton(onClick = { max.terminal.clearHistory() }) {
                Icon(Icons.Default.Delete, contentDescription = "Clear")
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// System Tab — controls + diagnostics + network monitor
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun SystemTab(max: MaxSystem) {
    val scope = rememberCoroutineScope()
    val sysCtrl by max.systemController.state.collectAsState()
    val resources by max.resourceMonitor.state.collectAsState()
    val network by max.networkStateMonitor.state.collectAsState()
    val scmPhase by max.selfCorrectionMachine.phase.collectAsState()
    val scmAttempt by max.selfCorrectionMachine.attempt.collectAsState()
    val failures by max.failureDetector.failures.collectAsState()

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Resource Monitor
        item {
            SectionCard("Resource Utilization") {
                StatRow("CPU", "%.1f%%".format(resources.cpuPercent))
                StatRow("RAM", "${resources.ramUsedMb}MB / ${resources.ramTotalMb}MB (%.0f%%)".format(resources.ramUsedPct))
                StatRow("Storage", "%.1fGB free / %.1fGB".format(resources.storageFreeGb, resources.storageTotalGb))
                StatRow("Battery", "${resources.batteryPct}%${if (resources.isCharging) " ⚡" else ""} — ${resources.batteryTempC}°C")
                StatRow("Thermal", resources.thermalStatus)
            }
        }

        // Network Monitor
        item {
            SectionCard("Network State Monitor (Real-time)") {
                StatRow("Status", if (network.isConnected) "Connected" else "Disconnected")
                StatRow("Transport", network.transportLabel)
                StatRow("Internet", if (network.hasValidatedInternet) "Validated ✓" else "No validated internet")
                network.ipAddress?.let { StatRow("IP", it) }
                if (network.signalDbm != 0) StatRow("Signal", "${network.signalDbm} dBm (${"▁▃▅▇".take(network.signalBars)} bars)")
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { scope.launch { max.networkStateMonitor.pingMs()?.let { /* show */ } } },
                        modifier = Modifier.weight(1f)) { Text("Ping 8.8.8.8") }
                    Button(onClick = { max.networkStateMonitor.refresh() },
                        modifier = Modifier.weight(1f)) { Text("Refresh") }
                }
            }
        }

        // Audio Controls
        item {
            SectionCard("System & Connectivity Orchestration") {
                Text("Audio", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 4.dp))
                VolumeRow("Media", sysCtrl.mediaVolumePct) { max.systemController.setVolumePct(android.media.AudioManager.STREAM_MUSIC, it) }
                VolumeRow("Ring",  sysCtrl.ringVolumePct)  { max.systemController.setVolumePct(android.media.AudioManager.STREAM_RING, it) }
                VolumeRow("Alarm", sysCtrl.alarmVolumePct) { max.systemController.setVolumePct(android.media.AudioManager.STREAM_ALARM, it) }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = { max.systemController.setRingerSilent() }) { Text("Silent") }
                    TextButton(onClick = { max.systemController.setRingerVibrate() }) { Text("Vibrate") }
                    TextButton(onClick = { max.systemController.setRingerNormal() }) { Text("Normal") }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                Text("Brightness: ${sysCtrl.brightnessPct}%", fontWeight = FontWeight.SemiBold)
                if (!max.systemController.canWriteSettings()) {
                    TextButton(onClick = { max.systemController.openWriteSettingsPage() }) {
                        Text("Grant WRITE_SETTINGS permission →")
                    }
                } else {
                    Slider(
                        value = sysCtrl.brightnessPct / 100f,
                        onValueChange = { max.systemController.setBrightnessPct((it * 100).toInt()) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                Text("Connectivity", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 4.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { max.systemController.openWifiPanel() }, modifier = Modifier.weight(1f)) {
                        Text("WiFi${if (sysCtrl.isWifiEnabled) " ✓" else ""}")
                    }
                    OutlinedButton(onClick = { max.systemController.openBluetoothPanel() }, modifier = Modifier.weight(1f)) {
                        Text("BT${if (sysCtrl.isBluetoothEnabled) " ✓" else ""}")
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { max.systemController.openHotspotSettings() }, modifier = Modifier.weight(1f)) {
                        Text("Hotspot")
                    }
                    OutlinedButton(onClick = { max.systemController.openNfcSettings() }, modifier = Modifier.weight(1f)) {
                        Text("NFC")
                    }
                }
                OutlinedButton(onClick = { max.systemController.openInternetPanel() }, modifier = Modifier.fillMaxWidth()) {
                    Text("Internet / APN Settings")
                }
                Button(onClick = { max.systemController.refreshState() }, modifier = Modifier.fillMaxWidth()) {
                    Text("Refresh System State")
                }
            }
        }

        // Self-Correction Machine
        item {
            SectionCard("Self-Correction State Machine") {
                StatRow("Phase", scmPhase.name)
                scmAttempt?.let { attempt ->
                    attempt.log.takeLast(5).forEach { line ->
                        Text("• $line", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 8.dp, top = 2.dp))
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { max.selfCorrectionMachine.resetToNominal() }) { Text("Reset") }
                    TextButton(onClick = { max.failureDetector.clear() }) { Text("Clear Failures") }
                }
            }
        }

        // Failure log
        if (failures.isNotEmpty()) {
            item {
                SectionCard("Failure Detection Log (${failures.size})") {
                    failures.takeLast(5).reversed().forEach { f ->
                        Text("[${f.type.name}] ${f.message.take(100)}", fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(bottom = 2.dp))
                    }
                }
            }
        }

        // Hot-Swap
        item {
            SectionCard("Dynamic Logic Updates (Hot-Swapping)") {
                val dexFiles = remember { max.hotSwapper.listDexFiles() }
                val patches = remember { max.hotSwapper.listPatches() }
                val swaps by max.hotSwapper.swaps.collectAsState()
                StatRow("Active swaps", swaps.count { it.active }.toString())
                StatRow("DEX files available", dexFiles.size.toString())
                StatRow("Saved patches", patches.size.toString())
                if (patches.isNotEmpty()) {
                    Text("Latest patch: ${patches.maxByOrNull { it.lastModified() }?.name}",
                        fontSize = 11.sp, fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text("Drop compiled .dex files into filesDir/hotswap/dex/ to load at runtime.",
                    fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(bottom = 8.dp))
            content()
        }
    }
}

@Composable
private fun StatRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun VolumeRow(label: String, pct: Int, onChange: (Int) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.width(64.dp), fontSize = 12.sp)
        Slider(value = pct / 100f, onValueChange = { onChange((it * 100).toInt()) },
            modifier = Modifier.weight(1f))
        Text("$pct%", modifier = Modifier.width(36.dp), fontSize = 12.sp)
    }
}

@Composable
private fun MaxMainContent(max: MaxSystem) {
    var crashBanner by remember {
        mutableStateOf(
            try { max.context.filesDir.resolve("crash.log").takeIf { it.exists() }
                    ?.also { it.renameTo(max.context.filesDir.resolve("crash_last.log")) }
                    ?.readText() }
            catch (_: Exception) { null }
        )
    }

    val systemState  by max.systemState.collectAsState()
    val modelState   by max.modelManager.state.collectAsState()
    val networkState by max.networkGuard.state.collectAsState()
    val logEntries   by max.actionLog.entries.collectAsState()
    val scmAttempt   by max.selfCorrectionMachine.attempt.collectAsState()

    val drawerState  = rememberDrawerState(DrawerValue.Closed)
    val scope        = rememberCoroutineScope()
    var selectedTab  by remember { mutableIntStateOf(0) }

    ModalNavigationDrawer(
        drawerState   = drawerState,
        drawerContent = {
            ModalDrawerSheet {
                DrawerContent(
                    systemState  = systemState,
                    modelState   = modelState,
                    networkState = networkState,
                    onGoToModels = { selectedTab = 3; scope.launch { drawerState.close() } },
                    onLockdown   = { max.permissionGate.lockdown() },
                    onUnlock     = { max.permissionGate.unlock() },
                    onEnableNet  = { max.networkGuard.ownerRequestInternet() },
                    onDisableNet = { max.networkGuard.recallInternet() }
                )
            }
        }
    ) {
        Scaffold(
            topBar    = { TopBar(systemState) { scope.launch { drawerState.open() } } },
            bottomBar = {
                NavigationBar {
                    listOf("Chat","Terminal","System","Models","Log").forEachIndexed { i, label ->
                        NavigationBarItem(
                            selected = selectedTab == i,
                            onClick  = { selectedTab = i },
                            icon     = {
                                Icon(when (i) {
                                    0 -> Icons.Default.Chat
                                    1 -> Icons.Default.Terminal
                                    2 -> Icons.Default.Tune
                                    3 -> Icons.Default.Storage
                                    else -> Icons.Default.List
                                }, null)
                            },
                            label = { Text(label, fontSize = 10.sp) }
                        )
                    }
                }
            }
        ) { padding ->
            Column(modifier = Modifier.padding(padding).fillMaxSize()) {
                if (crashBanner != null) {
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(8.dp),
                        colors   = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                    ) {
                        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "⚠ Previous crash:\n${crashBanner!!.take(300)}",
                                modifier = Modifier.weight(1f),
                                style    = MaterialTheme.typography.bodySmall,
                                color    = MaterialTheme.colorScheme.onErrorContainer
                            )
                            IconButton(onClick = { crashBanner = null }) {
                                Icon(Icons.Default.Close, null, tint = MaterialTheme.colorScheme.onErrorContainer)
                            }
                        }
                    }
                }
                when (selectedTab) {
                    0 -> ChatTab(max)
                    1 -> TerminalTab(max)
                    2 -> SystemTab(max)
                    3 -> ModelsTab(max)
                    4 -> LogTab(logEntries)
                }
            }
        }
    }
}