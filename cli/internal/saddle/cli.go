package saddle

import (
	"bytes"
	"encoding/json"
	"errors"
	"flag"
	"fmt"
	"io"
	"net/http"
	"strings"
	"syscall"
	"time"
)

const (
	ExitOK         = 0
	ExitToolError  = 1
	ExitUsageError = 2
	ExitConnError  = 3
)

type errorEnvelope struct {
	OK    bool        `json:"ok"`
	Error errorDetail `json:"error"`
}

type errorDetail struct {
	Code    string `json:"code"`
	Message string `json:"message"`
}

func Run(args []string, out io.Writer, getenv func(string) string, getwd func() (string, error)) int {
	fs := flag.NewFlagSet("saddle", flag.ContinueOnError)
	fs.SetOutput(io.Discard)
	sessionFlag := fs.String("session", "", "path to session.json")
	clientFlag := fs.Bool("client", false, "target the client bridge (.saddle/client-session.json)")
	timeoutFlag := fs.Duration("timeout", 15*time.Second, "HTTP request timeout")

	if err := fs.Parse(args); err != nil {
		return writeError(out, ExitUsageError, "invalid_args", err.Error())
	}
	if *timeoutFlag <= 0 {
		return writeError(out, ExitUsageError, "invalid_args", "timeout must be positive")
	}

	rest := fs.Args()
	if len(rest) == 0 {
		return writeError(out, ExitUsageError, "missing_command", "usage: saddle [--client] [--session path] [--timeout 15s] <status|tools|call|wait|subset>")
	}

	cmd := rest[0]
	cmdArgs := rest[1:]

	switch cmd {
	case "status":
		if len(cmdArgs) != 0 {
			return writeError(out, ExitUsageError, "invalid_args", "status takes no arguments")
		}
		return callBridge(out, *sessionFlag, *clientFlag, *timeoutFlag, getenv, getwd, http.MethodGet, "/health", nil)
	case "tools":
		if len(cmdArgs) != 0 {
			return writeError(out, ExitUsageError, "invalid_args", "tools takes no arguments")
		}
		return callBridge(out, *sessionFlag, *clientFlag, *timeoutFlag, getenv, getwd, http.MethodGet, "/tools", nil)
	case "call":
		return runCall(out, *sessionFlag, *clientFlag, *timeoutFlag, getenv, getwd, cmdArgs)
	case "wait":
		return runWait(out, *sessionFlag, *clientFlag, *timeoutFlag, getenv, getwd, cmdArgs)
	case "subset":
		return runSubset(out, cmdArgs)
	default:
		return writeError(out, ExitUsageError, "unknown_command", fmt.Sprintf("unknown command %q; expected status, tools, call, wait, or subset", cmd))
	}
}

func runCall(
	out io.Writer,
	sessionFlag string,
	clientTarget bool,
	timeout time.Duration,
	getenv func(string) string,
	getwd func() (string, error),
	args []string,
) int {
	if len(args) == 0 || strings.HasPrefix(args[0], "-") {
		return writeError(out, ExitUsageError, "invalid_args", "usage: saddle call <tool> [--args '{...}']")
	}
	toolName := args[0]

	callFlags := flag.NewFlagSet("call", flag.ContinueOnError)
	callFlags.SetOutput(io.Discard)
	argsJSON := callFlags.String("args", "{}", "JSON object of tool arguments")
	if err := callFlags.Parse(args[1:]); err != nil {
		return writeError(out, ExitUsageError, "invalid_args", err.Error())
	}
	if callFlags.NArg() != 0 {
		return writeError(out, ExitUsageError, "invalid_args", "unexpected extra arguments after tool name")
	}

	trimmed := bytes.TrimSpace([]byte(*argsJSON))
	var parsed map[string]any
	if err := json.Unmarshal(trimmed, &parsed); err != nil || parsed == nil {
		return writeError(out, ExitUsageError, "invalid_args", "--args must be a valid JSON object")
	}

	payload, err := json.Marshal(struct {
		Tool string          `json:"tool"`
		Args json.RawMessage `json:"args"`
	}{
		Tool: toolName,
		Args: json.RawMessage(trimmed),
	})
	if err != nil {
		return writeError(out, ExitUsageError, "invalid_args", err.Error())
	}

	return callBridge(out, sessionFlag, clientTarget, timeout, getenv, getwd, http.MethodPost, "/call", payload)
}

