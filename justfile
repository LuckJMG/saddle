gradle_builds := ":core:test :neoforge:1.21.1:build :fabric:1.21.1:build :fabric:1.20.1:build :forge:1.20.1:build"

# List the recipes.
default:
    @just --list

# Vet, test, and build the CLI, then test core and build the four adapters (same as CI).
check: check-cli check-mod

# Vet, test, and build the CLI into cli/saddle.
check-cli:
    cd cli && go vet ./... && go test ./... && go build ./cmd/saddle

# Test core and build the four adapter jars.
check-mod:
    cd mod && ./gradlew {{gradle_builds}}

# Build the CLI into cli/saddle.
cli:
    cd cli && go build ./cmd/saddle

# Build one adapter jar into mod/<adapter>/build/libs/, for example `just build fabric/1.20.1`.
build adapter="neoforge/1.21.1":
    cd mod && ./gradlew :{{replace(adapter, "/", ":")}}:build

# Start the dev server of one adapter with Saddle enabled.
server adapter="neoforge/1.21.1":
    cd mod && ./gradlew :{{replace(adapter, "/", ":")}}:runServer

# Start the dev client of one adapter with Saddle enabled.
client adapter="neoforge/1.21.1":
    cd mod && ./gradlew :{{replace(adapter, "/", ":")}}:runClient

# Run the CLI against the dev server of one adapter, for example `just saddle neoforge/1.21.1 tools`.
[positional-arguments]
saddle adapter *args: cli
    shift; SADDLE_SESSION=mod/{{adapter}}/run/.saddle/session.json ./cli/saddle "$@"

# Run the live contract test against the running dev server of one adapter.
contract adapter="neoforge/1.21.1":
    cd cli && SADDLE_CONTRACT_SESSION=../mod/{{adapter}}/run/.saddle/session.json go test -v -count=1 -run TestAdapterContract ./internal/saddle

# Build the release jars with a version, for example `just release 1.0.0`.
release version:
    cd mod && ./gradlew -PsaddleVersion={{version}} :core:jar {{gradle_builds}}

# Publish all Maven publications into a local Maven repository directory.
publish-maven version repo:
    cd mod && ./gradlew -PsaddleVersion={{version}} -PsaddleMavenRepo={{absolute_path(repo)}} publishAllPublicationsToLocalRepoRepository

# Delete the CLI binary and the Gradle build outputs.
clean:
    rm -f cli/saddle
    cd mod && ./gradlew clean
