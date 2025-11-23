package main

import (
	"bytes"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
)

type SignalClient struct {
	BaseURL    string
	HTTPClient *http.Client
}

func NewSignalClient(baseURL string) *SignalClient {
	if baseURL == "" {
		baseURL = DefaultAPIURL
	}

	return &SignalClient{
		BaseURL: baseURL,
		HTTPClient: &http.Client{
			Timeout: RequestTimeout,
		},
	}
}

func (c *SignalClient) GetStatus() (*StatusResponse, error) {
	resp, err := c.HTTPClient.Get(c.BaseURL + "/api/status")
	if err != nil {
		return nil, fmt.Errorf("failed to get status: %w", err)
	}
	defer resp.Body.Close()

	if resp.StatusCode != http.StatusOK {
		body, _ := io.ReadAll(resp.Body)
		return nil, fmt.Errorf("status request failed: %s - %s", resp.Status, string(body))
	}

	var status StatusResponse
	if err := json.NewDecoder(resp.Body).Decode(&status); err != nil {
		return nil, fmt.Errorf("failed to decode status: %w", err)
	}

	return &status, nil
}

func (c *SignalClient) SendMessage(recipient, message string) error {
	if recipient == "" {
		return fmt.Errorf("recipient cannot be empty")
	}
	if message == "" {
		return fmt.Errorf("message cannot be empty")
	}
	return c.SendMessageWithAttachments(recipient, message, nil)
}

func (c *SignalClient) SendMessageWithAttachments(recipient, message string, attachments []string) error {
	reqBody := SendMessageRequest{
		Recipient:   recipient,
		Message:     message,
		Attachments: attachments,
	}

	jsonData, err := json.Marshal(reqBody)
	if err != nil {
		return fmt.Errorf("failed to marshal request: %w", err)
	}

	resp, err := c.HTTPClient.Post(
		c.BaseURL+"/api/messages/send",
		"application/json",
		bytes.NewBuffer(jsonData),
	)
	if err != nil {
		return fmt.Errorf("failed to send message: %w", err)
	}
	defer resp.Body.Close()

	var msgResp MessageResponse
	if err := json.NewDecoder(resp.Body).Decode(&msgResp); err != nil {
		return fmt.Errorf("failed to decode response: %w", err)
	}

	if !msgResp.Success {
		return fmt.Errorf("server error: %s", msgResp.Error)
	}

	return nil
}

func (c *SignalClient) SendReaction(envelopeNumber int64, emoji string) error {
	if envelopeNumber <= 0 {
		return fmt.Errorf("invalid envelope number: must be positive")
	}
	if emoji == "" {
		return fmt.Errorf("emoji cannot be empty")
	}

	reqBody := SendReactionRequest{
		EnvelopeNumber: envelopeNumber,
		Emoji:          emoji,
	}

	jsonData, err := json.Marshal(reqBody)
	if err != nil {
		return fmt.Errorf("failed to marshal request: %w", err)
	}

	resp, err := c.HTTPClient.Post(
		c.BaseURL+"/api/reactions/send",
		"application/json",
		bytes.NewBuffer(jsonData),
	)
	if err != nil {
		return fmt.Errorf("failed to send reaction: %w", err)
	}
	defer resp.Body.Close()

	var msgResp MessageResponse
	if err := json.NewDecoder(resp.Body).Decode(&msgResp); err != nil {
		return fmt.Errorf("failed to decode response: %w", err)
	}

	if !msgResp.Success {
		return fmt.Errorf("server error: %s", msgResp.Error)
	}

	return nil
}

func (c *SignalClient) DeleteMessage(envelopeNumber int64) error {
	url := fmt.Sprintf("%s/api/messages/%d", c.BaseURL, envelopeNumber)

	req, err := http.NewRequest(http.MethodDelete, url, nil)
	if err != nil {
		return fmt.Errorf("failed to create request: %w", err)
	}

	resp, err := c.HTTPClient.Do(req)
	if err != nil {
		return fmt.Errorf("failed to delete message: %w", err)
	}
	defer resp.Body.Close()

	var msgResp MessageResponse
	if err := json.NewDecoder(resp.Body).Decode(&msgResp); err != nil {
		return fmt.Errorf("failed to decode response: %w", err)
	}

	if !msgResp.Success {
		return fmt.Errorf("server error: %s", msgResp.Error)
	}

	return nil
}

