package main

import (
	"fmt"
	"strings"
	"time"

	"github.com/charmbracelet/lipgloss"
)

func (m signalModel) View() string {
	if !m.ready {
		return "\n  Initializing Signal TUI..."
	}
	
	if m.showAccountsModal {
		return m.renderAccountsModal()
	}

	if m.showAttachmentPrompt {
		return m.renderAttachmentPrompt()
	}

	if m.showAIPrompt {
		return m.renderAIPrompt()
	}

	if m.showProfileModal {
		return m.renderProfileModal()
	}

	if m.showLinkModal {
		return m.renderLinkModal()
	}

	if m.showLogs {
		return m.renderLogsView()
	}

	contactPanel := contactListStyle.Render(m.contacts.View())

	chatHeaderText := m.currentUser
	if m.currentAccount != "" {
		chatHeaderText = fmt.Sprintf("%s [%s]", m.currentUser, m.currentAccount)
	}
	
	chatHeader := lipgloss.NewStyle().
		Foreground(lipgloss.Color(catppuccinLavender)).
		Background(lipgloss.Color(catppuccinSurface0)).
		Bold(true).
		Padding(0, 1).
		Render(fmt.Sprintf(" 💬 %s", chatHeaderText))

	messagesView := m.viewport.View()
	
	// Show spinner inside input area when sending
	var inputView string
	if m.sendingMessage {
		spinnerText := lipgloss.NewStyle().
			Foreground(lipgloss.Color(catppuccinMauve)).
			Bold(true).
			Render(m.spinner.View()) + 
			lipgloss.NewStyle().
				Foreground(lipgloss.Color(catppuccinPink)).
				Render(" Sending message...✨")
		inputView = inputStyle.Render(spinnerText)
	} else {
		inputView = inputStyle.Render(m.textarea.View())
	}

	chatContent := lipgloss.JoinVertical(
		lipgloss.Left,
		chatHeader,
		messagesView,
		"",
		inputView,
	)

	chatPanel := chatPanelStyle.Render(chatContent)

	mainContent := lipgloss.JoinHorizontal(
		lipgloss.Top,
		contactPanel,
		chatPanel,
	)

	baseTitle := "Signal TUI - Real-time Messaging"
	if m.currentAccount != "" {
		baseTitle = fmt.Sprintf("Signal TUI - %s", m.currentAccount)
	}
	
	title := titleStyle.Render(baseTitle)
	help := helpStyle.Render("Tab: switch | Enter: send | Ctrl+A: attach | Ctrl+O: AI | Ctrl+V: viewed | Ctrl+S: accounts | Ctrl+Q: link | Ctrl+L: logs | Esc: quit | " + m.statusMessage)

	return appStyle.Render(
		lipgloss.JoinVertical(
			lipgloss.Left,
			title,
			"",
			mainContent,
			"",
			help,
		),
	)
}

