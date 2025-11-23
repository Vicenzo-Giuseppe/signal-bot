package main

import (
	"context"
	"sync"
	"time"

	"github.com/charmbracelet/bubbles/list"
	"github.com/charmbracelet/bubbles/spinner"
	"github.com/charmbracelet/bubbles/textarea"
	"github.com/charmbracelet/bubbles/viewport"
	tea "github.com/charmbracelet/bubbletea"
	"github.com/charmbracelet/lipgloss"
)

type signalModel struct {
	client               *SignalClient
	contacts             list.Model
	envelopes            []EnvelopeItem
	viewport             viewport.Model
	textarea             textarea.Model
	spinner              spinner.Model
	activeContact        int
	currentUser          string
	width                int
	height               int
	ready                bool
	focusOnInput         bool
	connected            bool
	sendingMessage       bool
	statusMessage        string
	lastUpdate           time.Time
	showLogs             bool
	logsContent          string
	syncing              bool
	lastSyncTime         time.Time
	showLinkModal        bool
	linkQR               string
	linkUri              string
	linkStatus           string
	showProfileModal     bool
	profileName          string
	profileAbout         string
	profileAvatar        string
	profileStatus        string
	profileFocusField    int
	showAttachmentPrompt bool
	attachmentPath       string
	showAIPrompt         bool
	aiInput              textarea.Model
	showAccountsModal    bool
	availableAccounts    []string
	currentAccount       string
	selectedAccountIdx   int
	eventStream          *EventStream
	eventCtx             context.Context
	eventCancel          context.CancelFunc
	typingUsers          map[string]time.Time
	typingTimers         map[string]*time.Timer
	mu                   sync.RWMutex
	sseRetryCount        int
	maxSSERetryDelay     time.Duration
}

// Bubble Tea Messages
type statusMsg struct {
	status *StatusResponse
	err    error
}

type envelopesMsg struct {
	envelopes []EnvelopeItem
	err       error
}

type messageSentMsg struct {
	err error
}

type syncsMsg struct {
	syncs []SyncEvent
	err   error
}

type linkStartMsg struct {
	linkUri string
	err     error
}

type linkFinishMsg struct {
	success bool
	err     error
}

type profileUpdateMsg struct {
	success bool
	err     error
}

type accountsMsg struct {
	accounts *AccountsResponse
	err      error
}

type switchAccountMsg struct {
	success bool
	err     error
}

type sseConnectedMsg struct {
	stream *EventStream
}

type sseEventMsg struct {
	event ServerEvent
}

type sseErrMsg struct {
	err error
}

type tickMsg time.Time

type closeLinkModalMsg struct{}

type closeProfileModalMsg struct{}

type linkCancelMsg struct {
	err error
}

func initialSignalModel() signalModel {
	client := NewSignalClient("")

	contacts := []list.Item{}

	delegate := list.NewDefaultDelegate()
	delegate.Styles.SelectedTitle = delegate.Styles.SelectedTitle.
		Foreground(lipgloss.Color(catppuccinBlue)).
		BorderLeftForeground(lipgloss.Color(catppuccinBlue)).
		Background(lipgloss.Color(catppuccinSurface0))
	delegate.Styles.SelectedDesc = delegate.Styles.SelectedDesc.
		Foreground(lipgloss.Color(catppuccinMauve)).
		Background(lipgloss.Color(catppuccinSurface0))
	delegate.Styles.NormalTitle = delegate.Styles.NormalTitle.
		Foreground(lipgloss.Color(catppuccinText))
	delegate.Styles.NormalDesc = delegate.Styles.NormalDesc.
		Foreground(lipgloss.Color(catppuccinSubtext0))

	contactList := list.New(contacts, delegate, 0, 0)
	contactList.Title = "📱 Signal - Connecting..."
	contactList.SetShowStatusBar(false)
	contactList.SetFilteringEnabled(true)

	ta := textarea.New()
	ta.Placeholder = "Type a message... (Enter to send, Esc to quit)"
	ta.Focus()
	ta.Prompt = "┃ "
	ta.CharLimit = 2000
	ta.SetHeight(3)
	ta.ShowLineNumbers = false
	ta.FocusedStyle.CursorLine = lipgloss.NewStyle()
	ta.KeyMap.InsertNewline.SetEnabled(false)

	aiTa := textarea.New()
	aiTa.Placeholder = "Ask AI Agent... (Enter to send, Esc to cancel)"
	aiTa.Prompt = "🤖 "
	aiTa.CharLimit = 1000
	aiTa.SetHeight(3)
	aiTa.ShowLineNumbers = false
	aiTa.FocusedStyle.CursorLine = lipgloss.NewStyle()
	aiTa.KeyMap.InsertNewline.SetEnabled(false)

	vp := viewport.New(0, 0)

	s := spinner.New()
	s.Spinner = spinner.Dot
	s.Style = lipgloss.NewStyle().Foreground(lipgloss.Color("#cba6f7"))

	ctx, cancel := context.WithCancel(context.Background())

	return signalModel{
		client:           client,
		contacts:         contactList,
		textarea:         ta,
		aiInput:          aiTa,
		viewport:         vp,
		spinner:          s,
		activeContact:    0,
		focusOnInput:     true,
		sendingMessage:   false,
		envelopes:        []EnvelopeItem{},
		statusMessage:    "Connecting to Signal bot...",
		eventCtx:         ctx,
		eventCancel:      cancel,
		typingUsers:      make(map[string]time.Time),
		typingTimers:     make(map[string]*time.Timer),
		maxSSERetryDelay: 30 * time.Second,
		sseRetryCount:    0,
	}
}

func (m signalModel) Init() tea.Cmd {
	return tea.Batch(
		textarea.Blink,
		fetchStatus(m.client),
		fetchAccounts(m.client),
		fetchEnvelopes(m.client),
		connectSSE(m.client, m.eventCtx),
		tea.Tick(time.Second, func(t time.Time) tea.Msg {
			return tickMsg(t)
		}),
	)
}
