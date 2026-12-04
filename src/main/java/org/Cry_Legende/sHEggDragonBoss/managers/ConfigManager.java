package org.Cry_Legende.sHEggDragonBoss.managers;

import org.Cry_Legende.sHEggDragonBoss.FichierConfig;
import org.Cry_Legende.sHEggDragonBoss.SHEggDragonBoss;
import org.Cry_Legende.sHEggDragonBoss.boss.BossType;
import org.Cry_Legende.sHEggDragonBoss.config.BossSettings;
import org.Cry_Legende.sHEggDragonBoss.config.CommonMessages;
import org.Cry_Legende.sHEggDragonBoss.config.ConfigReader;
import org.Cry_Legende.sHEggDragonBoss.config.CreakingSettings;
import org.Cry_Legende.sHEggDragonBoss.config.DeathSettings;
import org.Cry_Legende.sHEggDragonBoss.config.DragonSettings;
import org.Cry_Legende.sHEggDragonBoss.config.DynamicStats;
import org.Cry_Legende.sHEggDragonBoss.config.Fx;
import org.Cry_Legende.sHEggDragonBoss.config.Messages;
import org.Cry_Legende.sHEggDragonBoss.config.Rewards;
import org.Cry_Legende.sHEggDragonBoss.config.RitualSettings;
import org.Cry_Legende.sHEggDragonBoss.config.Sfx;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.potion.PotionEffectType;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Lit config.yml au démarrage et à /sheggdragonboss reload, et en tire des réglages immuables.
 * Toute la validation passe par {@link ConfigReader} : valeur inconnue = avertissement + valeur livrée.
 */
public class ConfigManager {

    private static final Pattern HOLOGRAM_NAME = Pattern.compile("[A-Za-z0-9_.-]{1,32}");

    private final SHEggDragonBoss plugin;

    private YamlConfiguration config = new YamlConfiguration();
    private CommonMessages common;
    private final Map<BossType, RitualSettings> rituals = new EnumMap<>(BossType.class);
    private final Map<Material, RitualSettings> ritualsByBlock = new HashMap<>();
    private DragonSettings dragon;
    private CreakingSettings creaking;
    private String islandPermissionName;
    private int summonVerticalSearch;
    private int warnings;

    public ConfigManager(SHEggDragonBoss plugin) {
        this.plugin = plugin;
    }

    /**
     * Lit config.yml au démarrage (le fichier est complété des options nouvelles du jar). Fichier illisible : les valeurs
     * livrées avec le plugin sont utilisées.
     */
    public void loadConfig() {
        YamlConfiguration loaded;
        try {
            loaded = read(plugin);
        } catch (IOException | InvalidConfigurationException e) {
            plugin.getLogger().severe("config.yml illisible (" + e.getMessage() + ") : les valeurs livrées avec le plugin sont utilisées.");
            loaded = new YamlConfiguration();
            try (InputStream jar = plugin.getResource("config.yml")) {
                if (jar != null) loaded.setDefaults(YamlConfiguration.loadConfiguration(new InputStreamReader(jar, StandardCharsets.UTF_8)));
            } catch (IOException ignored) {
                // Sans le fichier du jar, chaque clé prend la valeur neutre de ConfigReader
            }
        }
        apply(loaded);
    }

    /**
     * Lit config.yml (copié depuis le jar s'il manque, complété des options nouvelles du jar) sans rien remplacer : à
     * appliquer avec {@link #apply}. Lève l'erreur de lecture.
     */
    public static YamlConfiguration read(SHEggDragonBoss plugin) throws IOException, InvalidConfigurationException {
        return FichierConfig.charger(plugin, "config.yml");
    }

