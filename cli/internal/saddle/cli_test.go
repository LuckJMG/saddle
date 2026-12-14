package saddle

import (
	"bytes"
	"encoding/json"
	"io"
	"net"
	"net/http"
	"net/http/httptest"
	"net/url"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"testing"
	"time"
)

func TestResolveSessionPathPriority(t *testing.T) {
	root := t.TempDir()
	nested := filepath.Join(root, "sub", "dir")
	if err := os.MkdirAll(nested, 0o755); err != nil {
		t.Fatal(err)
	}
	runSession := filepath.Join(root, "run", ".saddle", "session.json")
	if err := os.MkdirAll(filepath.Dir(runSession), 0o755); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(runSession, []byte("{}"), 0o600); err != nil {
		t.Fatal(err)
	}

	got, err := ResolveSessionPathForTarget("", false, func(string) string { return "" }, func() (string, error) { return nested, nil })
	if err != nil || got != runSession {
		t.Fatalf("expected %q, got %q (err=%v)", runSession, got, err)
	}

	got, err = ResolveSessionPathForTarget("", false, func(k string) string {
		if k == "SADDLE_SESSION" {
			return "/from/env.json"
		}
		return ""
	}, func() (string, error) { return nested, nil })
	if err != nil || got != "/from/env.json" {
		t.Fatalf("expected env override, got %q (err=%v)", got, err)
	}

	got, err = ResolveSessionPathForTarget("/from/flag.json", false, func(string) string { return "/from/env.json" }, func() (string, error) { return nested, nil })
	if err != nil || got != "/from/flag.json" {
		t.Fatalf("expected flag override, got %q (err=%v)", got, err)
	}
}

func TestResolveClientSessionPathPriority(t *testing.T) {
	root := t.TempDir()
	nested := filepath.Join(root, "sub")
	if err := os.MkdirAll(nested, 0o755); err != nil {
		t.Fatal(err)
	}
	clientSession := filepath.Join(root, "run", ".saddle", "client-session.json")
	if err := os.MkdirAll(filepath.Dir(clientSession), 0o755); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(clientSession, []byte("{}"), 0o600); err != nil {
		t.Fatal(err)
	}

	got, err := ResolveSessionPathForTarget("", true, func(string) string { return "" }, func() (string, error) { return nested, nil })
	if err != nil || got != clientSession {
		t.Fatalf("expected %q, got %q (err=%v)", clientSession, got, err)
	}

	got, err = ResolveSessionPathForTarget("", true, func(k string) string {
		if k == "SADDLE_CLIENT_SESSION" {
			return "/from/client-env.json"
		}
		return ""
	}, func() (string, error) { return nested, nil })
	if err != nil || got != "/from/client-env.json" {
		t.Fatalf("expected client env override, got %q (err=%v)", got, err)
	}
}

func TestLoadSessionRejectsNonLoopbackHost(t *testing.T) {
	path := filepath.Join(t.TempDir(), "session.json")
	if err := os.WriteFile(path, []byte(`{"host":"10.0.0.5","port":8080,"token":"secret"}`), 0o600); err != nil {
		t.Fatal(err)
	}
	if _, err := LoadSession(path); err == nil {
		t.Fatal("expected error for non-loopback host")
	}
}

