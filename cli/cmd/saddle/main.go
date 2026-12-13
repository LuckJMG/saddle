package main

import (
	"os"

	"dev.saddle/cli/internal/saddle"
)

func main() {
	os.Exit(saddle.Run(os.Args[1:], os.Stdout, os.Getenv, os.Getwd))
}
