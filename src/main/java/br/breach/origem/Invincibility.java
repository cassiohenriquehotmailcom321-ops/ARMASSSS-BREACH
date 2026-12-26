package br.breach.origem;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.AreaEffectCloud;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.AreaEffectCloudApplyEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPotionEffectEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.entity.PotionSplashEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionType;
import org.bukkit.util.Vector;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Invencibilidade total de quem carrega o Coração Primordial:
 * - cancela QUALQUER dano (inclusive void e /kill; no void o jogador volta ao último chão seguro);
 * - bloqueia cura "negativa" (poção de cura bugada que tira vida sem causar dano);
 * - bloqueia poções/efeitos nocivos ou com nível absurdo (splash, nuvem, flecha);
 * - mantém a vida sempre cheia e remove veneno/wither/dano instantâneo;
 * - liga a flag de invulnerabilidade do jogador.
 * É suspensa durante a contagem da Auto Repartição (o portador precisa poder ser morto).
 */
public final class Invincibility implements Listener {
    private final OrigemPlugin plugin;
    private final Abilities abilities;
    private final Collapse collapse;

    private final Set<UUID> flagged = new HashSet<>();
    private final Map<UUID, Location> lastSafe = new HashMap<>();
    private int ticks = 0;

    public Invincibility(OrigemPlugin plugin, Abilities abilities, Collapse collapse) {
        this.plugin = plugin;
        this.abilities = abilities;
        this.collapse = collapse;
    }

    public void start() {
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
    }

    public void shutdown() {
        for (UUID id : flagged) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) p.setInvulnerable(false);
        }
        flagged.clear();
    }

    private boolean active(Player p) {
        return !p.isDead() && !collapse.isFrozen(p) && abilities.isInvincible(p);
    }

    private static boolean isBadType(PotionEffectType t) {
        return t.equals(PotionEffectType.INSTANT_DAMAGE)
                || t.equals(PotionEffectType.POISON)
                || t.equals(PotionEffectType.WITHER);
    }

    private static boolean isBad(PotionEffect e) {
        return isBadType(e.getType()) || e.getAmplifier() >= 10 || e.getAmplifier() < 0;
    }

    private static boolean anyBad(Collection<PotionEffect> effects) {
        for (PotionEffect e : effects) {
            if (isBad(e)) return true;
        }
        return false;
    }

    // ----------------------------------------------------------------- tick

    private void tick() {
        ticks++;
        for (Player p : Bukkit.getOnlinePlayers()) {
            UUID id = p.getUniqueId();
            if (!active(p)) {
                if (flagged.remove(id)) p.setInvulnerable(false);
                continue;
            }
            if (flagged.add(id)) p.setInvulnerable(true);

            p.removePotionEffect(PotionEffectType.INSTANT_DAMAGE);
            p.removePotionEffect(PotionEffectType.POISON);
            p.removePotionEffect(PotionEffectType.WITHER);

            AttributeInstance max = p.getAttribute(Attribute.MAX_HEALTH);
            double m = max != null ? max.getValue() : 20.0;
            if (p.getHealth() < m) p.setHealth(m);

            if (ticks % 20 == 0 && p.isOnGround()) lastSafe.put(id, p.getLocation());
        }
    }

    // --------------------------------------------------------------- eventos

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p) || !active(p)) return;
        e.setCancelled(true);
        p.setFireTicks(0);
        if (e.getCause() == EntityDamageEvent.DamageCause.VOID) {
            Location back = lastSafe.get(p.getUniqueId());
            if (back == null || back.getWorld() == null) back = p.getWorld().getSpawnLocation();
            p.setFallDistance(0f);
            p.setVelocity(new Vector(0, 0, 0));
            p.teleport(back);
        }
    }

    /** Poção de cura bugada: cura com valor negativo tira vida sem gerar dano. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onRegain(EntityRegainHealthEvent e) {
        if (!(e.getEntity() instanceof Player p) || !active(p)) return;
        if (e.getAmount() < 0 || Double.isNaN(e.getAmount())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onSplash(PotionSplashEvent e) {
        if (!anyBad(e.getPotion().getEffects())) return;
        for (LivingEntity le : e.getAffectedEntities()) {
            if (le instanceof Player p && active(p)) e.setIntensity(le, 0.0);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onCloud(AreaEffectCloudApplyEvent e) {
        AreaEffectCloud cloud = e.getEntity();
        boolean bad = anyBad(cloud.getCustomEffects());
        PotionType base = cloud.getBasePotionType();
        if (!bad && base != null) bad = anyBad(base.getPotionEffects());
        if (!bad) return;
        e.getAffectedEntities().removeIf(le -> le instanceof Player p && active(p));
    }

    /** Flechas com efeito e qualquer outra fonte de efeito nocivo/absurdo. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onEffect(EntityPotionEffectEvent e) {
        if (!(e.getEntity() instanceof Player p) || !active(p)) return;
        PotionEffect added = e.getNewEffect();
        if (added != null && isBad(added)) e.setCancelled(true);
    }
}
