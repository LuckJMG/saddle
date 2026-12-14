package saddle

import (
	"archive/zip"
	"bytes"
	"encoding/json"
	"os"
	"path/filepath"
	"strings"
	"testing"
)

func TestCLISubsetResolvesNeoForgeForgeAndFabricDependencies(t *testing.T) {
	srcDir := t.TempDir()
	dstDir := filepath.Join(t.TempDir(), "test-mods")

	// NeoForge mod requiring a library + optional dependency (optional must NOT be pulled in).
	writeTestJar(t, filepath.Join(srcDir, "mymod.jar"), "META-INF/neoforge.mods.toml", `
[[mods]]
modId = "mymod"

[[dependencies.mymod]]
modId = "neoforge"
type = "required"

[[dependencies.mymod]]
modId = "mylib"
type = "required"

[[dependencies.mymod]]
modId = "optmod"
type = "optional"
`)
	// Forge-style library requiring a Fabric-style transitive lib + one missing dep.
	writeTestJar(t, filepath.Join(srcDir, "mylib.jar"), "META-INF/mods.toml", `
[[mods]]
modId = "mylib"

[[dependencies.mylib]]
modId = "fabriclib"
mandatory = true

[[dependencies.mylib]]
modId = "ghost_dep"
mandatory = true
`)
	writeTestJar(t, filepath.Join(srcDir, "fabriclib.jar"), "fabric.mod.json", `{"id":"fabriclib","depends":{"minecraft":"1.21.1","fabricloader":">=0.15"}}`)
	writeTestJar(t, filepath.Join(srcDir, "optmod.jar"), "META-INF/neoforge.mods.toml", "[[mods]]\nmodId = \"optmod\"\n")
	writeTestJar(t, filepath.Join(srcDir, "unused.jar"), "META-INF/neoforge.mods.toml", "[[mods]]\nmodId = \"unused\"\n")

	noEnv := func(string) string { return "" }
	cwd := func() (string, error) { return srcDir, nil }

	var out bytes.Buffer
	code := Run([]string{"subset", "--from", srcDir, "--to", dstDir, "--include", "mymod"}, &out, noEnv, cwd)
	if code != ExitOK {
		t.Fatalf("subset failed: code=%d out=%s", code, out.String())
	}

	var resp struct {
		OK                  bool          `json:"ok"`
		Mode                string        `json:"mode"`
		Included            []includedMod `json:"included"`
		MissingDependencies []string      `json:"missingDependencies"`
	}
	if err := json.Unmarshal(out.Bytes(), &resp); err != nil {
		t.Fatalf("invalid JSON: %v (%s)", err, out.String())
	}
	if !resp.OK || resp.Mode != "symlink" || len(resp.Included) != 3 {
		t.Fatalf("unexpected subset response: %+v", resp)
	}
	if len(resp.MissingDependencies) != 1 || resp.MissingDependencies[0] != "ghost_dep" {
		t.Fatalf("expected missingDependencies=[ghost_dep], got %v", resp.MissingDependencies)
	}

	// Verify symlinks created for the 3 resolved jars and NOT for optmod or unused.
	for _, name := range []string{"mymod.jar", "mylib.jar", "fabriclib.jar"} {
		info, err := os.Lstat(filepath.Join(dstDir, name))
		if err != nil {
			t.Fatalf("expected %s in destination: %v", name, err)
		}
		if info.Mode()&os.ModeSymlink == 0 {
			t.Fatalf("expected %s to be a symlink", name)
		}
	}
	for _, excluded := range []string{"optmod.jar", "unused.jar"} {
		if _, err := os.Lstat(filepath.Join(dstDir, excluded)); !os.IsNotExist(err) {
			t.Fatalf("did not expect %s in destination", excluded)
		}
	}

	// Verify --copy and --clean remove stale jars and copy regular files.
	writeTestJar(t, filepath.Join(dstDir, "stale.jar"), "fabric.mod.json", `{"id":"stale"}`)
	out.Reset()
	code = Run([]string{"subset", "--from", srcDir, "--to", dstDir, "--include", "optmod", "--copy", "--clean"}, &out, noEnv, cwd)
	if code != ExitOK {
		t.Fatalf("subset --copy --clean failed: code=%d out=%s", code, out.String())
	}
	if _, err := os.Lstat(filepath.Join(dstDir, "stale.jar")); !os.IsNotExist(err) {
		t.Fatalf("expected stale.jar to be removed by --clean")
	}
	info, err := os.Lstat(filepath.Join(dstDir, "optmod.jar"))
	if err != nil || info.Mode()&os.ModeSymlink != 0 {
		t.Fatalf("expected optmod.jar to be a copied regular file, got err=%v mode=%v", err, info)
	}
}

