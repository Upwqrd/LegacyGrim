# LegacyGrim

Target platform: **Canvas/Folia 26.3, Java 25**. Fork branch: [folia-26.3-audited](https://github.com/Upwqrd/LegacyGrim/tree/folia-26.3-audited).
[All changes relative to upstream Grim](https://github.com/GrimAnticheat/Grim/compare/8baa16f2b55d188eea81436aaa484d19b61085cd...Upwqrd:LegacyGrim:folia-26.3-audited).

| Patch | Rule |
|---|---|
| EntitySpeed | Additional horizontal movement on controlled mounts and vehicles up to **60 km/h**: `60 / 72 = 0.833333…` blocks per tick at 20 TPS. Diagonal movement does not increase the limit. |
| Strafe | Allows recorded Strafe profiles: low jumps, turns, leaving ice, and block corners. Horizontal Strafe is allowed in lava. |
| FastWeb | Cobweb predictions can retain up to **60%** of pre-web horizontal movement. Once web slowdown is active, FastWeb limits its vertical movement allowance to **10.34 km/h** at 20 TPS. Upward movement still requires upward velocity from the movement prediction. Vanilla predictions remain available. FastWeb is disabled during elytra gliding and on the first tick after gliding. |
| Velocity | Cancelling hit/explosion knockback and water/lava flow is allowed (`Liquids Horizontal/Vertical`: 0 or 1). |
| NoSlow | Movement and sprinting without item-use slowdown are allowed. |
| ElytraFly Control | Allows controlled flight: defaults to 100 km/h horizontally, 10 km/h vertically, and a rise of up to 10 blocks above the flight start. Configurable in `elytra-control`. |
| Scaffold Tower Plain | Allows Plain with block support and compensation for one pending block confirmation. Fast ×2 receives no Timer exemptions. |
| Step / ReverseStep | Additional stepping up and down is controlled by step-height: 1 block by default, up to 2. |
| Pearls / push out | Close-range throws into solid walls or ceilings are blocked based on the flight direction. Players inside a solid block are moved upward at the same X/Z, by up to 3 blocks. |
| Actions inside blocks | When the player body intersects a full solid block, right-clicking, item use, block and crystal placement, entity interaction, and projectile launches are blocked. All food can be eaten with either hand. Water/lava, falling blocks, and partial block shapes are excluded. |
| InstantRebreak / Silent mining | Rebreaking is allowed for `0 <= hardness < obsidianHardness`. Obsidian and harder blocks require a fresh mining cycle. Ender chests are allowed. |
| Packet Criticals | A stationary packet pair: raise Y by `0.0625…0.0626`, then return exactly; X/Z remain unchanged. |
| Placement limit | **2 accepted block placements per player per server tick**. Both hands and AirPlace share one budget; a door or bed counts as one placement. |
| Crystal swap and placement rate | The crystal must be in the hand used by the server. Main-hand placement is blocked during a held-slot change tick and allowed starting on the next server tick. `CrystalPlaceLimit: 6` allows an evenly spaced 6 CPS per player across both hands; 0 disables the limit. |
| Crystals without Rotate | Placement and attacks do not require aiming; attacks are allowed within 4.5 blocks from the eyes to the nearest point on the hitbox. |
| FastWeb / WrongBreak | STOP does not create predicted air in creative mode. In survival, a cobweb that cannot be broken instantly does not receive an exemption merely because another block was previously broken instantly. |
| SilentSwap | Attacks are cancelled during a held-slot change tick and allowed starting on the next server tick. |
| FakeFly | The elytra → start flying → chestplate cycle is restricted. Control requires flight-capable equipment during movement prediction. |

Settings: `step-height: 1.0` (0 disables additional stepping; maximum 2), `PearlPhasePrevention: true`, `PushOutOfBlocks: true`, `CrystalPlaceLimit: 6` (0 disables the limit). Crystals use a 166.7 ms interval adjusted for server ticks, with no burst accumulation; cancelled placements refund the interval. Criticals: 20 pairs/s, with a reserve of 4 pairs. NoSlow/Knockback/Explosion thresholds are fixed in code; SprintC is excluded.

Multitask is maintained separately from the main branch. [Three implementation and installation options](README.md#multitask).

```powershell
git clone --branch folia-26.3-audited https://github.com/Upwqrd/LegacyGrim.git
cd LegacyGrim
.\gradlew.bat :common:build :bukkit:build -x spotlessApply -PbukkitOnly=true -PshadePE=true -Prelease=true --no-configuration-cache
```

JAR: `bukkit/build/libs/grimac-bukkit-2.3.75-26.3-port.3.jar`.
Build: Java 21 toolchain, classes compiled with `--release 17`; running 26.3 requires Java 25. Linux: `./gradlew`. PacketEvents is bundled; ServiceLoader entries are verified during the build. Keep your existing config.yml/punishments.yml files. Vehicles for older clients through ViaBackwards are not supported; chat disconnections have been observed in offline mode. Fabric and older Spigot/Paper versions have not been tested separately.
