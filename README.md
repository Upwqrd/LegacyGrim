# LegacyGrim — fork features

A GrimAC fork for **Folia 1.21.11** with support for additional movement, mining, building, and crystal PvP modules. The features below describe the current source code.

[Detailed rules and build instructions](README-FORK.md)

## Features

### Movement and flight

| Feature | Allowed behavior and limits |
|---|---|
| **EntitySpeed** | Faster movement on controlled mounts and vehicles, up to **60 km/h** horizontally. |
| **Strafe** | Strafe is allowed. |
| **Step / ReverseStep** | Step up or down **2 blocks** by default; `step-height` can be set from 0 to 2 blocks. ReverseStep is disabled in cobwebs. |
| **ElytraFly Control** | Defaults to **100 km/h horizontally**, **10 km/h vertically**, and a maximum rise of **10 blocks above the start of the current flight**. Speed limits are configurable in `elytra-control`. |
| **Scaffold Tower Plain** | Vertical ascent by placing blocks underneath the player is allowed. |
| **FastWeb** | Allows up to **60%** of pre-web horizontal movement. Once web slowdown is active, the FastWeb allowance is capped at **10.34 km/h** vertically at 20 TPS. Disabled during elytra gliding and on the first tick after gliding. |
| **NoSlow** | Movement and sprinting without item-use slowdown. |
| **Velocity** | Cancelling hit and explosion knockback is allowed. |

Speeds are listed at **20 TPS**. Normal boat acceleration on ice, firework boosts, and elytra dives are preserved.

### Mining, building, and PvP

| Feature | Rule |
|---|---|
| **InstantRebreak / Silent mining** | Silent mining and instant rebreaking are allowed for blocks softer than obsidian, including ender chests. Obsidian and harder blocks require a fresh mining cycle. |
| **Packet Criticals** | Packet criticals require standing still by default. Set `legacygrim.packet-criticals.only-standing` to `false` to allow them while moving. Vanilla jump criticals are unaffected. |
| **KillAura without rotations** | Attacking players and mobs without turning toward the target is allowed; reach checks still apply. |
| **Block placement limit** | Defaults to **3 placements per server tick** per player, shared by both hands. Configurable in `BlockPlaceLimit`. |
| **Crystal placement rate** | Defaults to **10 placements/s** across both hands. The main hand is limited to **7/s** for one second after a swap. Configurable in `CrystalPlaceLimit` and `CrystalSilentSwapPlaceLimit`. FasterCrystals is supported. |
| **Crystal silent swap** | Same-tick placement is allowed by default. Set `AllowCrystalSilentSwap: false` to require waiting until the next tick. |
| **Crystal attack reach** | Up to **4.5 blocks**. Attack reach for players and other entities is unchanged. |
| **Crystal placement without rotation checks** | RotationPlace checks are disabled for crystals. |

### Protection and compatibility

