package main

import (
	"bufio"
	"context"
	"encoding/json"
	"io"
	"net/http"
	"strings"
	"sync"
	"sync/atomic"
)

type ServerEvent struct {
	ID   string          `json:"-"`
	Type string          `json:"-"`
	Data json.RawMessage `json:"-"`
}

type EventStream struct {
	resp   *http.Response
	r      *bufio.Reader
	ctx    context.Context
	readMu sync.Mutex
	closed int32 // atomic: 0 = open, 1 = closed
}

func (c *SignalClient) OpenEventStream(ctx context.Context) (*EventStream, error) {
	req, err := http.NewRequestWithContext(ctx, "GET", c.BaseURL+"/api/events", nil)
	if err != nil {
		return nil, err
	}

	req.Header.Set("Accept", "text/event-stream")
	req.Header.Set("Cache-Control", "no-cache")
	req.Header.Set("Connection", "keep-alive")

	sseClient := &http.Client{
		Timeout: 0, // No timeout for SSE streams
	}

	resp, err := sseClient.Do(req)
	if err != nil {
		return nil, err
	}

	if resp.StatusCode != http.StatusOK {
		body, _ := io.ReadAll(resp.Body)
		resp.Body.Close()
		return nil, &http.ProtocolError{ErrorString: string(body)}
	}

	return &EventStream{
		resp: resp,
		r:    bufio.NewReader(resp.Body),
		ctx:  ctx,
	}, nil
}

func (s *EventStream) ReadOne() (ServerEvent, error) {
	var ev ServerEvent

	if atomic.LoadInt32(&s.closed) == 1 {
		return ev, io.EOF
	}

	s.readMu.Lock()
	defer s.readMu.Unlock()

	if atomic.LoadInt32(&s.closed) == 1 {
		return ev, io.EOF
	}

	var eventType, data string

	for {
		select {
		case <-s.ctx.Done():
			return ev, s.ctx.Err()
		default:
		}

		line, err := s.r.ReadString('\n')
		if err != nil {
			return ev, err
		}

		line = strings.TrimRight(line, "\r\n")

		if line == "" {
			if data != "" && eventType != "" {
				ev.Type = eventType
				ev.Data = json.RawMessage(data)
				return ev, nil
			}
			eventType, data = "", ""
			continue
		}

		if !strings.HasPrefix(line, "id: ") &&
			!strings.HasPrefix(line, "event: ") &&
			!strings.HasPrefix(line, "data: ") &&
			!strings.HasPrefix(line, ":") {
			continue
		}

		if strings.HasPrefix(line, "id: ") {
			ev.ID = strings.TrimPrefix(line, "id: ")
		} else if strings.HasPrefix(line, "event: ") {
			eventType = strings.TrimPrefix(line, "event: ")
		} else if strings.HasPrefix(line, "data: ") {
			dataLine := strings.TrimPrefix(line, "data: ")
			if data == "" {
				data = dataLine
			} else {
				data += "\n" + dataLine
			}
		}
	}
}

func (s *EventStream) Close() error {
	if atomic.SwapInt32(&s.closed, 1) == 1 {
		return nil
	}

	if s.resp != nil && s.resp.Body != nil {
		return s.resp.Body.Close()
	}
	return nil
}
