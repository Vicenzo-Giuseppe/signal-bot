package main

import "github.com/charmbracelet/lipgloss"

// Catppuccin Mocha Colors
const (
	catppuccinRosewater = "#f5e0dc"
	catppuccinFlamingo  = "#f2cdcf"
	catppuccinPink      = "#f5c2e7"
	catppuccinMauve     = "#cba6f7"
	catppuccinRed       = "#f38ba8"
	catppuccinMaroon    = "#eba0ac"
	catppuccinPeach     = "#fab387"
	catppuccinYellow    = "#f9e2af"
	catppuccinGreen     = "#a6e3a1"
	catppuccinTeal      = "#94e2d5"
	catppuccinSky       = "#89dceb"
	catppuccinSapphire  = "#74c7ec"
	catppuccinBlue      = "#89b4fa"
	catppuccinLavender  = "#b7bdf8"
	catppuccinText      = "#cdd6f4"
	catppuccinSubtext1  = "#bac2de"
	catppuccinSubtext0  = "#a6adc8"
	catppuccinOverlay2  = "#9399b2"
	catppuccinOverlay1  = "#7f849c"
	catppuccinOverlay0  = "#6c7086"
	catppuccinSurface2  = "#585b70"
	catppuccinSurface1  = "#45475a"
	catppuccinSurface0  = "#313244"
	catppuccinBase      = "#1e1e2e"
	catppuccinMantle    = "#181825"
	catppuccinCrust     = "#11111b"
)

var (
	appStyle = lipgloss.NewStyle().
			Padding(1, 2).
			Background(lipgloss.Color(catppuccinBase))

	titleStyle = lipgloss.NewStyle().
			Foreground(lipgloss.Color(catppuccinCrust)).
			Background(lipgloss.Color(catppuccinMauve)).
			Padding(0, 2).
			Bold(true)

	contactListStyle = lipgloss.NewStyle().
				Border(lipgloss.RoundedBorder()).
				BorderForeground(lipgloss.Color(catppuccinMauve)).
				BorderBackground(lipgloss.Color(catppuccinBase)).
				Background(lipgloss.Color(catppuccinMantle)).
				Padding(0, 1)

	chatPanelStyle = lipgloss.NewStyle().
			Border(lipgloss.RoundedBorder()).
			BorderForeground(lipgloss.Color(catppuccinBlue)).
			BorderBackground(lipgloss.Color(catppuccinBase)).
			Background(lipgloss.Color(catppuccinMantle)).
			Padding(0, 1)

	sentMessageStyle = lipgloss.NewStyle().
				Foreground(lipgloss.Color(catppuccinBase)).
				Background(lipgloss.Color(catppuccinMauve)).
				Padding(0, 1).
				MarginRight(1).
				MarginBottom(0).
				MarginTop(0).
				Align(lipgloss.Right).
				Bold(false)

	receivedMessageStyle = lipgloss.NewStyle().
				Foreground(lipgloss.Color(catppuccinText)).
				Background(lipgloss.Color(catppuccinSurface0)).
				Padding(0, 1).
				MarginLeft(1).
				MarginBottom(0).
				MarginTop(0).
				Align(lipgloss.Left)
				
	typingBubbleStyle = lipgloss.NewStyle().
				Foreground(lipgloss.Color(catppuccinOverlay1)).
				Background(lipgloss.Color(catppuccinSurface0)).
				Padding(1, 3).
				MarginLeft(1).
				MarginBottom(0).
				MarginTop(0).
				Align(lipgloss.Left).
				Border(lipgloss.RoundedBorder()).
				BorderForeground(lipgloss.Color(catppuccinMauve))

	timestampStyle = lipgloss.NewStyle().
			Foreground(lipgloss.Color(catppuccinOverlay0)).
			Background(lipgloss.Color(catppuccinMantle)).
			Faint(true).
			Italic(true)

	statusStyle = lipgloss.NewStyle().
			Foreground(lipgloss.Color(catppuccinGreen)).
			Background(lipgloss.Color(catppuccinMantle)).
			Bold(true)

	inputStyle = lipgloss.NewStyle().
			Border(lipgloss.RoundedBorder()).
			BorderForeground(lipgloss.Color(catppuccinTeal)).
			BorderBackground(lipgloss.Color(catppuccinBase)).
			Background(lipgloss.Color(catppuccinSurface0)).
			Foreground(lipgloss.Color(catppuccinText)).
			Padding(0, 1)

	helpStyle = lipgloss.NewStyle().
			Foreground(lipgloss.Color(catppuccinSubtext0)).
			Background(lipgloss.Color(catppuccinBase))

	errorStyle = lipgloss.NewStyle().
			Foreground(lipgloss.Color(catppuccinRed)).
			Bold(true)

	successStyle = lipgloss.NewStyle().
			Foreground(lipgloss.Color(catppuccinGreen)).
			Bold(true)

	syncIconStyle = lipgloss.NewStyle().
			Foreground(lipgloss.Color(catppuccinLavender)).
			Bold(true)

	senderNameStyle = lipgloss.NewStyle().
			Foreground(lipgloss.Color(catppuccinSapphire)).
			Background(lipgloss.Color(catppuccinSurface0)).
			Padding(0, 1).
			Bold(true)

	unreadBadgeStyle = lipgloss.NewStyle().
				Foreground(lipgloss.Color(catppuccinPink)).
				Bold(true)
)

func renderStatusIcon(status string) string {
	switch status {
	case "READ":
		return lipgloss.NewStyle().Foreground(lipgloss.Color(catppuccinGreen)).Render(" ✓✓")
	case "DELIVERED":
		return lipgloss.NewStyle().Foreground(lipgloss.Color(catppuccinOverlay0)).Render(" ✓✓")
	default: // SENT
		return lipgloss.NewStyle().Foreground(lipgloss.Color(catppuccinOverlay0)).Render(" ✓")
	}
}