    /** Remplace les réglages en mémoire par ceux de {@code loaded}. */
    public void apply(YamlConfiguration loaded) {
        this.config = loaded;
        ConfigReader in = new ConfigReader(config, plugin.getLogger());
        Messages m = plugin.getMessages();

        common = new CommonMessages(
            m.text("common.no-permission"),
            m.text("common.not-on-island"),
            m.text("common.boss-already-active"));

        rituals.clear();
        ritualsByBlock.clear();
        for (BossType type : BossType.values()) {
            RitualSettings ritual = readRitual(in, m, type);
            if (ritual == null) continue;
            rituals.put(type, ritual);
            if (!ritual.enabled()) continue;
            RitualSettings previous = ritualsByBlock.putIfAbsent(ritual.block(), ritual);
            if (previous != null) {
                // Deux rituels sur le même bloc seraient indistinguables : le second est désactivé
                in.warn("Les rituels '" + previous.type().id() + "' et '" + type.id() + "' utilisent le même bloc (" + ritual.block()
                    + "). Le rituel '" + type.id() + "' est désactivé.");
                rituals.put(type, disabled(ritual));
            }
        }

        summonVerticalSearch = in.integer("summon.vertical-search", 0);

        dragon = readDragon(in, m);
        creaking = readCreaking(in, m);
        islandPermissionName = in.rawText("island-permission.name");
        if (islandPermissionName.isEmpty()) {
            in.warn("Le nom de la permission d'île ('island-permission.name') est vide : EGG_HATCH est utilisé.");
            islandPermissionName = "EGG_HATCH";
        }

        warnings = in.warnings();
        if (in.warnings() > 0) {
            plugin.getLogger().warning(in.warnings() + " avertissement(s) à la lecture de config.yml : corrigez le fichier, les valeurs livrées ont été utilisées.");
        }
    }

    // ------------------------------------------------------------------ rituels

    private RitualSettings readRitual(ConfigReader in, Messages m, BossType type) {
        String p = "rituals." + type.id() + ".";
        boolean enabled = in.bool(p + "enabled");
        Material block = in.block(p + "block");
        Material item = in.item(p + "item");
        if (block == null || item == null) {
            plugin.getLogger().severe("Le rituel '" + type.id() + "' est désactivé : bloc ou objet inutilisable (voir les avertissements ci-dessus).");
            return null;
        }

        String prefix = in.rawText(p + "hologram.name-prefix");
        if (!HOLOGRAM_NAME.matcher(prefix).matches()) {
            in.warn("Préfixe d'hologramme invalide pour '" + p + "hologram.name-prefix' : '" + prefix
                + "' (lettres, chiffres, '_', '.' et '-' seulement, 32 caractères au plus). Utilisation de 'sHE" + type.id() + "'.");
            prefix = "sHE" + type.id();
        }

        RitualSettings.Hologram hologram = new RitualSettings.Hologram(
            prefix,
            m.lines("rituals." + type.id() + ".hologram.progress"),
            m.lines("rituals." + type.id() + ".hologram.countdown"),
            in.decimal(p + "hologram.height", -64.0, 64.0),
            in.bool(p + "hologram.text-shadow"),
            in.decimal(p + "hologram.countdown-height", -64.0, 64.0),
            in.decimal(p + "hologram.countdown-scale", 0.1, 100.0));

        RitualSettings.Animation animation = new RitualSettings.Animation(
            in.decimal(p + "animation.growth", 0.0, 20.0),
            in.decimal(p + "animation.levitation", 0.0, 20.0),
            in.decimal(p + "animation.levitation-speed", 0.0, 10.0),
            in.decimal(p + "animation.wobble", 0.0, 10.0));

        String s = "sounds." + type.id() + ".";
        RitualSettings.Sounds sounds = new RitualSettings.Sounds(
            in.sfx(s + "add-item"),
            in.sfx(s + "start"),
            in.sfx(s + "countdown-tick"),
            in.decimal(s + "countdown-tick.pitch-growth", 0.0, 10.0));

        RitualSettings.Particles particles = new RitualSettings.Particles(
            in.fx(p + "particles.add-item", true),
            in.fx(p + "particles.countdown", true),
            in.decimal(p + "particles.countdown.count-growth", 0.0, 100.0));

        return new RitualSettings(
            type,
            enabled,
            block,
            item,
            in.integer(p + "required-amount", 1),
            in.integer(p + "countdown-seconds", 1),
            in.decimal(p + "spawn-offset-y", -64.0, 64.0),
            hologram,
            animation,
            sounds,
            particles,
            m.text("rituals." + type.id() + ".started"),
            m.text("rituals." + type.id() + ".locked"));
    }

