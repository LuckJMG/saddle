package saddle

import (
	"archive/zip"
	"bufio"
	"bytes"
	"encoding/json"
	"errors"
	"flag"
	"fmt"
	"io"
	"os"
	"path/filepath"
	"sort"
	"strings"
)

const maxMetadataBytes = 1 * 1024 * 1024

var runtimeModIDs = map[string]bool{
	"minecraft":    true,
	"neoforge":     true,
	"forge":        true,
	"java":         true,
	"fml":          true,
	"fabricloader": true,
	"quilt_loader": true,
}

type modMetadata struct {
	File     string
	AbsPath  string
	ModIDs   []string
	Requires []string
}

type includedMod struct {
	ModID   string `json:"modId"`
	File    string `json:"file"`
	Reason  string `json:"reason"`
	srcPath string
}

func runSubset(out io.Writer, args []string) int {
	fs := flag.NewFlagSet("subset", flag.ContinueOnError)
	fs.SetOutput(io.Discard)
	fromDir := fs.String("from", "", "source mods directory")
	toDir := fs.String("to", "", "destination test mods directory")
	includeRaw := fs.String("include", "", "comma-separated mod IDs to include")
	copyFiles := fs.Bool("copy", false, "copy jars instead of creating symlinks")
	cleanDst := fs.Bool("clean", false, "remove existing .jar files in --to before populating")

	if err := fs.Parse(args); err != nil {
		return writeError(out, ExitUsageError, "invalid_args", err.Error())
	}
	if fs.NArg() != 0 {
		return writeError(out, ExitUsageError, "invalid_args", "unexpected positional arguments for subset")
	}
	if strings.TrimSpace(*fromDir) == "" || strings.TrimSpace(*toDir) == "" || strings.TrimSpace(*includeRaw) == "" {
		return writeError(out, ExitUsageError, "invalid_args", "usage: saddle subset --from <dir> --to <dir> --include <id1,id2,...> [--copy] [--clean]")
	}

	absFrom, err := filepath.Abs(*fromDir)
	if err != nil {
		return writeError(out, ExitUsageError, "invalid_args", err.Error())
	}
	absTo, err := filepath.Abs(*toDir)
	if err != nil {
		return writeError(out, ExitUsageError, "invalid_args", err.Error())
	}
	if sameDirectory(absFrom, absTo) {
		return writeError(out, ExitUsageError, "invalid_args", "--to must not point to the same directory as --from")
	}

	requested := dedupeLower(strings.Split(*includeRaw, ","))
	if len(requested) == 0 {
		return writeError(out, ExitUsageError, "invalid_args", "--include must contain at least one mod ID")
	}

	byModID, err := scanModsDirectory(absFrom)
	if err != nil {
		return writeError(out, ExitToolError, "scan_failed", err.Error())
	}

	// Verify all explicitly requested mod IDs exist before modifying --to.
	var missingRequested []string
	for _, id := range requested {
		if _, ok := byModID[id]; !ok {
			missingRequested = append(missingRequested, id)
		}
	}
	if len(missingRequested) > 0 {
		return writeError(
			out,
			ExitToolError,
			"mod_not_found",
			fmt.Sprintf("requested mod IDs not found in %s: %s", absFrom, strings.Join(missingRequested, ", ")),
		)
	}

	included, missingDeps := resolveSubset(byModID, requested)
	if err := writeSubsetOutput(absTo, included, *copyFiles, *cleanDst); err != nil {
		return writeError(out, ExitToolError, "io_error", err.Error())
	}

	mode := "symlink"
	if *copyFiles {
		mode = "copy"
	}

	raw, _ := json.Marshal(struct {
		OK                  bool          `json:"ok"`
		From                string        `json:"from"`
		To                  string        `json:"to"`
		Mode                string        `json:"mode"`
		Requested           []string      `json:"requested"`
		Included            []includedMod `json:"included"`
		MissingDependencies []string      `json:"missingDependencies"`
	}{
		OK:                  true,
		From:                absFrom,
		To:                  absTo,
		Mode:                mode,
		Requested:           requested,
		Included:            included,
		MissingDependencies: missingDeps,
	})
	fmt.Fprintln(out, string(raw))
	return ExitOK
}