func TestCLICommandsAndExitCodes(t *testing.T) {
	const token = "test-session-token"
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "application/json")
		if r.Header.Get("Authorization") != "Bearer "+token {
			w.WriteHeader(http.StatusUnauthorized)
			_, _ = w.Write([]byte(`{"ok":false,"error":{"code":"unauthorized","message":"bad token"}}`))
			return
		}
		switch r.URL.Path {
		case "/health":
			_, _ = w.Write([]byte(`{"ok":true,"status":"ready"}`))
		case "/tools":
			_, _ = w.Write([]byte(`{"ok":true,"tools":[{"name":"demo.add","description":"Adds numbers"}]}`))
		case "/call":
			raw, _ := io.ReadAll(r.Body)
			var req struct {
				Tool string         `json:"tool"`
				Args map[string]any `json:"args"`
			}
			_ = json.Unmarshal(raw, &req)
			if req.Tool == "demo.add" {
				_, _ = w.Write([]byte(`{"ok":true,"result":{"sum":5}}`))
				return
			}
			w.WriteHeader(http.StatusNotFound)
			_, _ = w.Write([]byte(`{"ok":false,"error":{"code":"unknown_tool","message":"Tool is not registered"}}`))
		default:
			w.WriteHeader(http.StatusNotFound)
			_, _ = w.Write([]byte(`{"ok":false,"error":{"code":"not_found","message":"Unknown endpoint"}}`))
		}
	}))
	defer server.Close()

	parsedURL, err := url.Parse(server.URL)
	if err != nil {
		t.Fatal(err)
	}
	port, err := strconv.Atoi(parsedURL.Port())
	if err != nil {
		t.Fatal(err)
	}

	sessionPath := writeSessionFile(t, "127.0.0.1", port, token)
	noEnv := func(string) string { return "" }
	emptyDir := t.TempDir()
	cwd := func() (string, error) { return emptyDir, nil }

	var out bytes.Buffer
	code := Run([]string{"--session", sessionPath, "status"}, &out, noEnv, cwd)
	if code != ExitOK || !bytes.Contains(out.Bytes(), []byte(`"status":"ready"`)) {
		t.Fatalf("status failed: code=%d out=%s", code, out.String())
	}

	out.Reset()
	code = Run([]string{"--session", sessionPath, "tools"}, &out, noEnv, cwd)
	if code != ExitOK || !bytes.Contains(out.Bytes(), []byte(`"demo.add"`)) {
		t.Fatalf("tools failed: code=%d out=%s", code, out.String())
	}

	out.Reset()
	code = Run([]string{"--session", sessionPath, "call", "demo.add", "--args", `{"a":2,"b":3}`}, &out, noEnv, cwd)
	if code != ExitOK || !bytes.Contains(out.Bytes(), []byte(`"sum":5`)) {
		t.Fatalf("call failed: code=%d out=%s", code, out.String())
	}

	out.Reset()
	code = Run([]string{"--session", sessionPath, "call", "os.exec"}, &out, noEnv, cwd)
	if code != ExitToolError || !bytes.Contains(out.Bytes(), []byte(`"unknown_tool"`)) {
		t.Fatalf("expected ExitToolError (1), got code=%d out=%s", code, out.String())
	}

	out.Reset()
	code = Run([]string{"--session", sessionPath, "call", "demo.add", "--args", `not-json`}, &out, noEnv, cwd)
	if code != ExitUsageError || !bytes.Contains(out.Bytes(), []byte(`"invalid_args"`)) {
		t.Fatalf("expected ExitUsageError (2), got code=%d out=%s", code, out.String())
	}

	badTokenPath := writeSessionFile(t, "127.0.0.1", port, "wrong-token")
	out.Reset()
	code = Run([]string{"--session", badTokenPath, "status"}, &out, noEnv, cwd)
	if code != ExitConnError || !bytes.Contains(out.Bytes(), []byte(`"unauthorized"`)) {
		t.Fatalf("expected ExitConnError (3) on 401, got code=%d out=%s", code, out.String())
	}

	out.Reset()
	code = Run([]string{"status"}, &out, noEnv, cwd)
	if code != ExitConnError || !bytes.Contains(out.Bytes(), []byte(`"session_not_found"`)) {
		t.Fatalf("expected ExitConnError (3) on missing session, got code=%d out=%s", code, out.String())
	}
}