func (m signalModel) renderEnvelopes() string {
	var renderedMessages []string
	
	// Filter envelopes by current account first
	accountEnvelopes := m.filterEnvelopesByAccount(m.envelopes)

	// Filtrar apenas mensagens do chat atual
	for _, env := range accountEnvelopes {
		// Pular mensagens que não são do chat selecionado
		if m.currentUser != "" {
			belongsToChat := false
			
			if env.IsSentByBot || env.MessageType == "sync_message" {
				// Outgoing message (sent by us) - check destination
				// Fix: With API fix, sender = destination for sent messages, only check destination
				if env.Destination != nil && *env.Destination == m.currentUser {
					belongsToChat = true
				}
			} else {
				// Incoming message (received from contact) - check sender
				if env.Sender == m.currentUser {
					belongsToChat = true
				}
			}
			
			if !belongsToChat {
				continue
			}
		}
		var messageBox string
		timestamp := timestampStyle.Render(" " + time.Unix(env.Timestamp/1000, 0).Format("15:04") + " ")

		if env.IsSentByBot || env.MessageType == "sync_message" {
			// Sent message - show status indicator from API
			status := env.Status
			if status == "" {
				status = "SENT"
			}
			
			statusIcon := renderStatusIcon(status)
			content := sentMessageStyle.Render(" " + env.Preview + " ")
			maxWidth := m.viewport.Width - sentMessageStyle.GetHorizontalFrameSize() - 15
			if maxWidth < 10 {
				maxWidth = 10
			}
			
			metaBar := lipgloss.JoinHorizontal(lipgloss.Right, timestamp, statusIcon)
			
			messageBox = lipgloss.NewStyle().
				Width(m.viewport.Width).
				Align(lipgloss.Right).
				Render(
					lipgloss.JoinVertical(
						lipgloss.Right,
						content,
						metaBar,
					),
				)
		} else {
			// Received message - show status indicators from API
			status := env.Status
			if status == "" {
				status = "DELIVERED"
			}
			
			statusIcon := renderStatusIcon(status)
			sender := senderNameStyle.Render(" " + env.Sender + " ")
			content := receivedMessageStyle.Render(" " + env.Preview + " ")
			maxWidth := m.viewport.Width - receivedMessageStyle.GetHorizontalFrameSize() - 15
			if maxWidth < 10 {
				maxWidth = 10
			}
			
			metaBar := lipgloss.JoinHorizontal(lipgloss.Left, timestamp, statusIcon)
			
			messageBox = lipgloss.NewStyle().
				Width(m.viewport.Width).
				Align(lipgloss.Left).
				Render(
					lipgloss.JoinVertical(
						lipgloss.Left,
						sender,
						content,
						metaBar,
					),
				)
		}

		renderedMessages = append(renderedMessages, messageBox)
	}

	// Check if user is typing
	m.mu.RLock()
	isTyping := false
	if typingTime, ok := m.typingUsers[m.currentUser]; ok {
		if time.Since(typingTime) < 30*time.Second {
			isTyping = true
		}
	}
	m.mu.RUnlock()

	if isTyping {
		spinnerText := lipgloss.NewStyle().
			Foreground(lipgloss.Color(catppuccinOverlay1)).
			Render(m.spinner.View())
			
		content := typingBubbleStyle.Render(spinnerText)
		
		typingBox := lipgloss.NewStyle().
			Width(m.viewport.Width).
			Align(lipgloss.Left).
			Render(
				lipgloss.JoinVertical(
					lipgloss.Left,
					content,
				),
			)
			
		renderedMessages = append(renderedMessages, typingBox)
	}

	if len(renderedMessages) == 0 {
		return lipgloss.NewStyle().
			Foreground(lipgloss.Color(catppuccinSubtext0)).
			Italic(true).
			Render("No messages yet...")
	}

	return strings.Join(renderedMessages, "\n\n")
}

func (m signalModel) renderLogsView() string {
	title := titleStyle.Render("📝 Signal Bot Logs - /tmp/signal-bot.log")
	help := helpStyle.Render("Ctrl+L: close logs | Esc: close | Ctrl+C: quit")
	
	logsStyle := lipgloss.NewStyle().
		Border(lipgloss.RoundedBorder()).
		BorderForeground(lipgloss.Color(catppuccinPeach)).
		BorderBackground(lipgloss.Color(catppuccinBase)).
		Background(lipgloss.Color(catppuccinMantle)).
		Foreground(lipgloss.Color(catppuccinText)).
		Padding(1, 2)
	
	// Calcular dimensões internas
	availableWidth := m.width - appStyle.GetHorizontalPadding()
	availableHeight := m.height - appStyle.GetVerticalPadding()
	
	innerWidth := availableWidth - logsStyle.GetHorizontalFrameSize()
	innerHeight := availableHeight - lipgloss.Height(title) - lipgloss.Height(help) - 4
	
	if innerWidth < 10 {
		innerWidth = 10
	}
	if innerHeight < 5 {
		innerHeight = 5
	}
	
	logsStyle = logsStyle.Width(innerWidth).Height(innerHeight)
	logsBox := logsStyle.Render(m.logsContent)
	
	return appStyle.Render(
		lipgloss.JoinVertical(
			lipgloss.Left,
			title,
			"",
			logsBox,
			"",
			help,
		),
	)
}

