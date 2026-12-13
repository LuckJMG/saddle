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
		return writeError(out, ExitUsageError, "missing_command", "usage: saddle [--client] [--session path] [--timeout 15s] <status|tools|call>")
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
	default:
		return writeError(out, ExitUsageError, "unknown_command", fmt.Sprintf("unknown command %q; expected status, tools, or call", cmd))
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