func (c *SignalClient) GetHistory(user string, count int) ([]MessageHistoryItem, error) {
	url := fmt.Sprintf("%s/api/messages/history?user=%s&count=%d", c.BaseURL, user, count)

	resp, err := c.HTTPClient.Get(url)
	if err != nil {
		return nil, fmt.Errorf("failed to get history: %w", err)
	}
	defer resp.Body.Close()

	if resp.StatusCode != http.StatusOK {
		body, _ := io.ReadAll(resp.Body)
		return nil, fmt.Errorf("history request failed: %s - %s", resp.Status, string(body))
	}

	var history []MessageHistoryItem
	if err := json.NewDecoder(resp.Body).Decode(&history); err != nil {
		return nil, fmt.Errorf("failed to decode history: %w", err)
	}

	return history, nil
}

func (c *SignalClient) GetEnvelopes(count int) ([]EnvelopeItem, error) {
	url := fmt.Sprintf("%s/api/envelopes?count=%d", c.BaseURL, count)

	resp, err := c.HTTPClient.Get(url)
	if err != nil {
		return nil, fmt.Errorf("failed to get envelopes: %w", err)
	}
	defer resp.Body.Close()

	if resp.StatusCode != http.StatusOK {
		body, _ := io.ReadAll(resp.Body)
		return nil, fmt.Errorf("envelopes request failed: %s - %s", resp.Status, string(body))
	}

	var envelopes []EnvelopeItem
	if err := json.NewDecoder(resp.Body).Decode(&envelopes); err != nil {
		return nil, fmt.Errorf("failed to decode envelopes: %w", err)
	}

	return envelopes, nil
}

func (c *SignalClient) IsConnected() bool {
	status, err := c.GetStatus()
	if err != nil {
		return false
	}
	return status.Connected
}

func (c *SignalClient) LinkStart() (*LinkStartResponse, error) {
	resp, err := c.HTTPClient.Post(c.BaseURL+"/api/link/start", "application/json", bytes.NewBuffer([]byte("{}")))
	if err != nil {
		return nil, fmt.Errorf("failed to start link: %w", err)
	}
	defer resp.Body.Close()

	if resp.StatusCode != http.StatusOK {
		body, _ := io.ReadAll(resp.Body)
		return nil, fmt.Errorf("link start failed: %s - %s", resp.Status, string(body))
	}

	var result LinkStartResponse
	if err := json.NewDecoder(resp.Body).Decode(&result); err != nil {
		return nil, fmt.Errorf("failed to decode link response: %w", err)
	}

	return &result, nil
}

func (c *SignalClient) LinkFinish(deviceName string) error {
	reqBody := LinkFinishRequest{DeviceName: deviceName}
	jsonData, err := json.Marshal(reqBody)
	if err != nil {
		return fmt.Errorf("failed to marshal request: %w", err)
	}

	resp, err := c.HTTPClient.Post(c.BaseURL+"/api/link/finish", "application/json", bytes.NewBuffer(jsonData))
	if err != nil {
		return fmt.Errorf("failed to finish link: %w", err)
	}
	defer resp.Body.Close()

	var msgResp MessageResponse
	if err := json.NewDecoder(resp.Body).Decode(&msgResp); err != nil {
		return fmt.Errorf("failed to decode response: %w", err)
	}

	if !msgResp.Success {
		return fmt.Errorf("server error: %s", msgResp.Error)
	}

	return nil
}

func (c *SignalClient) LinkCancel() error {
	resp, err := c.HTTPClient.Post(c.BaseURL+"/api/link/cancel", "application/json", bytes.NewBuffer([]byte("{}")))
	if err != nil {
		return fmt.Errorf("failed to cancel link: %w", err)
	}
	defer resp.Body.Close()

	return nil
}

func (c *SignalClient) UpdateProfile(req ProfileUpdateRequest) error {
	jsonData, err := json.Marshal(req)
	if err != nil {
		return fmt.Errorf("failed to marshal request: %w", err)
	}

	httpReq, err := http.NewRequest(http.MethodPut, c.BaseURL+"/api/profile", bytes.NewBuffer(jsonData))
	if err != nil {
		return fmt.Errorf("failed to create request: %w", err)
	}
	httpReq.Header.Set("Content-Type", "application/json")

	resp, err := c.HTTPClient.Do(httpReq)
	if err != nil {
		return fmt.Errorf("failed to update profile: %w", err)
	}
	defer resp.Body.Close()

	var msgResp MessageResponse
	if err := json.NewDecoder(resp.Body).Decode(&msgResp); err != nil {
		return fmt.Errorf("failed to decode response: %w", err)
	}

	if !msgResp.Success {
		return fmt.Errorf("server error: %s", msgResp.Error)
	}

	return nil
}