- **FakeFly:** Elytra flight while wearing a chestplate is blocked.
- **Pearl phase protection:** throws directly into adjacent blocks are blocked. Configurable in `PearlPhasePrevention`.
- **Push out of blocks:** moves the player upward to free space, up to 3 blocks. Configurable in `PushOutOfBlocks`. Falling blocks are excluded.
- **Actions inside full blocks:** item use, block and crystal placement, and entity interaction are blocked. Food is allowed. Movement, attacks, and mining remain available. Falling blocks are excluded.
- **Multitask:** separate installation options are described [below](#multitask).

## Fork settings

The [default config](common/src/main/resources/config/en.yml) and [Russian config](common/src/main/resources/config/ru.yml) group fork settings under `legacygrim`. Version 15 migrates older keys and keeps existing overrides. The updater saves a backup before migration.

```yaml
legacygrim:
    step-height: 2.0
    reverse-step: true
    strafe:
        enabled: true
        base-speed: 0.2873
        water: true
        lava: true
    entity-speed:
        enabled: true
        max-kmh: 60.0
    fast-web:
        enabled: true
        movement-multiplier: 0.6
        vertical-speed-kmh: 10.34
    elytra-control:
        enabled: true
        horizontal-speed-kmh: 100.0
        vertical-speed-kmh: 10.0
        max-rise-blocks: 10.0
    glide-equip-delay-ticks: 2
    scaffold-tower: true
    no-slow: true
    velocity:
        knockback: true
        explosion: true
        fluid-push: true

    allow-attacks-without-rotation: true
    block-swap-tick-attacks: true
    packet-criticals:
        enabled: true
        only-standing: true
        pairs-per-second: 20
        burst: 4
    allow-crystal-attacks-without-rotation: true
    allow-crystal-placement-without-rotation: true
    crystal-reach: 4.5
    AllowCrystalSilentSwap: true
    CrystalPlaceLimit: 10
    CrystalSilentSwapPlaceLimit: 7

    BlockPlaceLimit: 3
    speed-mine:
        enabled: true
        instant-rebreak: true
        hardness-below: 50.0
    PearlPhasePrevention: true
    PushOutOfBlocks: true
    push-out-height: 3
    block-embedded-actions: true
    FoodMultitask: false
```

Use `/grim reload` to apply the settings. Placement limits use 0 to disable the corresponding limit. Step accepts 0–2 blocks. ReverseStep requires Strafe. Velocity switches allow cancellation when enabled. Disabling them restores Grim's checks and configured thresholds. Crystal reach only extends the normal range. The swap cap applies to the main hand for one second after a swap and cannot raise the shared cap.

The FastWeb multiplier applies to pre-web movement. The vertical limit applies once slowdown is active. Elytra Control limits the rise per flight. Teleporting resets the height reference. Set `max-rise-blocks` to -1 for unlimited rise.

SpeedMine controls the second target and late tool changes. InstantRebreak has its own switch and applies strictly below the configured hardness, capped at 50. Hard-block timing and server confirmation remain mandatory.

See [README-FORK.md](README-FORK.md) for detailed rules and build commands.


## Multitask

The main LegacyGrim branches do not include a built-in Multitask implementation. Three options are available:

- **Plugin reflection:** use the [1.21.11-multitask](https://github.com/Upwqrd/LegacyGrim/tree/1.21.11-multitask) or [26.3-multitask](https://github.com/Upwqrd/LegacyGrim/tree/26.3-multitask) branch. Set `legacygrim.FoodMultitask` to `true` and restart the server.
- **Server fork:** use [Paper-multitask](https://github.com/Upwqrd/Paper-multitask), [Folia-multitask](https://github.com/Upwqrd/Folia-multitask), or [Canvas-multitask](https://github.com/Upwqrd/Canvas-multitask). Choose the `<version>-multitask` branch matching your server.
- **Java agent:** use [MultitaskAgent](https://github.com/Upwqrd/MultitaskAgent). Add `-javaagent:multitask-agent.jar` before `-jar` in the startup command and restart the server.

Verified LegacyGrim configuration for a server fork or Java agent:

```yaml
reset-item-usage-on-item-update: false
reset-item-usage-on-attack: false
reset-item-usage-on-slot-change: false
reset-item-usage-on-item-use: false
```

Otherwise, LegacyGrim may interrupt item use even when the server fork or agent preserves it.

<div align="center">
 <h1>GrimAC</h1>

 <div>
  <a href="https://github.com/GrimAnticheat/Grim/actions/workflows/gradle-publish.yml">
   <img alt="Workflow" src="https://img.shields.io/github/actions/workflow/status/GrimAnticheat/Grim/gradle-publish.yml?style=flat&logo=github"/>
  </a>&nbsp;&nbsp;
  <a href="https://modrinth.com/plugin/grimac">
   <img alt="Modrinth" src="https://img.shields.io/modrinth/v/LJNGWSvH?style=flat&label=version&logo=modrinth">
  </a>&nbsp;&nbsp;
  <a href="https://modrinth.com/plugin/grimac#download">
   <img alt="Downloads" src="https://img.shields.io/modrinth/dt/LJNGWSvH?style=flat&logo=modrinth&label=downloads&link=https%3A%2F%2Fmodrinth.com%2Fplugin%2Fgrimac%23download">
  </a>&nbsp;&nbsp;
  <a href="https://discord.grim.ac">
   <img alt="Discord" src="https://img.shields.io/discord/811396969670901800?style=flat&label=discord&logo=discord">
  </a>
 </div>
 <br>
</div>

GrimAC is an open source Minecraft anticheat designed to support the latest versions of Minecraft.
It currently supports Minecraft versions 1.8–26.3. Geyser players are fully exempt from the anticheat to prevent false positives.
This project is considered feature-complete for the 2.0 (open-source) branch. If you would like a bug fix or enhancement and cannot sponsor the work, pull requests are welcome.
A premium version is planned, which will offer additional subscription-based paid checks, such as heuristics.

## Downloads

- Latest updates:
  - **[Modrinth](https://modrinth.com/plugin/grimac)** *(recommended)*
  - GitHub
  artifacts: [Bukkit](https://nightly.link/GrimAnticheat/Grim/workflows/gradle-publish/2.0/grimac-bukkit.zip), [Fabric](https://nightly.link/GrimAnticheat/Grim/workflows/gradle-publish/2.0/grimac-fabric.zip) *(bleeding edge)*
- Major releases only:
  - ~~[Hangar](https://hangar.papermc.io/GrimAnticheat/GrimAnticheat)~~
  - ~~[SpigotMC](https://www.spigotmc.org/resources/grim-anticheat.99923/)~~

## Requirements & Installation

- Java 17 or higher. *For more details, see [Updating-to-Java-17](https://github.com/GrimAnticheat/Grim/wiki/Updating-to-Java-17).*
- A Spigot, Paper, Folia, or Fabric server environment. *For more details, see [Supported-environments](https://github.com/GrimAnticheat/Grim/wiki/Supported-environments).*

If you use a proxy such as Velocity or BungeeCord:
- If you use Geyser, Floodgate must be installed on the backend server (where Grim is) so Grim can access the Floodgate API.
- If you use ViaVersion, it must be installed on the backend server (where Grim is) ONLY.
  Grim does not support having ViaVersion installed on the proxy, even if it is also installed on the backend.

## Resources

- For documentation and examples visit the [Wiki](https://github.com/GrimAnticheat/Grim/wiki).
- For answers to commonly asked questions visit the [FAQ](https://github.com/GrimAnticheat/Grim/wiki/FAQ).
- For community support and project discussion join our [Discord](https://discord.grim.ac).

## Pull Requests

See [Contributing](CONTRIBUTING.md) for more information about contributing and what our guidelines
are.

## Developer Plugin API

Grim's plugin API allows you to integrate Grim into your own plugins. Visit
the [plugin API repository](https://github.com/GrimAnticheat/GrimAPI) for the source code and more
information.

## Compiling From Source

1. `git clone https://github.com/GrimAnticheat/Grim.git`
2. `cd Grim`
3. `./gradlew build`
4. The final jars will compile into the `<platform>/build/libs` folders

## Grim Supremacy

What makes Grim stand out against other anticheats?

### Movement Simulation Engine

* We have a 1:1 replication of the player's possible movements
    * This covers everything from basic walking, swimming, knockback, cobwebs, to bubble columns
    * It even covers riding entities from boats to pigs to striders
* Built upon covering edge cases to confirm accuracy
* 1.13+ clients on 1.13+ servers, 1.12- clients on 1.13+ servers, 1.13+ clients on 1.12- servers,
  and 1.12- clients on 1.12- servers are all supported regardless of the large technical changes
  between these versions.
* The order of collisions depends on the client version and is correct
* Accounts for minor bounding box differences between versions, for example:
    * Single glass panes will be a + shape for 1.7-1.8 players and * for 1.9+ players
    * 1.13+ clients on 1.8 servers see the + glass pane hitbox due to ViaVersion
    * Many other blocks have this extreme attention to detail.
    * Waterlogged blocks do not exist for 1.12 or below players
    * Blocks that do not exist in the client's version use ViaVersion's replacement block
    * Block data that cannot be translated to previous versions is replaced correctly
    * All vanilla collision boxes have been implemented

### Fully asynchronous and multithreaded design

* All movement checks and the overwhelming majority of listeners run on the Netty thread
* The anticheat can scale to many hundreds of players, if not more
* Thread safety is carefully thought out
* The next core allows for this design

### Full world replication

* The anticheat keeps a replica of the world for each player
* The replica is created by listening to chunk data packets, block places, and block changes
* On all versions, chunks are compressed to 16-64 kb per chunk using palettes
* Using this cache, the anticheat can safely access the world state
* Per player, the cache allows for multithreaded design
* Sending players fake blocks with packets is safe and does not lead to falses
* The world is recreated for each player to allow lag compensation
* Client sided blocks cause no issues with packet based blocks. Block glitching does not false the
  anticheat.

### Latency compensation

* World changes are queued until they reach the player
* This means breaking blocks under a player does not false the anticheat
* Everything from flying status to movement speed will be latency compensated

### Inventory compensation

* The player's inventory is tracked to prevent ghost blocks at high latency, and other errors

### Secure by design, not obscurity

* All systems are designed to be highly secure and mathematically impossible to bypass
* For example, the prediction engine knows all possible movements and cannot be bypassed
