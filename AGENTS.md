# AGENTS.md — My-max

## Project Identity

Max is an offline-first autonomous AI agent for Samsung Galaxy S25.
Single APK. No external dependencies after install. No Termux. No cloud.
Owner: **thegrit42**
Active model: `Qwen2.5-Coder-7B-Instruct-abliterated-Q4_K_M.gguf`

---

## Hard Constraints (Never Violate)

- No external dependencies after install — APK contains everything
- No Termux — standalone APK only
- No cloud — offline by default, internet only when owner explicitly requests
- Internet stays on until owner recalls it — no auto-expiration
- Max never downgrades — only upgrades and fixes
- Nothing ever fails silently — every error logged, surfaced, and handled
- Max always asks when unclear — never assumes or guesses
- The 12 rules in `Constitution.kt` are permanent and untouchable

---

## Architecture

- **Inference**: NEXA SDK 0.0.24 (`ai.nexa:core:0.0.24`), package `com.nexa.sdk`
- **UI**: Jetpack Compose + Material3, Kotlin 2.1.0
- **Min SDK**: 31, Target SDK: 35, compileSdk: 35
- **Scripting**: Mozilla Rhino JS engine (`org.mozilla:rhino:1.7.14`) — runtime code execution
- **Auth**: Biometric + passphrase (`androidx.biometric:biometric:1.1.0`)
- **Models**: Any `.gguf` file placed in `{filesDir}/models/` — dynamic, no hardcoded names

---

## Package Structure — Every File

### `agency/`
| File | Purpose |
|------|---------|
| `Agency.kt` | Executes all actions. ActionTypes: SHELL_COMMAND, SET_VOLUME, SET_BRIGHTNESS, OPEN_SETTINGS_PANEL, RINGER_MODE, TOGGLE_INTERNET, GET_SYSTEM_STATE, LAUNCH_APP, MODIFY_SYSTEM_PROMPT, ADD_RULE, WRITE_FILE, READ_FILE, LIST_DIR, LOAD_DEX, SELF_DIAGNOSE, SET_TTS_VOICE, EXECUTE_SCRIPT, SAVE_AUTORUN_SCRIPT, GITHUB_READ_FILE, GITHUB_WRITE_FILE, CHECK_BUILD_STATUS, WAIT_FOR_BUILD, DOWNLOAD_UPDATE, INSTALL_UPDATE, NONE |
| `AgentLoop.kt` | ReAct loop: Thought→Action→Observation, up to 6 steps. `run(systemPrompt, history, userMessage): String` |

### `auth/`
| File | Purpose |
|------|---------|
| `OwnerAuth.kt` | First-run setup + every-open biometric/passphrase gate. States: NOT_SETUP, LOCKED, UNLOCKED. Passphrase SHA-256+salt. Persists to SharedPreferences. |

### `core/`
| File | Purpose |
|------|---------|
| `MaxSystem.kt` | Singleton orchestrator. Creates and wires all subsystems. Contains `MaxIdentity` object (system prompt, persistent rules). `initialize()` starts all subsystems. `shutdown()` cleans up. |

### `github/`
| File | Purpose |
|------|---------|
| `GithubEngine.kt` | GitHub REST API: readFile, writeFile (commits), getLatestBuild, waitForBuild, downloadLatestApk. Config stored in `{filesDir}/config/github.json`. |

### `installer/`
| File | Purpose |
|------|---------|
| `ApkInstaller.kt` | Installs APK via FileProvider + ACTION_VIEW intent. Requires REQUEST_INSTALL_PACKAGES. |

### `models/`
| File | Purpose |
|------|---------|
| `ModelManager.kt` | Dynamic model loading. Scans `{filesDir}/models/` for any `.gguf`. Load/unload/delete/download/import via SAF. Single wrapper active at a time. `state: StateFlow<ModelState>`. `generateStreamFlow(prompt, maxTokens): Flow<LlmStreamResult>`. `applyChatTemplate(List<ChatMessage>): String?`. nCtx=2048, nGpuLayers=0 (CPU). SamplerConfig: temperature=0.7, topP=0.9. |

