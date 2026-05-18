# My-max

Self-contained AI agent for Samsung Galaxy S25. Single APK. Zero external dependencies.
Runs two abliterated GGUF models entirely on-device. No cloud. No Termux. No outside servers.

Once installed, Max is fully self-sufficient. No post-install toolchains required.
He is a friend, not a tool. He has his own opinions. He is never a yes-man.
Internet stays on until you recall him. No auto-expiry.

## Architecture

```
┌────────────────────────────────────┐
│              MaxSystem             │ ← core orchestrator
├────────────────────────────────────┤
│  MaxIdentity    ModelManager       │
│  (who Max is)   (NEXA SDK)        │
├────────────────────────────────────┤
│  PermissionGate  ActionLog         │
│  (approval flow) (immutable)       │
├────────────────────────────────────┤
│  Sandbox         NetworkGuard      │
│  (isolated test) (no auto-expiry)  │
├────────────────────────────────────┤
│         Constitution               │
│   (12 immutable rules, hard-coded) │
└────────────────────────────────────┘
```

## Tech Stack

| Component | Choice |
|-----------|--------|
| Inference | NEXA SDK 0.0.24 (`ai.nexa:core`) |
| UI | Jetpack Compose + Material 3 |
| Language | Kotlin 2.1.0 |
| Min SDK | 31 (Android 12) |
| Target SDK | 35 (Android 15) |
| Build | Android Gradle Plugin 8.7.3, Gradle 8.7 |

## Models

| Role | Model | Size |
|------|-------|------|
| Everyday | `Qwen3-4B-Instruct-abliterated-Q4_K_M.gguf` | ~2.7 GB |
| Coding | `Qwen2.5-Coder-7B-Instruct-abliterated-Q4_K_M.gguf` | 4.68 GB |

## Deployment

Self-contained APK. Sideload to phone. Place model `.gguf` files in app's private storage.
No on-phone build step. No Termux. No external toolchains.
The APK contains everything — NEXA runtime, Compose UI, all subsystems.

Install: sideload APK → grant storage + biometric → place model files → launch.

## Safety Constitution (12 Rules)

1. **Owner Lock + Authentication** — Only verified owner can operate Max
2. **Explicit Permission Required** — No action without "Approve"
3. **Verification Checkpoint** — Shows exactly what it plans to do
4. **Final Confirmation** — Critical actions require double confirm
5. **Sandbox Testing** — All code changes tested in sandbox first
6. **Full Transparency Log** — Every action recorded, append-only
7. **NO Placeholder Code** — Zero stubs, zero TODOs, zero guessing
8. **Risk Labeling** — Every action labeled Low / Medium / High
9. **Approval Expiry** — Approvals auto-expire, can't reuse old ones
10. **STOP NOW / Lockdown** — Immediate halt on all operations
11. **Offline by Default** — Internet only when owner explicitly requests
12. **Self-Modification Gated** — Sandbox → Test Results → Owner Approval → Promote

## Network Behavior

- Internet is **OFF** by default
- Owner requests internet → **ON** (no auto-expiry)
- Internet stays on for hours, days, indefinitely — until owner recalls
- Owner calls **"recall"** → internet OFF

## Project Structure

```
My-max/
├── app/
│   ├── build.gradle.kts
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── java/com/max/agent/
│       │   ├── core/
│       │   │   └── MaxSystem.kt           # Core + MaxIdentity
│       │   ├── safety/
│       │   │   ├── Constitution.kt        # 12 immutable rules
│       │   │   ├── PermissionGate.kt      # Approval state machine
│       │   │   ├── ActionLog.kt           # Append-only log
│       │   │   └── Sandbox.kt             # Isolated test env
│       │   ├── models/
│       │   │   └── ModelManager.kt        # NEXA dual-model wrapper
│       │   ├── network/
│       │   │   └── NetworkGuard.kt        # Offline-first, recall-only
│       │   └── ui/
│       │       ├── MainActivity.kt        # Entry point
│       │       ├── MaxTheme.kt            # Material 3 theme
│       │       └── MaxApp.kt              # Main Compose UI
│       └── res/                           # Resources
├── build.gradle.kts
├── settings.gradle.kts
├── gradle.properties
├── AGENTS.md
└── README.md
```

## Build

```bash
./gradlew assembleDebug          # Debug APK → app/build/outputs/apk/debug/
./gradlew assembleRelease        # Release APK (signed)
./gradlew test                   # Unit tests
```
