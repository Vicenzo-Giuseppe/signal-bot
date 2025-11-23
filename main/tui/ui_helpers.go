package main

import (
	"encoding/base64"
	"fmt"
	"os"
	"strings"

	tea "github.com/charmbracelet/bubbletea"
	qrterminal "github.com/mdp/qrterminal/v3"
)

func (m signalModel) startLink() tea.Cmd {
	return func() tea.Msg {
		resp, err := m.client.LinkStart()
		if err != nil {
			return linkStartMsg{err: err}
		}
		return linkStartMsg{linkUri: resp.LinkUri}
	}
}

func (m signalModel) finishLink() tea.Cmd {
	return func() tea.Msg {
		err := m.client.LinkFinish("signal-tui-wezterm")
		if err != nil {
			return linkFinishMsg{success: false, err: err}
		}
		return linkFinishMsg{success: true}
	}
}

func (m signalModel) generateQR(uri string) string {
	var b strings.Builder
	qrterminal.GenerateHalfBlock(uri, qrterminal.L, &b)
	return strings.TrimSpace(b.String())
}

func (m signalModel) updateProfile() tea.Cmd {
	return func() tea.Msg {
		req := ProfileUpdateRequest{}

		if m.profileName != "" {
			req.Name = &m.profileName
		}
		if m.profileAbout != "" {
			req.About = &m.profileAbout
		}
		if m.profileAvatar != "" {
			avatarData, err := os.ReadFile(m.profileAvatar)
			if err == nil {
				avatarBase64 := base64.StdEncoding.EncodeToString(avatarData)
				req.AvatarBase64 = &avatarBase64
			}
		}

		err := m.client.UpdateProfile(req)
		if err != nil {
			return profileUpdateMsg{success: false, err: err}
		}
		return profileUpdateMsg{success: true}
	}
}

func (m signalModel) readLogs() string {
	const logPath = "/tmp/signal-bot.log"
	data, err := os.ReadFile(logPath)
	if err != nil {
		return fmt.Sprintf("Error reading logs: %s\n\nLog file: %s", err.Error(), logPath)
	}

	lines := strings.Split(string(data), "\n")
	if len(lines) > 100 {
		lines = lines[len(lines)-100:]
	}

	return strings.Join(lines, "\n")
}