func runWait(
	out io.Writer,
	sessionFlag string,
	clientTarget bool,
	timeout time.Duration,
	getenv func(string) string,
	getwd func() (string, error),
	args []string,
) int {
	if len(args) == 0 || strings.HasPrefix(args[0], "-") {
		return writeError(out, ExitUsageError, "invalid_args", "usage: saddle [--client] [--timeout 30s] wait <ready|stopped> [--interval 250ms]")
	}
	targetState := args[0]
	if targetState != "ready" && targetState != "stopped" {
		return writeError(out, ExitUsageError, "invalid_args", fmt.Sprintf("unknown wait target %q; expected ready or stopped", targetState))
	}

	waitFlags := flag.NewFlagSet("wait", flag.ContinueOnError)
	waitFlags.SetOutput(io.Discard)
	intervalFlag := waitFlags.Duration("interval", 250*time.Millisecond, "poll interval")
	if err := waitFlags.Parse(args[1:]); err != nil {
		return writeError(out, ExitUsageError, "invalid_args", err.Error())
	}
	if waitFlags.NArg() != 0 {
		return writeError(out, ExitUsageError, "invalid_args", "unexpected extra arguments after wait target")
	}
	if *intervalFlag <= 0 {
		return writeError(out, ExitUsageError, "invalid_args", "interval must be positive")
	}

	start := time.Now()
	deadline := start.Add(timeout)
	probeTimeout := 2 * time.Second
	if timeout < probeTimeout {
		probeTimeout = timeout
	}

	for {
		reached := false
		if targetState == "ready" {
			if sessionPath, err := ResolveSessionPathForTarget(sessionFlag, clientTarget, getenv, getwd); err == nil {
				if session, err := LoadSession(sessionPath); err == nil {
					if status, _, err := NewClient(session, probeTimeout).Do(http.MethodGet, "/health", nil); err == nil && status >= 200 && status < 300 {
						reached = true
					}
				}
			}
		} else {
			sessionPath, err := ResolveSessionPathForTarget(sessionFlag, clientTarget, getenv, getwd)
			if err != nil {
				reached = true
			} else if session, err := LoadSession(sessionPath); err != nil {
				reached = true
			} else if status, _, err := NewClient(session, probeTimeout).Do(http.MethodGet, "/health", nil); err != nil || status < 200 || status >= 300 {
				reached = true
			}
		}

		if reached {
			raw, _ := json.Marshal(struct {
				OK       bool   `json:"ok"`
				State    string `json:"state"`
				WaitedMs int64  `json:"waitedMs"`
			}{
				OK:       true,
				State:    targetState,
				WaitedMs: time.Since(start).Milliseconds(),
			})
			fmt.Fprintln(out, string(raw))
			return ExitOK
		}

		if time.Now().After(deadline) {
			return writeError(out, ExitConnError, "wait_timeout", fmt.Sprintf("timed out after %s waiting for bridge to be %s", timeout, targetState))
		}
		sleepDur := *intervalFlag
		if remaining := time.Until(deadline); remaining < sleepDur {
			sleepDur = remaining
		}
		if sleepDur > 0 {
			time.Sleep(sleepDur)
		}
	}
}

func callBridge(
	out io.Writer,
	sessionFlag string,
	clientTarget bool,
	timeout time.Duration,
	getenv func(string) string,
	getwd func() (string, error),
	method string,
	path string,
	body []byte,
) int {
	sessionPath, err := ResolveSessionPathForTarget(sessionFlag, clientTarget, getenv, getwd)
	if err != nil {
		return writeError(out, ExitConnError, "session_not_found", err.Error())
	}
	session, err := LoadSession(sessionPath)
	if err != nil {
		return writeError(out, ExitConnError, "invalid_session", err.Error())
	}

	status, raw, err := NewClient(session, timeout).Do(method, path, body)
	if errors.Is(err, syscall.ECONNREFUSED) {
		return writeError(out, ExitConnError, "connection_error", fmt.Sprintf(
			"no bridge at %s:%d. The session file is probably stale: %s. Start Minecraft with Saddle enabled, or delete the file.",
			session.Host, session.Port, sessionPath))
	}
	if err != nil {
		return writeError(out, ExitConnError, "connection_error", err.Error())
	}

	fmt.Fprintln(out, string(raw))
	if status >= 200 && status < 300 {
		return ExitOK
	}
	if status == http.StatusUnauthorized || status == http.StatusForbidden {
		return ExitConnError
	}
	return ExitToolError
}

func writeError(out io.Writer, exitCode int, code, message string) int {
	raw, _ := json.Marshal(errorEnvelope{
		OK:    false,
		Error: errorDetail{Code: code, Message: message},
	})
	fmt.Fprintln(out, string(raw))
	return exitCode
}
