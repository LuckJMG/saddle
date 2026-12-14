package saddle

import (
	"bytes"
	"encoding/json"
	"fmt"
	"math"
	"os"
	"strings"
	"testing"
)

var expectedStandardTools = []string{
	"server.status",
	"server.command",
	"server.logs",
	"server.wait_ticks",
	"player.spawn",
	"player.list",
	"player.state",
	"player.messages",
	"player.despawn",
	"player.respawn",
	"player.command",
	"player.chat",
	"player.walk",
	"player.interact_block",
	"player.use_item",
	"world.nearby",
	"world.entity_count",
	"player.select_slot",
	"player.attack_entity",
	"player.interact_entity",
	"player.break_block",
	"player.wait_action",
	"player.cancel_action",
	"container.state",
	"container.click",
	"container.close",
}

// TestAdapterContract verifies that any running Saddle server adapter (NeoForge, Fabric, etc.)
// implements all canonical tools with consistent JSON responses and error codes.
// Set SADDLE_CONTRACT_SESSION=/path/to/.saddle/session.json to run against a live server.
func TestAdapterContract(t *testing.T) {
	sessionPath := strings.TrimSpace(os.Getenv("SADDLE_CONTRACT_SESSION"))
	if sessionPath == "" {
		t.Skip("set SADDLE_CONTRACT_SESSION to run the live adapter contract suite")
	}

	runCLI := func(args ...string) (int, map[string]any) {
		t.Helper()
		fullArgs := append([]string{"--session", sessionPath}, args...)
		var out bytes.Buffer
		code := Run(fullArgs, &out, os.Getenv, os.Getwd)
		var payload map[string]any
		if err := json.Unmarshal(out.Bytes(), &payload); err != nil {
			t.Fatalf("command %v returned non-JSON output %q: %v", args, out.String(), err)
		}
		return code, payload
	}

	callOK := func(tool string, argsJSON string) map[string]any {
		t.Helper()
		cmd := []string{"call", tool}
		if argsJSON != "" {
			cmd = append(cmd, "--args", argsJSON)
		}
		code, payload := runCLI(cmd...)
		if code != ExitOK || payload["ok"] != true {
			t.Fatalf("call %s (%s) failed: exit=%d payload=%v", tool, argsJSON, code, payload)
		}
		res, ok := payload["result"].(map[string]any)
		if !ok {
			t.Fatalf("call %s expected object result, got %T (%v)", tool, payload["result"], payload["result"])
		}
		return res
	}

	callExpectErr := func(tool string, argsJSON string, wantCode string) {
		t.Helper()
		code, payload := runCLI("call", tool, "--args", argsJSON)
		if code != ExitToolError || payload["ok"] != false {
			t.Fatalf("call %s (%s) expected tool error %q, got exit=%d payload=%v", tool, argsJSON, wantCode, code, payload)
		}
		errObj, ok := payload["error"].(map[string]any)
		if !ok || errObj["code"] != wantCode {
			t.Fatalf("call %s (%s) expected error.code=%q, got %v", tool, argsJSON, wantCode, payload["error"])
		}
	}

	// resetBot gives a bot a known state, because Minecraft restores the saved position, health,
	// and inventory of a fixed name on spawn, and a failed earlier run can leave a bot dead or in the void.
	resetBot := func(name string) map[string]any {
		t.Helper()
		if state := callOK("player.state", fmt.Sprintf(`{"name":"%s"}`, name)); state["isAlive"] == true {
			callOK("server.command", fmt.Sprintf(`{"command":"kill %s"}`, name))
		}
		callOK("player.respawn", fmt.Sprintf(`{"name":"%s"}`, name))
		for _, command := range []string{"effect clear %s", "clear %s", "experience set %s 0 levels"} {
			callOK("server.command", fmt.Sprintf(`{"command":"`+command+`"}`, name))
		}
		state := callOK("player.state", fmt.Sprintf(`{"name":"%s"}`, name))
		if state["isAlive"] != true || state["dimension"] != "minecraft:overworld" {
			t.Fatalf("reset of %s did not give a living player in minecraft:overworld: %v", name, state)
		}
		return state
	}

	// 1. Bridge status and full canonical tool catalog.
	code, statusPayload := runCLI("status")
	if code != ExitOK || statusPayload["ok"] != true || statusPayload["status"] != "ready" {
		t.Fatalf("status contract failed: exit=%d payload=%v", code, statusPayload)
	}

	code, toolsPayload := runCLI("tools")
	if code != ExitOK || toolsPayload["ok"] != true {
		t.Fatalf("tools contract failed: exit=%d payload=%v", code, toolsPayload)
	}
	rawTools, ok := toolsPayload["tools"].([]any)
	if !ok {
		t.Fatalf("tools payload missing array: %v", toolsPayload)
	}
	toolSet := make(map[string]bool, len(rawTools))
	for _, item := range rawTools {
		if m, ok := item.(map[string]any); ok {
			if name, ok := m["name"].(string); ok {
				toolSet[name] = true
			}
		}
	}
	for _, want := range expectedStandardTools {
		if !toolSet[want] {
			t.Fatalf("missing canonical tool %q in /tools catalog", want)
		}
	}

	// 2. server.status and server.command baseline.
	srvStatus := callOK("server.status", "")
	for _, field := range []string{"minecraftVersion", "playerCount", "maxPlayers", "averageTickTimeMs", "players", "dimensions"} {
		if _, exists := srvStatus[field]; !exists {
			t.Fatalf("server.status missing field %q: %v", field, srvStatus)
		}
	}

	cmdRes := callOK("server.command", `{"command":"time query daytime"}`)
	if cmdRes["success"] != true {
		t.Fatalf("expected server.command 'time query daytime' to succeed, got %v", cmdRes)
	}
	if outArr, ok := cmdRes["output"].([]any); !ok || len(outArr) == 0 {
		t.Fatalf("expected non-empty output from server.command, got %v", cmdRes)
	}

	// server.logs cursor contract: a read at lastSeq returns only newer entries.
	logsRes := callOK("server.logs", "")
	for _, field := range []string{"lastSeq", "dropped", "more", "entries"} {
		if _, exists := logsRes[field]; !exists {
			t.Fatalf("server.logs missing field %q: %v", field, logsRes)
		}
	}
	cursor := logsRes["lastSeq"].(float64)
	nextLogs := callOK("server.logs", fmt.Sprintf(`{"sinceSeq":%d}`, int64(cursor)))
	for _, item := range nextLogs["entries"].([]any) {
		if seq := item.(map[string]any)["seq"].(float64); seq <= cursor {
			t.Fatalf("server.logs returned seq %v at or before cursor %v", seq, cursor)
		}
	}
	if nextLogs["lastSeq"].(float64) < cursor {
		t.Fatalf("server.logs moved the cursor backwards: %v < %v", nextLogs["lastSeq"], cursor)
	}
	callExpectErr("server.logs", `{"limit":0}`, "invalid_args")

	// server.wait_ticks contract: advances requested ticks without blocking the server thread.
	waitRes := callOK("server.wait_ticks", `{"ticks":5}`)
	if int(waitRes["waitedTicks"].(float64)) != 5 {
		t.Fatalf("expected waitedTicks=5, got %v", waitRes)
	}
	if waitRes["endTick"].(float64) <= waitRes["startTick"].(float64) {
		t.Fatalf("expected endTick > startTick, got %v", waitRes)
	}
	callExpectErr("server.wait_ticks", `{"ticks":0}`, "invalid_args")

	// 3. player.spawn, duplicate rejection, and automatic cleanup.
	const botA = "ContractA"
	const botB = "ContractB"
	t.Cleanup(func() {
		runCLI("call", "player.despawn", "--args", fmt.Sprintf(`{"name":"%s"}`, botA))
		runCLI("call", "player.despawn", "--args", fmt.Sprintf(`{"name":"%s"}`, botB))
	})

	spawnA := callOK("player.spawn", fmt.Sprintf(`{"name":"%s","gameMode":"creative"}`, botA))
	uuidA, _ := spawnA["uuid"].(string)
	if uuidA == "" || spawnA["gameMode"] != "creative" {
		t.Fatalf("unexpected player.spawn result for %s: %v", botA, spawnA)
	}
	callExpectErr("player.spawn", fmt.Sprintf(`{"name":"%s"}`, botA), "player_already_exists")

	// player.spawn viewDistance: per-player view distance exists only on Minecraft 1.21.1.
	mcVersion, _ := srvStatus["minecraftVersion"].(string)
	supportsViewDistance := !strings.HasPrefix(mcVersion, "1.20")
	if _, exists := spawnA["viewDistance"]; supportsViewDistance && !exists {
		t.Fatalf("player.spawn missing viewDistance: %v", spawnA)
	}
	const botView = "ContractView"
	if supportsViewDistance {
		spawnView := callOK("player.spawn", fmt.Sprintf(`{"name":"%s","viewDistance":10}`, botView))
		if int(spawnView["viewDistance"].(float64)) != 10 {
			t.Fatalf("expected viewDistance=10, got %v", spawnView)
		}
		callOK("player.despawn", fmt.Sprintf(`{"name":"%s"}`, botView))
	} else {
		callExpectErr("player.spawn", fmt.Sprintf(`{"name":"%s","viewDistance":10}`, botView), "invalid_args")
	}
	callExpectErr("player.spawn", fmt.Sprintf(`{"name":"%s","viewDistance":1}`, botView), "invalid_args")

	spawnB := callOK("player.spawn", fmt.Sprintf(`{"name":"%s","gameMode":"survival"}`, botB))
	uuidB, _ := spawnB["uuid"].(string)
	if uuidB == "" || spawnB["gameMode"] != "survival" {
		t.Fatalf("unexpected player.spawn result for %s: %v", botB, spawnB)
	}
	// The reset also clears the saved inventory. Dropped stone from an earlier run would change the item counts below.
	resetA := resetBot(botA)
	resetBot(botB)
	for _, bot := range []string{botA, botB} {
		callOK("server.command", fmt.Sprintf(`{"command":"execute at %s run kill @e[type=item,distance=..16]"}`, bot))
	}

	// 4. player.list and player.state.
	listRes := callOK("player.list", "")
	listPlayers, ok := listRes["players"].([]any)
	if !ok || len(listPlayers) < 2 || int(listRes["count"].(float64)) != len(listPlayers) {
		t.Fatalf("player.list expected count and >= 2 players, got %v", listRes)
	}

	stateA := callOK("player.state", fmt.Sprintf(`{"name":"%s"}`, botA))
	for _, field := range []string{"x", "y", "z", "yaw", "pitch", "health", "foodLevel", "isAlive", "sneaking", "isUsingItem", "selectedSlot", "inventory", "heldItem", "offhandItem", "experienceLevel", "experienceProgress", "totalExperience", "effects"} {
		if _, exists := stateA[field]; !exists {
			t.Fatalf("player.state missing field %q: %v", field, stateA)
		}
	}

	// player.respawn: a dead player respawns with full health, and a living player is rejected.
	callExpectErr("player.respawn", fmt.Sprintf(`{"name":"%s"}`, botB), "invalid_args")
	callOK("server.command", fmt.Sprintf(`{"command":"kill %s"}`, botB))
	if dead := callOK("player.state", fmt.Sprintf(`{"name":"%s"}`, botB)); dead["isAlive"] != false {
		t.Fatalf("expected %s to be dead after /kill, got %v", botB, dead)
	}
	respawned := callOK("player.respawn", fmt.Sprintf(`{"name":"%s"}`, botB))
	if respawned["isAlive"] != true || respawned["health"] != respawned["maxHealth"] {
		t.Fatalf("unexpected player.respawn result: %v", respawned)
	}

	// player.command: the player is the source, and its own permission level applies.
	t.Cleanup(func() {
		runCLI("call", "server.command", "--args", fmt.Sprintf(`{"command":"deop %s"}`, botA))
	})
	callOK("server.command", fmt.Sprintf(`{"command":"deop %s"}`, botA))
	denied := callOK("player.command", fmt.Sprintf(`{"name":"%s","command":"time query daytime"}`, botA))
	if denied["success"] != false || int(denied["permissionLevel"].(float64)) != 0 {
		t.Fatalf("expected player.command to fail at permission level 0, got %v", denied)
	}
	callOK("server.command", fmt.Sprintf(`{"command":"op %s"}`, botA))
	asSelf := callOK("player.command", fmt.Sprintf(`{"name":"%s","command":"execute if entity @s[name=%s]"}`, botA, botA))
	if asSelf["success"] != true || int(asSelf["permissionLevel"].(float64)) < 2 {
		t.Fatalf("expected an op player.command to run with the player as @s, got %v", asSelf)
	}
	callOK("server.command", fmt.Sprintf(`{"command":"deop %s"}`, botA))
	callExpectErr("player.command", fmt.Sprintf(`{"name":"%s","command":"  "}`, botA), "invalid_args")

	// 5. player.messages (captures botB join system chat, sinceSeq, clear).
	msgs := callOK("player.messages", fmt.Sprintf(`{"name":"%s"}`, botA))
	msgList, _ := msgs["messages"].([]any)
	foundJoin := false
	for _, raw := range msgList {
		if m, ok := raw.(map[string]any); ok {
			if text, _ := m["text"].(string); strings.Contains(text, botB) {
				foundJoin = true
			}
		}
	}
	if !foundJoin {
		t.Fatalf("expected %s to capture join message for %s, got %v", botA, botB, msgs)
	}
	lastSeq := int(msgs["lastSeq"].(float64))
	incMsgs := callOK("player.messages", fmt.Sprintf(`{"name":"%s","sinceSeq":%d}`, botA, lastSeq))
	if arr, _ := incMsgs["messages"].([]any); len(arr) != 0 {
		t.Fatalf("expected 0 messages after sinceSeq=%d, got %v", lastSeq, incMsgs)
	}
	callOK("player.messages", fmt.Sprintf(`{"name":"%s","clear":true}`, botA))

	// player.chat: the message goes through the vanilla chat handler and reaches the other players.
	chatSeq := int(callOK("player.messages", fmt.Sprintf(`{"name":"%s"}`, botB))["lastSeq"].(float64))
	callOK("player.chat", fmt.Sprintf(`{"name":"%s","message":"hello from contract"}`, botA))
	callOK("server.wait_ticks", `{"ticks":2}`)
	chatMsgs := callOK("player.messages", fmt.Sprintf(`{"name":"%s","sinceSeq":%d}`, botB, chatSeq))
	foundChat := false
	for _, raw := range chatMsgs["messages"].([]any) {
		m := raw.(map[string]any)
		if m["kind"] == "player_chat" && strings.Contains(m["text"].(string), "hello from contract") {
			foundChat = true
		}
	}
	if !foundChat {
		t.Fatalf("expected %s to receive the chat message of %s, got %v", botB, botA, chatMsgs)
	}
	callExpectErr("player.chat", fmt.Sprintf(`{"name":"%s","message":"/time query daytime"}`, botA), "invalid_args")
	callExpectErr("player.chat", fmt.Sprintf(`{"name":"%s","message":"bad\u0007char"}`, botA), "invalid_args")

	// 6. Aim with tp, and the temporary sneak override of player.interact_block.
	// The respawn in resetBot moves botA, so read its position from the reset and not from the spawn.
	bx, _ := resetA["x"].(float64)
	by, _ := resetA["y"].(float64)
	bz, _ := resetA["z"].(float64)
	// The respawn point can have grass or snow at the feet, so build known ground: air at the feet and stone below.
	// math.Floor gives the block that holds a negative coordinate, and int() truncates toward zero.
	feetX, feetY, feetZ := int(math.Floor(bx)), int(math.Floor(by)), int(math.Floor(bz))
	groundY := feetY - 1
	callOK("server.command", fmt.Sprintf(`{"command":"setblock %d %d %d minecraft:air"}`, feetX, feetY, feetZ))
	callOK("server.command", fmt.Sprintf(`{"command":"setblock %d %d %d minecraft:stone"}`, feetX, groundY, feetZ))
	callOK("server.command", fmt.Sprintf(`{"command":"tp %s %f %f %f facing %f %f %f"}`, botA, bx, by, bz, bx, by-4, bz))

	// The respawn leaves botA not sneaking, so the override must report true and then restore false.
	interacted := callOK("player.interact_block", fmt.Sprintf(
		`{"name":"%s","x":%d,"y":%d,"z":%d,"face":"up","sneaking":true}`,
		botA, feetX, groundY, feetZ,
	))
	if interacted["sneaking"] != true || interacted["interactionResult"] == nil {
		t.Fatalf("unexpected player.interact_block result: %v", interacted)
	}
	stateAfterOverride := callOK("player.state", fmt.Sprintf(`{"name":"%s"}`, botA))
	if stateAfterOverride["sneaking"] != false {
		t.Fatalf("expected sneaking=false to be restored after the temporary override, got %v", stateAfterOverride)
	}
	lookingAt, ok := stateAfterOverride["lookingAt"].(map[string]any)
	if !ok {
		t.Fatalf("expected player.state lookingAt for %s, got %v", botA, stateAfterOverride)
	}
	if lookingAt["type"] != "block" || lookingAt["block"] != "minecraft:stone" || int(lookingAt["y"].(float64)) != groundY || lookingAt["face"] != "up" {
		t.Fatalf("expected player.state lookingAt to report the stone below %s at y %d, got %v", botA, groundY, stateAfterOverride["lookingAt"])
	}
	// Clear overhead blocks and look straight up so lookingAt reports a miss regardless of terrain.
	callOK("server.command", fmt.Sprintf(`{"command":"fill %d %d %d %d %d %d minecraft:air"}`, feetX, feetY+1, feetZ, feetX, feetY+7, feetZ))
	callOK("server.command", fmt.Sprintf(`{"command":"tp %s %f %f %f 0 -90"}`, botA, bx, by, bz))
	stateSky := callOK("player.state", fmt.Sprintf(`{"name":"%s"}`, botA))
	skyLook, ok := stateSky["lookingAt"].(map[string]any)
	if !ok || skyLook["type"] != "miss" {
		t.Fatalf("expected player.state lookingAt type miss when looking into the sky, got %v", stateSky["lookingAt"])
	}
	callOK("server.command", fmt.Sprintf(`{"command":"effect give %s minecraft:speed 30 1"}`, botA))
	callOK("server.command", fmt.Sprintf(`{"command":"experience add %s 3 levels"}`, botA))
	stateWithEffects := callOK("player.state", fmt.Sprintf(`{"name":"%s"}`, botA))
	effects, _ := stateWithEffects["effects"].([]any)
	if len(effects) != 1 || effects[0].(map[string]any)["effect"] != "minecraft:speed" || int(effects[0].(map[string]any)["amplifier"].(float64)) != 1 {
		t.Fatalf("expected one minecraft:speed effect with amplifier 1, got %v", stateWithEffects["effects"])
	}
	if int(stateWithEffects["experienceLevel"].(float64)) < 3 {
		t.Fatalf("expected experienceLevel >= 3, got %v", stateWithEffects["experienceLevel"])
	}
	callOK("server.command", fmt.Sprintf(`{"command":"effect clear %s"}`, botA))

	// 7. player.use_item (holdTicks, release, invalid combo).
	callOK("player.use_item", fmt.Sprintf(`{"name":"%s","holdTicks":10}`, botA))
	callOK("player.use_item", fmt.Sprintf(`{"name":"%s","release":true}`, botA))
	callExpectErr("player.use_item", fmt.Sprintf(`{"name":"%s","release":true,"holdTicks":5}`, botA), "invalid_args")

	// 8. world.nearby + player.break_block.
	nearby := callOK("world.nearby", fmt.Sprintf(`{"player":"%s","radius":3,"maxBlocks":5}`, botA))
	nearbyEntities, _ := nearby["entities"].([]any)
	if len(nearbyEntities) == 0 {
		t.Fatalf("expected non-empty nearby entities around %s, got %v", botA, nearby)
	}
	for _, raw := range nearbyEntities {
		ent := raw.(map[string]any)
		if entType, _ := ent["entityType"].(string); entType == "" {
			t.Fatalf("expected world.nearby entity to include entityType, got %v", ent)
		}
	}
	blocks, _ := nearby["blocks"].([]any)
	if len(blocks) == 0 {
		t.Fatalf("expected non-empty nearby blocks around %s, got %v", botA, nearby)
	}
	firstBlock := blocks[0].(map[string]any)
	firstX, firstY, firstZ := int(firstBlock["x"].(float64)), int(firstBlock["y"].(float64)), int(firstBlock["z"].(float64))
	broken := callOK("player.break_block", fmt.Sprintf(
		`{"name":"%s","x":%d,"y":%d,"z":%d,"instant":true}`,
		botA, firstX, firstY, firstZ,
	))
	if broken["name"] != botA || broken["action"] != "break_block" || broken["status"] != "completed" || int(broken["ticks"].(float64)) != 0 || broken["previousBlock"] != firstBlock["block"] || broken["block"] != "minecraft:air" {
		t.Fatalf("unexpected player.break_block instant result: %v", broken)
	}
	airBreak := callOK("player.break_block", fmt.Sprintf(
		`{"name":"%s","x":%d,"y":%d,"z":%d,"instant":true}`,
		botA, firstX, firstY, firstZ,
	))
	if airBreak["name"] != botA || airBreak["action"] != "break_block" || airBreak["status"] != "failed" || int(airBreak["ticks"].(float64)) != 0 || airBreak["previousBlock"] != "minecraft:air" || airBreak["block"] != "minecraft:air" {
		t.Fatalf("expected player.break_block instant on air to fail with previousBlock minecraft:air, got %v", airBreak)
	}
	// The block tools reject a block 20 blocks away, unless ignoreReach is true.
	farX, farY, farZ := int(bx)+20, int(by), int(bz)
	t.Cleanup(func() {
		runCLI("call", "server.command", "--args", fmt.Sprintf(`{"command":"setblock %d %d %d minecraft:air"}`, farX, farY, farZ))
	})
	callOK("server.command", fmt.Sprintf(`{"command":"setblock %d %d %d minecraft:stone"}`, farX, farY, farZ))
	farBlock := fmt.Sprintf(`"name":"%s","x":%d,"y":%d,"z":%d`, botA, farX, farY, farZ)
	callExpectErr("player.interact_block", "{"+farBlock+"}", "invalid_args")
	callOK("player.interact_block", "{"+farBlock+`,"ignoreReach":true}`)
	callExpectErr("player.break_block", "{"+farBlock+"}", "invalid_args")
	if farBroken := callOK("player.break_block", "{"+farBlock+`,"instant":true,"ignoreReach":true}`); farBroken["status"] != "completed" {
		t.Fatalf("expected player.break_block with ignoreReach to break the far block, got %v", farBroken)
	}
	callExpectErr("player.break_block", "{"+farBlock+`,"instant":true,"face":"up"}`, "invalid_args")

	// world.entity_count: a small query without a radius limit.
	playerCount := callOK("world.entity_count", `{"dimension":"minecraft:overworld","type":"minecraft:player"}`)
	if int(playerCount["total"].(float64)) < 2 {
		t.Fatalf("expected at least 2 players in world.entity_count, got %v", playerCount)
	}
	allCount := callOK("world.entity_count", "")
	if allCount["total"].(float64) < playerCount["total"].(float64) {
		t.Fatalf("expected the count over all dimensions to include the players, got %v", allCount)
	}
	callExpectErr("world.entity_count", `{"type":"minecraft:not_an_entity"}`, "invalid_args")

	// player.break_block in the default mining mode, with player.wait_action and player.cancel_action:
	// survival mining takes real ticks.
	callExpectErr("player.wait_action", fmt.Sprintf(`{"name":"%s"}`, botB), "invalid_args")
	// botB respawned earlier, so read its current position.
	posB := callOK("player.state", fmt.Sprintf(`{"name":"%s"}`, botB))
	mx, my, mz := int(math.Floor(posB["x"].(float64))), int(math.Floor(posB["y"].(float64))), int(math.Floor(posB["z"].(float64)))
	mineX := mx + 1
	t.Cleanup(func() {
		runCLI("call", "server.command", "--args", fmt.Sprintf(`{"command":"setblock %d %d %d minecraft:air"}`, mineX, my, mz))
	})
	callOK("server.command", fmt.Sprintf(`{"command":"clear %s"}`, botB))
	callOK("server.command", fmt.Sprintf(`{"command":"setblock %d %d %d minecraft:stone"}`, mineX, my, mz))
	started := callOK("player.break_block", fmt.Sprintf(`{"name":"%s","x":%d,"y":%d,"z":%d}`, botB, mineX, my, mz))
	if started["status"] != "running" || started["action"] != "break_block" {
		t.Fatalf("unexpected player.break_block start result: %v", started)
	}
	callOK("server.wait_ticks", `{"ticks":5}`)
	canceled := callOK("player.cancel_action", fmt.Sprintf(`{"name":"%s"}`, botB))
	if canceled["canceled"] != true {
		t.Fatalf("expected player.cancel_action to cancel the mining, got %v", canceled)
	}
	afterCancel := callOK("player.wait_action", fmt.Sprintf(`{"name":"%s"}`, botB))
	if afterCancel["status"] != "canceled" {
		t.Fatalf("expected a canceled mine action, got %v", afterCancel)
	}
	if stone := callOK("server.command", fmt.Sprintf(`{"command":"execute if block %d %d %d minecraft:stone"}`, mineX, my, mz)); stone["success"] != true {
		t.Fatalf("expected the stone to stay after the cancel, got %v", stone)
	}

	// Coarse dirt breaks by hand in 15 ticks, and the action ends after the 5-tick destroy delay.
	// Grass does not spread onto coarse dirt, so the block cannot change during the mining.
	callOK("server.command", fmt.Sprintf(`{"command":"setblock %d %d %d minecraft:coarse_dirt"}`, mineX, my, mz))
	callOK("player.break_block", fmt.Sprintf(`{"name":"%s","x":%d,"y":%d,"z":%d}`, botB, mineX, my, mz))
	mined := callOK("player.wait_action", fmt.Sprintf(`{"name":"%s"}`, botB))
	if mined["name"] != botB || mined["action"] != "break_block" || mined["status"] != "completed" || mined["previousBlock"] != "minecraft:coarse_dirt" || mined["block"] != "minecraft:air" {
		t.Fatalf("unexpected player.break_block result: %v", mined)
	}
	if ticks := int(mined["ticks"].(float64)); ticks < 18 || ticks > 25 {
		t.Fatalf("expected coarse dirt to take about 20 ticks with the destroy delay, got %d", ticks)
	}
	// The default mode checks the reach at call time, and ignoreReach lets the action start,
	// where the server then refuses to break a block out of reach.
	farArgs := fmt.Sprintf(`"name":"%s","x":%d,"y":%d,"z":%d`, botB, mx+20, my, mz)
	callExpectErr("player.break_block", "{"+farArgs+"}", "invalid_args")
	if farStart := callOK("player.break_block", "{"+farArgs+`,"ignoreReach":true}`); farStart["status"] != "running" {
		t.Fatalf("unexpected player.break_block start result out of reach with ignoreReach: %v", farStart)
	}
	if farRes := callOK("player.wait_action", fmt.Sprintf(`{"name":"%s"}`, botB)); farRes["status"] != "failed" {
		t.Fatalf("expected a failed mining action out of reach with ignoreReach, got %v", farRes)
	}

	// player.walk: a course high above botB with a 1-block step and a 4-block drop onto a lower floor.
	floorY := my + 30
	x0, z0 := mx, mz
	t.Cleanup(func() {
		runCLI("call", "server.command", "--args", fmt.Sprintf(`{"command":"fill %d %d %d %d %d %d minecraft:air"}`, x0-1, floorY-4, z0-1, x0+11, floorY+4, z0+1))
	})
	callOK("server.command", fmt.Sprintf(`{"command":"fill %d %d %d %d %d %d minecraft:air"}`, x0-1, floorY-4, z0-1, x0+11, floorY+4, z0+1))
	callOK("server.command", fmt.Sprintf(`{"command":"fill %d %d %d %d %d %d minecraft:stone"}`, x0, floorY, z0-1, x0+6, floorY, z0+1))
	callOK("server.command", fmt.Sprintf(`{"command":"setblock %d %d %d minecraft:stone"}`, x0+3, floorY+1, z0))
	callOK("server.command", fmt.Sprintf(`{"command":"fill %d %d %d %d %d %d minecraft:stone"}`, x0+7, floorY-4, z0-1, x0+10, floorY-4, z0+1))
	callOK("server.command", fmt.Sprintf(`{"command":"fill %d %d %d %d %d %d minecraft:stone"}`, x0+6, floorY-3, z0-1, x0+6, floorY, z0+1))
	callOK("server.command", fmt.Sprintf(`{"command":"tp %s %f %d %f"}`, botB, float64(x0)+0.5, floorY+1, float64(z0)+0.5))
	walkStart := callOK("player.walk", fmt.Sprintf(`{"name":"%s","x":%f,"y":%d,"z":%f}`, botB, float64(x0)+9.5, floorY-3, float64(z0)+0.5))
	if walkStart["status"] != "running" || walkStart["action"] != "walk" {
		t.Fatalf("unexpected player.walk start result: %v", walkStart)
	}
	walked := callOK("player.wait_action", fmt.Sprintf(`{"name":"%s"}`, botB))
	if walked["status"] != "completed" || walked["distance"].(float64) > 1.0 || int(math.Floor(walked["y"].(float64))) != floorY-3 {
		t.Fatalf("expected player.walk to reach the lower floor, got %v", walked)
	}
	if ticks := int(walked["ticks"].(float64)); ticks < 20 {
		t.Fatalf("expected a walk of 9 blocks to take at least 20 ticks, got %d", ticks)
	}
	if landed := callOK("player.state", fmt.Sprintf(`{"name":"%s"}`, botB)); landed["health"].(float64) >= landed["maxHealth"].(float64) {
		t.Fatalf("expected fall damage after the 4-block drop, got health %v", landed["health"])
	}
	callOK("player.walk", fmt.Sprintf(`{"name":"%s","x":%f,"y":%d,"z":%f}`, botB, float64(x0)+0.5, floorY+1, float64(z0)+0.5))
	if blocked := callOK("player.wait_action", fmt.Sprintf(`{"name":"%s"}`, botB)); blocked["status"] != "failed" || blocked["reason"] != "Player is stuck" {
		t.Fatalf("expected player.walk to fail against the 4-block wall, got %v", blocked)
	}
	// A sneaking walk stops at the edge of the upper floor, after the step, and does not drop to the lower floor.
	callOK("server.command", fmt.Sprintf(`{"command":"tp %s %f %d %f"}`, botB, float64(x0)+4.5, floorY+1, float64(z0)+0.5))
	beforeSneak := callOK("player.state", fmt.Sprintf(`{"name":"%s"}`, botB))
	callOK("player.walk", fmt.Sprintf(`{"name":"%s","x":%f,"y":%d,"z":%f,"sneaking":true}`, botB, float64(x0)+9.5, floorY-3, float64(z0)+0.5))
	sneaked := callOK("player.wait_action", fmt.Sprintf(`{"name":"%s"}`, botB))
	if sneaked["status"] != "failed" || sneaked["reason"] != "Player is stuck" || int(math.Floor(sneaked["y"].(float64))) != floorY+1 {
		t.Fatalf("expected the sneaking walk to stop at the edge, got %v", sneaked)
	}
	afterSneak := callOK("player.state", fmt.Sprintf(`{"name":"%s"}`, botB))
	if afterSneak["sneaking"] != false || afterSneak["health"].(float64) < beforeSneak["health"].(float64) {
		t.Fatalf("expected a not sneaking player without damage after the sneaking walk, got %v", afterSneak)
	}

	// 9. Inventory and entity tools (use server.command /give to test real item drop).
	giveRes := callOK("server.command", fmt.Sprintf(`{"command":"/give %s minecraft:stone 2"}`, botA))
	if giveRes["success"] != true {
		t.Fatalf("expected /give via server.command to succeed, got %v", giveRes)
	}
	slotRes := callOK("player.select_slot", fmt.Sprintf(`{"name":"%s","slot":0}`, botA))
	if int(slotRes["selectedSlot"].(float64)) != 0 || slotRes["item"] != "minecraft:stone" {
		t.Fatalf("expected slot 0 to hold minecraft:stone, got %v", slotRes)
	}
	dropRes := callOK("container.click", fmt.Sprintf(`{"name":"%s","slot":36,"button":0,"clickType":"throw"}`, botA))
	slotItem, ok := dropRes["slotItem"].(map[string]any)
	if !ok || slotItem["item"] != "minecraft:stone" || int(slotItem["count"].(float64)) != 1 {
		t.Fatalf("expected container.click throw to drop 1 stone leaving 1, got %v", dropRes)
	}
	// The walk course leaves botB far away, so bring it next to botA for the near-range checks.
	callOK("server.command", fmt.Sprintf(`{"command":"execute at %s run tp %s ~1 ~ ~"}`, botA, botB))
	interactEnt := callOK("player.interact_entity", fmt.Sprintf(`{"name":"%s","uuid":"%s"}`, botA, uuidB))
	if interactEnt["entityType"] != "minecraft:player" {
		t.Fatalf("expected player.interact_entity to include entityType, got %v", interactEnt)
	}
	attackEnt := callOK("player.attack_entity", fmt.Sprintf(`{"name":"%s","uuid":"%s"}`, botA, uuidB))
	if attackEnt["entityType"] != "minecraft:player" {
		t.Fatalf("expected player.attack_entity to include entityType, got %v", attackEnt)
	}
	callExpectErr("player.attack_entity", fmt.Sprintf(`{"name":"%s","uuid":"%s"}`, botA, uuidA), "invalid_args")
	// The entity tools reject an entity 20 blocks away, unless ignoreReach is true.
	callOK("server.command", fmt.Sprintf(`{"command":"execute at %s run tp %s ~20 ~ ~"}`, botA, botB))
	farEntity := fmt.Sprintf(`"name":"%s","uuid":"%s"`, botA, uuidB)
	callExpectErr("player.interact_entity", "{"+farEntity+"}", "invalid_args")
	callOK("player.interact_entity", "{"+farEntity+`,"ignoreReach":true}`)
	callExpectErr("player.attack_entity", "{"+farEntity+"}", "invalid_args")
	callOK("player.attack_entity", "{"+farEntity+`,"ignoreReach":true}`)

	// 10. Container tools.
	cState := callOK("container.state", fmt.Sprintf(`{"name":"%s"}`, botA))
	if cState["menuType"] != "minecraft:inventory" || int(cState["slotCount"].(float64)) != 46 {
		t.Fatalf("unexpected container.state result: %v", cState)
	}
	cSlots, _ := cState["slots"].([]any)
	if len(cSlots) == 0 {
		t.Fatalf("expected non-empty container.state slots for %s, got %v", botA, cState)
	}
	for _, raw := range cSlots {
		slotObj := raw.(map[string]any)
		if _, hasSlot := slotObj["slot"]; !hasSlot {
			t.Fatalf("expected container.state slot entry to include slot, got %v", slotObj)
		}
		if _, hasIndex := slotObj["index"]; hasIndex {
			t.Fatalf("expected container.state slot entry not to include index, got %v", slotObj)
		}
	}
	callOK("container.click", fmt.Sprintf(`{"name":"%s","slot":36,"button":0,"clickType":"pickup"}`, botA))
	callExpectErr("container.click", fmt.Sprintf(`{"name":"%s","slot":99}`, botA), "invalid_args")
	cClose := callOK("container.close", fmt.Sprintf(`{"name":"%s"}`, botA))
	if cClose["closed"] != false {
		t.Fatalf("expected closed=false when no external container is open, got %v", cClose)
	}

	// End exit: the simulated player answers the credits with a respawn, and later tools see the new player.
	// A separate bot keeps a failed run from leaving botA in the End for the next run.
	const botEnd = "ContractEnd"
	t.Cleanup(func() {
		runCLI("call", "server.command", "--args", `{"command":"execute in minecraft:the_end run fill 99 59 -1 105 62 1 minecraft:air"}`)
		runCLI("call", "player.despawn", "--args", fmt.Sprintf(`{"name":"%s"}`, botEnd))
	})
	callOK("player.spawn", fmt.Sprintf(`{"name":"%s","gameMode":"creative"}`, botEnd))
	if endState := callOK("player.state", fmt.Sprintf(`{"name":"%s"}`, botEnd)); endState["isAlive"] != true {
		callOK("player.respawn", fmt.Sprintf(`{"name":"%s"}`, botEnd))
	}
	// The teleport loads the End chunk, and the commands below need it loaded.
	callOK("server.command", fmt.Sprintf(`{"command":"execute in minecraft:the_end run tp %s 100.5 60 0.5"}`, botEnd))
	callOK("server.wait_ticks", `{"ticks":20}`)
	for _, command := range []string{
		"execute in minecraft:the_end run fill 99 59 -1 105 59 1 minecraft:obsidian",
		"execute in minecraft:the_end run fill 99 60 -1 105 62 1 minecraft:air",
		"execute in minecraft:the_end run setblock 102 60 0 minecraft:end_portal",
	} {
		if res := callOK("server.command", fmt.Sprintf(`{"command":"%s"}`, command)); res["success"] != true && !strings.Contains(fmt.Sprint(res["output"]), "Could not set") && !strings.Contains(fmt.Sprint(res["output"]), "No blocks were filled") {
			t.Fatalf("End course command %q failed: %v", command, res)
		}
	}
	callOK("server.command", fmt.Sprintf(`{"command":"execute in minecraft:the_end run tp %s 100.5 60 0.5"}`, botEnd))
	callOK("player.walk", fmt.Sprintf(`{"name":"%s","x":104.5,"y":60,"z":0.5}`, botEnd))
	callOK("player.wait_action", fmt.Sprintf(`{"name":"%s"}`, botEnd))
	callOK("server.wait_ticks", `{"ticks":5}`)
	afterEnd := callOK("player.state", fmt.Sprintf(`{"name":"%s"}`, botEnd))
	if afterEnd["dimension"] != "minecraft:overworld" || afterEnd["isAlive"] != true {
		t.Fatalf("expected %s to return to the overworld after the End exit, got %v", botEnd, afterEnd)
	}

	// 11. Explicit despawn.
	despA := callOK("player.despawn", fmt.Sprintf(`{"name":"%s"}`, botA))
	despB := callOK("player.despawn", fmt.Sprintf(`{"name":"%s"}`, botB))
	if despA["despawned"] != true || despB["despawned"] != true {
		t.Fatalf("unexpected despawn results: %v / %v", despA, despB)
	}
}
