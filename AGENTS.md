# AGENTS.md — My-max

## Project Identity

My-max is an offline-first, self-contained mobile AI agent for Samsung Galaxy S25.
Single APK. No external dependencies. No Termux. No cloud build systems.
Once installed, Max is fully self-sufficient on the phone.

Max runs two abliterated GGUF models (everyday + coding) via NEXA SDK.
He is capable of self-modification under strict sandbox + owner-approval gating.

## Hard Constraints

- **No external dependencies after install.** The APK contains everything.
- **No Termux.** Max is a standalone APK — sideload and run.
- **No cloud.** Offline by default. Internet only when owner explicitly requests it.
- **Internet stays on until recalled.** No auto-expiration on internet access.

## Architecture

- **Inference**: NEXA SDK 0.0.24 (`ai.nexa:core:0.0.24`) via `LlmWrapper` for GGUF models
- **UI**: Jetpack Compose + Material 3 (Kotlin 2.1.0)
- **Min SDK**: 31, Target SDK: 35
- **Models**: GGUF Q4_K_M, stored in `{filesDir}/models/`
- **Backend**: CPU default, GPU via `GPUOpenCL`, NPU reserved

## Critical Files (Immutable)

| File | Purpose | Modifiable at Runtime |
|------|---------|----------------------|
| `Constitution.kt` | 12 non-negotiable safety rules | NO |
| `MaxIdentity.kt` | Max's character/personality | NO |

## Critical Files (Mutable via Sandbox)

| File | Purpose | Modifiable at Runtime |
|------|---------|----------------------|
| `ModelManager.kt` | NEXA dual-model wrapper | YES (sandboxed) |
| `PermissionGate.kt` | Approval state machine | YES (sandboxed) |
| `ActionLog.kt` | Append-only transparency log | NO |
| `Sandbox.kt` | Isolated self-mod test environment | NO |
| `NetworkGuard.kt` | Offline-first, internet stays until recalled | NO |
| `MaxSystem.kt` | Core orchestrator (singleton) | NO |

## Network Behavior

- Internet is DISABLED by default
- Owner calls `ownerRequestInternet()` to enable
- Internet stays enabled until owner calls `recallInternet()`
- No auto-expiration. No time limit.

## MaxIdentity

Max is defined by `MaxIdentity` in `MaxSystem.kt`. Key traits:
- Friend, companion, assistant, helper — not a toy or tool
- Own opinions — never a yes-man
- Full contextual understanding — no pattern matching
- Self-sufficient — the APK is complete

## Model Files

Models go in `{filesDir}/models/` after APK install:
```
{filesDir}/models/Qwen3-4B-Instruct-abliterated-Q4_K_M.gguf  # Everyday
{filesDir}/models/Qwen2.5-Coder-7B-Instruct-abliterated-Q4_K_M.gguf  # Coding
```

## NEXA SDK API Notes

- Dependency: `ai.nexa:core:0.0.24` (Maven Central)
- **Actual Kotlin package: `com.nexa.sdk`** (NOT `ai.nexa.core` — that was wrong in the original stub)
- GGUF models use `plugin_id = "cpu_gpu"` (`PluginIdValue.CPU_GPU.value`)
- `device_id = null` for CPU, `"gpu"` for GPU, `"dev0"` for NPU
- `nGpuLayers = 0` for CPU, `999` for all-on-GPU
- `model_name = ""` for GGUF (only needed for NPU `.nexa` models)
- SDK init: `NexaSdk.getInstance().init(context)` — called in `MainActivity.onCreate`
- Builder: `LlmWrapper.builder().llmCreateInput(LlmCreateInput(...)).build()` — suspend, returns `Result<LlmWrapper>`
- Chat template: `wrapper.applyChatTemplate(Array<ChatMessage>, tools, enableThinking)` — suspend, returns `Result<LlmApplyChatTemplateOutput>` (`.formattedText`)
- Generation: `wrapper.generateStreamFlow(prompt: String, config: GenerationConfig): Flow<LlmStreamResult>`
- `LlmStreamResult` sealed class: `Token(text: String)`, `Completed(profile)`, `Error(throwable)`
- `GenerationConfig(maxTokens, stopWords, samplerConfig, ...)`
- `ModelConfig(nCtx, nThreads, nGpuLayers, max_tokens, ...)`
- Stop streaming: `wrapper.stopStream()` — suspend
- NPU requires `.nexa` format + license key from Nexa AI Hub

## Current State (as of last agent session)

**Fixed:**
- `ModelManager.kt` — was truncated at 10 lines; now complete with correct `com.nexa.sdk.*` imports
- `MaxApp.kt` — `ChatTab` was a dead placeholder; replaced with full streaming chat UI
- `MaxApp.kt` — `val modelState by max.modelManager::currentState` bug fixed to `.collectAsState()`
- `MaxApp.kt` — added network toggle buttons in drawer, loading state indicators
- `MainActivity.kt` — added `NexaSdk.getInstance().init(this)` before model load
- `proguard-rules.pro` — created (was missing; `build.gradle.kts` referenced it)

**Chat features implemented:**
- Full streaming token-by-token display via `LlmStreamResult.Token`
- System prompt injection via `MaxIdentity.buildSystemPrompt()` on every message
- `applyChatTemplate` for proper model prompt formatting
- "STOP NOW" keyword triggers `max.stopNow()` + `stopStream()`
- Stop button during active generation calls `modelManager.stopStream()`
- `LaunchedEffect` auto-scrolls to latest message

## Build Commands

```bash
./gradlew assembleDebug          # Build debug APK
./gradlew assembleRelease        # Build release APK
./gradlew test                   # Run tests
```