    private static RitualSettings disabled(RitualSettings r) {
        return new RitualSettings(r.type(), false, r.block(), r.item(), r.requiredAmount(), r.countdownSeconds(), r.spawnOffsetY(),
            r.hologram(), r.animation(), r.sounds(), r.particles(), r.startedMessage(), r.lockedMessage());
    }

    // ------------------------------------------------------------------ boss n°1 : dragon

    private DragonSettings readDragon(ConfigReader in, Messages m) {
        String p = "bosses.dragon.";
        double meleeRange = in.decimal(p + "melee-range", 0.0);

        String fl = p + "flight.";
        DragonSettings.Flight flight = new DragonSettings.Flight(
            in.decimal(fl + "orbit-radius", 1.0, 64.0),
            in.decimal(fl + "orbit-height", -8.0, 32.0),
            in.decimal(fl + "orbit-degrees-per-tick", 0.0, 45.0));

        String ra = p + "ranged-attack.";
        DragonSettings.RangedAttack ranged = new DragonSettings.RangedAttack(
            in.bool(ra + "enabled"),
            in.integer(ra + "cooldown-ticks", 1),
            in.decimal(ra + "min-range-squared", 0.0),
            in.decimal(ra + "max-range", 1.0, 128.0),
            in.integer(ra + "fireballs", 1),
            in.integer(ra + "fireballs-per-phase", 0),
            in.sfx(ra + "sound"));

        String dv = p + "dive.";
        DragonSettings.Dive dive = new DragonSettings.Dive(
            in.bool(dv + "enabled"),
            in.integer(dv + "cooldown-ticks", 1),
            in.decimal(dv + "range", 1.0, 128.0),
            in.decimal(dv + "height", 0.0, 64.0),
            in.integer(dv + "warning-ticks", 2),
            in.integer(dv + "lock-ticks", 0),
            in.decimal(dv + "speed", 0.1, 8.0),
            in.decimal(dv + "hit-radius", 0.5, 32.0),
            in.decimal(dv + "damage", 0.0),
            in.decimal(dv + "true-damage-percent", 0.0, 100.0),
            in.decimal(dv + "knockback", 0.0, 10.0),
            in.integer(dv + "stun-ticks", 0),
            in.decimal(dv + "stun-damage-multiplier", 1.0, 10.0),
            in.sfx(dv + "warning-sound"),
            in.fx(dv + "warning-particles", false),
            in.sfx(dv + "impact-sound"),
            in.fx(dv + "impact-particles", true),
            in.fx(dv + "stun-particles", true));

        String rr = p + "roar.";
        DragonSettings.Roar roar = new DragonSettings.Roar(
            in.bool(rr + "enabled"),
            in.integer(rr + "duration-ticks", 1),
            in.decimal(rr + "radius", 0.5, 64.0),
            in.decimal(rr + "damage", 0.0),
            in.decimal(rr + "true-damage-percent", 0.0, 100.0),
            in.decimal(rr + "knockback-horizontal", 0.0, 10.0),
            in.decimal(rr + "knockback-vertical", 0.0, 10.0),
            in.sfx(rr + "start-sound"),
            in.sfx(rr + "blast-sound"),
            in.fx(rr + "aura-particles", true),
            in.fx(rr + "blast-particles", false));

        return new DragonSettings(
            in.livingEntityType(p + "entity-type"),
            m.text("bosses.dragon.name"),
            m.text("bosses.dragon.bossbar-title"),
            m.text("bosses.dragon.bossbar-roar-title"),
            in.enumValue(p + "bossbar.color", BarColor.class),
            in.enumValue(p + "bossbar.style", BarStyle.class),
            in.enumValue(p + "bossbar.enraged-color", BarColor.class),
            in.integer(p + "bossbar.enraged-from-phase", 1),
            in.decimal(p + "health", 1.0),
            dynamicStats(in, p),
            in.integer(p + "phantom-size", 0),
            in.decimal(p + "attack-damage", 0.0),
            in.decimal(p + "melee-true-damage-percent", 0.0, 100.0),
            meleeRange * meleeRange, // stocké au carré pour l'optimisation
            in.integer(p + "attack-cooldown-ticks", 1),
            in.decimal(p + "movement-speed-multiplier", 0.1, 50.0),
            in.decimal(p + "max-hit-percent", 0.0, 100.0),
            in.damageCauses(p + "immune-damage-causes"),
            readPercentages(in, p + "phases"),
            in.decimal(p + "phase-speedup", 0.1, 1.0),
            in.decimal(p + "phase-speed-bonus", 0.0, 2.0),
            flight,
            ranged,
            dive,
            roar,
            new DragonSettings.SpawnExplosion(
                in.bool(p + "spawn-explosion.enabled"),
                (float) in.decimal(p + "spawn-explosion.power", 0.0, 100.0),
                in.bool(p + "spawn-explosion.set-fire"),
                in.bool(p + "spawn-explosion.break-blocks")),
            in.sfx(p + "spawn-sound"),
            in.sfx(p + "ambient-sound"),
            // Au moins 1 seconde : 0 provoquerait une division par zéro à chaque tick
            in.integer(p + "ambient-sound.delay", 1),
            in.sfx(p + "death-sound"),
            in.sfx(p + "hurt-sound"),
            in.sfx(p + "blocked-sound"),
            new DragonSettings.AmbientParticles(
                in.bool(p + "particles.ambient.enabled"),
                in.particle(p + "particles.ambient.particle"),
                in.integer(p + "particles.ambient.count", 0),
                in.decimal(p + "particles.ambient.speed", 0.0),
                in.integer(p + "particles.ambient.interval-ticks", 1)),
            rewards(in, p + "rewards."),
            readDeath(in, p),
            new DragonSettings.Texts(
                m.text("bosses.dragon.roar-title"),
                m.text("bosses.dragon.roar-subtitle"),
                m.text("bosses.dragon.roar-chat"),
                m.text("bosses.dragon.dive-warning")),
            readDragonModel(in, p + "model."));
    }