func resolveSubset(byModID map[string]*modMetadata, requested []string) ([]includedMod, []string) {
	selectedFiles := make(map[string]includedMod)
	visitedModIDs := make(map[string]bool)
	missingDepsSet := make(map[string]bool)
	type queueItem struct {
		id     string
		reason string
	}
	queue := make([]queueItem, 0, len(requested))
	for _, id := range requested {
		queue = append(queue, queueItem{id: id, reason: "requested"})
	}

	for len(queue) > 0 {
		item := queue[0]
		queue = queue[1:]
		if visitedModIDs[item.id] {
			continue
		}
		visitedModIDs[item.id] = true

		meta, ok := byModID[item.id]
		if !ok {
			if !runtimeModIDs[item.id] {
				missingDepsSet[item.id] = true
			}
			continue
		}

		if _, exists := selectedFiles[meta.AbsPath]; !exists {
			selectedFiles[meta.AbsPath] = includedMod{
				ModID:   item.id,
				File:    meta.File,
				Reason:  item.reason,
				srcPath: meta.AbsPath,
			}
		}
		for _, provided := range meta.ModIDs {
			visitedModIDs[provided] = true
		}
		for _, dep := range meta.Requires {
			if runtimeModIDs[dep] || visitedModIDs[dep] {
				continue
			}
			queue = append(queue, queueItem{id: dep, reason: "required_by:" + item.id})
		}
	}

	paths := make([]string, 0, len(selectedFiles))
	for p := range selectedFiles {
		paths = append(paths, p)
	}
	sort.Strings(paths)

	included := make([]includedMod, 0, len(paths))
	for _, srcPath := range paths {
		included = append(included, selectedFiles[srcPath])
	}

	missingDeps := make([]string, 0, len(missingDepsSet))
	for dep := range missingDepsSet {
		missingDeps = append(missingDeps, dep)
	}
	sort.Strings(missingDeps)

	return included, missingDeps
}

func writeSubsetOutput(absTo string, selected []includedMod, copyMode, clean bool) error {
	if err := os.MkdirAll(absTo, 0o755); err != nil {
		return fmt.Errorf("cannot create destination directory: %w", err)
	}
	if clean {
		if err := cleanJarFiles(absTo); err != nil {
			return fmt.Errorf("cannot clean destination directory: %w", err)
		}
	}
	for _, entry := range selected {
		dstPath := filepath.Join(absTo, entry.File)
		if err := placeJar(entry.srcPath, dstPath, copyMode); err != nil {
			return fmt.Errorf("failed to place %s: %w", entry.File, err)
		}
	}
	return nil
}

func sameDirectory(a, b string) bool {
	if filepath.Clean(a) == filepath.Clean(b) {
		return true
	}
	ra, errA := filepath.EvalSymlinks(a)
	rb, errB := filepath.EvalSymlinks(b)
	return errA == nil && errB == nil && filepath.Clean(ra) == filepath.Clean(rb)
}

func scanModsDirectory(dir string) (map[string]*modMetadata, error) {
	entries, err := os.ReadDir(dir)
	if err != nil {
		return nil, fmt.Errorf("cannot read %s: %w", dir, err)
	}
	byID := make(map[string]*modMetadata)
	for _, entry := range entries {
		if entry.IsDir() || !strings.HasSuffix(strings.ToLower(entry.Name()), ".jar") {
			continue
		}
		absPath := filepath.Join(dir, entry.Name())
		meta, err := readJarMetadata(absPath, entry.Name())
		if err != nil {
			return nil, fmt.Errorf("cannot read %s: %w", entry.Name(), err)
		}
		if meta == nil {
			continue
		}
		for _, id := range meta.ModIDs {
			if _, exists := byID[id]; !exists {
				byID[id] = meta
			}
		}
	}
	return byID, nil
}

func readJarMetadata(absPath, fileName string) (*modMetadata, error) {
	zr, err := zip.OpenReader(absPath)
	if err != nil {
		return nil, err
	}
	defer zr.Close()

	files := make(map[string]*zip.File, len(zr.File))
	for _, f := range zr.File {
		files[f.Name] = f
	}

	var modIDs []string
	var requires []string

	tomlFile := files["META-INF/neoforge.mods.toml"]
	if tomlFile == nil {
		tomlFile = files["META-INF/mods.toml"]
	}
	if tomlFile != nil {
		ids, deps, err := parseModsToml(tomlFile)
		if err != nil {
			return nil, fmt.Errorf("%s: %w", tomlFile.Name, err)
		}
		modIDs = append(modIDs, ids...)
		requires = append(requires, deps...)
	}
	if f := files["fabric.mod.json"]; f != nil {
		ids, deps, err := parseFabricModJSON(f)
		if err != nil {
			return nil, fmt.Errorf("fabric.mod.json: %w", err)
		}
		modIDs = append(modIDs, ids...)
		requires = append(requires, deps...)
	}

	if len(modIDs) == 0 {
		return nil, nil
	}
	return &modMetadata{
		File:     fileName,
		AbsPath:  absPath,
		ModIDs:   dedupeLower(modIDs),
		Requires: dedupeLower(requires),
	}, nil
}

func readMetadataBytes(f *zip.File) ([]byte, error) {
	rc, err := f.Open()
	if err != nil {
		return nil, err
	}
	defer rc.Close()

	raw, err := io.ReadAll(io.LimitReader(rc, maxMetadataBytes+1))
	if err != nil {
		return nil, err
	}
	if len(raw) > maxMetadataBytes {
		return nil, fmt.Errorf("metadata entry exceeds %d byte limit", maxMetadataBytes)
	}
	return raw, nil
}