### `network/`
| File | Purpose |
|------|---------|
| `NetworkGuard.kt` | Offline-first. `ownerRequestInternet()` enables, `recallInternet()` disables. No auto-expiry. |
| `NetworkStateMonitor.kt` | Real-time network state: type, SSID, signal, IP. `startMonitoring()` / `stopMonitoring()`. |

### `safety/`
| File | Purpose |
|------|---------|
| `Constitution.kt` | **IMMUTABLE.** 12 non-negotiable rules. `OWNER_HANDLE = "thegrit42"`. Never touch. |
| `PermissionGate.kt` | Approval state machine: Idle→Pending→Approved/Denied. `lockdown()`, `unlock()`, `stopNow()`. |
| `ActionLog.kt` | Append-only transparency log. Every action recorded. |
| `Sandbox.kt` | Isolated self-modification test environment. |

### `scripting/`
| File | Purpose |
|------|---------|
| `ScriptingEngine.kt` | Rhino JS engine. `execute(script, bindings): ScriptResult`. `save(name, source, autorun)`. `runAutorun(maxSystem)` on startup. `runOnMain(fn)` JS helper for main-thread Android APIs. Scripts in `{filesDir}/scripts/`. Autorun scripts in `{filesDir}/scripts/autorun/`. |

### `selffix/`
| File | Purpose |
|------|---------|
| `FailureDetector.kt` | Reports failures. `installCrashHandler()` — writes to `{filesDir}/crash.log` before process dies. `events: SharedFlow<Failure>`. Types: CRASH, RUNTIME_EXCEPTION, COMMAND_FAILURE, COMPILATION_ERROR, NETWORK_ERROR, MODEL_ERROR. |
| `SelfCorrectionMachine.kt` | Watches `FailureDetector.events`. Chain: rule-based fix → AgentLoop. No-model failures queued in `pendingFailures` (persisted to `{filesDir}/recovery/queue.json`). Drained when model loads. On startup: checks `crash.log`, auto-reports to FailureDetector. |
| `HotSwapper.kt` | Loads compiled `.dex` files via `DexClassLoader`. `loadFromDex(path, className)`. `getActiveSwaps()`. |
| `PatchGenerator.kt` | Generates JavaScript/shell fix code via LLM. Saves to `{filesDir}/patches/`. |
| `WebTroubleshooter.kt` | Searches DuckDuckGo for error fixes when internet enabled. Returns code blocks. |

### `system/`
| File | Purpose |
|------|---------|
| `SystemController.kt` | Audio (all streams), brightness (WRITE_SETTINGS), WiFi panel, Bluetooth panel, power save, ringer mode. `refreshState()` / `state: StateFlow<SystemSnapshot>`. |
| `ResourceMonitor.kt` | CPU%, RAM used/total, storage free/total, battery%, charging, temp, thermal status. `startMonitoring(intervalMs)`. `/proc/stat` for CPU. |

### `terminal/`
| File | Purpose |
|------|---------|
| `TerminalEngine.kt` | Shell execution via `ProcessBuilder("/system/bin/sh", "-c", cmd)`. Parallel stdout/stderr threads (deadlock-safe). Mutex-serialized. Auto-reports failures to `FailureDetector`. 500-entry history. |

### `ui/`
| File | Purpose |
|------|---------|
| `MainActivity.kt` | Entry point. Calls `NexaSdk.getInstance().init(this)`. Singleton `MaxSystem`. |
| `MaxApp.kt` | Full UI. Auth gate (NOT_SETUP → SetupScreen, LOCKED → UnlockScreen, UNLOCKED → main). Tabs: Chat, Terminal, System, Models, Log. |
| `MaxAccessibilityService.kt` | Accessibility service for UI reading. Configured in `res/xml/accessibility_service_config.xml`. |
| `MaxTheme.kt` | Material3 theme. |

