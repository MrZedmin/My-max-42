# AGENTS.md — My-max

## Project Identity

My-max is an offline-first mobile AI agent for Samsung Galaxy S25. It runs two abliterated GGUF models (everyday + coding) via NEXA SDK. The agent is capable of self-modification under strict sandbox + owner-approval gating.

## Architecture

- **Inference**: NEXA SDK 0.0.24 (`ai.nexa:core:0.0.24`) via `LlmWrapper` for GGUF models
- **UI**: Jetpack Compose + Material 3 (Kotlin 2.1.0)
- **Min SDK**: 31, Target SDK: 35
- **Models**: GGUF Q4_K_M, stored in `{filesDir}/models/`
- **Backend**: CPU default, GPU via `GPUOpenCL`, NPU reserved

## Critical Files

| File | Purpose | Immutable? |
|------|---------|------------|
| `Constitution.kt` | 12 non-negotiable rules | YES — hard-coded |
| `PermissionGate.kt` | Approval flow, expiration, double-confirm | NO — logic modifiable via sandbox |
| `ActionLog.kt` | Tamper-evident activity log | NO — but tamper detection |
| `Sandbox.kt` | Isolated self-mod test environment | NO |
| `NetworkGuard.kt` | Offline-first, internet opt-in | NO |
| `ModelManager.kt` | NEXA dual-model wrapper | NO |
| `MaxSystem.kt` | Core orchestrator (singleton) | NO |

## Rules for Modifying Max

1. **Constitution.kt must never be modified at runtime.** Any change to rules requires a new APK build with owner approval.
2. All other files can be modified via the sandbox flow: stage → test → show results → owner approves → promote.
3. The `Sandbox` directory (`{filesDir}/sandbox/`) is the only isolation zone for self-modification.
4. Never bypass `PermissionGate` — every action routes through it.
5. Never enable `NetworkGuard` without owner's explicit request.
6. The `ActionLog` is append-only at runtime. The `clearLog()` method returns `false` by design.
7. All new capabilities must first be tested in sandbox with owner-visible results.

## Model Paths

```
{filesDir}/models/Qwen3-4B-Instruct-abliterated-Q4_K_M.gguf      # Everyday
{filesDir}/models/Qwen2.5-Coder-7B-Instruct-abliterated-Q4_K_M.gguf  # Coding
```

## NEXA SDK API Notes

- GGUF models use `plugin_id = "cpu_gpu"`
- `device_id = null` for CPU, `"GPUOpenCL"` for GPU
- `nGpuLayers = 0` for CPU, `999` for all-on-GPU
- `model_name = ""` for GGUF (only needed for NPU `.nexa` models)
- NPU requires `.nexa` format + license key from Nexa AI Hub
- Latest SDK version: check Maven Central (`ai.nexa:core`)

## Build Commands

```bash
./gradlew assembleDebug          # Build debug APK
./gradlew assembleRelease        # Build release APK
./gradlew test                   # Run tests
```