    /** Modèle 3D du dragon ; la bouche est une liste [droite, haut, avant] (blocs à l'échelle 1). */
    private DragonSettings.Model readDragonModel(ConfigReader in, String p) {
        double[] mouth = {0.0, 0.22, 3.6};
        List<Double> raw = config.getDoubleList(p + "mouth");
        if (raw.size() == 3) {
            for (int i = 0; i < 3; i++) mouth[i] = Math.max(-16.0, Math.min(16.0, raw.get(i)));
        } else if (config.contains(p + "mouth")) {
            in.warn("'" + p + "mouth' ignoré : une liste de trois nombres [droite, haut, avant] est attendue.");
        }
        return new DragonSettings.Model(
            in.bool(p + "enabled"),
            in.rawText(p + "file"),
            in.decimal(p + "scale", 0.1, 4.0),
            in.livingEntityType(p + "entity-type"),
            in.decimal(p + "entity-scale", 0.1, 4.0),
            in.decimal(p + "facing", -360.0, 360.0),
            in.integer(p + "turn-ticks", 1),
            in.decimal(p + "heave", 0.0, 4.0),
            mouth);
    }

    /** Seuils de PV (en % du maximum, entre 0 et 100 exclus), du plus haut au plus bas. Une valeur invalide est ignorée. */
    private List<Double> readPercentages(ConfigReader in, String path) {
        List<Double> percents = new ArrayList<>();
        for (Object entry : config.getList(path, List.of())) {
            if (entry instanceof Number number && number.doubleValue() > 0.0 && number.doubleValue() < 100.0) {
                percents.add(number.doubleValue());
            } else {
                in.warn("Seuil '" + entry + "' de '" + path + "' ignoré : un nombre entre 0 et 100 exclus est attendu.");
            }
        }
        percents.sort(Comparator.reverseOrder());
        return List.copyOf(percents);
    }

