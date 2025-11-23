package main

import (
	"context"
	"encoding/json"
	"fmt"
	"sort"
	"strings"
	"time"

	"github.com/charmbracelet/bubbles/list"
	tea "github.com/charmbracelet/bubbletea"
)

// Update contains all event handling, state management and UI update logic.
func (m signalModel) Update(msg tea.Msg) (tea.Model, tea.Cmd) {
	var (
		cmd  tea.Cmd
		cmds []tea.Cmd
	)

	switch msg := msg.(type) {

	// Ticking housekeeping (typing indicators cleanup)
	case tickMsg:
		m.mu.Lock()
		// Clean up typing indicators (redundant with timers but safe)
		now := time.Now()
		for user, lastTyping := range m.typingUsers {
			if now.Sub(lastTyping) > 30*time.Second {
				delete(m.typingUsers, user)
				if timer, ok := m.typingTimers[user]; ok {
					timer.Stop()
					delete(m.typingTimers, user)
				}
			}
		}
		m.mu.Unlock()

		return m, tea.Tick(time.Second, func(t time.Time) tea.Msg {
			return tickMsg(t)
		})

	// SSE lifecycle: connected
	case sseConnectedMsg:
		m.mu.Lock()
		// Close old stream before replacing (prevent concurrent reads)
		if m.eventStream != nil {
			_ = m.eventStream.Close()
		}
		m.eventStream = msg.stream
		m.connected = true
		m.sseRetryCount = 0 // Reset retry count on successful connection
		m.mu.Unlock()
		m.statusMessage = successStyle.Render("✓ Connected")
		// Force re-render without expanding UI
		if m.eventStream != nil {
			return m, waitNextSSEEvent(m.eventStream)
		}
		return m, nil

	// SSE lifecycle: incoming event
	case sseEventMsg:
		// Only process if we still have a valid stream
		if m.eventStream == nil {
			return m, nil
		}

		// Handle different event types
		switch msg.event.Type {

		// Message envelopes (new messages or updates)
		case "envelope":
			var env EnvelopeItem
			if err := json.Unmarshal(msg.event.Data, &env); err != nil {
				// Skip malformed envelopes silently - don't display in chat
				m.statusMessage = errorStyle.Render("✗ Malformed envelope")
				return m, waitNextSSEEvent(m.eventStream)
			}

			// Debug logging
			dest := "nil"
			if env.Destination != nil {
				dest = *env.Destination
			}
			m.statusMessage = fmt.Sprintf("📨 Env#%d Type:%s Sender:%s Dest:%s Sent:%v",
				env.Number, env.MessageType, env.Sender, dest, env.IsSentByBot)

			// Skip rendering receipt messages - they're handled via receipt events
			if env.MessageType == "receipt" || env.MessageType == "delivery_receipt" || env.MessageType == "read_receipt" {
				// Receipt events are handled separately, skip adding to envelopes
				return m, waitNextSSEEvent(m.eventStream)
			}

			// Add or update envelope with mutex protection
			m.mu.Lock()

			// Check if envelope already exists (update status case)
			updated := false
			for i, existing := range m.envelopes {
				if existing.Number == env.Number {
					// Only upgrade status, never downgrade (SENT → DELIVERED → READ)
					shouldUpdate := false
					oldStatus := existing.Status

					if existing.Status == "SENT" && env.Status != "SENT" {
						shouldUpdate = true
					} else if existing.Status == "DELIVERED" && env.Status == "READ" {
						shouldUpdate = true
					} else if existing.Status == env.Status {
						shouldUpdate = true // Same status, update anyway (other fields might change)
					}

					if shouldUpdate {
						m.envelopes[i] = env
						updated = true

						// Debug: log status updates
						if oldStatus != env.Status {
							m.statusMessage = fmt.Sprintf("📬 Envelope #%d: %s → %s", env.Number, oldStatus, env.Status)
						}
					} else {
						// Ignore downgrade
						m.statusMessage = fmt.Sprintf("⚠️ Ignored downgrade Env#%d: %s ✗→ %s", env.Number, oldStatus, env.Status)
						updated = true // Mark as processed so we don't add duplicate
					}
					break
				}
			}

			// Add new envelope if not found
			if !updated {
				m.envelopes = append(m.envelopes, env)
			}

			// Stop spinner when our sent message gets confirmed
			if env.IsSentByBot && m.sendingMessage {
				m.sendingMessage = false
			}

			// Filter by current account
			accountEnvelopes := m.filterEnvelopesByAccount(m.envelopes)
			m.mu.Unlock()

			// Update contacts from filtered envelopes
			contacts := m.extractContacts(accountEnvelopes)
			m.contacts.SetItems(contacts)

			// Set current user if empty
			if len(contacts) > 0 && m.currentUser == "" {
				m.currentUser = contacts[0].(Contact).name
			}

			// Always update viewport (force refresh)
			m.viewport.SetContent(m.renderEnvelopes())
			m.viewport.GotoBottom()

			// Update status to show message received
			m.statusMessage = successStyle.Render("✓ Message received")

		// Typing indicators
		case "typing":
			var typing TypingEvent
			if err := json.Unmarshal(msg.event.Data, &typing); err == nil {
				if typing.Account == m.currentAccount {
					m.mu.Lock()
					if typing.IsTyping {
						// Stop old timer if exists
						if timer, ok := m.typingTimers[typing.Sender]; ok {
							timer.Stop()
						}
						// Set typing and create auto-expiry timer
						m.typingUsers[typing.Sender] = time.Now()
						m.typingTimers[typing.Sender] = time.AfterFunc(30*time.Second, func() {
							m.mu.Lock()
							delete(m.typingUsers, typing.Sender)
							delete(m.typingTimers, typing.Sender)
							m.mu.Unlock()
						})
					} else {
						// Explicit stop - cancel timer immediately
						if timer, ok := m.typingTimers[typing.Sender]; ok {
							timer.Stop()
							delete(m.typingTimers, typing.Sender)
						}
						delete(m.typingUsers, typing.Sender)
					}
					m.mu.Unlock()

					// Force viewport update to show/hide typing bubble
					m.viewport.SetContent(m.renderEnvelopes())
					if m.viewport.AtBottom() {
						m.viewport.GotoBottom()
					}
					
					// Start spinner if not already running
					if !m.sendingMessage {
						return m, tea.Batch(waitNextSSEEvent(m.eventStream), m.spinner.Tick)
					}
				}
			}

		// Receipts (delivery/read/viewed)
		case "receipt":
			var receipt ReceiptEvent
			if err := json.Unmarshal(msg.event.Data, &receipt); err == nil {
				m.statusMessage = fmt.Sprintf("📨 Receipt: type=%s ts=%d acct=%s", receipt.Type, receipt.MessageTimestamp, receipt.Account)

				// Always process receipts, don't filter by account yet
				m.mu.Lock()
				updated := false
				// Update matching envelope status based on receipt type
				for i, env := range m.envelopes {
					// Match by timestamp and ensure it's our sent message
					if env.Timestamp == receipt.MessageTimestamp && env.IsSentByBot {
						newStatus := env.Status
						if receipt.Type == "read" || receipt.Type == "viewed" {
							newStatus = "READ"
						} else if receipt.Type == "delivery" {
							newStatus = "DELIVERED"
						}

						if newStatus != env.Status {
							m.envelopes[i].Status = newStatus
							m.statusMessage = fmt.Sprintf("✅ Env#%d %s→%s (from %s)", env.Number, env.Status, newStatus, receipt.Sender)
							updated = true
						}
						break
					}
				}

				if !updated {
					m.statusMessage = fmt.Sprintf("⚠ Receipt ts=%d not matched in %d envelopes", receipt.MessageTimestamp, len(m.envelopes))
				}
				m.mu.Unlock()

				// Force viewport refresh
				m.viewport.SetContent(m.renderEnvelopes())
			} else {
				m.statusMessage = fmt.Sprintf("⚠ Receipt unmarshal error: %v", err)
			}

		// Reset state (e.g., re-sync)
		case "reset":
			m.mu.Lock()
			m.envelopes = []EnvelopeItem{}
			m.typingUsers = make(map[string]time.Time)
			m.mu.Unlock()
			m.contacts.SetItems([]list.Item{})
			return m, fetchEnvelopes(m.client)

		// Status update (connected/disconnected/account)
		case "status":
			var status StatusResponse
			if err := json.Unmarshal(msg.event.Data, &status); err == nil {
				m.connected = status.Connected
				if status.Connected {
					// Update current account from status event
					if status.Account != "" {
						m.currentAccount = status.Account
					}
					m.statusMessage = successStyle.Render(fmt.Sprintf("✓ Connected: %s", status.Account))
					m.contacts.Title = fmt.Sprintf("📱 Signal - %s", status.Account)

					// Rebuild view with filtered envelopes for new account
					m.mu.Lock()
					accountEnvelopes := m.filterEnvelopesByAccount(m.envelopes)
					m.mu.Unlock()
					contacts := m.extractContacts(accountEnvelopes)
					m.contacts.SetItems(contacts)
					m.viewport.SetContent(m.renderEnvelopes())
				} else {
					m.statusMessage = errorStyle.Render("✗ Disconnected")
				}
			}

		// Heartbeats and other ignorable types
		case "ping":
			// no-op
		case "connected":
			// Initial connection message, ignore
		default:
			// Unknown event type, ignore silently
		}

		// Continue listening for next event
		return m, waitNextSSEEvent(m.eventStream)

	// SSE lifecycle: error and retry with backoff
	case sseErrMsg:
		// Close and nil out the stream to prevent reuse
		m.mu.Lock()
		if m.eventStream != nil {
			_ = m.eventStream.Close()
			m.eventStream = nil
		}
		m.connected = false
		m.sseRetryCount++
		retryCount := m.sseRetryCount
		m.mu.Unlock()

		if retryCount >= 10 {
			m.statusMessage = errorStyle.Render(fmt.Sprintf("✗ SSE failed after %d retries", retryCount))
			m.connected = false
			return m, nil
		}

		delay := calculateExponentialBackoff(retryCount-1, m.maxSSERetryDelay)
		m.statusMessage = errorStyle.Render(fmt.Sprintf("SSE error, retry %d in %s...", retryCount, delay.Round(time.Second)))

		return m, tea.Tick(delay, func(time.Time) tea.Msg {
			return connectSSE(m.client, m.eventCtx)()
		})

	// Initial status fetch (startup)
	case statusMsg:
		if msg.err != nil {
			m.statusMessage = errorStyle.Render("✗ Not connected: " + msg.err.Error())
			m.connected = false
			m.contacts.Title = "📱 Signal - Offline"
		} else {
			m.connected = true
			m.statusMessage = successStyle.Render(fmt.Sprintf("✓ Connected: %s", msg.status.Account))

			// Initialize currentAccount from status if not already set
			if m.currentAccount == "" {
				m.currentAccount = msg.status.Account
			}

			syncIcon := ""
			if m.syncing {
				syncIcon = " 󱍸"
			}
			m.contacts.Title = fmt.Sprintf("📱 Signal - %s%s", msg.status.Account, syncIcon)
		}
		m.lastUpdate = time.Now()
		// No more polling
		return m, nil

	// Initial envelopes fetch (startup)
	case envelopesMsg:
		// Initial load only
		if msg.err != nil {
			m.statusMessage = errorStyle.Render("Failed to load messages: " + msg.err.Error())
		} else {
			m.mu.Lock()
			m.envelopes = msg.envelopes
			envelopes := m.envelopes
			m.mu.Unlock()

			m.viewport.SetContent(m.renderEnvelopes())
			m.viewport.GotoBottom()

			contacts := m.extractContacts(envelopes)
			m.contacts.SetItems(contacts)

			if len(contacts) > 0 && m.currentUser == "" {
				m.currentUser = contacts[0].(Contact).name
			}

			// Initialize currentAccount from status if not already set
			if m.currentAccount == "" {
				status, err := m.client.GetStatus()
				if err == nil && status != nil {
					m.currentAccount = status.Account
				}
			}
		}
		return m, nil

	// Deprecated (syncs handled by SSE)
	case syncsMsg:
		return m, nil

	// Message send completion
	case messageSentMsg:
		if msg.err != nil {
			m.statusMessage = errorStyle.Render("Failed to send: " + msg.err.Error())
		} else {
			m.statusMessage = successStyle.Render("✓ Message sent")
		}
		// SSE will push the new message automatically
		return m, nil

	// Device link: start
	case linkStartMsg:
		if msg.err != nil {
			m.linkStatus = "Erro: " + msg.err.Error()
			m.statusMessage = errorStyle.Render("Failed to start link: " + msg.err.Error())
		} else {
			m.linkUri = msg.linkUri
			m.linkQR = m.generateQR(msg.linkUri)
			m.linkStatus = "Escaneie o QR code com seu celular. Pressione 'F' para finalizar."
		}
		return m, nil

	// Device link: finish
	case linkFinishMsg:
		if msg.err != nil {
			errMsg := msg.err.Error()
			if strings.Contains(errMsg, "UserAlreadyExists") || strings.Contains(errMsg, "already exists") {
				m.linkStatus = "❌ Já existe uma conta linkada!\nUse signal-cli para deslinkar primeiro:\nrm -rf ~/.local/share/signal-cli/data/*"
			} else {
				m.linkStatus = "Erro ao finalizar: " + errMsg
			}
		} else {
			m.linkStatus = "✓ Dispositivo linkado com sucesso!"
			m.statusMessage = successStyle.Render("✓ Device linked successfully")
			// Fix: Don't mutate model from goroutine - return a message instead
			return m, tea.Tick(2*time.Second, func(t time.Time) tea.Msg {
				return closeLinkModalMsg{}
			})
		}
		return m, nil

	// Accounts list
	case accountsMsg:
		if msg.err != nil {
			m.statusMessage = errorStyle.Render("Failed to load accounts: " + msg.err.Error())
			m.showAccountsModal = false
		} else {
			m.availableAccounts = msg.accounts.Accounts
			m.currentAccount = msg.accounts.Current

			// Reset selection to first account for re-fetching
			m.selectedAccountIdx = 0
			for i, acc := range m.availableAccounts {
				if acc == m.currentAccount {
					m.selectedAccountIdx = i
					break
				}
			}
		}
		return m, nil

	// Switch account
	case switchAccountMsg:
		if msg.err != nil {
			m.statusMessage = errorStyle.Render("Failed to switch account: " + msg.err.Error())
			return m, nil
		} else {
			if m.selectedAccountIdx < len(m.availableAccounts) {
				// Cancel old SSE
				m.mu.Lock()
				m.eventCancel()
				m.eventCtx, m.eventCancel = context.WithCancel(context.Background())

				// Get new account
				newAccount := m.availableAccounts[m.selectedAccountIdx]

				// Fix: Stop typing timers before clearing
				for _, t := range m.typingTimers {
					t.Stop()
				}
				m.typingTimers = make(map[string]*time.Timer)
				m.typingUsers = make(map[string]time.Time)
				m.sseRetryCount = 0
				m.mu.Unlock()

				// Update UI
				m.currentAccount = newAccount
				m.statusMessage = successStyle.Render(fmt.Sprintf("✓ Switched to %s", m.currentAccount))
				m.showAccountsModal = false
				m.currentUser = ""

				// Rebuild contacts from ALL envelopes (filtered by account)
				m.mu.RLock()
				accountEnvelopes := m.filterEnvelopesByAccount(m.envelopes)
				m.mu.RUnlock()

				contacts := m.extractContacts(accountEnvelopes)
				m.contacts.SetItems(contacts)

				// Select first contact and render chat
				if len(contacts) > 0 {
					m.currentUser = contacts[0].(Contact).name
					m.viewport.SetContent(m.renderEnvelopes())
					m.viewport.GotoBottom()
				}
				m.contacts.Title = "📱 Signal - " + m.currentAccount

				return m, tea.Batch(
					fetchEnvelopes(m.client),
					connectSSE(m.client, m.eventCtx),
				)
			}
		}
		return m, nil

	// Close link modal
	case closeLinkModalMsg:
		m.showLinkModal = false
		return m, nil

	// Close profile modal
	case closeProfileModalMsg:
		m.showProfileModal = false
		return m, nil

	// Link cancel result (ignored)
	case linkCancelMsg:
		// Ignore errors from cancel
		return m, nil

	// Profile update response
	case profileUpdateMsg:
		if msg.err != nil {
			m.profileStatus = "Erro: " + msg.err.Error()
		} else {
			m.profileStatus = "✓ Perfil atualizado com sucesso!"
			m.statusMessage = successStyle.Render("✓ Profile updated")
			// Fix: Don't mutate model from goroutine - return a message instead
			return m, tea.Tick(2*time.Second, func(t time.Time) tea.Msg {
				return closeProfileModalMsg{}
			})
		}
		return m, nil

	// Window size updates
	case tea.WindowSizeMsg:
		m.width = msg.Width
		m.height = msg.Height

		headerHeight := 3
		helpHeight := 2
		availableHeight := m.height - headerHeight - helpHeight

		contactListWidth := 35
		chatWidth := m.width - contactListWidth - 6

		// Ensure dimensions don't go negative
		if contactListWidth-4 > 0 && availableHeight-2 > 0 {
			m.contacts.SetSize(contactListWidth-4, availableHeight-2)
		}

		inputHeight := 5
		viewportHeight := availableHeight - inputHeight - 4

		// Ensure viewport dimensions are valid
		if chatWidth-4 > 0 {
			m.viewport.Width = chatWidth - 4
			m.textarea.SetWidth(chatWidth - 4)
		}
		if viewportHeight > 0 {
			m.viewport.Height = viewportHeight
		}

		if !m.ready {
			m.viewport.SetContent(m.renderEnvelopes())
			m.viewport.GotoBottom()
			m.ready = true
		} else {
			// Refresh on resize
			m.viewport.SetContent(m.renderEnvelopes())
		}

	// Key handling (modals, toggles, sending)
	case tea.KeyMsg:
		// Handle accounts modal
		if m.showAccountsModal {
			switch msg.String() {
			case "ctrl+c", "esc":
				m.showAccountsModal = false
				return m, nil
			case "up", "k":
				if m.selectedAccountIdx > 0 {
					m.selectedAccountIdx--
				}
				return m, nil
			case "down", "j":
				if m.selectedAccountIdx < len(m.availableAccounts)-1 {
					m.selectedAccountIdx++
				}
				return m, nil
			case "enter":
				if m.selectedAccountIdx < len(m.availableAccounts) {
					selectedAccount := m.availableAccounts[m.selectedAccountIdx]
					return m, func() tea.Msg {
						err := m.client.SwitchAccount(selectedAccount)
						return switchAccountMsg{success: err == nil, err: err}
					}
				}
				return m, nil
			}
			return m, nil
		}

		// Handle attachment prompt
		if m.showAttachmentPrompt {
			switch msg.String() {
			case "ctrl+c", "esc":
				m.showAttachmentPrompt = false
				m.attachmentPath = ""
				return m, nil
			case "enter":
				if m.attachmentPath != "" {
					// Send message with attachment
					recipient := m.currentUser
					message := m.textarea.Value()
					if message == "" {
						message = "📎" // Just the attachment
					}

					cmd := func() tea.Msg {
						err := m.client.SendMessageWithAttachments(recipient, message, []string{m.attachmentPath})
						return messageSentMsg{err: err}
					}

					m.textarea.Reset()
					m.showAttachmentPrompt = false
					m.attachmentPath = ""
					return m, cmd
				}
				return m, nil
			case "backspace":
				if len(m.attachmentPath) > 0 {
					m.attachmentPath = m.attachmentPath[:len(m.attachmentPath)-1]
				}
				return m, nil
			default:
				if len(msg.String()) == 1 {
					m.attachmentPath += msg.String()
				}
				return m, nil
			}
		}

		// Handle AI Prompt
		if m.showAIPrompt {
			switch msg.String() {
			case "ctrl+c", "esc":
				m.showAIPrompt = false
				m.aiInput.Reset()
				return m, nil
			case "enter":
				prompt := m.aiInput.Value()
				if prompt != "" {
					account := m.currentAccount
					cmd := askAI(m.client, prompt, account)
					m.aiInput.Reset()
					m.showAIPrompt = false
					m.statusMessage = successStyle.Render("🤖 Processing with AI...")
					return m, cmd
				}
				return m, nil
			}
			var cmd tea.Cmd
			m.aiInput, cmd = m.aiInput.Update(msg)
			return m, cmd
		}

		// Handle AI Prompt
		if m.showAIPrompt {
			switch msg.String() {
			case "ctrl+c", "esc":
				m.showAIPrompt = false
				m.aiInput.Reset()
				return m, nil
			case "enter":
				prompt := m.aiInput.Value()
				if prompt != "" {
					account := m.currentAccount
					cmd := askAI(m.client, prompt, account)
					m.aiInput.Reset()
					m.showAIPrompt = false
					m.statusMessage = successStyle.Render("🤖 Processing with AI...")
					return m, cmd
				}
				return m, nil
			}
			var cmd tea.Cmd
			m.aiInput, cmd = m.aiInput.Update(msg)
			return m, cmd
		}

		// Handle profile modal input
		if m.showProfileModal {
			switch msg.String() {
			case "ctrl+c", "esc":
				m.showProfileModal = false
				return m, nil
			case "tab":
				m.profileFocusField = (m.profileFocusField + 1) % 3
				return m, nil
			case "enter":
				m.profileStatus = "Salvando..."
				return m, m.updateProfile()
			case "backspace":
				if m.profileFocusField == 0 && len(m.profileName) > 0 {
					m.profileName = m.profileName[:len(m.profileName)-1]
				} else if m.profileFocusField == 1 && len(m.profileAbout) > 0 {
					m.profileAbout = m.profileAbout[:len(m.profileAbout)-1]
				} else if m.profileFocusField == 2 && len(m.profileAvatar) > 0 {
					m.profileAvatar = m.profileAvatar[:len(m.profileAvatar)-1]
				}
				return m, nil
			default:
				// Add character to current field
				if len(msg.String()) == 1 {
					if m.profileFocusField == 0 && len(m.profileName) < 50 {
						m.profileName += msg.String()
					} else if m.profileFocusField == 1 && len(m.profileAbout) < 140 {
						m.profileAbout += msg.String()
					} else if m.profileFocusField == 2 && len(m.profileAvatar) < 300 {
						m.profileAvatar += msg.String()
					}
				}
				return m, nil
			}
		}

		switch msg.String() {
		case "ctrl+c", "esc":
			if m.showLinkModal {
				m.showLinkModal = false
				// Fix: Don't block UI - wrap in tea.Cmd
				return m, cancelLink(m.client)
			}
			if m.showLogs {
				m.showLogs = false
				return m, nil
			}
			// Fix: Graceful shutdown - cancel SSE and close stream
			if m.eventCancel != nil {
				m.eventCancel()
			}
			if m.eventStream != nil {
				_ = m.eventStream.Close()
			}
			return m, tea.Quit

		case "ctrl+a":
			// Attach file
			m.showAttachmentPrompt = true
			m.attachmentPath = ""
			return m, nil

		case "ctrl+o":
			// Open AI prompt
			m.showAIPrompt = true
			m.aiInput.Reset()
			m.aiInput.Focus()
			return m, nil

		case "ctrl+q":
			// Open link QR modal
			if !m.showLinkModal {
				m.showLinkModal = true
				m.linkStatus = "Gerando QR code..."
				return m, m.startLink()
			}
			return m, nil

		case "f":
			// Finish link (when modal open)
			if m.showLinkModal && m.linkUri != "" {
				m.linkStatus = "Finalizando link..."
				return m, m.finishLink()
			}
			return m, nil

		case "ctrl+p":
			// Open profile edit modal
			if !m.showProfileModal && !m.showLinkModal && !m.showAIPrompt {
				m.showProfileModal = true
				m.profileName = ""
				m.profileAbout = ""
				m.profileAvatar = ""
				m.profileStatus = "Tab: próximo campo | Enter: salvar | Esc: cancelar"
				m.profileFocusField = 0
			}
			return m, nil

		case "ctrl+s":
			// Open account selection modal
			if !m.showAccountsModal && !m.showProfileModal && !m.showLinkModal && !m.showAIPrompt {
				m.showAccountsModal = true
				m.selectedAccountIdx = 0
				return m, func() tea.Msg {
					accounts, err := m.client.GetAccounts()
					return accountsMsg{accounts: accounts, err: err}
				}
			}
			return m, nil

		case "ctrl+l":
			m.showLogs = !m.showLogs
			if m.showLogs {
				m.logsContent = m.readLogs()
			}
			return m, nil

		case "ctrl+v":
			// Mark all messages from current contact as viewed
			if m.currentUser != "" && m.connected {
				return m, markMessagesViewed(m.client, m.currentUser)
			}
			return m, nil

		case "ctrl+m":
			// Send viewed receipt via secondary test account
			if m.currentUser != "" && m.connected {
				return m, sendViewedReceiptViaSecondary(m.client, m.currentUser)
			}
			return m, nil

		case "tab":
			if m.showLogs {
				return m, nil
			}
			m.focusOnInput = !m.focusOnInput
			if m.focusOnInput {
				m.textarea.Focus()
			} else {
				m.textarea.Blur()
			}

		case "enter":
			if m.showLogs {
				return m, nil
			}
			if m.sendingMessage {
				// Prevent sending while already sending
				return m, nil
			}
			if m.focusOnInput && m.textarea.Value() != "" && m.connected {
				if m.currentUser != "" {
					message := m.textarea.Value()
					m.textarea.Reset()

					// Start spinner while sending
					m.sendingMessage = true
					return m, tea.Batch(
						m.spinner.Tick,
						sendMessage(m.client, m.currentUser, message),
					)
				}
			}
		}
	}

	// Check if current contact is typing
	isTyping := false
	m.mu.RLock()
	if typingTime, ok := m.typingUsers[m.currentUser]; ok {
		if time.Since(typingTime) < 30*time.Second {
			isTyping = true
		}
	}
	m.mu.RUnlock()

	// Spinner animation
	if m.sendingMessage || isTyping {
		var spinCmd tea.Cmd
		m.spinner, spinCmd = m.spinner.Update(msg)
		cmds = append(cmds, spinCmd)
		
		if isTyping {
			m.viewport.SetContent(m.renderEnvelopes())
		}
	}

	// Focus handling: textarea or contacts list
	if m.focusOnInput {
		m.textarea, cmd = m.textarea.Update(msg)
		cmds = append(cmds, cmd)
	} else {
		m.contacts, cmd = m.contacts.Update(msg)
		cmds = append(cmds, cmd)

		// Detect contact selection change with bounds checking
		currentIndex := m.contacts.Index()
		itemCount := len(m.contacts.Items())

		// Fix: Prevent negative index panic
		if currentIndex != m.activeContact && itemCount > 0 && currentIndex >= 0 && currentIndex < itemCount {
			m.activeContact = currentIndex
			newUser := m.contacts.Items()[m.activeContact].(Contact).name

			// Send read receipts when switching to a new contact
			if m.currentUser != newUser && newUser != "" {
				m.currentUser = newUser
				cmds = append(cmds, markMessagesViewed(m.client, m.currentUser))
			} else {
				m.currentUser = newUser
			}

			// Update viewport with messages from selected chat
			m.viewport.SetContent(m.renderEnvelopes())
			m.viewport.GotoBottom()
		}
	}

	m.viewport, cmd = m.viewport.Update(msg)
	cmds = append(cmds, cmd)

	return m, tea.Batch(cmds...)
}

