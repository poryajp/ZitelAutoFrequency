package zitel

// Command codes used by the Zitel modem's cgi-bin/http.cgi JSON API.
// Only the subset needed for login and frequency locking is defined here;
// see the original ZitelUtilLib.Enums.CommandCodes for the full list.
const (
	cmdGetLTEStatus     = 82
	cmdLockOneCell      = 162
	cmdLogin            = 100
	cmdCreateRandomSalt = 997
)

// request is the common envelope every Zitel API call sends.
type request struct {
	Cmd       int    `json:"cmd"`
	Method    string `json:"method"`
	SessionID string `json:"sessionId"`
	Language  string `json:"language"`
}

type loginRequest struct {
	request
	Username string `json:"username"`
	Passwd   string `json:"passwd"`
}

type setFrequencyRequest struct {
	request
	FreqPoint    int `json:"freqPoint"`
	PhyCellID    int `json:"phyCellId"`
	LockedStatus int `json:"lockedStatus"`
}

// response is the common envelope every Zitel API reply carries.
type response struct {
	Success   bool   `json:"success"`
	Cmd       int    `json:"cmd"`
	Message   string `json:"message"`
	Other     string `json:"other"`
	SessionID string `json:"sessionId"`
}

type queryFrequencyResponse struct {
	response
	LockedStatus string `json:"lockedStatus"`
	FreqPoint    string `json:"freqPoint"`
	PhyCellID    string `json:"phyCellId"`
}

// CellInfo describes the modem's currently selected LTE cell.
type CellInfo struct {
	Frequency int
	CellID    int
	Locked    bool
}