    /** La mort en scène d'un boss : {@code <chemin>.death.*}. */
    private DeathSettings readDeath(ConfigReader in, String p) {
        String d = p + "death.";
        Material debris = in.rawText(d + "debris").isEmpty() ? null : in.block(d + "debris");
        return new DeathSettings(
            in.bool(d + "enabled"),
            in.integer(d + "duration-ticks", 1),
            in.decimal(d + "shake", 0.0, 4.0),
            in.decimal(d + "lift", -16.0, 16.0),
            in.decimal(d + "spin-degrees", 0.0, 90.0),
            debris,
            in.integer(d + "debris-count", 0),
            in.sfx(d + "start-sound"),
            in.sfx(d + "pulse-sound"),
            in.integer(d + "pulse-interval-ticks", 0),
            in.decimal(d + "pulse-pitch-growth", 0.0, 2.0),
            in.fx(d + "aura-particles", false),
            in.fx(d + "burst-particles", true),
            in.fx(d + "ring-particles", false),
            in.fx(d + "pillar-particles", true),
            in.decimal(d + "ring-radius", 0.0, 64.0),
            in.decimal(d + "pillar-height", 0.0, 64.0),
            in.sfx(d + "finale-sound"),
            in.sfx(d + "finale-extra-sound"),
            in.sfx(d + "victory-sound"));
    }

    // ------------------------------------------------------------------ boss n°2 : creaking

