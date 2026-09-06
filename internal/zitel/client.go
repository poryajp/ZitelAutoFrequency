// Package zitel talks to a Zitel LTE modem's local admin API
// (cgi-bin/http.cgi) to read the current cell/frequency and to lock
// the radio onto a specific EARFCN. It is a Go port of the C#
// ZitelUtilLib client from github.com/Mahdi0024/ZitelAutoFrequency.
package zitel

import (
	"bytes"
	"crypto/md5"
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"math/rand/v2"
	"net/http"
	"strconv"
	"strings"
	"time"
)

// Client is a session-aware client for the Zitel modem's JSON API.
type Client struct {
	address string
	http    *http.Client
}

// NewClient creates a client targeting the modem's http.cgi endpoint,
// e.g. "http://192.168.0.254/cgi-bin/http.cgi".
func NewClient(address string) *Client {
	return &Client{
		address: address,
		http:    &http.Client{Timeout: 15 * time.Second},
	}
}

func (c *Client) do(body any, out any) error {
	payload, err := json.Marshal(body)
	if err != nil {
		return fmt.Errorf("encode request: %w", err)
	}

	req, err := http.NewRequest(http.MethodPost, c.address, bytes.NewReader(payload))
	if err != nil {
		return fmt.Errorf("build request: %w", err)
	}
	req.Header.Set("Content-Type", "application/json")

	resp, err := c.http.Do(req)
	if err != nil {
		return fmt.Errorf("call modem: %w", err)
	}
	defer resp.Body.Close()

	data, err := io.ReadAll(resp.Body)
	if err != nil {
		return fmt.Errorf("read response: %w", err)
	}
	if err := json.Unmarshal(data, out); err != nil {
		return fmt.Errorf("decode response %q: %w", string(data), err)
	}
	return nil
}

func sha256Hex(s string) string {
	sum := sha256.Sum256([]byte(s))
	return hex.EncodeToString(sum[:])
}

func md5Hex(s string) string {
	sum := md5.Sum([]byte(s))
	return hex.EncodeToString(sum[:])
}

// generateSessionID mirrors the original client: a random non-negative
// integer, hashed with SHA-256, used as a throwaway session identifier
// before the modem hands back its own.
func generateSessionID() string {
	n := rand.Int32() & 0x7fffffff
	return sha256Hex(strconv.Itoa(int(n)))
}

func (c *Client) getSalt() (string, error) {
	var resp response
	req := request{Cmd: cmdCreateRandomSalt, Method: "POST", Language: "EN"}
	if err := c.do(req, &resp); err != nil {
		return "", err
	}
	return resp.Message, nil
}

// Login authenticates against the modem and returns the session id to use
// for subsequent calls.
func (c *Client) Login(username, password string) (string, error) {
	sessionID := generateSessionID()

	salt, err := c.getSalt()
	if err != nil {
		return "", fmt.Errorf("get salt: %w", err)
	}

	body := loginRequest{
		request:  request{Cmd: cmdLogin, Method: "POST", SessionID: sessionID, Language: "EN"},
		Username: username,
		Passwd:   sha256Hex(salt + md5Hex(password)),
	}

	var resp response
	if err := c.do(body, &resp); err != nil {
		return "", err
	}
	if !resp.Success {
		return "", errors.New("authentication failed")
	}
	return resp.SessionID, nil
}

// getLTEStatus parses the modem's "key@value$key@value..." status blob.
func (c *Client) getLTEStatus(sessionID string) (map[string]string, error) {
	req := request{Cmd: cmdGetLTEStatus, Method: "POST", SessionID: sessionID, Language: "EN"}
	var resp response
	if err := c.do(req, &resp); err != nil {
		return nil, err
	}

	status := make(map[string]string)
	for _, item := range strings.Split(resp.Message, "$") {
		key, value, ok := strings.Cut(item, "@")
		if !ok {
			continue
		}
		status[key] = value
	}
	return status, nil
}

// GetCurrentCellInfo returns the modem's currently active cell/frequency.
// When no cell is locked, the LOCK_ONE_CELL query omits frequency/cell id,
// so it falls back to GET_LTE_STATUS for those values (same workaround as
// the original client).
func (c *Client) GetCurrentCellInfo(sessionID string) (*CellInfo, error) {
	req := request{Cmd: cmdLockOneCell, Method: "QUERY", SessionID: sessionID, Language: "EN"}
	var resp queryFrequencyResponse
	if err := c.do(req, &resp); err != nil {
		return nil, err
	}

	freqPoint, phyCellID := resp.FreqPoint, resp.PhyCellID
	if resp.LockedStatus == "0" {
		status, err := c.getLTEStatus(sessionID)
		if err != nil {
			return nil, fmt.Errorf("get LTE status: %w", err)
		}
		freqPoint = status["EARFCN/ARFCN"]
		phyCellID = status["Physical CellID"]
	}

	freq, err := strconv.Atoi(freqPoint)
	if err != nil {
		return nil, fmt.Errorf("parse frequency %q: %w", freqPoint, err)
	}
	cellID, err := strconv.Atoi(phyCellID)
	if err != nil {
		return nil, fmt.Errorf("parse cell id %q: %w", phyCellID, err)
	}

	return &CellInfo{
		Frequency: freq,
		CellID:    cellID,
		Locked:    resp.LockedStatus == "1",
	}, nil
}

// SetFrequency locks the radio onto the given EARFCN/cell id pair.
func (c *Client) SetFrequency(frequency, cellID int, sessionID string) (bool, error) {
	body := setFrequencyRequest{
		request:      request{Cmd: cmdLockOneCell, Method: "POST", SessionID: sessionID, Language: "EN"},
		FreqPoint:    frequency,
		PhyCellID:    cellID,
		LockedStatus: 1,
	}
	var resp response
	if err := c.do(body, &resp); err != nil {
		return false, err
	}
	return resp.Success, nil
}
