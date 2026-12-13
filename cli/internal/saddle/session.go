package saddle

import (
	"encoding/json"
	"errors"
	"fmt"
	"os"
	"path/filepath"
	"strings"
)

type Session struct {
	Host  string `json:"host"`
	Port  int    `json:"port"`
	Token string `json:"token"`
}

func ResolveSessionPath(explicitPath string, getenv func(string) string, getwd func() (string, error)) (string, error) {
	return ResolveSessionPathForTarget(explicitPath, false, getenv, getwd)
}

func ResolveSessionPathForTarget(explicitPath string, clientTarget bool, getenv func(string) string, getwd func() (string, error)) (string, error) {
	if explicitPath != "" {
		return explicitPath, nil
	}
	envKey := "SADDLE_SESSION"
	fileName := "session.json"
	if clientTarget {
		envKey = "SADDLE_CLIENT_SESSION"
		fileName = "client-session.json"
	}
	if envPath := strings.TrimSpace(getenv(envKey)); envPath != "" {
		return envPath, nil
	}

	dir, err := getwd()
	if err != nil {
		return "", fmt.Errorf("cannot determine working directory: %w", err)
	}
	for {
		for _, rel := range []string{
			filepath.Join(".saddle", fileName),
			filepath.Join("run", ".saddle", fileName),
		} {
			candidate := filepath.Join(dir, rel)
			if info, statErr := os.Stat(candidate); statErr == nil && !info.IsDir() {
				return candidate, nil
			}
		}
		parent := filepath.Dir(dir)
		if parent == dir {
			break
		}
		dir = parent
	}
	return "", fmt.Errorf("%s not found; start Minecraft with Saddle enabled or pass --session", fileName)
}

func LoadSession(path string) (Session, error) {
	raw, err := os.ReadFile(path)
	if err != nil {
		return Session{}, fmt.Errorf("cannot read session file: %w", err)
	}
	var session Session
	if err := json.Unmarshal(raw, &session); err != nil {
		return Session{}, fmt.Errorf("malformed session file: %w", err)
	}
	// Refuse non-loopback hosts so a tampered session file cannot exfiltrate the Bearer token.
	if session.Host != "127.0.0.1" && session.Host != "localhost" {
		return Session{}, errors.New("session host must be 127.0.0.1 or localhost")
	}
	if session.Port < 1 || session.Port > 65535 {
		return Session{}, errors.New("session port out of range")
	}
	if strings.TrimSpace(session.Token) == "" {
		return Session{}, errors.New("session token is empty")
	}
	return session, nil
}
