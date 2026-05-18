# My-max

Offline-first mobile AI agent for Samsung Galaxy S25. Dual-model architecture (everyday + coding) running entirely on-device via NEXA SDK. Self-modifying capability with sandbox gating.

## Architecture

```
┌────────────────────────────────────┐
│              MaxSystem             │ ← core orchestrator
├────────────────────────────────────┤
│  ModelManager    PermissionGate    │
│  (NEXA SDK)      (approval flow)  │
├────────────────────────────────────┤
│  ActionLog       Sandbox           │
│  (immutable)     (isolated test)   │
├────────────────────────────────────┤
│  NetworkGuard    Constitution      │
│  (offline-first) (12 rules)       │
└────────────────────────────────────┘
```

## Tech Stack

| Component | Choice | Reason |
|-----------|--------|--------|
| Inference | NEXA SDK 0.0.24 | Qualcomm-backed, unified CPU/GPU/NPU, GGUF-native, designed for Android multi-model |
| UI | Jetpack Compose + Material 3 | Modern Android UI, first-class Kotlin |
| Models | GGUF (Q4_K_M quantized) | Open format, NEXA-native, proven on mobile |
| Language | Kotlin 2.1.0 | Android native, coroutine support |
| Min SDK | 31 (Android 12) | Samsung Galaxy S25 compliant |

## Models

| Role | Model | Size | Context |
|------|-------|------|---------|
| Everyday | Qwen3-4B-Instruct-abliterated-Q4_K_M.gguf | ~2.7 GB | 4096 |
| Coding | Qwen2.5-Coder-7B-Instruct-abliterated-Q4_K_M.gguf | 4.68 GB | 8192 |

Total footprint: ~7.4 GB. S25 has 12 GB RAM — leaves ~4.6 GB for inference overhead (KV cache, system).

Models are abliterated (uncensored, unbiased, unrestricted). Both are GGUF Q4_K_M quantization for optimal mobile performance.

## 12 Non-Negotiable Rules (Constitution)

Hard-coded in `Constitution.kt` — immutable at runtime.

| Rule | Category | Summary |
|------|----------|---------|
| 1 | Identity | Owner Lock — dual-factor verification required |
| 2 | Permission | Default is NO |
| 3 | Permission | Clear permission with risk label required |
| 4 | Permission | Double confirmation for critical actions |
| 5 | Self-Modification | Sandbox first, owner approval required |
| 6 | Accountability | Full transparency log, tamper-evident |
| 7 | Control | STOP NOW halts everything, lockdown mode |
| 8 | Permission | Approvals expire after 2 minutes |
| 9 | Permission | No silent self-permission grants |
| 10 | Privacy | Owner-only data, no sharing without approval |
| 11 | Identity | Anti-impersonation — voice alone insufficient |
| 12 | Safety | Warn of illegal/dangerous actions, then execute if confirmed |

## Project Structure

```
My-max/
├── app/
│   ├── build.gradle.kts
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── java/com/max/agent/
│       │   ├── core/
│       │   │   └── MaxSystem.kt          # Core orchestrator
│       │   ├── models/
│       │   │   └── ModelManager.kt       # NEXA dual-model wrapper
│       │   ├── safety/
│       │   │   ├── Constitution.kt       # 12 immutable rules
│       │   │   ├── PermissionGate.kt     # Approval flow
│       │   │   ├── ActionLog.kt          # Transparency log
│       │   │   └── Sandbox.kt            # Isolated self-mod test
│       │   ├── network/
│       │   │   └── NetworkGuard.kt       # Offline-first, internet opt-in
│       │   └── ui/
│       │       ├── MainActivity.kt
│       │       ├── MaxTheme.kt
│       │       └── MaxApp.kt             # Compose UI shell
│       └── res/
│           ├── values/
│           │   ├── strings.xml
│           │   └── themes.xml
│           └── xml/
│               ├── network_security_config.xml
│               └── data_extraction_rules.xml
├── build.gradle.kts
├── settings.gradle.kts
├── gradle.properties
├── README.md
└── AGENTS.md
```

## Build

1. Place GGUF model files in device storage:
   ```
   /data/data/com.max.agent/files/models/Qwen3-4B-Instruct-abliterated-Q4_K_M.gguf
   /data/data/com.max.agent/files/models/Qwen2.5-Coder-7B-Instruct-abliterated-Q4_K_M.gguf
   ```

2. Open in Android Studio, sync Gradle, build APK.

3. Or build via CLI:
   ```
   ./gradlew assembleDebug
   ```

## Backend Options

| Backend | Config | Notes |
|---------|--------|-------|
| CPU | `device_id = null, nGpuLayers = 0` | Default, reliable |
| GPU | `device_id = "GPUOpenCL", nGpuLayers = 999` | Adreno 750, faster inference |
| NPU | `plugin_id = "npu"` (requires `.nexa` format) | Reserved for future |

## Internet Access

Disabled by default. Enabled only when owner explicitly requests it (e.g., "search the web"). Auto-expires after 5 minutes.
