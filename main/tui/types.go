package main

import "time"

// API Configuration
const (
	DefaultAPIURL  = "http://localhost:8080"
	RequestTimeout = 10 * time.Second
)

// Request Types
type SendMessageRequest struct {
	Recipient   string   `json:"recipient"`
	Message     string   `json:"message"`
	Attachments []string `json:"attachments,omitempty"`
}

type SendReactionRequest struct {
	EnvelopeNumber int64  `json:"envelopeNumber"`
	Emoji          string `json:"emoji"`
}

type ProfileUpdateRequest struct {
	Name         *string `json:"name,omitempty"`
	About        *string `json:"about,omitempty"`
	AvatarBase64 *string `json:"avatarBase64,omitempty"`
}

type SwitchAccountRequest struct {
	Account string `json:"account"`
}

type AskAIRequest struct {
	Prompt  string `json:"prompt"`
	Account string `json:"account"`
}

type LinkFinishRequest struct {
	DeviceName string `json:"deviceName"`
}

type MarkViewedRequest struct {
	Recipient string `json:"recipient"`
}

// Response Types
type MessageResponse struct {
	Success bool   `json:"success"`
	Message string `json:"message,omitempty"`
	Error   string `json:"error,omitempty"`
}

type StatusResponse struct {
	Connected      bool   `json:"connected"`
	Account        string `json:"account"`
	UnreadCount    int    `json:"unreadCount"`
	TotalEnvelopes int64  `json:"totalEnvelopes"`
}

type LinkStartResponse struct {
	LinkUri   string `json:"linkUri"`
	ExpiresIn int64  `json:"expiresIn"`
}

type AccountsResponse struct {
	Accounts []string `json:"accounts"`
	Current  string   `json:"current"`
}

// Data Types
type MessageHistoryItem struct {
	Timestamp int64  `json:"timestamp"`
	Text      string `json:"text"`
	Sender    string `json:"sender"`
	IsSent    bool   `json:"isSent"`
}

type EnvelopeItem struct {
	Number      int64   `json:"number"`
	Sender      string  `json:"sender"`
	Preview     string  `json:"preview"`
	Timestamp   int64   `json:"timestamp"`
	IsSentByBot bool    `json:"isSentByBot"`
	CanReact    bool    `json:"canReact"`
	Destination *string `json:"destination"`
	MessageType string  `json:"messageType"`
	Account     string  `json:"account"`
	Status      string  `json:"status"` // "SENT", "DELIVERED", "READ"
}

type TypingEvent struct {
	Sender    string `json:"sender"`
	IsTyping  bool   `json:"isTyping"`
	Timestamp int64  `json:"timestamp"`
	Account   string `json:"account"`
}

type ReceiptEvent struct {
	MessageTimestamp int64  `json:"messageTimestamp"`
	Sender           string `json:"sender"`
	Type             string `json:"type"` // "delivery", "read", "viewed"
	Timestamp        int64  `json:"timestamp"`
	Account          string `json:"account"`
}

type ResetEvent struct {
	Reason    string `json:"reason"`
	Timestamp int64  `json:"timestamp"`
}

type SyncEvent struct {
	Chat      string `json:"chat"`
	Timestamp int64  `json:"timestamp"`
	EventType string `json:"eventType"`
}

// Contact represents a conversation in the UI
type Contact struct {
	name          string
	lastMessage   string
	unreadCount   int
	lastMessageAt time.Time
}

func (c Contact) FilterValue() string { return c.name }
func (c Contact) Title() string       { return c.name }
func (c Contact) Description() string {
	unread := ""
	if c.unreadCount > 0 {
		unread = unreadBadgeStyle.Render(" (", string(rune(c.unreadCount+'0')), ")")
	}
	return c.lastMessage + unread
}
