# Signal TUI (Go) - AI Agent Guide

## Build & Run
- **Build**: `nix build .#tui` | `cd main/tui && go build`
- **Run**: `nix run .#tui` | `cd main/tui && go run .`
- **Test**: `go test ./...`

## Architecture & Key Components
- **Language**: Go 1.21
- **Framework**: Charm Bubble Tea (TUI framework)
- **Communication**: HTTP REST API client + SSE (Server-Sent Events) for real-time updates
- **Styling**: Catppuccin Mocha color palette with lipgloss
- **State Management**: Mutex-protected concurrent state, SSE reconnection with exponential backoff

## File Structure (main/tui/)

### Core Entry Point
- **main.go** - Application entry point, initializes Bubble Tea program

### Data & Types
- **types.go** - Data structures (request/response types, envelopes, events, contacts) and constants

### HTTP Client
- **client.go** - SignalClient HTTP methods for REST API communication (send messages, reactions, status, accounts, linking)

### Real-Time Events
- **events.go** - SSE (Server-Sent Events) stream handling for real-time updates from backend

### Styling
- **styles.go** - Catppuccin Mocha color palette and lipgloss style definitions

### UI - Bubble Tea Model
- **ui_model.go** - Bubble Tea model structure, state, and Init() function
- **ui_commands.go** - tea.Cmd helper functions (fetch data, send messages, SSE connection)
- **ui_update.go** - Update() function with all event handlers (SSE events, keyboard input, window resize)
- **ui_view.go** - View() function and rendering helpers (main view, modals, envelopes)
- **ui_helpers.go** - Utility methods (QR code generation, profile updates, log reading)

## Code Style & Patterns
- **Conventions**: Standard Go formatting (`gofmt`), camelCase (private), PascalCase (public)
- **Patterns**: 
  - Bubble Tea MVC pattern (Model-View-Update)
  - SSE for real-time updates with reconnection logic
  - Mutex-protected state for concurrent access
  - Modal-based UI for linking, profiles, accounts
- **Styling**: Catppuccin Mocha colors, lipgloss for rich terminal UI
- **Error Handling**: Graceful degradation, retry with exponential backoff for SSE

## File Responsibilities

### Model & State (`ui_model.go`)
- Bubble Tea model structure with all state fields
- Initialization (contacts list, viewport, textarea, spinner setup)
- Init() returns initial commands

### Commands (`ui_commands.go`)
- tea.Cmd constructors for async operations
- API calls wrapped in commands
- SSE connection management

### Update Logic (`ui_update.go`)
- Main Update() function handling all message types
- SSE event processing (envelopes, typing, receipts, status)
- Keyboard input handling
- Modal interactions
- Helper methods: extractContacts(), filterEnvelopesByAccount()

### View Rendering (`ui_view.go`)
- Main View() function orchestrating the UI
- Modal renderers: accounts, attachment, profile, link, logs
- renderEnvelopes() for message list

### Utilities (`ui_helpers.go`)
- QR code generation for device linking
- Profile update logic
- Log file reading

## Adding New Files
**IMPORTANTE**: Quando adicionar um novo arquivo .go ao projeto, atualize esta seção com:
- Nome do arquivo e sua categoria (Client/UI/Model/etc)
- Breve descrição (1 linha) do propósito/responsabilidade
- Funções/tipos principais exportados

Exemplo:
```
### Nova Categoria
- **novo_arquivo.go** - Descrição do que esse arquivo faz, principais funções: Func1(), Func2()
```