func (c *SignalClient) GetSyncs() ([]SyncEvent, error) {
	resp, err := c.HTTPClient.Get(c.BaseURL + "/api/syncs")
	if err != nil {
		return nil, fmt.Errorf("failed to get syncs: %w", err)
	}
	defer resp.Body.Close()

	if resp.StatusCode != http.StatusOK {
		body, _ := io.ReadAll(resp.Body)
		return nil, fmt.Errorf("syncs request failed: %s - %s", resp.Status, string(body))
	}

	var syncs []SyncEvent
	if err := json.NewDecoder(resp.Body).Decode(&syncs); err != nil {
		return nil, fmt.Errorf("failed to decode syncs: %w", err)
	}

	return syncs, nil
}

func (c *SignalClient) GetAccounts() (*AccountsResponse, error) {
	resp, err := c.HTTPClient.Get(c.BaseURL + "/api/accounts")
	if err != nil {
		return nil, fmt.Errorf("failed to get accounts: %w", err)
	}
	defer resp.Body.Close()

	if resp.StatusCode != http.StatusOK {
		body, _ := io.ReadAll(resp.Body)
		return nil, fmt.Errorf("accounts request failed: %s - %s", resp.Status, string(body))
	}

	var accounts AccountsResponse
	if err := json.NewDecoder(resp.Body).Decode(&accounts); err != nil {
		return nil, fmt.Errorf("failed to decode accounts: %w", err)
	}

	return &accounts, nil
}

func (c *SignalClient) SwitchAccount(account string) error {
	reqBody := SwitchAccountRequest{Account: account}
	jsonData, err := json.Marshal(reqBody)
	if err != nil {
		return fmt.Errorf("failed to marshal request: %w", err)
	}

	resp, err := c.HTTPClient.Post(c.BaseURL+"/api/accounts/switch", "application/json", bytes.NewBuffer(jsonData))
	if err != nil {
		return fmt.Errorf("failed to switch account: %w", err)
	}
	defer resp.Body.Close()

	var msgResp MessageResponse
	if err := json.NewDecoder(resp.Body).Decode(&msgResp); err != nil {
		return fmt.Errorf("failed to decode response: %w", err)
	}

	if !msgResp.Success {
		return fmt.Errorf("server error: %s", msgResp.Error)
	}

	return nil
}

func (c *SignalClient) AskAI(prompt, account string) error {
	reqBody := AskAIRequest{
		Prompt:  prompt,
		Account: account,
	}

	jsonData, err := json.Marshal(reqBody)
	if err != nil {
		return fmt.Errorf("failed to marshal request: %w", err)
	}

	resp, err := c.HTTPClient.Post(
		c.BaseURL+"/api/ai/ask",
		"application/json",
		bytes.NewBuffer(jsonData),
	)
	if err != nil {
		return fmt.Errorf("failed to send AI request: %w", err)
	}
	defer resp.Body.Close()

	var msgResp MessageResponse
	if err := json.NewDecoder(resp.Body).Decode(&msgResp); err != nil {
		return fmt.Errorf("failed to decode response: %w", err)
	}

	if !msgResp.Success {
		return fmt.Errorf("server error: %s", msgResp.Error)
	}

	return nil
}

func (c *SignalClient) MarkMessagesViewed(recipient string) error {
	reqBody := MarkViewedRequest{Recipient: recipient}
	jsonData, err := json.Marshal(reqBody)
	if err != nil {
		return fmt.Errorf("failed to marshal request: %w", err)
	}

	resp, err := c.HTTPClient.Post(
		c.BaseURL+"/api/receipts/send-read",
		"application/json",
		bytes.NewBuffer(jsonData),
	)
	if err != nil {
		return fmt.Errorf("failed to send read receipt: %w", err)
	}
	defer resp.Body.Close()

	var msgResp MessageResponse
	if err := json.NewDecoder(resp.Body).Decode(&msgResp); err != nil {
		return fmt.Errorf("failed to decode response: %w", err)
	}

	if !msgResp.Success {
		return fmt.Errorf("server error: %s", msgResp.Error)
	}

	return nil
}

func (c *SignalClient) SendViewedReceiptViaSecondary(recipient string) error {
	reqBody := MarkViewedRequest{Recipient: recipient}
	jsonData, err := json.Marshal(reqBody)
	if err != nil {
		return fmt.Errorf("failed to marshal request: %w", err)
	}

	resp, err := c.HTTPClient.Post(
		c.BaseURL+"/api/messages/send-viewed-via-secondary",
		"application/json",
		bytes.NewBuffer(jsonData),
	)
	if err != nil {
		return fmt.Errorf("failed to send viewed receipt via secondary: %w", err)
	}
	defer resp.Body.Close()

	var msgResp MessageResponse
	if err := json.NewDecoder(resp.Body).Decode(&msgResp); err != nil {
		return fmt.Errorf("failed to decode response: %w", err)
	}

	if !msgResp.Success {
		return fmt.Errorf("server error: %s", msgResp.Error)
	}

	return nil
}