func (m signalModel) renderProfileModal() string {
	title := titleStyle.Render(" ✏️  Edit Profile ")
	
	modalStyle := lipgloss.NewStyle().
		Border(lipgloss.RoundedBorder()).
		BorderForeground(lipgloss.Color(catppuccinPeach)).
		BorderBackground(lipgloss.Color(catppuccinBase)).
		Background(lipgloss.Color(catppuccinMantle)).
		Padding(2, 4).
		Width(60).
		Align(lipgloss.Center)
	
	fieldStyle := lipgloss.NewStyle().
		Background(lipgloss.Color(catppuccinSurface0)).
		Foreground(lipgloss.Color(catppuccinText)).
		Padding(0, 1).
		Width(50)
	
	fieldFocusedStyle := lipgloss.NewStyle().
		Background(lipgloss.Color(catppuccinSurface1)).
		Foreground(lipgloss.Color(catppuccinMauve)).
		Padding(0, 1).
		Width(50).
		Bold(true)
	
	labelStyle := lipgloss.NewStyle().
		Foreground(lipgloss.Color(catppuccinSubtext1)).
		Bold(true)
	
	statusTextStyle := lipgloss.NewStyle().
		Foreground(lipgloss.Color(catppuccinSubtext0)).
		Italic(true).
		Align(lipgloss.Center)
	
	nameLabel := labelStyle.Render("Name:")
	nameValue := m.profileName
	if nameValue == "" {
		nameValue = "..."
	}
	nameField := fieldStyle.Render(nameValue)
	if m.profileFocusField == 0 {
		nameField = fieldFocusedStyle.Render(nameValue + "▏")
	}
	
	aboutLabel := labelStyle.Render("About:")
	aboutValue := m.profileAbout
	if aboutValue == "" {
		aboutValue = "..."
	}
	aboutField := fieldStyle.Render(aboutValue)
	if m.profileFocusField == 1 {
		aboutField = fieldFocusedStyle.Render(aboutValue + "▏")
	}
	
	avatarLabel := labelStyle.Render("Avatar (path):")
	avatarValue := m.profileAvatar
	if avatarValue == "" {
		avatarValue = "..."
	}
	avatarField := fieldStyle.Render(avatarValue)
	if m.profileFocusField == 2 {
		avatarField = fieldFocusedStyle.Render(avatarValue + "▏")
	}
	
	content := lipgloss.JoinVertical(
		lipgloss.Left,
		nameLabel,
		nameField,
		"",
		aboutLabel,
		aboutField,
		"",
		avatarLabel,
		avatarField,
		"",
		statusTextStyle.Render(m.profileStatus),
		"",
		helpStyle.Render("Tab: next | Enter: save | Esc: cancel"),
	)
	
	modal := modalStyle.Render(content)
	
	return lipgloss.Place(
		m.width,
		m.height,
		lipgloss.Center,
		lipgloss.Center,
		lipgloss.JoinVertical(lipgloss.Center, title, "", modal),
	)
}

func (m signalModel) renderAttachmentPrompt() string {
	title := titleStyle.Render(" 📎 Attach File ")
	
	modalStyle := lipgloss.NewStyle().
		Border(lipgloss.RoundedBorder()).
		BorderForeground(lipgloss.Color(catppuccinTeal)).
		BorderBackground(lipgloss.Color(catppuccinBase)).
		Background(lipgloss.Color(catppuccinMantle)).
		Padding(2, 4).
		Width(60).
		Align(lipgloss.Center)
	
	fieldStyle := lipgloss.NewStyle().
		Background(lipgloss.Color(catppuccinSurface1)).
		Foreground(lipgloss.Color(catppuccinMauve)).
		Padding(0, 1).
		Width(50).
		Bold(true)
	
	labelStyle := lipgloss.NewStyle().
		Foreground(lipgloss.Color(catppuccinSubtext1)).
		Bold(true)
	
	pathLabel := labelStyle.Render("File path:")
	pathValue := m.attachmentPath
	if pathValue == "" {
		pathValue = "..."
	}
	pathField := fieldStyle.Render(pathValue + "▏")
	
	content := lipgloss.JoinVertical(
		lipgloss.Left,
		pathLabel,
		pathField,
		"",
		helpStyle.Render("Enter: send | Esc: cancel"),
	)
	
	modal := modalStyle.Render(content)
	
	return lipgloss.Place(
		m.width,
		m.height,
		lipgloss.Center,
		lipgloss.Center,
		lipgloss.JoinVertical(lipgloss.Center, title, "", modal),
	)
}

