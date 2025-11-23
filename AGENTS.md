# Signal Bot Monorepo - AI Agent Guide

## Build & Run
- **Nix**: `nix build` (all) | `nix build .#api` / `nix build .#tui` / `nix build .#bot` (specific) | `nix run .#api` / `nix run .#tui` / `nix run .#bot`
- **API (Kotlin)**: `cd main/api && ./gradlew build` | `./gradlew run` | `./gradlew test` | Single test: `./gradlew test --tests ClassName`
- **TUI (Go)**: `cd main/tui && go build` | `go run .` | `go test ./...`
- **Device Link**: `LINK=true nix run .#api` | Clean: `./gradlew clean build`

## Architecture & Responsibility
**CRITICAL: SEPARATION OF CONCERNS**
- **API (`main/api/`)**: THE BRAIN. Handles **ALL** business logic, Signal protocol integration, message processing, database interactions, and event generation. If you need to change *how* the bot works, *what* it does, or fix logic bugs (like duplicated events), **YOU MUST EDIT THIS**.
- **TUI (`main/tui/`)**: THE FACE. A dumb terminal interface. It **ONLY** displays what the API tells it via SSE. It should **NEVER** contain business logic. If you need to change colors, layout, or how things look, edit this.
- **Orchestration (`main/bot/`)**: Nix configuration for running services together.

## Modules
- **API Modules**: `bot/` (SignalBot, MessageProcessor, AIAgentManager, EventBus SSE), `tools/` (Signal/Weather/Calculator), `api/` (REST), `utils/` (RateLimiter, SignalHelpers)
- **Tech Stack**: Kotlin 2.1.21 (JVM 21) + Koog AI 0.4.0 + signal-cli 0.13.20 Java API + BouncyCastle crypto + Ktor HTTP | Go 1.21 + Bubble Tea TUI
- **Database**: SQLite (`kls_database.db` in main/api/)
- **Real-Time**: EventBus with SSE for messages/typing/receipts; 30s heartbeat; multi-account support

## Code Style (Kotlin/API)
- **Imports**: stdlib → external (Ktor, Koog, signal-cli) → internal | Wildcard imports allowed (detekt disabled)
- **Naming**: camelCase (funcs/vars), PascalCase (classes), UPPER_SNAKE (constants) | Packages: `com.example.{bot|api|tools|utils}`
- **Null Safety**: Use `?.` and `?:` over `!!` | **Error Handling**: `try-catch` + `log("ERROR", msg, mapOf(...))`
- **Data Classes**: `val` properties, `@Serializable` for JSON | **Utilities**: `BurstLimiter.kt` (rate limiting), `SignalHelpers.kt` (RecipientIdentifier)
- **Testing**: JUnit 5 + Strikt assertions

## Code Style (Go/TUI)
- **File Structure**: Modular architecture with 10 files:
  - `types.go` - Data structures and constants
  - `client.go` - SignalClient HTTP methods
  - `events.go` - SSE event stream handling
  - `styles.go` - Catppuccin Mocha theme + lipgloss styles
  - `ui_model.go` - Bubble Tea model and state
  - `ui_commands.go` - tea.Cmd helper functions
  - `ui_update.go` - Event handlers (Update function)
  - `ui_helpers.go` - Utility methods (QR, profile, logs)
  - `ui_view.go` - Rendering functions (View and modals)
  - `main.go` - Entry point
- **Conventions**: Standard Go formatting (`gofmt`), camelCase (private), PascalCase (public)
- **Patterns**: Bubble Tea MVC pattern, SSE for real-time updates, mutex-protected state
- **Styling**: Catppuccin Mocha color palette, lipgloss for terminal UI