func TestCLISubsetRejectsSameDirAndUnknownMod(t *testing.T) {
	srcDir := t.TempDir()
	writeTestJar(t, filepath.Join(srcDir, "saddle.jar"), "META-INF/neoforge.mods.toml", "[[mods]]\nmodId = \"saddle\"\n")
	noEnv := func(string) string { return "" }
	cwd := func() (string, error) { return srcDir, nil }

	var out bytes.Buffer
	code := Run([]string{"subset", "--from", srcDir, "--to", srcDir, "--include", "saddle"}, &out, noEnv, cwd)
	if code != ExitUsageError || !bytes.Contains(out.Bytes(), []byte(`"invalid_args"`)) {
		t.Fatalf("expected ExitUsageError on same --from/--to, got code=%d out=%s", code, out.String())
	}

	out.Reset()
	code = Run([]string{"subset", "--from", srcDir, "--to", t.TempDir(), "--include", "does_not_exist"}, &out, noEnv, cwd)
	if code != ExitToolError || !bytes.Contains(out.Bytes(), []byte(`"mod_not_found"`)) {
		t.Fatalf("expected ExitToolError (mod_not_found), got code=%d out=%s", code, out.String())
	}
}

func TestSubsetRejectsOversizedMetadataEntries(t *testing.T) {
	dir := t.TempDir()
	oversizedToml := "[[mods]]\nmodId = \"big\"\n# " + strings.Repeat("a", maxMetadataBytes)
	tomlJar := filepath.Join(dir, "big-toml.jar")
	writeTestJar(t, tomlJar, "META-INF/neoforge.mods.toml", oversizedToml)

	zr, err := zip.OpenReader(tomlJar)
	if err != nil {
		t.Fatal(err)
	}
	_, _, err = parseModsToml(zr.File[0])
	zr.Close()
	if err == nil || !strings.Contains(err.Error(), "exceeds") {
		t.Fatalf("expected byte limit error for oversized mods.toml, got %v", err)
	}

	oversizedJSON := `{"id":"big","desc":"` + strings.Repeat("a", maxMetadataBytes) + `"}`
	jsonJar := filepath.Join(dir, "big-json.jar")
	writeTestJar(t, jsonJar, "fabric.mod.json", oversizedJSON)

	zr, err = zip.OpenReader(jsonJar)
	if err != nil {
		t.Fatal(err)
	}
	_, _, err = parseFabricModJSON(zr.File[0])
	zr.Close()
	if err == nil || !strings.Contains(err.Error(), "exceeds") {
		t.Fatalf("expected byte limit error for oversized fabric.mod.json, got %v", err)
	}
}

func TestStripTomlComment(t *testing.T) {
	cases := []struct {
		name string
		in   string
		want string
	}{
		{name: "plain comment", in: `modId = "foo" # trailing`, want: `modId = "foo" `},
		{name: "hash in double quotes", in: `modId = "foo#bar" # trailing`, want: `modId = "foo#bar" `},
		{name: "hash in single quotes", in: `modId = 'foo#bar' # trailing`, want: `modId = 'foo#bar' `},
		{name: "escaped quote in double quotes", in: `modId = "foo\"#bar" # trailing`, want: `modId = "foo\"#bar" `},
		{name: "escaped backslash before closing quote", in: `modId = "foo\\" # comment`, want: `modId = "foo\\" `},
		{name: "backslash in single quotes is literal", in: `modId = 'foo\' # comment`, want: `modId = 'foo\' `},
	}
	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			if got := stripTomlComment(tc.in); got != tc.want {
				t.Fatalf("stripTomlComment(%q) = %q, want %q", tc.in, got, tc.want)
			}
		})
	}
}

func writeTestJar(t *testing.T, jarPath, entryName, content string) {
	t.Helper()
	f, err := os.Create(jarPath)
	if err != nil {
		t.Fatal(err)
	}
	zw := zip.NewWriter(f)
	w, err := zw.Create(entryName)
	if err != nil {
		t.Fatal(err)
	}
	if _, err := w.Write([]byte(content)); err != nil {
		t.Fatal(err)
	}
	if err := zw.Close(); err != nil {
		t.Fatal(err)
	}
	if err := f.Close(); err != nil {
		t.Fatal(err)
	}
}