func (m signalModel) renderAIPrompt() string {
	title := titleStyle.Render(" 🤖 AI Agent Prompt ")

	modalStyle := lipgloss.NewStyle().
		Border(lipgloss.RoundedBorder()).
		BorderForeground(lipgloss.Color(catppuccinGreen)).
		BorderBackground(lipgloss.Color(catppuccinBase)).
		Background(lipgloss.Color(catppuccinMantle)).
		Padding(2, 4).
		Width(70).
		Align(lipgloss.Center)

	input := inputStyle.Render(m.aiInput.View())

	content := lipgloss.JoinVertical(
		lipgloss.Left,
		lipgloss.NewStyle().Foreground(lipgloss.Color(catppuccinSubtext0)).Render("Enter prompt for AI Agent (responds to self):"),
		"",
		input,
		"",
		helpStyle.Render("Enter: send | Esc: cancel"),
	)

	modal := modalStyle.Render(content)

	return lipgloss.Place(
		m.width,
		m.height,
		lipgloss.Center,
		lipgloss.Center,
		lipgloss.JoinVertical(lipgloss.Center, title, "", modal),
	)
}

func (m signalModel) renderAccountsModal() string {
	title := titleStyle.Render(" 📱 Select Account ")
	
	modalStyle := lipgloss.NewStyle().
		Border(lipgloss.RoundedBorder()).
		BorderForeground(lipgloss.Color(catppuccinMauve)).
		BorderBackground(lipgloss.Color(catppuccinBase)).
		Background(lipgloss.Color(catppuccinMantle)).
		Padding(2, 4).
		Width(60).
		Align(lipgloss.Center)
	
	var items []string
	for i, account := range m.availableAccounts {
		prefix := "  "
		if i == m.selectedAccountIdx {
			prefix = "▸ "
		}
		
		current := ""
		if m.currentAccount == account {
			current = " (current)"
		}
		
		style := lipgloss.NewStyle().Foreground(lipgloss.Color(catppuccinText))
		if i == m.selectedAccountIdx {
			style = style.Foreground(lipgloss.Color(catppuccinMauve)).Bold(true)
		}
		
		items = append(items, prefix+style.Render(account+current))
	}
	
	content := lipgloss.JoinVertical(
		lipgloss.Left,
		strings.Join(items, "\n"),
		"",
		helpStyle.Render("↑/↓: Select | Enter: Switch | Esc: Cancel"),
	)
	
	modal := modalStyle.Render(content)
	
	return lipgloss.Place(
		m.width,
		m.height,
		lipgloss.Center,
		lipgloss.Center,
		lipgloss.JoinVertical(lipgloss.Center, title, "", modal),
	)
}

func (m signalModel) renderLinkModal() string {
	title := titleStyle.Render(" 📱 Link Signal Device ")
	
	modalStyle := lipgloss.NewStyle().
		Border(lipgloss.RoundedBorder()).
		BorderForeground(lipgloss.Color(catppuccinMauve)).
		BorderBackground(lipgloss.Color(catppuccinBase)).
		Background(lipgloss.Color(catppuccinMantle)).
		Padding(2, 4).
		Width(80).
		Align(lipgloss.Center)
	
	statusTextStyle := lipgloss.NewStyle().
		Foreground(lipgloss.Color(catppuccinSubtext1)).
		Italic(true).
		Align(lipgloss.Center)
	
	content := ""
	if m.linkQR != "" {
		content = lipgloss.JoinVertical(
			lipgloss.Center,
			m.linkQR,
			"",
			statusTextStyle.Render(m.linkStatus),
			"",
			helpStyle.Render("F: Finish link | Esc: Cancel"),
		)
	} else {
		content = lipgloss.JoinVertical(
			lipgloss.Center,
			statusTextStyle.Render(m.linkStatus),
			"",
			helpStyle.Render("Esc: Cancel"),
		)
	}
	
	modal := modalStyle.Render(content)
	
	return lipgloss.Place(
		m.width,
		m.height,
		lipgloss.Center,
		lipgloss.Center,
		lipgloss.JoinVertical(lipgloss.Center, title, "", modal),
	)
}