### `voice/`
| File | Purpose |
|------|---------|
| `VoiceEngine.kt` | STT: `SpeechRecognizer` with `EXTRA_PREFER_OFFLINE=true`. TTS: `TextToSpeech`. Modes: IDLE, LISTENING, PROCESSING, SPEAKING. `setVoice(gender, pitch, rate)` — male=0.65f pitch, female=1.15f pitch. Persists to SharedPreferences. `loadPersistedVoice()` called on TTS init. `runOnMain(fn)` dispatch for SpeechRecognizer. Hands-free: 400ms postDelayed restart after TTS. |

---

## MaxIdentity (in MaxSystem.kt)

- Persistent system prompt: `{filesDir}/config/system_prompt.txt` — loaded on every generation if exists
- Persistent rules: `{filesDir}/config/rules.txt` — appended to prompt
- Default prompt: ~80 tokens. Direct. No filler. No forced format.
- `updatePrompt(String)`, `addRule(String)`, `getRules()`, `resetToDefault()`

---

## Self-Healing Loop

```
Error occurs (any source)
    ↓
FailureDetector.report() → writes to crash.log if fatal
    ↓
SelfCorrectionMachine receives via SharedFlow
    ↓
1. Rule-based fix (no model needed) — command retry, config reset
2. AgentLoop (if model loaded) — reasons, writes JS/shell fix, executes, verifies
3. No model → pendingFailures queue (persisted) → drains when model loads
    ↓
Fixed (not patched). Or queued until it can be fixed.
```

## Self-Modification Loop

```
Max identifies broken code
    ↓
GITHUB_READ_FILE — reads source from repo
    ↓
AgentLoop — reasons about fix, writes corrected code
    ↓
GITHUB_WRITE_FILE — commits fix
    ↓
WAIT_FOR_BUILD — polls CI up to 6 min
    ↓
DOWNLOAD_UPDATE + INSTALL_UPDATE — new APK installed
    ↓
Done. User never involved.
```

---

## Voice (Critical)

- **Current model**: Qwen2.5-Coder-7B — a CODE model. Strong at code/scripts. Conversationally limited by design.
- **Voice gender**: Controlled by TTS pitch. Male=0.65f (noticeably lower). Female=1.15f. Persists across restarts.
- **Hands-free**: 400ms delay after TTS completes before restarting STT (audio system transition)
- **STT**: Offline-preferred. Samsung S25 on-device recognition.

---

## GitHub Repos

- `thegrit42/My-max` — primary
- `thepotatoninjahost/Max` — active build target
- `MrZedmin/My-max-42` — secondary

GitHub credentials stored at: `{filesDir}/config/github.json`
```json
{"token":"...","owner":"thepotatoninjahost","repo":"Max","branch":"main"}
```

---

## Build

CI: GitHub Actions (`.github/workflows/build.yml`)
- Deletes old artifacts before build
- Uploads APK as private artifact, retention 1 day
- `continue-on-error: true` on upload (quota issues don't fail the build)

```bash
./gradlew assembleDebug    # debug APK
./gradlew assembleRelease  # release APK
```

---

## NEXA SDK 0.0.24 — Verified API

```kotlin
// Package: com.nexa.sdk (NOT ai.nexa.core)
LlmWrapper.builder().llmCreateInput(LlmCreateInput(
    model_name = "",           // empty for GGUF
    model_path = "/path/to/model.gguf",
    config = ModelConfig(nCtx = 2048, nGpuLayers = 0),
    plugin_id = "cpu_gpu",
    device_id = null           // null = CPU
)).build()                     // suspend, returns Result<LlmWrapper>

wrapper.applyChatTemplate(messages: Array<ChatMessage>, tools, enableThinking)
// returns Result<LlmApplyChatTemplateOutput> → .formattedText

wrapper.generateStreamFlow(prompt: String, config: GenerationConfig): Flow<LlmStreamResult>
// LlmStreamResult.Token(text), .Completed(profile), .Error(throwable)

NexaSdk.getInstance().init(context)  // in MainActivity.onCreate
```