    private CreakingSettings readCreaking(ConfigReader in, Messages m) {
        String p = "bosses.creaking.";
        String t = "bosses.creaking.";
        CreakingSettings.Bar bar = new CreakingSettings.Bar(
            m.text(t + "bossbar-title"),
            in.enumValue(p + "bossbar.color", BarColor.class),
            in.enumValue(p + "bossbar.style", BarStyle.class),
            m.text(t + "bossbar-shield-title"),
            in.enumValue(p + "bossbar.shield-color", BarColor.class),
            in.enumValue(p + "bossbar.shield-style", BarStyle.class));

        CreakingSettings.Arena arena = new CreakingSettings.Arena(
            in.decimal(p + "arena.max-depth-below-center", 0.0),
            in.decimal(p + "arena.recenter-offset-y", -64.0, 64.0),
            in.integer(p + "arena.airborne-clearance", 1));

        String h = p + "hearts.";
        CreakingSettings.Hearts hearts = new CreakingSettings.Hearts(
            in.integer(h + "hits-to-break", 1),
            in.decimal(h + "hit-cooldown-seconds", 0.0, 60.0),
            in.decimal(h + "min-distance", 0.0),
            in.decimal(h + "max-distance", 1.0),
            in.integer(h + "vertical-range", 0),
            in.decimal(h + "min-spacing", 0.0),
            in.integer(h + "placement-attempts", 1),
            in.integer(h + "placement-retries", 0),
            in.sfx(h + "place-sound"),
            in.fx(h + "place-particles", true),
            in.sfx(h + "hit-sound"),
            in.fx(h + "hit-particles", true),
            in.sfx(h + "break-sound"),
            in.fx(h + "break-particles", true),
            in.fx(h + "marker-particles", false),
            in.integer(h + "marker-particles.interval-ticks", 1),
            in.decimal(h + "marker-particles.height", 0.5, 32.0),
            m.text(t + "guide-actionbar"),
            in.integer(h + "guide.interval-ticks", 1),
            in.decimal(h + "guide.range", 1.0, 256.0),
            in.bool(h + "glow"),
            in.rgb(h + "glow-color"),
            in.decimal(h + "credit-percent", 0.0, 100.0));
        if (hearts.maxDistance() < hearts.minDistance()) {
            in.warn("'" + h + "max-distance' (" + hearts.maxDistance() + ") est inférieur à '" + h + "min-distance' (" + hearts.minDistance()
                + ") : les cœurs ne pourront jamais être placés.");
        }

        String sw = p + "attacks.shockwave.";
        CreakingSettings.Shockwave shockwave = new CreakingSettings.Shockwave(
            in.bool(sw + "enabled"),
            in.integer(sw + "cooldown-ticks", 1),
            in.decimal(sw + "radius", 0.5, 64.0),
            in.decimal(sw + "damage", 0.0),
            in.decimal(sw + "true-damage-percent", 0.0, 100.0),
            in.decimal(sw + "knockback-horizontal", 0.0, 10.0),
            in.decimal(sw + "knockback-vertical", 0.0, 10.0),
            in.decimal(sw + "shield-frequency-factor", 1.0, 100.0),
            in.sfx(sw + "sound"),
            in.fx(sw + "particles", false));

        String rs = p + "attacks.resin.";
        CreakingSettings.Resin resin = new CreakingSettings.Resin(
            in.bool(rs + "enabled"),
            in.integer(rs + "cooldown-ticks", 1),
            in.decimal(rs + "radius", 0.5, 64.0),
            in.bool(rs + "during-shield"),
            readEffects(in, rs + "effects"),
            in.sfx(rs + "sound"),
            in.fx(rs + "particles", true));

        String bo = p + "attacks.blackout.";
        CreakingSettings.Blackout blackout = new CreakingSettings.Blackout(
            in.bool(bo + "enabled"),
            in.integer(bo + "cooldown-ticks", 1),
            in.integer(bo + "cooldown-jitter-ticks", 0),
            in.decimal(bo + "phase-cooldown-factor", 0.1, 1.0),
            in.integer(bo + "after-phase-delay-ticks", 0),
            in.decimal(bo + "radius", 0.5, 128.0),
            in.integer(bo + "duration-ticks", 2),
            in.integer(bo + "first-blink-delay-ticks", 1),
            in.integer(bo + "blink-interval-ticks", 1),
            in.decimal(bo + "hits-per-player", 0.1, 10.0),
            in.integer(bo + "max-hits", 1),
            in.decimal(bo + "blink-distance", 1.0, 8.0),
            in.integer(bo + "strike-delay-ticks", 1),
            in.decimal(bo + "strike-reach", 1.0, 16.0),
            in.decimal(bo + "strike-damage", 0.0),
            in.decimal(bo + "strike-true-damage-percent", 0.0, 100.0),
            in.decimal(bo + "strike-knockback", 0.0, 10.0),
            in.bool(bo + "hide-name"),
            readBlindEffects(in, bo + "effects"),
            in.sfx(bo + "blink-sound"),
            in.fx(bo + "blink-particles", true),
            in.sfx(bo + "strike-sound"),
            in.fx(bo + "strike-particles", true),
            in.sfx(bo + "dodge-sound"));

        String su = p + "attacks.sursaut.";
        CreakingSettings.Sursaut sursaut = new CreakingSettings.Sursaut(
            in.bool(su + "enabled"),
            in.integer(su + "pinned-ticks", 5),
            in.integer(su + "hit-window-ticks", 1),
            in.decimal(su + "still-distance", 0.5, 32.0),
            in.integer(su + "warning-ticks", 1),
            in.integer(su + "cooldown-ticks", 0),
            in.decimal(su + "radius", 0.5, 128.0),
            in.decimal(su + "blink-distance", 1.0, 8.0),
            in.integer(su + "strike-delay-ticks", 1),
            in.decimal(su + "strike-reach", 1.0, 16.0),
            in.decimal(su + "strike-damage", 0.0),
            in.decimal(su + "strike-true-damage-percent", 0.0, 100.0),
            in.decimal(su + "strike-knockback", 0.0, 10.0),
            in.sfx(su + "warning-sound"));

        CreakingSettings.Texts texts = new CreakingSettings.Texts(
            m.text(t + "spawn-hint"),
            m.text(t + "shield-start"),
            m.text(t + "shield-title"),
            m.text(t + "shield-subtitle"),
            m.text(t + "heart-hint"),
            m.text(t + "heart-destroyed"),
            m.text(t + "shield-end"),
            m.text(t + "dodge"),
            m.text(t + "sursaut-warning"));

        return new CreakingSettings(
            m.text(t + "name"),
            bar,
            in.decimal(p + "health", 1.0),
            dynamicStats(in, p),
            in.decimal(p + "attack-damage", 0.0),
            in.decimal(p + "melee-true-damage-percent", 0.0, 100.0),
            in.decimal(p + "movement-speed", 0.0, 10.0),
            in.decimal(p + "armor", 0.0, 30.0),
            in.decimal(p + "armor-toughness", 0.0, 20.0),
            in.decimal(p + "knockback-resistance", 0.0, 1.0),
            in.decimal(p + "follow-range", 1.0, 128.0),
            in.bool(p + "assist-activation"),
            in.integer(p + "check-interval-ticks", 1),
            in.damageCauses(p + "immune-damage-causes"),
            in.decimal(p + "max-hit-percent", 0.0, 100.0),
            arena,
            readPhases(in, p + "phases"),
            in.decimal(p + "hearts-per-extra-player", 0.0, 10.0),
            hearts,
            shockwave,
            resin,
            blackout,
            sursaut,
            in.sfx(p + "spawn-sound"),
            in.fx(p + "spawn-particles", true),
            in.sfx(p + "death-sound"),
            in.sfx(p + "hurt-sound"),
            in.sfx(p + "shield-start-sound"),
            in.sfx(p + "shield-end-sound"),
            in.sfx(p + "shield-blocked-sound"),
            in.fx(p + "shield-aura-particles", true),
            in.integer(p + "shield-aura-particles.interval-ticks", 1),
            rewards(in, p + "rewards."),
            readDeath(in, p),
            texts,
            new CreakingSettings.Model(
                in.bool(p + "model.enabled"),
                in.rawText(p + "model.file"),
                in.decimal(p + "model.scale", 0.1, 4.0),
                in.decimal(p + "model.entity-scale", 0.1, 4.0),
                in.decimal(p + "model.facing", -360.0, 360.0)));
    }