func parseModsToml(f *zip.File) ([]string, []string, error) {
	raw, err := readMetadataBytes(f)
	if err != nil {
		return nil, nil, err
	}

	var modIDs []string
	var requires []string

	section := ""
	depModID := ""
	depType := ""
	depMandatory := false
	flushDep := func() {
		if section == "dependencies" && depModID != "" {
			if strings.EqualFold(depType, "required") || (depType == "" && depMandatory) {
				requires = append(requires, depModID)
			}
		}
		depModID = ""
		depType = ""
		depMandatory = false
	}

	scanner := bufio.NewScanner(bytes.NewReader(raw))
	for scanner.Scan() {
		line := strings.TrimSpace(stripTomlComment(scanner.Text()))
		if line == "" {
			continue
		}
		if strings.HasPrefix(line, "[[") && strings.HasSuffix(line, "]]") {
			flushDep()
			header := strings.TrimSpace(line[2 : len(line)-2])
			switch {
			case header == "mods":
				section = "mods"
			case strings.HasPrefix(header, "dependencies."):
				section = "dependencies"
			default:
				section = ""
			}
			continue
		}
		if strings.HasPrefix(line, "[") && strings.HasSuffix(line, "]") {
			flushDep()
			section = ""
			continue
		}
		eq := strings.IndexByte(line, '=')
		if eq < 0 {
			continue
		}
		key := strings.TrimSpace(line[:eq])
		val := strings.TrimSpace(line[eq+1:])
		switch section {
		case "mods":
			if key == "modId" {
				if parsed := unquoteTomlString(val); parsed != "" {
					modIDs = append(modIDs, parsed)
				}
			}
		case "dependencies":
			switch key {
			case "modId":
				depModID = unquoteTomlString(val)
			case "type":
				depType = unquoteTomlString(val)
			case "mandatory":
				depMandatory = strings.EqualFold(val, "true")
			}
		}
	}
	flushDep()
	return modIDs, requires, scanner.Err()
}

func parseFabricModJSON(f *zip.File) ([]string, []string, error) {
	raw, err := readMetadataBytes(f)
	if err != nil {
		return nil, nil, err
	}

	var doc struct {
		ID       string         `json:"id"`
		Provides []string       `json:"provides"`
		Depends  map[string]any `json:"depends"`
	}
	if err := json.Unmarshal(raw, &doc); err != nil {
		return nil, nil, err
	}
	var ids []string
	if doc.ID != "" {
		ids = append(ids, doc.ID)
	}
	ids = append(ids, doc.Provides...)
	var deps []string
	for depID := range doc.Depends {
		deps = append(deps, depID)
	}
	return ids, deps, nil
}

func stripTomlComment(line string) string {
	inSingle := false
	inDouble := false
	escaped := false
	for i := 0; i < len(line); i++ {
		c := line[i]
		if inDouble {
			if escaped {
				escaped = false
			} else if c == '\\' {
				escaped = true
			} else if c == '"' {
				inDouble = false
			}
			continue
		}
		if inSingle {
			if c == '\'' {
				inSingle = false
			}
			continue
		}
		switch c {
		case '\'':
			inSingle = true
		case '"':
			inDouble = true
		case '#':
			return line[:i]
		}
	}
	return line
}

func unquoteTomlString(val string) string {
	if len(val) >= 2 && ((val[0] == '"' && val[len(val)-1] == '"') || (val[0] == '\'' && val[len(val)-1] == '\'')) {
		return val[1 : len(val)-1]
	}
	return val
}

func dedupeLower(items []string) []string {
	seen := make(map[string]bool, len(items))
	out := make([]string, 0, len(items))
	for _, raw := range items {
		v := strings.ToLower(strings.TrimSpace(raw))
		if v == "" || seen[v] {
			continue
		}
		seen[v] = true
		out = append(out, v)
	}
	return out
}

func cleanJarFiles(dir string) error {
	entries, err := os.ReadDir(dir)
	if err != nil {
		return err
	}
	for _, entry := range entries {
		if entry.IsDir() || !strings.HasSuffix(strings.ToLower(entry.Name()), ".jar") {
			continue
		}
		if err := os.Remove(filepath.Join(dir, entry.Name())); err != nil {
			return err
		}
	}
	return nil
}

func placeJar(src, dst string, copyMode bool) error {
	if err := os.Remove(dst); err != nil && !errors.Is(err, os.ErrNotExist) {
		return err
	}
	if !copyMode {
		return os.Symlink(src, dst)
	}
	in, err := os.Open(src)
	if err != nil {
		return err
	}
	defer in.Close()
	out, err := os.Create(dst)
	if err != nil {
		return err
	}
	_, copyErr := io.Copy(out, in)
	closeErr := out.Close()
	if copyErr != nil {
		return copyErr
	}
	return closeErr
}
