# Koog Signal Bot (Kotlin) - AI Agent Guide

## Build & Run
- **Build**: `nix build` (Nix flake) | `cd main/api && ./gradlew build` (Gradle)
- **Run**: `nix run .#api` | `cd main/api && ./gradlew run`
- **Test**: `./gradlew test` | Single: `./gradlew test --tests ClassName`
- **Device Link**: `LINK=true nix run .#api` | Clean rebuild: `./gradlew clean build`

## Architecture & Key Components
- **Language**: Kotlin 2.1.21 (JVM 21) | **Framework**: Koog AI agents 0.4.0
- **Signal Integration**: signal-cli 0.13.20 Java API (direct, no CLI) + BouncyCastle crypto + Ktor HTTP client for Groq API
- **Real-Time**: EventBus with Server-Sent Events (SSE) for messages, typing, receipts; 30s heartbeat; multi-account support with runtime switching
- **Database**: SQLite (`kls_database.db`)
- **Optimizations**: Uses real API timestamps (not manual), BurstLimiter prevents throttling, clean envelope tracking via EnvelopeInfo data class

## File Structure (src/main/kotlin/com/example/)

### Core Entry Point
- **Main.kt** - Application entry point, initializes SignalBot and REST API server

### bot/ - Signal Bot Core Logic
- **SignalBot.kt** - Main bot orchestration, Signal account management, message receiving loop
- **MessageProcessor.kt** - Processes incoming Signal messages, delegates to handlers
- **AIAgentManager.kt** - Manages Koog AI agent instances, prompt execution, tool calling
- **CommandProcessor.kt** - Handles text commands from users (e.g., !help, !weather)
- **DeviceManager.kt** - Manages Signal device registration and multi-device support
- **DeviceLinkSession.kt** - Handles QR code generation and device linking process
- **Auth.kt** - Authentication and authorization for API endpoints
- **Logger.kt** - Structured logging with colored console output
- **Colors.kt** - ANSI color codes for terminal output
- **EnvelopeData.kt** - Data classes for Signal message envelopes

#### bot/MessageProcessor/ - Message Processing Subsystem
- **EnvelopeManager.kt** - Tracks message envelopes, assigns numbers, manages state transitions
- **EnvelopeFormatters.kt** - Formats envelopes for display (text, JSON, human-readable)
- **MessageHistory.kt** - Stores and retrieves message history per conversation
- **ProcessorHandlers.kt** - Handler functions for different message types (text, reaction, receipt)
- **ReceiptHandler.kt** - Processes delivery/read/viewed receipts, updates envelope status

#### bot/events/ - Event System
- **EventBus.kt** - Server-Sent Events (SSE) bus for real-time updates to TUI clients

### api/ - REST API
- **RestAPI.kt** - HTTP REST endpoints for TUI integration (messages, status, envelopes, linking, accounts)

### tools/ - Koog AI Agent Tools
- **SignalMessengerTools.kt** - Send messages, typing indicators via Koog tools
- **SignalReactionTools.kt** - Send/remove reactions to messages
- **SignalDeleteTools.kt** - Delete messages (remote delete for everyone)
- **SignalContactsTools.kt** - Query and manage Signal contacts
- **WeatherTools.kt** - Weather information via external API
- **CalculatorTools.kt** - Mathematical calculations for AI agent

### utils/ - Utilities
- **SignalHelpers.kt** - RecipientIdentifier parsing, phone number validation
- **RateLimiter.kt** - BurstLimiter for preventing Signal API throttling
- **Interop.kt** - Java/Kotlin interop helpers for signal-cli integration

## Code Style & Patterns
- **Imports**: stdlib → external (Ktor, Koog, signal-cli) → internal | Wildcard imports allowed (detekt disabled)
- **Naming**: camelCase funcs/vars, PascalCase classes, UPPER_SNAKE constants
- **Null Safety**: `?.` and `?:` over `!!`
- **Error Handling**: `try-catch` + `log("ERROR", msg, mapOf(...))`
- **Data Classes**: use `val` properties, `@Serializable` for JSON
- **Envelope Management**: Timestamp-based correlation for reactions; per-account MessageProcessor state; real server timestamps from SendMessageResults

## Adding New Files
**IMPORTANTE**: Quando adicionar um novo arquivo .kt ao projeto, atualize esta seção com:
- Nome do arquivo e localização (package)
- Breve descrição (1 linha) do propósito/responsabilidade
- Se for um novo package, adicione uma nova subseção explicando seu propósito

Exemplo:
```
### novo-package/ - Descrição do Package
- **NovoArquivo.kt** - Descrição do que esse arquivo faz
```
