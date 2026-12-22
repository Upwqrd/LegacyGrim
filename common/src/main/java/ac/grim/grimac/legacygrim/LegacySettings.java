package ac.grim.grimac.legacygrim;

import ac.grim.grimac.api.config.ConfigManager;

// Published as one immutable snapshot. No YAML lookups on packet or region threads.
public final class LegacySettings {
    private static volatile LegacySettings current = new LegacySettings(null);

    public static LegacySettings get() {
        return current;
    }

    public static void reload(ConfigManager config) {
        current = new LegacySettings(config);
    }

    public final boolean strafe, waterStrafe, lavaStrafe, reverseStep, scaffoldTower;
    public final boolean fastWeb, noSlow, cancelKnockback, cancelExplosion, cancelFluidPush;
    public final double entitySpeed, webMultiplier, webVertical, strafeBase;
    public final boolean livingNoRotate, crystalNoRotate, crystalPlaceNoRotate, crystalSilentSwap;
    public final boolean blockSwapAttacks, pearlProtection, pushOut, blockEmbeddedActions;
    public final boolean speedMine, instantRebreak, protectMovingCrystals;
    public final double crystalReach, rebreakHardness;
    public final int blockLimit, crystalLimit, swapLimit, pushHeight, glideDelay, pistonCooldownTicks;
    public final boolean criticalOnlyStanding;
    public final int criticalRate, criticalBurst;

    private LegacySettings(ConfigManager config) {
        Values v = new Values(config);
        strafe = v.flag("strafe.enabled");
        waterStrafe = v.flag("strafe.water");
        lavaStrafe = v.flag("strafe.lava");
        strafeBase = v.number("strafe.base-speed", 0.2873, 0, 1);
        reverseStep = v.flag("reverse-step");
        scaffoldTower = v.flag("scaffold-tower");
        entitySpeed = v.flag("entity-speed.enabled") ? v.number("entity-speed.max-kmh", 60, 0, 360) / 72 : 0;
        fastWeb = v.flag("fast-web.enabled");
        webMultiplier = v.number("fast-web.movement-multiplier", 0.6, 0, 1);
        webVertical = v.number("fast-web.vertical-speed-kmh", 10.34, 0, 72) / 72;
        noSlow = v.flag("no-slow");
        cancelKnockback = v.flag("velocity.knockback");
        cancelExplosion = v.flag("velocity.explosion");
        cancelFluidPush = v.flag("velocity.fluid-push");
        glideDelay = v.integer("glide-equip-delay-ticks", 2, 0, 100);

        livingNoRotate = v.flag("allow-attacks-without-rotation");
        crystalNoRotate = v.flag("allow-crystal-attacks-without-rotation");
        crystalPlaceNoRotate = v.flag("allow-crystal-placement-without-rotation");
        crystalReach = v.number("crystal-reach", 4.5, 0, 10);
        protectMovingCrystals = config != null && config.getBooleanElse("legacygrim.experimental.protect-moving-crystals", false);
        pistonCooldownTicks = v.integer("experimental.piston-push-cooldown-ticks", 20, 0, 100);
        blockSwapAttacks = v.flag("block-swap-tick-attacks");
        criticalOnlyStanding = v.flag("packet-criticals.only-standing");
        criticalRate = v.flag("packet-criticals.enabled") ? v.integer("packet-criticals.pairs-per-second", 20, 1, 100) : 0;
        criticalBurst = v.integer("packet-criticals.burst", 4, 1, 100);

        blockLimit = v.integer("BlockPlaceLimit", 3, 0, Integer.MAX_VALUE);
        crystalSilentSwap = v.flag("AllowCrystalSilentSwap");
        crystalLimit = v.integer("CrystalPlaceLimit", 10, 0, Integer.MAX_VALUE);
        int oldLimit = config == null ? 7 : config.getIntElse("CrystalSwapPlaceLimit", 7);
        swapLimit = v.integer("CrystalSilentSwapPlaceLimit", Math.max(0, oldLimit), 0, Integer.MAX_VALUE);
        speedMine = v.flag("speed-mine.enabled");
        instantRebreak = v.flag("speed-mine.instant-rebreak");
        rebreakHardness = v.number("speed-mine.hardness-below", 50, 0, 50);
        pearlProtection = v.flag("PearlPhasePrevention");
        pushOut = v.flag("PushOutOfBlocks");
        pushHeight = v.integer("push-out-height", 3, 1, 16);
        blockEmbeddedActions = v.flag("block-embedded-actions");
    }

    private record Values(ConfigManager config) {
        boolean flag(String key) {
            return config == null || config.getBooleanElse("legacygrim." + key, config.getBooleanElse(key, true));
        }

        int integer(String key, int fallback, int min, int max) {
            if (config == null) return fallback;
            int value = config.getIntElse("legacygrim." + key, config.getIntElse(key, fallback));
            return Math.max(min, Math.min(max, value));
        }

        double number(String key, double fallback, double min, double max) {
            if (config == null) return fallback;
            double value = config.getDoubleElse("legacygrim." + key, fallback);
            return Double.isFinite(value) ? Math.max(min, Math.min(max, value)) : fallback;
        }
    }
}