    /** Phases d'invulnérabilité, de la plus haute à la plus basse part de PV. Une entrée invalide est ignorée. */
    private List<CreakingSettings.Phase> readPhases(ConfigReader in, String path) {
        List<CreakingSettings.Phase> phases = new ArrayList<>();
        List<Map<?, ?>> raw = config.getMapList(path);
        int index = 0;
        for (Map<?, ?> entry : raw) {
            index++;
            Object percent = entry.get("health-percent");
            Object hearts = entry.get("hearts");
            if (!(percent instanceof Number pct) || pct.doubleValue() <= 0.0 || pct.doubleValue() >= 100.0
                || !(hearts instanceof Number count) || count.intValue() < 1) {
                in.warn("Phase n°" + index + " de '" + path + "' ignorée : 'health-percent' (entre 0 et 100 exclus) et 'hearts' (au moins 1) sont obligatoires.");
                continue;
            }
            phases.add(new CreakingSettings.Phase(pct.doubleValue(), count.intValue()));
        }
        phases.sort(Comparator.comparingDouble(CreakingSettings.Phase::healthPercent).reversed());
        return List.copyOf(phases);
    }

    private List<CreakingSettings.Effect> readEffects(ConfigReader in, String path) {
        List<CreakingSettings.Effect> effects = new ArrayList<>();
        for (Map<?, ?> entry : config.getMapList(path)) {
            Object type = entry.get("type");
            PotionEffectType effect = in.potionEffect(type == null ? null : String.valueOf(type), path);
            if (effect == null) continue;
            Object amplifier = entry.get("amplifier");
            Object duration = entry.get("duration-ticks");
            int level = amplifier instanceof Number n && n.intValue() >= 0 ? n.intValue() : 0;
            int ticks = duration instanceof Number n && n.intValue() > 0 ? n.intValue() : 0;
            if (ticks == 0) {
                in.warn("Effet '" + type + "' de '" + path + "' ignoré : 'duration-ticks' doit être supérieur à 0.");
                continue;
            }
            effects.add(new CreakingSettings.Effect(effect, level, ticks));
        }
        return List.copyOf(effects);
    }

