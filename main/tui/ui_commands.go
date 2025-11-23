package main

import (
	"context"
	"time"

	tea "github.com/charmbracelet/bubbletea"
)

func fetchStatus(client *SignalClient) tea.Cmd {
	return func() tea.Msg {
		status, err := client.GetStatus()
		return statusMsg{status: status, err: err}
	}
}

func fetchAccounts(client *SignalClient) tea.Cmd {
	return func() tea.Msg {
		accounts, err := client.GetAccounts()
		return accountsMsg{accounts: accounts, err: err}
	}
}

func fetchEnvelopes(client *SignalClient) tea.Cmd {
	return func() tea.Msg {
		envelopes, err := client.GetEnvelopes(50)
		return envelopesMsg{envelopes: envelopes, err: err}
	}
}

func sendMessage(client *SignalClient, recipient, message string) tea.Cmd {
	return func() tea.Msg {
		err := client.SendMessage(recipient, message)
		return messageSentMsg{err: err}
	}
}

func markMessagesViewed(client *SignalClient, recipient string) tea.Cmd {
	return func() tea.Msg {
		err := client.MarkMessagesViewed(recipient)
		return messageSentMsg{err: err}
	}
}

func sendViewedReceiptViaSecondary(client *SignalClient, recipient string) tea.Cmd {
	return func() tea.Msg {
		err := client.SendViewedReceiptViaSecondary(recipient)
		return messageSentMsg{err: err}
	}
}

func askAI(client *SignalClient, prompt, account string) tea.Cmd {
	return func() tea.Msg {
		err := client.AskAI(prompt, account)
		return messageSentMsg{err: err}
	}
}

func connectSSE(client *SignalClient, ctx context.Context) tea.Cmd {
	return func() tea.Msg {
		stream, err := client.OpenEventStream(ctx)
		if err != nil {
			return sseErrMsg{err: err}
		}
		return sseConnectedMsg{stream: stream}
	}
}

func waitNextSSEEvent(stream *EventStream) tea.Cmd {
	return func() tea.Msg {
		event, err := stream.ReadOne()
		if err != nil {
			return sseErrMsg{err: err}
		}
		return sseEventMsg{event: event}
	}
}

func cancelLink(client *SignalClient) tea.Cmd {
	return func() tea.Msg {
		err := client.LinkCancel()
		return linkCancelMsg{err: err}
	}
}

func calculateExponentialBackoff(retryCount int, maxDelay time.Duration) time.Duration {
	baseDelay := time.Duration(1<<uint(retryCount)) * time.Second
	if baseDelay > maxDelay {
		baseDelay = maxDelay
	}
	return baseDelay
}