func TestCLIWaitReadyStoppedAndTimeout(t *testing.T) {
	const token = "wait-token"
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "application/json")
		if r.Header.Get("Authorization") != "Bearer "+token {
			w.WriteHeader(http.StatusUnauthorized)
			return
		}
		_, _ = w.Write([]byte(`{"ok":true,"status":"ready"}`))
	}))
	defer server.Close()

	parsedURL, err := url.Parse(server.URL)
	if err != nil {
		t.Fatal(err)
	}
	port, err := strconv.Atoi(parsedURL.Port())
	if err != nil {
		t.Fatal(err)
	}

	sessionDir := t.TempDir()
	sessionPath := filepath.Join(sessionDir, ".saddle", "session.json")
	noEnv := func(string) string { return "" }
	cwd := func() (string, error) { return sessionDir, nil }

	// wait ready succeeds once session.json appears.
	go func() {
		time.Sleep(50 * time.Millisecond)
		_ = os.MkdirAll(filepath.Dir(sessionPath), 0o755)
		raw, _ := json.Marshal(Session{Host: "127.0.0.1", Port: port, Token: token})
		_ = os.WriteFile(sessionPath, raw, 0o600)
	}()

	var out bytes.Buffer
	code := Run([]string{"--timeout", "2s", "wait", "ready", "--interval", "20ms"}, &out, noEnv, cwd)
	if code != ExitOK || !bytes.Contains(out.Bytes(), []byte(`"state":"ready"`)) {
		t.Fatalf("wait ready failed: code=%d out=%s", code, out.String())
	}

	// wait stopped times out while the server is still alive.
	out.Reset()
	code = Run([]string{"--timeout", "80ms", "wait", "stopped", "--interval", "20ms"}, &out, noEnv, cwd)
	if code != ExitConnError || !bytes.Contains(out.Bytes(), []byte(`"wait_timeout"`)) {
		t.Fatalf("expected wait_timeout, got code=%d out=%s", code, out.String())
	}

	// wait stopped succeeds once session.json is removed and server closes.
	go func() {
		time.Sleep(50 * time.Millisecond)
		server.Close()
		_ = os.Remove(sessionPath)
	}()
	out.Reset()
	code = Run([]string{"--timeout", "2s", "wait", "stopped", "--interval", "20ms"}, &out, noEnv, cwd)
	if code != ExitOK || !bytes.Contains(out.Bytes(), []byte(`"state":"stopped"`)) {
		t.Fatalf("wait stopped failed: code=%d out=%s", code, out.String())
	}
}

func TestCLIReportsStaleSession(t *testing.T) {
	listener, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	closedPort := listener.Addr().(*net.TCPAddr).Port
	listener.Close()
	sessionPath := writeSessionFile(t, "127.0.0.1", closedPort, "token")

	var out bytes.Buffer
	code := Run([]string{"--session", sessionPath, "status"}, &out, func(string) string { return "" }, os.Getwd)
	if code != ExitConnError || !bytes.Contains(out.Bytes(), []byte(`"connection_error"`)) || !bytes.Contains(out.Bytes(), []byte("probably stale: "+sessionPath)) {
		t.Fatalf("expected stale session error, got code=%d out=%s", code, out.String())
	}
}

func TestClientRejectsOversizedResponse(t *testing.T) {
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "application/json")
		_, _ = w.Write(bytes.Repeat([]byte("a"), maxResponseBytes+1))
	}))
	defer server.Close()

	parsedURL, err := url.Parse(server.URL)
	if err != nil {
		t.Fatal(err)
	}
	port, err := strconv.Atoi(parsedURL.Port())
	if err != nil {
		t.Fatal(err)
	}

	client := NewClient(Session{Host: "127.0.0.1", Port: port, Token: "token"}, 5*time.Second)
	status, _, err := client.Do(http.MethodGet, "/health", nil)
	if status != http.StatusOK {
		t.Fatalf("expected HTTP 200, got %d (err=%v)", status, err)
	}
	if err == nil || !strings.Contains(err.Error(), "exceeds") {
		t.Fatalf("expected response size limit error, got %v", err)
	}
}

func writeSessionFile(t *testing.T, host string, port int, token string) string {
	t.Helper()
	path := filepath.Join(t.TempDir(), "session.json")
	raw, err := json.Marshal(Session{Host: host, Port: port, Token: token})
	if err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(path, raw, 0o600); err != nil {
		t.Fatal(err)
	}
	return path
}