    /** Effets du Noir : un type et un niveau (la durée est celle de la fenêtre). Une entrée invalide est ignorée. */
    private List<CreakingSettings.BlindEffect> readBlindEffects(ConfigReader in, String path) {
        List<CreakingSettings.BlindEffect> effects = new ArrayList<>();
        for (Map<?, ?> entry : config.getMapList(path)) {
            Object type = entry.get("type");
            PotionEffectType effect = in.potionEffect(type == null ? null : String.valueOf(type), path);
            if (effect == null) continue;
            Object amplifier = entry.get("amplifier");
            effects.add(new CreakingSettings.BlindEffect(effect, amplifier instanceof Number n && n.intValue() >= 0 ? n.intValue() : 0));
        }
        return List.copyOf(effects);
    }

    // ------------------------------------------------------------------ éléments communs aux boss

    private static DynamicStats dynamicStats(ConfigReader in, String p) {
        return new DynamicStats(
            in.bool(p + "dynamic-stats.enabled"),
            in.decimal(p + "dynamic-stats.health-per-island-level", 0.0),
            in.decimal(p + "dynamic-stats.health-per-island-member", 0.0),
            in.decimal(p + "dynamic-stats.max-health", 0.0));
    }

    private Rewards rewards(ConfigReader in, String p) {
        List<Rewards.ItemReward> items = new ArrayList<>();
        for (Map<?, ?> entry : config.getMapList(p + "items")) {
            Object materialName = entry.get("material");
            Material material = materialName == null ? null : Material.matchMaterial(String.valueOf(materialName).trim());
            if (material == null || material.isLegacy() || material.isAir() || !material.isItem()) {
                in.warn("Objet de récompense ignoré dans '" + p + "items' : matériau invalide '" + materialName + "'.");
                continue;
            }
            int amount = entry.get("amount") instanceof Number n && n.intValue() > 0 ? n.intValue() : 1;
            String name = entry.get("name") == null ? null : ChatColor.translateAlternateColorCodes('&', String.valueOf(entry.get("name")));
            List<String> lore = new ArrayList<>();
            if (entry.get("lore") instanceof List<?> lines) {
                for (Object line : lines) lore.add(ChatColor.translateAlternateColorCodes('&', String.valueOf(line)));
            }
            items.add(new Rewards.ItemReward(material, amount, name, List.copyOf(lore)));
        }
        return new Rewards(
            in.integer(p + "xp-reward", 0),
            in.integer(p + "rolls", 0),
            List.copyOf(config.getStringList(p + "commands")),
            List.copyOf(config.getStringList(p + "roll-commands")),
            List.copyOf(items),
            in.integer(p + "ranking-lines", 0));
    }

    // ------------------------------------------------------------------ accès

    /** config.yml tel qu'il a été lu au dernier chargement (valeurs du jar en défauts). */
    public YamlConfiguration yaml() {
        return config;
    }

    /** Avertissements de lecture de config.yml au dernier chargement. */
    public int warnings() {
        return warnings;
    }

    public CommonMessages common() {
        return common;
    }

    /** Réglages du rituel du boss {@code type}, ou null si ce rituel est inutilisable. */
    public RitualSettings ritual(BossType type) {
        return rituals.get(type);
    }

    /** Rituel activé dont le bloc est {@code block}, ou null. */
    public RitualSettings ritualForBlock(Material block) {
        return ritualsByBlock.get(block);
    }

    public DragonSettings dragon() {
        return dragon;
    }

    public CreakingSettings creaking() {
        return creaking;
    }

    public BossSettings bossSettings(BossType type) {
        return switch (type) {
            case DRAGON -> dragon;
            case CREAKING -> creaking;
        };
    }

    /** Distance verticale maximale, en blocs, entre les pieds du joueur et le sol d'un boss invoqué par commande. */
    public int summonVerticalSearch() {
        return summonVerticalSearch;
    }

    public String getIslandPermissionName() {
        return islandPermissionName;
    }
}