// extractContacts builds the contact list from envelopes (filtered by account).
func (m signalModel) extractContacts(envelopes []EnvelopeItem) []list.Item {
	// Filter envelopes by current account first
	accountEnvelopes := m.filterEnvelopesByAccount(envelopes)

	contactMap := make(map[string]*Contact)

	for _, env := range accountEnvelopes {
		// Skip receipt messages entirely - they shouldn't appear in contact list
		if env.MessageType == "receipt" || env.MessageType == "delivery_receipt" || env.MessageType == "read_receipt" {
			continue
		}

		// Determine contact number based on message type
		var contactNumber string

		if env.IsSentByBot || env.MessageType == "sync_message" {
			// Outgoing message: use destination
			if env.Destination != nil {
				contactNumber = *env.Destination
			} else if env.Sender != "" {
				// Self-message: destination nil means sent to self
				contactNumber = env.Sender
			} else {
				continue
			}
		} else {
			// Incoming message: use sender
			contactNumber = env.Sender
		}

		if contactNumber == "" {
			continue
		}

		if _, exists := contactMap[contactNumber]; !exists {
			contactMap[contactNumber] = &Contact{
				name:          contactNumber,
				lastMessage:   "",
				unreadCount:   0,
				lastMessageAt: time.Unix(env.Timestamp/1000, 0),
			}
		}

		contact := contactMap[contactNumber]
		if env.Timestamp > contact.lastMessageAt.Unix()*1000 {
			contact.lastMessage = env.Preview
			contact.lastMessageAt = time.Unix(env.Timestamp/1000, 0)
		}
	}

	// Convert map to slice and sort alphabetically for consistent ordering
	contacts := make([]*Contact, 0, len(contactMap))
	for _, contact := range contactMap {
		contacts = append(contacts, contact)
	}

	// Sort by name alphabetically
	sort.Slice(contacts, func(i, j int) bool {
		return contacts[i].name < contacts[j].name
	})

	// Convert to list.Item slice
	items := make([]list.Item, len(contacts))
	for i, contact := range contacts {
		items[i] = *contact
	}

	return items
}

// filterEnvelopesByAccount keeps only envelopes for the current account.
func (m signalModel) filterEnvelopesByAccount(envelopes []EnvelopeItem) []EnvelopeItem {
	if m.currentAccount == "" {
		return envelopes
	}

	var filtered []EnvelopeItem
	for _, env := range envelopes {
		// Simple account-based filtering
		if env.Account == m.currentAccount {
			filtered = append(filtered, env)
		}
	}

	return filtered
}
