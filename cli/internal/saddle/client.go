package saddle

import (
	"bytes"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"time"
)

const maxResponseBytes = 4 * 1024 * 1024

type Client struct {
	baseURL string
	token   string
	http    *http.Client
}

func NewClient(session Session, timeout time.Duration) *Client {
	return &Client{
		baseURL: fmt.Sprintf("http://%s:%d", session.Host, session.Port),
		token:   session.Token,
		http:    &http.Client{Timeout: timeout},
	}
}

func (c *Client) Do(method, path string, body []byte) (int, []byte, error) {
	var bodyReader io.Reader
	if body != nil {
		bodyReader = bytes.NewReader(body)
	}
	req, err := http.NewRequest(method, c.baseURL+path, bodyReader)
	if err != nil {
		return 0, nil, err
	}
	req.Header.Set("Authorization", "Bearer "+c.token)
	if body != nil {
		req.Header.Set("Content-Type", "application/json")
	}

	resp, err := c.http.Do(req)
	if err != nil {
		return 0, nil, err
	}
	defer resp.Body.Close()

	limited := io.LimitReader(resp.Body, maxResponseBytes+1)
	raw, err := io.ReadAll(limited)
	if err != nil {
		return resp.StatusCode, nil, err
	}
	if len(raw) > maxResponseBytes {
		return resp.StatusCode, nil, fmt.Errorf("response exceeds %d byte limit", maxResponseBytes)
	}
	if !json.Valid(raw) {
		return resp.StatusCode, nil, fmt.Errorf("bridge returned non-JSON response (HTTP %d)", resp.StatusCode)
	}
	return resp.StatusCode, bytes.TrimSpace(raw), nil
}
